package br.com.fsltda.financeiro.shopping.data

import android.content.Context
import br.com.fsltda.financeiro.data.ApiException
import br.com.fsltda.financeiro.data.SupabaseSessionClient
import br.com.fsltda.financeiro.model.AppUser
import br.com.fsltda.financeiro.model.UserMetadata
import br.com.fsltda.financeiro.shopping.domain.ShoppingEngine
import br.com.fsltda.financeiro.shopping.model.PendingShoppingMutation
import br.com.fsltda.financeiro.shopping.model.ShoppingCacheSnapshot
import br.com.fsltda.financeiro.shopping.model.ShoppingDemoStore
import br.com.fsltda.financeiro.shopping.model.ShoppingItem
import br.com.fsltda.financeiro.shopping.model.ShoppingList
import br.com.fsltda.financeiro.shopping.model.ShoppingMember
import br.com.fsltda.financeiro.shopping.model.ShoppingMutationKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import java.util.UUID

class ShoppingSchemaMissingException(
    message: String = "As tabelas de Compras ainda não foram criadas no Supabase."
) : IOException(message)

class ShoppingRepository(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = SupabaseSessionClient.prefs(appContext)
    private val json get() = SupabaseSessionClient.json
    private val jsonMediaType get() = SupabaseSessionClient.jsonMediaType
    private val baseUrl get() = SupabaseSessionClient.baseUrl
    private val anonKey get() = SupabaseSessionClient.anonKey

    private val demoMutex = Mutex()
    private val outboxMutex = Mutex()

    val isDemoMode: Boolean
        get() = SupabaseSessionClient.isDemoMode(appContext)

    fun isDarkTheme(): Boolean = prefs.getBoolean("vaulta_dark_theme", true)

    fun setDarkTheme(dark: Boolean) {
        prefs.edit().putBoolean("vaulta_dark_theme", dark).apply()
    }

    fun isSoundEnabled(): Boolean = prefs.getBoolean("vaulta_sound_enabled", true)

    fun getLastActiveListId(): String? = prefs.getString(KEY_ACTIVE_LIST_ID, null)

    fun setLastActiveListId(listId: String?) {
        val ed = prefs.edit()
        if (listId.isNullOrBlank()) ed.remove(KEY_ACTIVE_LIST_ID).apply()
        else ed.putString(KEY_ACTIVE_LIST_ID, listId).apply()
    }

    fun currentLocalUser(): AppUser? {
        if (isDemoMode) {
            return AppUser(
                id = "demo-user",
                email = "demo@demo.com",
                userMetadata = UserMetadata(fullName = "Visitante")
            )
        }
        return SupabaseSessionClient.readStoredSession(appContext)?.user
    }

    suspend fun currentValidAccessToken(): String? =
        SupabaseSessionClient.getValidSessionOrNull(appContext)?.accessToken

    fun loadSetupSql(): String = runCatching {
        appContext.assets.open("shopping_schema.sql").bufferedReader().use { it.readText() }
    }.getOrDefault("-- Arquivo supabase/shopping_schema.sql disponível no repositório.")

    // =========================================================
    // CACHE LOCAL + FILA OFFLINE (OUTBOX)
    // =========================================================

    fun readCache(): ShoppingCacheSnapshot {
        val raw = prefs.getString(KEY_SHOPPING_CACHE, null) ?: return ShoppingCacheSnapshot()
        return runCatching { json.decodeFromString<ShoppingCacheSnapshot>(raw) }
            .getOrDefault(ShoppingCacheSnapshot())
    }

    fun saveCache(snapshot: ShoppingCacheSnapshot) {
        prefs.edit().putString(KEY_SHOPPING_CACHE, json.encodeToString(snapshot)).apply()
    }

    suspend fun getPendingMutations(): List<PendingShoppingMutation> = outboxMutex.withLock {
        readOutboxUnlocked()
    }

    suspend fun pendingItemIdsForList(listId: String): Set<String> = outboxMutex.withLock {
        readOutboxUnlocked().filter { it.listId == listId }.map { it.itemId }.toSet()
    }

    suspend fun enqueueMutation(mutation: PendingShoppingMutation) = outboxMutex.withLock {
        val current = readOutboxUnlocked().toMutableList()
        if (mutation.kind == ShoppingMutationKind.DELETE_ITEM) {
            val hadLocalInsert = current.any {
                it.itemId == mutation.itemId && it.kind == ShoppingMutationKind.INSERT_ITEM
            }
            current.removeAll { it.itemId == mutation.itemId }
            if (!hadLocalInsert) {
                current.add(mutation)
            }
        } else {
            // Coalesce mutações repetidas do mesmo tipo para o mesmo item
            if (mutation.kind != ShoppingMutationKind.INSERT_ITEM) {
                current.removeAll { it.itemId == mutation.itemId && it.kind == mutation.kind }
            }
            current.add(mutation)
        }
        writeOutboxUnlocked(current)
    }

    suspend fun flushPendingMutations(): Int = outboxMutex.withLock {
        if (isDemoMode) return@withLock 0
        val queue = readOutboxUnlocked().toMutableList()
        if (queue.isEmpty()) return@withLock 0

        var flushed = 0
        val iterator = queue.iterator()
        while (iterator.hasNext()) {
            val m = iterator.next()
            try {
                withContext(Dispatchers.IO) {
                    sendRawMutation(m)
                }
                iterator.remove()
                flushed++
            } catch (e: ApiException) {
                if (isSchemaMissingError(e)) throw ShoppingSchemaMissingException()
                if (e.statusCode in 400..499 && e.statusCode != 401 && e.statusCode != 429) {
                    // Mutação inválida ou item removido por outro membro: descarta para não travar a fila
                    iterator.remove()
                } else {
                    break
                }
            } catch (_: IOException) {
                break
            }
        }
        writeOutboxUnlocked(queue)
        flushed
    }

    private suspend fun sendRawMutation(m: PendingShoppingMutation) {
        when (m.kind) {
            ShoppingMutationKind.INSERT_ITEM -> {
                SupabaseSessionClient.executeAuthenticatedRequest(appContext) { session ->
                    Request.Builder()
                        .url("$baseUrl/rest/v1/shopping_items?on_conflict=id")
                        .addHeader("apikey", anonKey)
                        .addHeader("Authorization", "Bearer ${session.accessToken}")
                        .addHeader("Content-Type", "application/json")
                        .addHeader("Prefer", "resolution=merge-duplicates,return=minimal")
                        .post(m.payloadJson.toRequestBody(jsonMediaType))
                        .build()
                }
            }
            ShoppingMutationKind.PATCH_CHECK,
            ShoppingMutationKind.PATCH_CLAIM,
            ShoppingMutationKind.PATCH_PRICE,
            ShoppingMutationKind.PATCH_DETAILS -> {
                SupabaseSessionClient.executeAuthenticatedRequest(appContext) { session ->
                    Request.Builder()
                        .url("$baseUrl/rest/v1/shopping_items?id=eq.${enc(m.itemId)}")
                        .addHeader("apikey", anonKey)
                        .addHeader("Authorization", "Bearer ${session.accessToken}")
                        .addHeader("Content-Type", "application/json")
                        .addHeader("Prefer", "return=minimal")
                        .patch(m.payloadJson.toRequestBody(jsonMediaType))
                        .build()
                }
            }
            ShoppingMutationKind.DELETE_ITEM -> {
                SupabaseSessionClient.executeAuthenticatedRequest(appContext) { session ->
                    Request.Builder()
                        .url("$baseUrl/rest/v1/shopping_items?id=eq.${enc(m.itemId)}")
                        .addHeader("apikey", anonKey)
                        .addHeader("Authorization", "Bearer ${session.accessToken}")
                        .delete()
                        .build()
                }
            }
        }
    }

    private fun readOutboxUnlocked(): List<PendingShoppingMutation> {
        val raw = prefs.getString(KEY_SHOPPING_OUTBOX, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<PendingShoppingMutation>>(raw) }.getOrDefault(emptyList())
    }

    private fun writeOutboxUnlocked(list: List<PendingShoppingMutation>) {
        prefs.edit().putString(KEY_SHOPPING_OUTBOX, json.encodeToString(list)).apply()
    }

    // =========================================================
    // LISTAS DE COMPRAS
    // =========================================================

    suspend fun fetchLists(): List<ShoppingList> = withContext(Dispatchers.IO) {
        if (isDemoMode) {
            return@withContext demoMutex.withLock {
                readDemoStoreUnlocked().lists.sortedByDescending { it.updatedAt ?: it.createdAt.orEmpty() }
            }
        }
        try {
            val raw = SupabaseSessionClient.executeAuthenticatedRequest(appContext) { session ->
                Request.Builder()
                    .url("$baseUrl/rest/v1/shopping_lists?select=*&order=updated_at.desc")
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${session.accessToken}")
                    .get()
                    .build()
            }
            json.decodeFromString<List<ShoppingList>>(raw)
        } catch (e: ApiException) {
            if (isSchemaMissingError(e)) throw ShoppingSchemaMissingException()
            throw e
        }
    }

    suspend fun createList(title: String, budgetLimit: Double?): ShoppingList = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim().ifBlank { "Compra do Mês" }
        val safeBudget = budgetLimit?.takeIf { it.isFinite() && it > 0.0 }
        val shareCode = ShoppingEngine.generateShareCode()
        val nowIso = Instant.now().toString()

        if (isDemoMode) {
            return@withContext demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                val newList = ShoppingList(
                    id = "list-${UUID.randomUUID()}",
                    title = cleanTitle,
                    createdBy = "demo-user",
                    shareCode = shareCode,
                    budgetLimit = safeBudget,
                    status = "active",
                    createdAt = nowIso,
                    updatedAt = nowIso
                )
                val member = ShoppingMember(
                    listId = newList.id,
                    userId = "demo-user",
                    role = "owner",
                    displayName = "Visitante",
                    joinedAt = nowIso
                )
                writeDemoStoreUnlocked(
                    store.copy(
                        lists = listOf(newList) + store.lists,
                        members = store.members + member
                    )
                )
                newList
            }
        }

        val session = SupabaseSessionClient.requireSession(appContext)
        val newId = UUID.randomUUID().toString()
        val payload = buildJsonObject {
            put("id", newId)
            put("title", cleanTitle)
            put("created_by", session.user.id)
            put("share_code", shareCode)
            if (safeBudget != null) put("budget_limit", safeBudget) else put("budget_limit", JsonNull)
            put("status", "active")
        }.toString()

        try {
            val raw = SupabaseSessionClient.executeAuthenticatedRequest(appContext) { active ->
                Request.Builder()
                    .url("$baseUrl/rest/v1/shopping_lists")
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${active.accessToken}")
                    .addHeader("Content-Type", "application/json")
                    .addHeader("Prefer", "return=representation")
                    .post(payload.toRequestBody(jsonMediaType))
                    .build()
            }
            json.decodeFromString<List<ShoppingList>>(raw).firstOrNull()
                ?: ShoppingList(id = newId, title = cleanTitle, createdBy = session.user.id, shareCode = shareCode, budgetLimit = safeBudget)
        } catch (e: ApiException) {
            if (isSchemaMissingError(e)) throw ShoppingSchemaMissingException()
            throw e
        }
    }

    suspend fun updateList(
        listId: String,
        title: String? = null,
        budgetLimit: Double? = null,
        clearBudget: Boolean = false,
        status: String? = null,
        finalTotal: Double? = null
    ): ShoppingList = withContext(Dispatchers.IO) {
        val nowIso = Instant.now().toString()
        if (isDemoMode) {
            return@withContext demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                var updated: ShoppingList? = null
                val nextLists = store.lists.map { list ->
                    if (list.id != listId) list
                    else {
                        val next = list.copy(
                            title = title?.trim()?.ifBlank { list.title } ?: list.title,
                            budgetLimit = if (clearBudget) null else (budgetLimit ?: list.budgetLimit),
                            status = status ?: list.status,
                            finalTotal = finalTotal ?: list.finalTotal,
                            completedAt = if (status == "completed") nowIso else list.completedAt,
                            updatedAt = nowIso
                        )
                        updated = next
                        next
                    }
                }
                writeDemoStoreUnlocked(store.copy(lists = nextLists))
                updated ?: throw ApiException("Lista não encontrada.", 404)
            }
        }

        val payload = buildJsonObject {
            if (title != null) put("title", title.trim())
            if (clearBudget) put("budget_limit", JsonNull)
            else if (budgetLimit != null) put("budget_limit", budgetLimit)
            if (status != null) {
                put("status", status)
                if (status == "completed") put("completed_at", nowIso)
            }
            if (finalTotal != null) put("final_total", finalTotal)
        }.toString()

        val raw = SupabaseSessionClient.executeAuthenticatedRequest(appContext) { session ->
            Request.Builder()
                .url("$baseUrl/rest/v1/shopping_lists?id=eq.${enc(listId)}")
                .addHeader("apikey", anonKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .addHeader("Content-Type", "application/json")
                .addHeader("Prefer", "return=representation")
                .patch(payload.toRequestBody(jsonMediaType))
                .build()
        }
        json.decodeFromString<List<ShoppingList>>(raw).firstOrNull()
            ?: throw ApiException("Lista não encontrada.", 404)
    }

    suspend fun deleteList(listId: String) = withContext(Dispatchers.IO) {
        if (isDemoMode) {
            demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                writeDemoStoreUnlocked(
                    store.copy(
                        lists = store.lists.filterNot { it.id == listId },
                        items = store.items.filterNot { it.listId == listId },
                        members = store.members.filterNot { it.listId == listId }
                    )
                )
            }
            return@withContext
        }
        SupabaseSessionClient.executeAuthenticatedRequest(appContext) { session ->
            Request.Builder()
                .url("$baseUrl/rest/v1/shopping_lists?id=eq.${enc(listId)}")
                .addHeader("apikey", anonKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .delete()
                .build()
        }
    }

    suspend fun joinListByCode(code: String, displayName: String?): ShoppingList = withContext(Dispatchers.IO) {
        val cleanCode = code.trim().uppercase()
        if (isDemoMode) {
            return@withContext demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                store.lists.firstOrNull { it.shareCode.equals(cleanCode, ignoreCase = true) }
                    ?: throw ApiException("Código inválido ou lista não encontrada no modo visitante.", 404)
            }
        }

        val payload = buildJsonObject {
            put("p_code", cleanCode)
            putNullable("p_display_name", displayName?.trim())
        }.toString()

        try {
            val raw = SupabaseSessionClient.executeAuthenticatedRequest(appContext) { session ->
                Request.Builder()
                    .url("$baseUrl/rest/v1/rpc/join_shopping_list_by_code")
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${session.accessToken}")
                    .addHeader("Content-Type", "application/json")
                    .post(payload.toRequestBody(jsonMediaType))
                    .build()
            }
            json.decodeFromString<ShoppingList>(raw)
        } catch (e: ApiException) {
            if (isSchemaMissingError(e)) throw ShoppingSchemaMissingException()
            throw e
        }
    }

    suspend fun fetchMembers(listId: String): List<ShoppingMember> = withContext(Dispatchers.IO) {
        if (isDemoMode) {
            return@withContext demoMutex.withLock {
                readDemoStoreUnlocked().members.filter { it.listId == listId }
            }
        }
        val raw = SupabaseSessionClient.executeAuthenticatedRequest(appContext) { session ->
            Request.Builder()
                .url("$baseUrl/rest/v1/shopping_list_members?select=*&list_id=eq.${enc(listId)}")
                .addHeader("apikey", anonKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .get()
                .build()
        }
        json.decodeFromString<List<ShoppingMember>>(raw)
    }

    // =========================================================
    // ITENS (PATCH GRANULAR ANTI-CONFLITO + OUTBOX OFFLINE)
    // =========================================================

    suspend fun fetchItems(listId: String): List<ShoppingItem> = withContext(Dispatchers.IO) {
        if (isDemoMode) {
            return@withContext demoMutex.withLock {
                readDemoStoreUnlocked().items.filter { it.listId == listId }
            }
        }
        try {
            val raw = SupabaseSessionClient.executeAuthenticatedRequest(appContext) { session ->
                Request.Builder()
                    .url("$baseUrl/rest/v1/shopping_items?select=*&list_id=eq.${enc(listId)}&order=created_at.asc")
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${session.accessToken}")
                    .get()
                    .build()
            }
            json.decodeFromString<List<ShoppingItem>>(raw)
        } catch (e: ApiException) {
            if (isSchemaMissingError(e)) throw ShoppingSchemaMissingException()
            throw e
        }
    }

    suspend fun insertItem(item: ShoppingItem): ShoppingItem = withContext(Dispatchers.IO) {
        val nowIso = Instant.now().toString()
        val withTimes = item.copy(
            id = item.id.ifBlank { UUID.randomUUID().toString() },
            createdAt = item.createdAt ?: nowIso,
            updatedAt = nowIso
        )

        if (isDemoMode) {
            demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                writeDemoStoreUnlocked(store.copy(items = store.items + withTimes))
            }
            return@withContext withTimes
        }

        val payload = buildJsonObject {
            put("id", withTimes.id)
            put("list_id", withTimes.listId)
            put("name", withTimes.name.trim())
            put("category", withTimes.category.ifBlank { "Geral" })
            put("quantity", withTimes.quantity)
            put("unit", withTimes.unit.ifBlank { "un" })
            put("unit_price", withTimes.unitPrice)
            put("price_mode", withTimes.priceMode)
            if (withTimes.packageSize != null) put("package_size", withTimes.packageSize) else put("package_size", JsonNull)
            putNullable("package_unit", withTimes.packageUnit)
            if (withTimes.lastUnitPrice != null) put("last_unit_price", withTimes.lastUnitPrice) else put("last_unit_price", JsonNull)
            put("checked", withTimes.checked)
            putNullable("checked_by", withTimes.checkedBy)
            putNullable("checked_by_name", withTimes.checkedByName)
            putNullable("checked_at", withTimes.checkedAt)
            putNullable("notes", withTimes.notes)
            putNullable("created_by", withTimes.createdBy)
            putNullable("updated_by", withTimes.updatedBy)
        }.toString()

        try {
            val raw = SupabaseSessionClient.executeAuthenticatedRequest(appContext) { session ->
                Request.Builder()
                    .url("$baseUrl/rest/v1/shopping_items")
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${session.accessToken}")
                    .addHeader("Content-Type", "application/json")
                    .addHeader("Prefer", "return=representation")
                    .post(payload.toRequestBody(jsonMediaType))
                    .build()
            }
            json.decodeFromString<List<ShoppingItem>>(raw).firstOrNull() ?: withTimes
        } catch (e: IOException) {
            if (e is ApiException) {
                if (isSchemaMissingError(e)) throw ShoppingSchemaMissingException()
                throw e
            }
            enqueueMutation(
                PendingShoppingMutation(
                    mutationId = UUID.randomUUID().toString(),
                    kind = ShoppingMutationKind.INSERT_ITEM,
                    listId = withTimes.listId,
                    itemId = withTimes.id,
                    payloadJson = payload,
                    createdAtMs = System.currentTimeMillis()
                )
            )
            withTimes
        }
    }

    suspend fun patchItemCheck(
        listId: String,
        itemId: String,
        checked: Boolean,
        userId: String?,
        userName: String?
    ) = withContext(Dispatchers.IO) {
        val nowIso = Instant.now().toString()
        if (isDemoMode) {
            demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                val next = store.items.map {
                    if (it.id != itemId) it
                    else it.copy(
                        checked = checked,
                        checkedBy = if (checked) userId else null,
                        checkedByName = if (checked) userName else null,
                        checkedAt = if (checked) nowIso else null,
                        claimingBy = null,
                        claimingByName = null,
                        updatedBy = userId,
                        updatedAt = nowIso
                    )
                }
                writeDemoStoreUnlocked(store.copy(items = next))
            }
            return@withContext
        }

        val payload = buildJsonObject {
            put("checked", checked)
            putNullable("checked_by", if (checked) userId else null)
            putNullable("checked_by_name", if (checked) userName else null)
            putNullable("checked_at", if (checked) nowIso else null)
            put("claiming_by", JsonNull)
            put("claiming_by_name", JsonNull)
            putNullable("updated_by", userId)
        }.toString()

        patchOrQueue(ShoppingMutationKind.PATCH_CHECK, listId, itemId, payload)
    }

    suspend fun patchItemClaim(
        listId: String,
        itemId: String,
        claimingBy: String?,
        claimingByName: String?,
        updatedBy: String?
    ) = withContext(Dispatchers.IO) {
        val nowIso = Instant.now().toString()
        if (isDemoMode) {
            demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                val next = store.items.map {
                    if (it.id != itemId) it
                    else it.copy(
                        claimingBy = claimingBy,
                        claimingByName = claimingByName,
                        updatedBy = updatedBy,
                        updatedAt = nowIso
                    )
                }
                writeDemoStoreUnlocked(store.copy(items = next))
            }
            return@withContext
        }

        val payload = buildJsonObject {
            putNullable("claiming_by", claimingBy)
            putNullable("claiming_by_name", claimingByName)
            putNullable("updated_by", updatedBy)
        }.toString()

        patchOrQueue(ShoppingMutationKind.PATCH_CLAIM, listId, itemId, payload)
    }

    suspend fun patchItemPriceAndQty(
        listId: String,
        itemId: String,
        quantity: Double,
        unit: String,
        unitPrice: Double,
        priceMode: String,
        packageSize: Double?,
        packageUnit: String?,
        alsoCheck: Boolean?,
        userId: String?,
        userName: String?
    ) = withContext(Dispatchers.IO) {
        val nowIso = Instant.now().toString()
        if (isDemoMode) {
            demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                val next = store.items.map {
                    if (it.id != itemId) it
                    else it.copy(
                        quantity = quantity,
                        unit = unit,
                        unitPrice = unitPrice,
                        priceMode = priceMode,
                        packageSize = packageSize,
                        packageUnit = packageUnit,
                        checked = alsoCheck ?: it.checked,
                        checkedBy = when (alsoCheck) {
                            true -> userId
                            false -> null
                            null -> it.checkedBy
                        },
                        checkedByName = when (alsoCheck) {
                            true -> userName
                            false -> null
                            null -> it.checkedByName
                        },
                        checkedAt = when (alsoCheck) {
                            true -> nowIso
                            false -> null
                            null -> it.checkedAt
                        },
                        claimingBy = if (alsoCheck == true) null else it.claimingBy,
                        claimingByName = if (alsoCheck == true) null else it.claimingByName,
                        updatedBy = userId,
                        updatedAt = nowIso
                    )
                }
                writeDemoStoreUnlocked(store.copy(items = next))
            }
            return@withContext
        }

        val payload = buildJsonObject {
            put("quantity", quantity)
            put("unit", unit)
            put("unit_price", unitPrice)
            put("price_mode", priceMode)
            if (packageSize != null && packageSize > 0.0) put("package_size", packageSize) else put("package_size", JsonNull)
            putNullable("package_unit", packageUnit)
            if (alsoCheck != null) {
                put("checked", alsoCheck)
                putNullable("checked_by", if (alsoCheck) userId else null)
                putNullable("checked_by_name", if (alsoCheck) userName else null)
                putNullable("checked_at", if (alsoCheck) nowIso else null)
                if (alsoCheck) {
                    put("claiming_by", JsonNull)
                    put("claiming_by_name", JsonNull)
                }
            }
            putNullable("updated_by", userId)
        }.toString()

        patchOrQueue(ShoppingMutationKind.PATCH_PRICE, listId, itemId, payload)
    }

    suspend fun patchItemDetails(
        listId: String,
        itemId: String,
        name: String,
        category: String,
        notes: String?,
        userId: String?
    ) = withContext(Dispatchers.IO) {
        val nowIso = Instant.now().toString()
        if (isDemoMode) {
            demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                val next = store.items.map {
                    if (it.id != itemId) it
                    else it.copy(
                        name = name.trim(),
                        category = category,
                        notes = notes?.trim()?.ifBlank { null },
                        updatedBy = userId,
                        updatedAt = nowIso
                    )
                }
                writeDemoStoreUnlocked(store.copy(items = next))
            }
            return@withContext
        }

        val payload = buildJsonObject {
            put("name", name.trim())
            put("category", category)
            putNullable("notes", notes?.trim()?.ifBlank { null })
            putNullable("updated_by", userId)
        }.toString()

        patchOrQueue(ShoppingMutationKind.PATCH_DETAILS, listId, itemId, payload)
    }

    suspend fun deleteItem(listId: String, itemId: String) = withContext(Dispatchers.IO) {
        if (isDemoMode) {
            demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                writeDemoStoreUnlocked(store.copy(items = store.items.filterNot { it.id == itemId }))
            }
            return@withContext
        }

        try {
            SupabaseSessionClient.executeAuthenticatedRequest(appContext) { session ->
                Request.Builder()
                    .url("$baseUrl/rest/v1/shopping_items?id=eq.${enc(itemId)}")
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${session.accessToken}")
                    .delete()
                    .build()
            }
        } catch (e: IOException) {
            if (e is ApiException) throw e
            enqueueMutation(
                PendingShoppingMutation(
                    mutationId = UUID.randomUUID().toString(),
                    kind = ShoppingMutationKind.DELETE_ITEM,
                    listId = listId,
                    itemId = itemId,
                    payloadJson = "{}",
                    createdAtMs = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun repeatList(
        sourceList: ShoppingList,
        sourceItems: List<ShoppingItem>,
        newTitle: String = sourceList.title
    ): ShoppingList = withContext(Dispatchers.IO) {
        val created = createList(newTitle, sourceList.budgetLimit)
        val uid = currentLocalUser()?.id
        val clones = sourceItems.map { item ->
            ShoppingItem(
                id = UUID.randomUUID().toString(),
                listId = created.id,
                name = item.name,
                category = item.category,
                quantity = item.quantity,
                unit = item.unit,
                unitPrice = 0.0,
                priceMode = item.priceMode,
                packageSize = item.packageSize,
                packageUnit = item.packageUnit,
                lastUnitPrice = item.unitPrice.takeIf { it > 0.0 } ?: item.lastUnitPrice,
                checked = false,
                notes = item.notes,
                createdBy = uid,
                updatedBy = uid
            )
        }
        clones.forEach { clone -> insertItem(clone) }
        created
    }

    private suspend fun patchOrQueue(
        kind: ShoppingMutationKind,
        listId: String,
        itemId: String,
        payloadJson: String
    ) {
        try {
            SupabaseSessionClient.executeAuthenticatedRequest(appContext) { session ->
                Request.Builder()
                    .url("$baseUrl/rest/v1/shopping_items?id=eq.${enc(itemId)}")
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${session.accessToken}")
                    .addHeader("Content-Type", "application/json")
                    .addHeader("Prefer", "return=minimal")
                    .patch(payloadJson.toRequestBody(jsonMediaType))
                    .build()
            }
        } catch (e: IOException) {
            if (e is ApiException) {
                if (isSchemaMissingError(e)) throw ShoppingSchemaMissingException()
                throw e
            }
            enqueueMutation(
                PendingShoppingMutation(
                    mutationId = UUID.randomUUID().toString(),
                    kind = kind,
                    listId = listId,
                    itemId = itemId,
                    payloadJson = payloadJson,
                    createdAtMs = System.currentTimeMillis()
                )
            )
        }
    }

    // =========================================================
    // NOTAS FISCAIS (NFC-e RJ / FOTO IA / EXPORTAÇÃO FINANÇAS)
    // =========================================================

    fun loadReceiptsSetupSql(): String = runCatching {
        appContext.assets.open("shopping_receipts_schema.sql").bufferedReader().use { it.readText() }
    }.getOrDefault("-- Arquivo supabase/shopping_receipts_schema.sql disponível no repositório.")

    suspend fun fetchReceiptsWithItems(): Pair<
        List<br.com.fsltda.financeiro.shopping.model.ShoppingReceipt>,
        List<br.com.fsltda.financeiro.shopping.model.ShoppingReceiptItem>
        > = withContext(Dispatchers.IO) {
        if (isDemoMode) {
            return@withContext demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                store.receipts.sortedByDescending { it.issuedAt } to store.receiptItems
            }
        }
        try {
            val rawReceipts = SupabaseSessionClient.executeAuthenticatedRequest(appContext) { session ->
                Request.Builder()
                    .url("$baseUrl/rest/v1/shopping_receipts?select=*&order=issued_at.desc&limit=120")
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${session.accessToken}")
                    .get()
                    .build()
            }
            val receipts = json.decodeFromString<List<br.com.fsltda.financeiro.shopping.model.ShoppingReceipt>>(rawReceipts)
            if (receipts.isEmpty()) {
                return@withContext emptyList<br.com.fsltda.financeiro.shopping.model.ShoppingReceipt>() to
                    emptyList<br.com.fsltda.financeiro.shopping.model.ShoppingReceiptItem>()
            }
            val receiptIds = receipts.map { it.id }.toSet()
            val rawItems = SupabaseSessionClient.executeAuthenticatedRequest(appContext) { session ->
                Request.Builder()
                    .url("$baseUrl/rest/v1/shopping_receipt_items?select=*&order=created_at.desc&limit=2000")
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${session.accessToken}")
                    .get()
                    .build()
            }
            val items = json.decodeFromString<List<br.com.fsltda.financeiro.shopping.model.ShoppingReceiptItem>>(rawItems)
                .filter { it.receiptId in receiptIds }
            receipts to items
        } catch (e: ApiException) {
            if (isSchemaMissingError(e)) throw ReceiptsSchemaMissingException()
            throw e
        }
    }

    suspend fun saveReceiptWithItems(
        listId: String?,
        draft: br.com.fsltda.financeiro.shopping.model.ParsedReceiptDraft,
        matchedCartItemByIndex: Map<Int, String> = emptyMap()
    ): Pair<
        br.com.fsltda.financeiro.shopping.model.ShoppingReceipt,
        List<br.com.fsltda.financeiro.shopping.model.ShoppingReceiptItem>
        > = withContext(Dispatchers.IO) {
        val nowIso = Instant.now().toString()
        val uid = currentLocalUser()?.id ?: "demo-user"
        val cleanAccessKey = draft.accessKey?.filter { it.isDigit() }?.takeIf { it.length == 44 }
        val issuedIso = draft.issuedAtIso.ifBlank { nowIso }

        fun buildItemsForReceipt(receiptId: String, ownerId: String): List<br.com.fsltda.financeiro.shopping.model.ShoppingReceiptItem> {
            return draft.items.mapIndexed { idx, item ->
                val norm = computeNormalizedForDraftItem(item)
                br.com.fsltda.financeiro.shopping.model.ShoppingReceiptItem(
                    id = UUID.randomUUID().toString(),
                    receiptId = receiptId,
                    userId = ownerId,
                    matchedShoppingItemId = matchedCartItemByIndex[idx],
                    rawName = item.rawName.ifBlank { item.canonicalName }.trim(),
                    canonicalName = item.canonicalName.ifBlank { item.rawName }.trim(),
                    category = item.category.ifBlank { ShoppingEngine.inferCategory(item.canonicalName) },
                    quantity = item.quantity.coerceAtLeast(0.001),
                    unit = item.unit.ifBlank { "un" },
                    unitPrice = ShoppingEngine.roundMoney(item.unitPrice),
                    discount = ShoppingEngine.roundMoney(item.discount),
                    totalPrice = ShoppingEngine.roundMoney(item.totalPrice),
                    normalizedUnitPrice = norm?.first ?: item.normalizedUnitPrice,
                    normalizedBaseUnit = norm?.second ?: item.normalizedBaseUnit,
                    createdAt = issuedIso
                )
            }
        }

        if (isDemoMode) {
            return@withContext demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                val existing = cleanAccessKey?.let { ak ->
                    store.receipts.firstOrNull { it.accessKey == ak }
                }
                if (existing != null) {
                    val existingItems = store.receiptItems.filter { it.receiptId == existing.id }
                    return@withLock existing to existingItems
                }
                val newReceiptId = "demo-rec-${UUID.randomUUID()}"
                val receipt = br.com.fsltda.financeiro.shopping.model.ShoppingReceipt(
                    id = newReceiptId,
                    listId = listId,
                    userId = uid,
                    accessKey = cleanAccessKey,
                    source = draft.source,
                    storeName = draft.storeName.ifBlank { "Supermercado" },
                    storeCnpj = draft.storeCnpj,
                    storeCity = draft.storeCity,
                    stateUf = draft.stateUf.ifBlank { "RJ" },
                    issuedAt = issuedIso,
                    subtotalAmount = ShoppingEngine.roundMoney(draft.subtotalAmount),
                    discountAmount = ShoppingEngine.roundMoney(draft.discountAmount),
                    totalAmount = ShoppingEngine.roundMoney(draft.totalAmount),
                    paymentMethod = draft.paymentMethod,
                    rawUrl = draft.rawUrl,
                    createdAt = nowIso,
                    updatedAt = nowIso
                )
                val items = buildItemsForReceipt(newReceiptId, uid)
                writeDemoStoreUnlocked(
                    store.copy(
                        receipts = listOf(receipt) + store.receipts,
                        receiptItems = items + store.receiptItems
                    )
                )
                receipt to items
            }
        }

        val session = SupabaseSessionClient.requireSession(appContext)
        try {
            if (cleanAccessKey != null) {
                val dupRaw = SupabaseSessionClient.executeAuthenticatedRequest(appContext) { active ->
                    Request.Builder()
                        .url("$baseUrl/rest/v1/shopping_receipts?select=*&user_id=eq.${enc(active.user.id)}&access_key=eq.${enc(cleanAccessKey)}&limit=1")
                        .addHeader("apikey", anonKey)
                        .addHeader("Authorization", "Bearer ${active.accessToken}")
                        .get()
                        .build()
                }
                val existing = json.decodeFromString<List<br.com.fsltda.financeiro.shopping.model.ShoppingReceipt>>(dupRaw).firstOrNull()
                if (existing != null) {
                    val itemsRaw = SupabaseSessionClient.executeAuthenticatedRequest(appContext) { active ->
                        Request.Builder()
                            .url("$baseUrl/rest/v1/shopping_receipt_items?select=*&receipt_id=eq.${enc(existing.id)}")
                            .addHeader("apikey", anonKey)
                            .addHeader("Authorization", "Bearer ${active.accessToken}")
                            .get()
                            .build()
                    }
                    val existingItems = json.decodeFromString<List<br.com.fsltda.financeiro.shopping.model.ShoppingReceiptItem>>(itemsRaw)
                    return@withContext existing to existingItems
                }
            }

            val receiptId = UUID.randomUUID().toString()
            val receiptPayload = buildJsonObject {
                put("id", receiptId)
                putNullable("list_id", listId)
                put("user_id", session.user.id)
                putNullable("access_key", cleanAccessKey)
                put("source", draft.source)
                put("store_name", draft.storeName.ifBlank { "Supermercado" })
                putNullable("store_cnpj", draft.storeCnpj)
                putNullable("store_city", draft.storeCity)
                put("state_uf", draft.stateUf.ifBlank { "RJ" })
                put("issued_at", issuedIso)
                put("subtotal_amount", ShoppingEngine.roundMoney(draft.subtotalAmount))
                put("discount_amount", ShoppingEngine.roundMoney(draft.discountAmount))
                put("total_amount", ShoppingEngine.roundMoney(draft.totalAmount))
                putNullable("payment_method", draft.paymentMethod)
                putNullable("raw_url", draft.rawUrl)
            }.toString()

            val rawSavedReceipt = SupabaseSessionClient.executeAuthenticatedRequest(appContext) { active ->
                Request.Builder()
                    .url("$baseUrl/rest/v1/shopping_receipts")
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${active.accessToken}")
                    .addHeader("Content-Type", "application/json")
                    .addHeader("Prefer", "return=representation")
                    .post(receiptPayload.toRequestBody(jsonMediaType))
                    .build()
            }
            val savedReceipt = json.decodeFromString<List<br.com.fsltda.financeiro.shopping.model.ShoppingReceipt>>(rawSavedReceipt)
                .firstOrNull()
                ?: br.com.fsltda.financeiro.shopping.model.ShoppingReceipt(
                    id = receiptId,
                    listId = listId,
                    userId = session.user.id,
                    accessKey = cleanAccessKey,
                    source = draft.source,
                    storeName = draft.storeName.ifBlank { "Supermercado" },
                    storeCnpj = draft.storeCnpj,
                    storeCity = draft.storeCity,
                    stateUf = draft.stateUf.ifBlank { "RJ" },
                    issuedAt = issuedIso,
                    subtotalAmount = ShoppingEngine.roundMoney(draft.subtotalAmount),
                    discountAmount = ShoppingEngine.roundMoney(draft.discountAmount),
                    totalAmount = ShoppingEngine.roundMoney(draft.totalAmount),
                    paymentMethod = draft.paymentMethod,
                    rawUrl = draft.rawUrl
                )

            val builtItems = buildItemsForReceipt(savedReceipt.id, session.user.id)
            if (builtItems.isEmpty()) {
                return@withContext savedReceipt to emptyList()
            }

            val itemsJsonArray = kotlinx.serialization.json.JsonArray(
                builtItems.map { item ->
                    buildJsonObject {
                        put("id", item.id)
                        put("receipt_id", item.receiptId)
                        put("user_id", item.userId)
                        putNullable("matched_shopping_item_id", item.matchedShoppingItemId)
                        put("raw_name", item.rawName)
                        put("canonical_name", item.canonicalName)
                        put("category", item.category)
                        put("quantity", item.quantity)
                        put("unit", item.unit)
                        put("unit_price", item.unitPrice)
                        put("discount", item.discount)
                        put("total_price", item.totalPrice)
                        if (item.normalizedUnitPrice != null) put("normalized_unit_price", item.normalizedUnitPrice)
                        else put("normalized_unit_price", JsonNull)
                        putNullable("normalized_base_unit", item.normalizedBaseUnit)
                    }
                }
            ).toString()

            val rawSavedItems = SupabaseSessionClient.executeAuthenticatedRequest(appContext) { active ->
                Request.Builder()
                    .url("$baseUrl/rest/v1/shopping_receipt_items")
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${active.accessToken}")
                    .addHeader("Content-Type", "application/json")
                    .addHeader("Prefer", "return=representation")
                    .post(itemsJsonArray.toRequestBody(jsonMediaType))
                    .build()
            }
            val savedItems = json.decodeFromString<List<br.com.fsltda.financeiro.shopping.model.ShoppingReceiptItem>>(rawSavedItems)
                .ifEmpty { builtItems }
            savedReceipt to savedItems
        } catch (e: ApiException) {
            if (isSchemaMissingError(e)) throw ReceiptsSchemaMissingException()
            throw e
        }
    }

    suspend fun deleteReceipt(receiptId: String) = withContext(Dispatchers.IO) {
        if (isDemoMode) {
            demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                writeDemoStoreUnlocked(
                    store.copy(
                        receipts = store.receipts.filterNot { it.id == receiptId },
                        receiptItems = store.receiptItems.filterNot { it.receiptId == receiptId }
                    )
                )
            }
            return@withContext
        }
        try {
            SupabaseSessionClient.executeAuthenticatedRequest(appContext) { session ->
                Request.Builder()
                    .url("$baseUrl/rest/v1/shopping_receipts?id=eq.${enc(receiptId)}")
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${session.accessToken}")
                    .delete()
                    .build()
            }
        } catch (e: ApiException) {
            if (isSchemaMissingError(e)) throw ReceiptsSchemaMissingException()
            throw e
        }
    }

    suspend fun updateListExportedTransactionId(listId: String, transactionId: String) = withContext(Dispatchers.IO) {
        if (listId.isBlank() || transactionId.isBlank()) return@withContext
        if (isDemoMode) {
            demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                val next = store.lists.map {
                    if (it.id == listId) it.copy(exportedTransactionId = transactionId) else it
                }
                writeDemoStoreUnlocked(store.copy(lists = next))
            }
            return@withContext
        }
        val payload = buildJsonObject {
            put("exported_transaction_id", transactionId)
        }.toString()
        SupabaseSessionClient.executeAuthenticatedRequest(appContext) { session ->
            Request.Builder()
                .url("$baseUrl/rest/v1/shopping_lists?id=eq.${enc(listId)}")
                .addHeader("apikey", anonKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .addHeader("Content-Type", "application/json")
                .addHeader("Prefer", "return=minimal")
                .patch(payload.toRequestBody(jsonMediaType))
                .build()
        }
    }

    suspend fun updateReceiptExportedTransactionId(receiptId: String, transactionId: String) = withContext(Dispatchers.IO) {
        if (receiptId.isBlank() || transactionId.isBlank()) return@withContext
        if (isDemoMode) {
            demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                val next = store.receipts.map {
                    if (it.id == receiptId) it.copy(exportedTransactionId = transactionId) else it
                }
                writeDemoStoreUnlocked(store.copy(receipts = next))
            }
            return@withContext
        }
        val payload = buildJsonObject {
            put("exported_transaction_id", transactionId)
        }.toString()
        try {
            SupabaseSessionClient.executeAuthenticatedRequest(appContext) { session ->
                Request.Builder()
                    .url("$baseUrl/rest/v1/shopping_receipts?id=eq.${enc(receiptId)}")
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${session.accessToken}")
                    .addHeader("Content-Type", "application/json")
                    .addHeader("Prefer", "return=minimal")
                    .patch(payload.toRequestBody(jsonMediaType))
                    .build()
            }
        } catch (e: ApiException) {
            if (isSchemaMissingError(e)) throw ReceiptsSchemaMissingException()
            throw e
        }
    }

    suspend fun exportShoppingExpenseToFinance(
        payload: br.com.fsltda.financeiro.shopping.domain.ShoppingExpenseExportPayload
    ): br.com.fsltda.financeiro.model.Transaction = withContext(Dispatchers.IO) {
        val cleanAmount = ShoppingEngine.roundMoney(payload.totalAmount)
        if (cleanAmount <= 0.0) {
            throw IllegalArgumentException("O valor para lançar no Finanças deve ser maior que zero.")
        }

        // Proteção anti-duplicação antes de inserir transação no Gestor Financeiro pessoal
        if (!payload.receiptId.isNullOrBlank()) {
            val (existingReceipts, _) = fetchReceiptsWithItems()
            val alreadyExported = existingReceipts.firstOrNull { it.id == payload.receiptId }?.exportedTransactionId
            if (!alreadyExported.isNullOrBlank()) {
                throw IllegalStateException("Este cupom fiscal já foi lançado no seu Finanças.")
            }
        } else if (payload.listId.isNotBlank()) {
            val lists = fetchLists()
            val alreadyExported = lists.firstOrNull { it.id == payload.listId }?.exportedTransactionId
            if (!alreadyExported.isNullOrBlank()) {
                throw IllegalStateException("Esta lista já foi lançada no seu Finanças.")
            }
        }

        val cleanDate = payload.dateIso.take(10).takeIf {
            Regex("""^\d{4}-\d{2}-\d{2}$""").matches(it)
        } ?: java.time.LocalDate.now().toString()

        val label = payload.storeName?.takeIf { it.isNotBlank() }
            ?.let { "Supermercado: $it" }
            ?: "Supermercado: ${payload.title.ifBlank { "Compra do Mês" }}"

        val txInput = br.com.fsltda.financeiro.model.TransactionInput(
            description = label,
            amount = cleanAmount,
            type = "expense",
            category = payload.suggestedCategory.ifBlank { "Alimentação" },
            date = cleanDate,
            dueDate = null,
            paidStatus = "paid",
            recurrence = null,
            recurrenceEnd = null
        )

        val createdTx = br.com.fsltda.financeiro.data.FinanceRepository(appContext).insertTransaction(txInput)
        if (!payload.receiptId.isNullOrBlank()) {
            runCatching { updateReceiptExportedTransactionId(payload.receiptId, createdTx.id) }
        }
        if (payload.listId.isNotBlank()) {
            runCatching { updateListExportedTransactionId(payload.listId, createdTx.id) }
        }
        createdTx
    }

    suspend fun parseReceiptPhotoViaEdgeFunction(
        imageBytes: ByteArray,
        mimeType: String = "image/jpeg"
    ): br.com.fsltda.financeiro.shopping.model.ParsedReceiptDraft = withContext(Dispatchers.IO) {
        if (isDemoMode) {
            return@withContext createDemoAiPhotoDraft()
        }
        if (imageBytes.isEmpty()) {
            throw IllegalArgumentException("Imagem vazia para análise da IA.")
        }
        val base64Image = android.util.Base64.encodeToString(imageBytes, android.util.Base64.NO_WRAP)
        if (base64Image.length > 6_200_000) {
            throw IllegalArgumentException("Foto muito grande mesmo após compressão. Tente recortar o cupom.")
        }
        val cleanMime = when (mimeType.lowercase()) {
            "image/png" -> "image/png"
            "image/webp" -> "image/webp"
            else -> "image/jpeg"
        }
        val bodyStr = buildJsonObject {
            put("image_base64", base64Image)
            put("mime_type", cleanMime)
        }.toString()

        val aiClient = SupabaseSessionClient.httpClient.newBuilder()
            .callTimeout(45, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(45, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .build()

        var session = SupabaseSessionClient.requireSession(appContext)
        fun buildReq(token: String) = Request.Builder()
            .url("$baseUrl/functions/v1/parse-receipt")
            .addHeader("apikey", anonKey)
            .addHeader("Authorization", "Bearer $token")
            .addHeader("Content-Type", "application/json")
            .post(bodyStr.toRequestBody(jsonMediaType))
            .build()

        val responseBody = aiClient.newCall(buildReq(session.accessToken)).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (resp.isSuccessful) {
                raw
            } else if (resp.code == 401 && session.refreshToken.isNotBlank()) {
                session = SupabaseSessionClient.getValidSessionOrNull(appContext, forceRefresh = true)
                    ?: throw ApiException("Sessão expirada. Faça login novamente.", 401)
                aiClient.newCall(buildReq(session.accessToken)).execute().use { retryResp ->
                    val retryRaw = retryResp.body?.string().orEmpty()
                    if (!retryResp.isSuccessful) {
                        val msg = SupabaseSessionClient.parseSupabaseError(
                            retryRaw,
                            "Erro ${retryResp.code} ao analisar foto da nota."
                        )
                        throw ApiException(msg, retryResp.code)
                    }
                    retryRaw
                }
            } else {
                val fallbackMsg = if (resp.code == 404) {
                    "Edge Function 'parse-receipt' não publicada no Supabase ainda."
                } else {
                    SupabaseSessionClient.parseSupabaseError(raw, "Erro ${resp.code} ao ler cupom com IA.")
                }
                throw ApiException(fallbackMsg, resp.code)
            }
        }

        br.com.fsltda.financeiro.shopping.domain.ReceiptEngine.parseReceiptFromEdgeJson(responseBody)
            ?: throw IllegalStateException("A IA não encontrou itens legíveis nesta foto. Tente aproximar a câmera do cupom.")
    }

    suspend fun parseShoppingTextWithAi(
        rawText: String
    ): Pair<List<br.com.fsltda.financeiro.model.AiShoppingDraftItem>, Boolean> = withContext(Dispatchers.IO) {
        val cleanText = rawText.trim()
        if (cleanText.isBlank()) return@withContext emptyList<br.com.fsltda.financeiro.model.AiShoppingDraftItem>() to true

        if (isDemoMode) {
            return@withContext br.com.fsltda.financeiro.domain.AiAutomationEngine.fallbackSplitShoppingText(cleanText) to true
        }

        val bodyStr = buildJsonObject {
            put("mode", "shopping_text")
            put("text", cleanText.take(8_000))
        }.toString()

        val aiClient = SupabaseSessionClient.httpClient.newBuilder()
            .callTimeout(25, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(25, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .build()

        runCatching {
            var session = SupabaseSessionClient.requireSession(appContext)
            fun buildReq(token: String) = Request.Builder()
                .url("$baseUrl/functions/v1/ai-parse")
                .addHeader("apikey", anonKey)
                .addHeader("Authorization", "Bearer $token")
                .addHeader("Content-Type", "application/json")
                .post(bodyStr.toRequestBody(jsonMediaType))
                .build()

            val responseBody = aiClient.newCall(buildReq(session.accessToken)).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    raw
                } else if (resp.code == 401 && session.refreshToken.isNotBlank()) {
                    session = SupabaseSessionClient.getValidSessionOrNull(appContext, forceRefresh = true)
                        ?: throw ApiException("Sessão expirada.", 401)
                    aiClient.newCall(buildReq(session.accessToken)).execute().use { retryResp ->
                        val retryRaw = retryResp.body?.string().orEmpty()
                        if (!retryResp.isSuccessful) throw ApiException("Erro ${retryResp.code}", retryResp.code)
                        retryRaw
                    }
                } else {
                    throw ApiException("Erro ${resp.code}", resp.code)
                }
            }

            val parsed = br.com.fsltda.financeiro.domain.AiAutomationEngine.parseShoppingAiResponse(responseBody)
            if (parsed.isNotEmpty()) return@withContext parsed to false
        }

        br.com.fsltda.financeiro.domain.AiAutomationEngine.fallbackSplitShoppingText(cleanText) to true
    }

    private fun computeNormalizedForDraftItem(
        item: br.com.fsltda.financeiro.shopping.model.ParsedReceiptItemDraft
    ): Pair<Double, String>? {
        val total = if (item.totalPrice > 0.0) item.totalPrice else item.unitPrice * item.quantity
        if (total <= 0.0) return null
        val u = item.unit.lowercase()
        if (u == "kg" || u == "g" || u == "l" || u == "lt" || u == "ml" || u == "m" || u == "cm") {
            val norm = ShoppingEngine.computeNormalizedUnitPrice(total, item.quantity.coerceAtLeast(0.001), item.unit)
            if (norm != null) return norm.pricePerBaseUnit to norm.baseUnitLabel
        }
        val pkgSize = item.packageSize
        val pkgUnit = item.packageUnit
        if (pkgSize != null && pkgSize > 0.0 && !pkgUnit.isNullOrBlank()) {
            val norm = ShoppingEngine.computeNormalizedUnitPrice(
                total,
                pkgSize * item.quantity.coerceAtLeast(1.0),
                pkgUnit
            )
            if (norm != null) return norm.pricePerBaseUnit to norm.baseUnitLabel
        }
        return null
    }

    private fun createDemoAiPhotoDraft(): br.com.fsltda.financeiro.shopping.model.ParsedReceiptDraft {
        val rawText = """
            SUPERMERCADOS GUANABARA LTDA
            CNPJ: 09.123.456/0001-78
            TIJUCA - RIO DE JANEIRO - RJ
            CARNE BOV PATIN RESF
            Qtde.: 0,800   UN: KG   Vl. Unit.: 42,90   Vl. Total 34,32
            LEITE UHT INT PIRAC 1L
            Qtde.: 6   UN: UN   Vl. Unit.: 4,29   Vl. Total 25,74
            BANANA PRATA KG
            Qtde.: 1,200   UN: KG   Vl. Unit.: 6,49   Vl. Total 7,79
            ARROZ TIO JOAO TP 1 5KG
            Qtde.: 1   UN: UN   Vl. Unit.: 27,90   Vl. Total 27,90
            CHOCOLATE LACTA 90G
            Qtde.: 1   UN: UN   Vl. Unit.: 7,90   Vl. Total 7,90
            Valor total R$: 107,25
            Descontos R$: 3,60
            Valor a pagar R$: 103,65
            Forma de pagamento: Cartão de Crédito
            Chave de acesso:
            3326 1209 1234 5600 0178 6500 1000 4829 1312 3456 7890
        """.trimIndent()
        return br.com.fsltda.financeiro.shopping.domain.ReceiptEngine.parseSefazPlainText(
            rawText = rawText,
            source = "ai_photo"
        )!!
    }

    // =========================================================
    // MODO VISITANTE LOCAL
    // =========================================================

    private fun readDemoStoreUnlocked(): ShoppingDemoStore {
        val raw = prefs.getString(KEY_SHOPPING_DEMO, null)
        if (!raw.isNullOrBlank()) {
            runCatching {
                val parsed = json.decodeFromString<ShoppingDemoStore>(raw)
                if (parsed.lists.isNotEmpty()) {
                    if (parsed.receipts.isEmpty() && !prefs.getBoolean(KEY_DEMO_RECEIPTS_SEEDED, false)) {
                        val (seedRec, seedItems) = createDemoReceiptsAndItems()
                        val upgraded = parsed.copy(receipts = seedRec, receiptItems = seedItems)
                        writeDemoStoreUnlocked(upgraded)
                        prefs.edit().putBoolean(KEY_DEMO_RECEIPTS_SEEDED, true).apply()
                        return upgraded
                    }
                    return parsed
                }
            }
        }
        val seed = createInitialDemoStore()
        writeDemoStoreUnlocked(seed)
        prefs.edit().putBoolean(KEY_DEMO_RECEIPTS_SEEDED, true).apply()
        return seed
    }

    private fun writeDemoStoreUnlocked(store: ShoppingDemoStore) {
        prefs.edit().putString(KEY_SHOPPING_DEMO, json.encodeToString(store)).apply()
    }

    private fun createInitialDemoStore(): ShoppingDemoStore {
        val nowIso = Instant.now().toString()
        val mainListId = "demo-list-atacadao"
        val feiraListId = "demo-list-feira"
        val (demoReceipts, demoReceiptItems) = createDemoReceiptsAndItems()
        return ShoppingDemoStore(
            lists = listOf(
                ShoppingList(
                    id = mainListId,
                    title = "Compra do Mês — Atacadão",
                    createdBy = "demo-user",
                    shareCode = "FS-7K9M",
                    budgetLimit = 400.0,
                    status = "active",
                    createdAt = nowIso,
                    updatedAt = nowIso
                ),
                ShoppingList(
                    id = feiraListId,
                    title = "Feira de Sábado",
                    createdBy = "demo-user",
                    shareCode = "FS-42AP",
                    budgetLimit = 120.0,
                    status = "active",
                    createdAt = nowIso,
                    updatedAt = nowIso
                )
            ),
            members = listOf(
                ShoppingMember(mainListId, "demo-user", "owner", "Filipe", nowIso),
                ShoppingMember(mainListId, "demo-partner", "editor", "Ana (Demo)", nowIso),
                ShoppingMember(feiraListId, "demo-user", "owner", "Filipe", nowIso)
            ),
            items = listOf(
                ShoppingItem(
                    id = "demo-item-1", listId = mainListId, name = "Patinho Moído",
                    category = "Açougue", quantity = 0.8, unit = "kg", unitPrice = 39.90,
                    lastUnitPrice = 38.90, checked = false, claimingBy = "demo-partner",
                    claimingByName = "Ana (Demo)", createdAt = nowIso, updatedAt = nowIso
                ),
                ShoppingItem(
                    id = "demo-item-2", listId = mainListId, name = "Leite Integral",
                    category = "Laticínios", quantity = 6.0, unit = "un", unitPrice = 6.49,
                    packageSize = 1.0, packageUnit = "L", lastUnitPrice = 6.49,
                    checked = false, createdAt = nowIso, updatedAt = nowIso
                ),
                ShoppingItem(
                    id = "demo-item-3", listId = mainListId, name = "Banana Prata",
                    category = "Hortifruti", quantity = 1.2, unit = "kg", unitPrice = 0.0,
                    lastUnitPrice = 6.90, checked = false, createdAt = nowIso, updatedAt = nowIso
                ),
                ShoppingItem(
                    id = "demo-item-4", listId = mainListId, name = "Arroz 5kg",
                    category = "Mercearia", quantity = 1.0, unit = "un", unitPrice = 27.90,
                    packageSize = 5.0, packageUnit = "kg", checked = true,
                    checkedBy = "demo-user", checkedByName = "Filipe", checkedAt = nowIso,
                    createdAt = nowIso, updatedAt = nowIso
                ),
                ShoppingItem(
                    id = "demo-item-5", listId = mainListId, name = "Café 500g",
                    category = "Mercearia", quantity = 1.0, unit = "un", unitPrice = 18.90,
                    packageSize = 500.0, packageUnit = "g", checked = true,
                    checkedBy = "demo-partner", checkedByName = "Ana (Demo)", checkedAt = nowIso,
                    createdAt = nowIso, updatedAt = nowIso
                )
            ),
            receipts = demoReceipts,
            receiptItems = demoReceiptItems
        )
    }

    private fun createDemoReceiptsAndItems(): Pair<
        List<br.com.fsltda.financeiro.shopping.model.ShoppingReceipt>,
        List<br.com.fsltda.financeiro.shopping.model.ShoppingReceiptItem>
        > {
        val now = Instant.now()
        val rec1At = now.minus(32, java.time.temporal.ChronoUnit.DAYS).toString()
        val rec2At = now.minus(18, java.time.temporal.ChronoUnit.DAYS).toString()
        val rec3At = now.minus(6, java.time.temporal.ChronoUnit.DAYS).toString()

        val rec1Id = "demo-rec-mundial-1"
        val rec2Id = "demo-rec-guanabara-2"
        val rec3Id = "demo-rec-zonasul-3"

        val receipts = listOf(
            br.com.fsltda.financeiro.shopping.model.ShoppingReceipt(
                id = rec3Id,
                userId = "demo-user",
                source = "ai_photo",
                storeName = "ZONA SUL TIJUCA",
                storeCity = "RIO DE JANEIRO",
                stateUf = "RJ",
                issuedAt = rec3At,
                subtotalAmount = 148.20,
                discountAmount = 4.50,
                totalAmount = 143.70,
                paymentMethod = "Cartão de Crédito",
                createdAt = rec3At,
                updatedAt = rec3At
            ),
            br.com.fsltda.financeiro.shopping.model.ShoppingReceipt(
                id = rec2Id,
                userId = "demo-user",
                accessKey = "33261109123456000178650010004829131234567891",
                source = "sefaz_rj_qr",
                storeName = "SUPERMERCADOS GUANABARA",
                storeCity = "RIO DE JANEIRO",
                stateUf = "RJ",
                issuedAt = rec2At,
                subtotalAmount = 132.50,
                discountAmount = 6.20,
                totalAmount = 126.30,
                paymentMethod = "PIX",
                createdAt = rec2At,
                updatedAt = rec2At
            ),
            br.com.fsltda.financeiro.shopping.model.ShoppingReceipt(
                id = rec1Id,
                userId = "demo-user",
                accessKey = "33261033456789000112650010002190441234567892",
                source = "sefaz_rj_qr",
                storeName = "SUPERMERCADOS MUNDIAL",
                storeCity = "RIO DE JANEIRO",
                stateUf = "RJ",
                issuedAt = rec1At,
                subtotalAmount = 186.40,
                discountAmount = 0.0,
                totalAmount = 186.40,
                paymentMethod = "Débito",
                createdAt = rec1At,
                updatedAt = rec1At
            )
        )

        fun rItem(
            id: String,
            recId: String,
            name: String,
            cat: String,
            qty: Double,
            unit: String,
            unitPrice: Double,
            total: Double,
            normPrice: Double?,
            normUnit: String?,
            ts: String
        ) = br.com.fsltda.financeiro.shopping.model.ShoppingReceiptItem(
            id = id,
            receiptId = recId,
            userId = "demo-user",
            rawName = name.uppercase(),
            canonicalName = name,
            category = cat,
            quantity = qty,
            unit = unit,
            unitPrice = unitPrice,
            totalPrice = total,
            normalizedUnitPrice = normPrice,
            normalizedBaseUnit = normUnit,
            createdAt = ts
        )

        val items = listOf(
            rItem("dr-1", rec1Id, "Patinho Moído", "Açougue", 0.9, "kg", 38.90, 35.01, 38.90, "kg", rec1At),
            rItem("dr-2", rec1Id, "Leite Integral", "Laticínios", 6.0, "un", 4.49, 26.94, 4.49, "L", rec1At),
            rItem("dr-3", rec1Id, "Arroz 5kg", "Mercearia", 1.0, "un", 26.90, 26.90, 5.38, "kg", rec1At),
            rItem("dr-4", rec1Id, "Sabão em Pó Omo 1,6kg", "Limpeza", 1.0, "un", 22.90, 22.90, 14.31, "kg", rec1At),
            rItem("dr-5", rec1Id, "Banana Prata", "Hortifruti", 1.4, "kg", 6.40, 8.96, 6.40, "kg", rec1At),

            rItem("dr-6", rec2Id, "Patinho Moído", "Açougue", 0.8, "kg", 37.90, 30.32, 37.90, "kg", rec2At),
            rItem("dr-7", rec2Id, "Leite Integral", "Laticínios", 8.0, "un", 4.29, 34.32, 4.29, "L", rec2At),
            rItem("dr-8", rec2Id, "Café 500g", "Mercearia", 1.0, "un", 17.90, 17.90, 35.80, "kg", rec2At),
            rItem("dr-9", rec2Id, "Banana Prata", "Hortifruti", 1.2, "kg", 6.20, 7.44, 6.20, "kg", rec2At),
            rItem("dr-10", rec2Id, "Papel Higiênico", "Higiene", 1.0, "un", 22.50, 22.50, null, null, rec2At),

            rItem("dr-11", rec3Id, "Patinho Moído", "Açougue", 0.85, "kg", 41.90, 35.62, 41.90, "kg", rec3At),
            rItem("dr-12", rec3Id, "Leite Integral", "Laticínios", 6.0, "un", 4.99, 29.94, 4.99, "L", rec3At),
            rItem("dr-13", rec3Id, "Banana Prata", "Hortifruti", 1.1, "kg", 7.49, 8.24, 7.49, "kg", rec3At),
            rItem("dr-14", rec3Id, "Café 500g", "Mercearia", 1.0, "un", 19.90, 19.90, 39.80, "kg", rec3At),
            rItem("dr-15", rec3Id, "Sabão em Pó Omo 1,6kg", "Limpeza", 1.0, "un", 24.90, 24.90, 15.56, "kg", rec3At)
        )
        return receipts to items
    }

    private fun isSchemaMissingError(e: ApiException): Boolean {
        val msg = e.message.orEmpty().lowercase()
        return e.statusCode == 404 ||
            msg.contains("pgrst205") ||
            msg.contains("42p01") ||
            msg.contains("could not find the table") ||
            msg.contains("does not exist")
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun JsonObjectBuilder.putNullable(key: String, value: String?) {
        if (value.isNullOrBlank()) put(key, JsonNull) else put(key, value)
    }

    companion object {
        private const val KEY_ACTIVE_LIST_ID = "shopping_active_list_id_v1"
        private const val KEY_SHOPPING_CACHE = "shopping_cache_v1"
        private const val KEY_SHOPPING_OUTBOX = "shopping_outbox_v1"
        private const val KEY_SHOPPING_DEMO = "shopping_demo_store_v1"
        private const val KEY_DEMO_RECEIPTS_SEEDED = "shopping_demo_receipts_seeded_v1"
    }
}

class ReceiptsSchemaMissingException :
    IllegalStateException("Execute o SQL de Notas Fiscais no Supabase (supabase/shopping_receipts_schema.sql).")
