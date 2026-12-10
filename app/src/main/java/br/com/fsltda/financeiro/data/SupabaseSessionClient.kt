package br.com.fsltda.financeiro.data

import android.content.Context
import android.content.SharedPreferences
import br.com.fsltda.financeiro.BuildConfig
import br.com.fsltda.financeiro.model.AppUser
import br.com.fsltda.financeiro.model.AuthSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant
import java.util.concurrent.TimeUnit

data class SignUpOutcome(
    val user: AppUser? = null,
    val requiresEmailConfirmation: Boolean = false
)

/**
 * Cliente singleton de sessão Supabase e HTTP compartilhado entre Finanças e Compras.
 * Mantém um único [Mutex] de refresh para evitar revogação de sessão por corrida entre módulos.
 */
object SupabaseSessionClient {

    private const val PREFS_NAME = "fs_ltda_prefs"
    private const val KEY_AUTH_SESSION = "vaulta_supabase_session"
    private const val KEY_DEMO_MODE = "vaulta_demo_mode"

    val baseUrl: String = BuildConfig.SUPABASE_URL.trimEnd('/')
    val anonKey: String = BuildConfig.SUPABASE_ANON_KEY

    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        explicitNulls = false
    }

    val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    // HTTP/1.1 evita falhas de stream HTTP/2 em proxies/redes móveis com PostgREST
    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .retryOnConnectionFailure(true)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    // Cliente derivado para WebSocket Realtime (sem readTimeout curto e com ping a cada 20s)
    val realtimeHttpClient: OkHttpClient = httpClient.newBuilder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private val authMutex = Mutex()

    fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isDemoMode(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DEMO_MODE, false)

    fun setDemoModeEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_DEMO_MODE, enabled).apply()
    }

    fun readStoredSession(context: Context): AuthSession? {
        val raw = prefs(context).getString(KEY_AUTH_SESSION, null) ?: return null
        return runCatching { json.decodeFromString<AuthSession>(raw) }.getOrNull()
    }

    fun saveSession(context: Context, session: AuthSession?) {
        val editor = prefs(context).edit()
        if (session == null) {
            editor.remove(KEY_AUTH_SESSION).apply()
        } else {
            editor.putString(KEY_AUTH_SESSION, json.encodeToString(session)).apply()
        }
    }

    suspend fun loginWithEmail(context: Context, email: String, password: String): AppUser =
        withContext(Dispatchers.IO) {
            setDemoModeEnabled(context, false)
            val bodyJson = buildJsonObject {
                put("email", email.trim())
                put("password", password)
            }.toString()

            val req = Request.Builder()
                .url("$baseUrl/auth/v1/token?grant_type=password")
                .addHeader("apikey", anonKey)
                .addHeader("Content-Type", "application/json")
                .post(bodyJson.toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                val respBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw ApiException(parseSupabaseError(respBody, "E-mail ou senha incorretos."), resp.code)
                }
                val session = json.decodeFromString<AuthSession>(respBody)
                saveSession(context, session)
                session.user
            }
        }

    suspend fun signUpWithEmail(
        context: Context,
        fullName: String,
        email: String,
        password: String
    ): SignUpOutcome = withContext(Dispatchers.IO) {
        setDemoModeEnabled(context, false)
        val bodyJson = buildJsonObject {
            put("email", email.trim())
            put("password", password)
            put("data", buildJsonObject {
                put("full_name", fullName.trim())
            })
        }.toString()

        val req = Request.Builder()
            .url("$baseUrl/auth/v1/signup")
            .addHeader("apikey", anonKey)
            .addHeader("Content-Type", "application/json")
            .post(bodyJson.toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val respBody = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw ApiException(
                    parseSupabaseError(respBody, "Não foi possível criar a conta."),
                    resp.code
                )
            }
            val parsedSession = runCatching { json.decodeFromString<AuthSession>(respBody) }.getOrNull()
            if (parsedSession != null && parsedSession.accessToken.isNotBlank()) {
                saveSession(context, parsedSession)
                SignUpOutcome(user = parsedSession.user, requiresEmailConfirmation = false)
            } else {
                val parsedUser = runCatching { json.decodeFromString<AppUser>(respBody) }.getOrNull()
                SignUpOutcome(user = parsedUser, requiresEmailConfirmation = true)
            }
        }
    }

    suspend fun logout(context: Context) = withContext(Dispatchers.IO) {
        if (isDemoMode(context)) {
            setDemoModeEnabled(context, false)
            return@withContext
        }
        val session = readStoredSession(context)
        saveSession(context, null)
        if (session != null) {
            runCatching {
                val req = Request.Builder()
                    .url("$baseUrl/auth/v1/logout")
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${session.accessToken}")
                    .post("{}".toRequestBody(jsonMediaType))
                    .build()
                httpClient.newCall(req).execute().close()
            }
        }
    }

    suspend fun getValidSessionOrNull(
        context: Context,
        forceRefresh: Boolean = false
    ): AuthSession? = authMutex.withLock {
        val current = readStoredSession(context) ?: return@withLock null
        val nowSec = Instant.now().epochSecond
        val needsRefresh = forceRefresh ||
            (current.expiresAt != null && nowSec >= current.expiresAt - 90)

        if (!needsRefresh || current.refreshToken.isBlank()) {
            return@withLock current
        }

        runCatching {
            val payload = buildJsonObject {
                put("refresh_token", current.refreshToken)
            }.toString()
            val req = Request.Builder()
                .url("$baseUrl/auth/v1/token?grant_type=refresh_token")
                .addHeader("apikey", anonKey)
                .addHeader("Content-Type", "application/json")
                .post(payload.toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    if (resp.code in listOf(400, 401, 403)) {
                        saveSession(context, null)
                        return@use null
                    }
                    return@use current
                }
                val refreshed = json.decodeFromString<AuthSession>(body)
                saveSession(context, refreshed)
                refreshed
            }
        }.getOrElse { current }
    }

    fun fetchRemoteAuthUser(accessToken: String): AppUser {
        val req = Request.Builder()
            .url("$baseUrl/auth/v1/user")
            .addHeader("apikey", anonKey)
            .addHeader("Authorization", "Bearer $accessToken")
            .get()
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw ApiException(parseSupabaseError(body, "Sessão expirada"), resp.code)
            }
            return json.decodeFromString<AppUser>(body)
        }
    }

    suspend fun requireSession(context: Context): AuthSession =
        getValidSessionOrNull(context) ?: throw ApiException("Usuário não autenticado.", 401)

    suspend fun executeAuthenticatedRequest(
        context: Context,
        buildRequest: (AuthSession) -> Request
    ): String {
        var session = requireSession(context)
        httpClient.newCall(buildRequest(session)).execute().use { firstResp ->
            val firstBody = firstResp.body?.string().orEmpty()
            if (firstResp.isSuccessful) return firstBody

            if (firstResp.code == 401 && session.refreshToken.isNotBlank()) {
                session = getValidSessionOrNull(context, forceRefresh = true)
                    ?: throw ApiException("Sessão expirada. Faça login novamente.", 401)
                httpClient.newCall(buildRequest(session)).execute().use { retryResp ->
                    val retryBody = retryResp.body?.string().orEmpty()
                    if (retryResp.isSuccessful) return retryBody
                    throw ApiException(parseSupabaseError(retryBody, "Erro na requisição."), retryResp.code)
                }
            }

            throw ApiException(parseSupabaseError(firstBody, "Erro ao comunicar com o servidor."), firstResp.code)
        }
    }

    fun parseSupabaseError(rawBody: String, fallback: String): String {
        if (rawBody.isBlank()) return fallback
        return runCatching {
            val obj = json.parseToJsonElement(rawBody).jsonObject
            obj["msg"]?.jsonPrimitive?.contentOrNull
                ?: obj["error_description"]?.jsonPrimitive?.contentOrNull
                ?: obj["message"]?.jsonPrimitive?.contentOrNull
                ?: fallback
        }.getOrDefault(fallback)
    }
}
