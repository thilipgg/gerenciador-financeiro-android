package br.com.fsltda.financeiro.shopping.data

import br.com.fsltda.financeiro.data.SupabaseSessionClient
import br.com.fsltda.financeiro.shopping.model.ShoppingItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.atomic.AtomicInteger

sealed class ShoppingRealtimeEvent {
    data object Connected : ShoppingRealtimeEvent()
    data class ItemChanged(
        val eventType: String, // INSERT | UPDATE | DELETE
        val item: ShoppingItem?,
        val deletedItemId: String?
    ) : ShoppingRealtimeEvent()
    data class PresenceChanged(val onlineUserIds: Set<String>) : ShoppingRealtimeEvent()
    data class Disconnected(val reason: String) : ShoppingRealtimeEvent()
}

/**
 * Cliente WebSocket leve sobre Phoenix v1 do Supabase Realtime usando OkHttp existente.
 * Mantém heartbeat a cada 25s, presence por lista e reconexão com backoff exponencial.
 */
class ShoppingRealtimeClient(
    private val scope: CoroutineScope,
    private val tokenProvider: suspend () -> String?,
    private val onEvent: (ShoppingRealtimeEvent) -> Unit
) {

    private var webSocket: WebSocket? = null
    private var heartbeatJob: Job? = null
    private var reconnectJob: Job? = null
    private val refCounter = AtomicInteger(1)

    @Volatile
    private var activeListId: String? = null

    @Volatile
    private var activeUserId: String? = null

    @Volatile
    private var stopped = true

    @Volatile
    private var retryAttempt = 0

    private val onlinePresenceByKey = mutableMapOf<String, Set<String>>()

    fun connect(listId: String, userId: String) {
        if (listId.isBlank()) return
        val changedTarget = activeListId != listId || activeUserId != userId
        if (!stopped && !changedTarget && webSocket != null) return

        activeListId = listId
        activeUserId = userId
        stopped = false
        retryAttempt = 0
        onlinePresenceByKey.clear()
        openSocket()
    }

    fun disconnect() {
        stopped = true
        activeListId = null
        heartbeatJob?.cancel()
        heartbeatJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        onlinePresenceByKey.clear()
        webSocket?.close(1000, "closed")
        webSocket = null
    }

    private fun openSocket() {
        val listId = activeListId ?: return
        val userId = activeUserId ?: return
        if (stopped) return

        reconnectJob?.cancel()
        heartbeatJob?.cancel()
        webSocket?.cancel()
        webSocket = null

        scope.launch(Dispatchers.IO) {
            val token = tokenProvider()
            if (token.isNullOrBlank() || stopped) {
                if (!stopped) scheduleReconnect("Sessão indisponível")
                return@launch
            }

            val wsBase = SupabaseSessionClient.baseUrl
                .replaceFirst("https://", "wss://")
                .replaceFirst("http://", "ws://")
            val url = "$wsBase/realtime/v1/websocket?apikey=${SupabaseSessionClient.anonKey}&vsn=1.0.0"

            val request = Request.Builder().url(url).build()
            val topic = "realtime:public:shopping_items:list_id=eq.$listId"

            val listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (stopped) {
                        webSocket.close(1000, "stopped")
                        return
                    }
                    retryAttempt = 0
                    sendJoin(webSocket, topic, listId, token)
                    sendPresenceTrack(webSocket, topic, userId)
                    startHeartbeat(webSocket)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handlePhoenixFrame(topic, text)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    heartbeatJob?.cancel()
                    if (!stopped) {
                        onEvent(ShoppingRealtimeEvent.Disconnected(reason.ifBlank { "closed($code)" }))
                        scheduleReconnect("closed($code)")
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    heartbeatJob?.cancel()
                    if (!stopped) {
                        val reason = t.message ?: "network_failure"
                        onEvent(ShoppingRealtimeEvent.Disconnected(reason))
                        scheduleReconnect(reason)
                    }
                }
            }

            webSocket = SupabaseSessionClient.realtimeHttpClient.newWebSocket(request, listener)
        }
    }

    private fun sendJoin(ws: WebSocket, topic: String, listId: String, accessToken: String) {
        val joinMsg = buildJsonObject {
            put("topic", topic)
            put("event", "phx_join")
            put("ref", refCounter.getAndIncrement().toString())
            put("payload", buildJsonObject {
                put("access_token", accessToken)
                put("config", buildJsonObject {
                    put("broadcast", buildJsonObject { put("self", false) })
                    put("presence", buildJsonObject { put("key", activeUserId ?: "") })
                    put("postgres_changes", buildJsonArray {
                        add(buildJsonObject {
                            put("event", "*")
                            put("schema", "public")
                            put("table", "shopping_items")
                            put("filter", "list_id=eq.$listId")
                        })
                    })
                })
            })
        }.toString()
        ws.send(joinMsg)
    }

    private fun sendPresenceTrack(ws: WebSocket, topic: String, userId: String) {
        val trackMsg = buildJsonObject {
            put("topic", topic)
            put("event", "presence")
            put("ref", refCounter.getAndIncrement().toString())
            put("payload", buildJsonObject {
                put("type", "presence")
                put("event", "track")
                put("payload", buildJsonObject {
                    put("user_id", userId)
                })
            })
        }.toString()
        ws.send(trackMsg)
    }

    private fun startHeartbeat(ws: WebSocket) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch(Dispatchers.IO) {
            while (isActive && !stopped) {
                delay(25_000L)
                if (stopped) break
                val hb = buildJsonObject {
                    put("topic", "phoenix")
                    put("event", "heartbeat")
                    put("payload", buildJsonObject {})
                    put("ref", refCounter.getAndIncrement().toString())
                }.toString()
                if (!ws.send(hb)) break
            }
        }
    }

    private fun scheduleReconnect(reason: String) {
        if (stopped || activeListId == null) return
        reconnectJob?.cancel()
        val backoffSec = listOf(2L, 4L, 8L, 15L, 30L).getOrElse(retryAttempt.coerceAtMost(4)) { 30L }
        retryAttempt++
        reconnectJob = scope.launch(Dispatchers.IO) {
            delay(backoffSec * 1000L)
            if (!stopped && activeListId != null) {
                openSocket()
            }
        }
    }

    private fun handlePhoenixFrame(expectedTopic: String, raw: String) {
        val root = runCatching { SupabaseSessionClient.json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return
        val topic = root["topic"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val event = root["event"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val payload = root["payload"] as? JsonObject ?: return

        if (topic == expectedTopic && event == "phx_reply") {
            val status = payload["status"]?.jsonPrimitive?.contentOrNull
            if (status == "ok") {
                onEvent(ShoppingRealtimeEvent.Connected)
            }
            return
        }

        if (event == "postgres_changes") {
            val dataObj = payload["data"] as? JsonObject ?: payload
            val changeType = dataObj["type"]?.jsonPrimitive?.contentOrNull?.uppercase().orEmpty()
            val recordEl = dataObj["record"]
            val oldRecordEl = dataObj["old_record"]

            when (changeType) {
                "INSERT", "UPDATE" -> {
                    val item = recordEl?.let { decodeItemSafe(it) }
                    if (item != null) {
                        onEvent(ShoppingRealtimeEvent.ItemChanged(changeType, item, null))
                    }
                }
                "DELETE" -> {
                    val oldId = (oldRecordEl as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull
                        ?: (recordEl as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull
                    onEvent(ShoppingRealtimeEvent.ItemChanged("DELETE", null, oldId))
                }
            }
            return
        }

        if (event == "presence_state") {
            onlinePresenceByKey.clear()
            payload.forEach { (key, _) ->
                if (key.isNotBlank()) onlinePresenceByKey[key] = setOf(key)
            }
            onEvent(ShoppingRealtimeEvent.PresenceChanged(onlinePresenceByKey.keys.toSet()))
            return
        }

        if (event == "presence_diff") {
            val joins = payload["joins"] as? JsonObject
            val leaves = payload["leaves"] as? JsonObject
            joins?.keys?.forEach { key ->
                if (key.isNotBlank()) onlinePresenceByKey[key] = setOf(key)
            }
            leaves?.keys?.forEach { key ->
                onlinePresenceByKey.remove(key)
            }
            onEvent(ShoppingRealtimeEvent.PresenceChanged(onlinePresenceByKey.keys.toSet()))
        }
    }

    private fun decodeItemSafe(element: JsonElement): ShoppingItem? = runCatching {
        SupabaseSessionClient.json.decodeFromJsonElement<ShoppingItem>(element)
    }.getOrNull()
}
