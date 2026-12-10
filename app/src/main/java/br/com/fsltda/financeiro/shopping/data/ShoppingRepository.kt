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
    // MODO VISITANTE LOCAL
    // =========================================================

    private fun readDemoStoreUnlocked(): ShoppingDemoStore {
        val raw = prefs.getString(KEY_SHOPPING_DEMO, null)
        if (!raw.isNullOrBlank()) {
            runCatching {
                val parsed = json.decodeFromString<ShoppingDemoStore>(raw)
                if (parsed.lists.isNotEmpty()) return parsed
            }
        }
        val seed = createInitialDemoStore()
        writeDemoStoreUnlocked(seed)
        return seed
    }

    private fun writeDemoStoreUnlocked(store: ShoppingDemoStore) {
        prefs.edit().putString(KEY_SHOPPING_DEMO, json.encodeToString(store)).apply()
    }

    private fun createInitialDemoStore(): ShoppingDemoStore {
        val nowIso = Instant.now().toString()
        val mainListId = "demo-list-atacadao"
        val feiraListId = "demo-list-feira"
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
            )
        )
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
    }
}
