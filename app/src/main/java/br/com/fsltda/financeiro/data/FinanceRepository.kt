package br.com.fsltda.financeiro.data

import android.content.Context
import android.content.SharedPreferences
import br.com.fsltda.financeiro.BuildConfig
import br.com.fsltda.financeiro.domain.*
import br.com.fsltda.financeiro.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import java.util.concurrent.TimeUnit

class ApiException(message: String, val statusCode: Int = 0) : IOException(message)

class FinanceRepository(context: Context) {

    private val appContext: Context = context.applicationContext

    private val prefs: SharedPreferences = SupabaseSessionClient.prefs(appContext)

    private val json: Json
        get() = SupabaseSessionClient.json

    private val jsonMediaType
        get() = SupabaseSessionClient.jsonMediaType

    private val httpClient: OkHttpClient
        get() = SupabaseSessionClient.httpClient

    private val baseUrl: String
        get() = SupabaseSessionClient.baseUrl

    private val anonKey: String
        get() = SupabaseSessionClient.anonKey

    private val demoMutex = Mutex()

    var isDemoMode: Boolean
        get() = SupabaseSessionClient.isDemoMode(appContext)
        private set(value) {
            SupabaseSessionClient.setDemoModeEnabled(appContext, value)
        }

    fun setDemoModeEnabled(enabled: Boolean) {
        SupabaseSessionClient.setDemoModeEnabled(appContext, enabled)
    }

    // =========================================================
    // PREFERÊNCIAS DO USUÁRIO (Tema, Som, Pagamento, Avatar)
    // =========================================================

    fun isDarkTheme(): Boolean = prefs.getBoolean(KEY_DARK_THEME, true)

    fun setDarkTheme(dark: Boolean) {
        prefs.edit().putBoolean(KEY_DARK_THEME, dark).apply()
    }

    fun isSoundEnabled(): Boolean = prefs.getBoolean(KEY_SOUND_ENABLED, true)

    fun setSoundEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SOUND_ENABLED, enabled).apply()
    }

    fun getPaydayDay(): Int = prefs.getInt(KEY_PAYDAY_DAY, 5).coerceIn(1, 28)

    fun setPaydayDay(day: Int) {
        prefs.edit().putInt(KEY_PAYDAY_DAY, day.coerceIn(1, 28)).apply()
    }

    fun getPaydayMode(): PaydayMode =
        PaydayMode.fromStorage(prefs.getString(KEY_PAYDAY_MODE, PaydayMode.ACCOUNTS.storageValue))

    fun setPaydayMode(mode: PaydayMode) {
        prefs.edit().putString(KEY_PAYDAY_MODE, mode.storageValue).apply()
    }

    fun getSavedAvatar(userId: String?): String? {
        val key = if (!userId.isNullOrBlank()) "vaulta-avatar-$userId" else "vaulta-avatar-guest"
        return prefs.getString(key, null)
    }

    fun setSavedAvatar(userId: String?, uriOrUrl: String?) {
        val key = if (!userId.isNullOrBlank()) "vaulta-avatar-$userId" else "vaulta-avatar-guest"
        if (uriOrUrl.isNullOrBlank()) {
            prefs.edit().remove(key).apply()
        } else {
            prefs.edit().putString(key, uriOrUrl).apply()
        }
    }

    fun getLastMaterializedMonth(): String? {
        val key = if (isDemoMode) "vaulta-last-materialized-demo" else "vaulta-last-materialized"
        return prefs.getString(key, null)
    }

    fun setLastMaterializedMonth(monthKey: String) {
        val key = if (isDemoMode) "vaulta-last-materialized-demo" else "vaulta-last-materialized"
        prefs.edit().putString(key, monthKey).apply()
    }

    fun getLastNotificationDate(): String? = prefs.getString(KEY_LAST_NOTIFICATION_DATE, null)

    fun setLastNotificationDate(isoDate: String) {
        prefs.edit().putString(KEY_LAST_NOTIFICATION_DATE, isoDate).apply()
    }

    fun isPrivacyMode(): Boolean = prefs.getBoolean(KEY_PRIVACY_MODE, false)

    fun setPrivacyMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PRIVACY_MODE, enabled).apply()
    }

    fun isBiometricEnabled(): Boolean = prefs.getBoolean(KEY_BIOMETRIC_ENABLED, false)

    fun setBiometricEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BIOMETRIC_ENABLED, enabled).apply()
    }

    fun getNotificationPrefs(): NotificationPrefs {
        val raw = prefs.getString(KEY_NOTIFICATION_PREFS, null) ?: return NotificationPrefs()
        return runCatching { json.decodeFromString<NotificationPrefs>(raw) }.getOrDefault(NotificationPrefs())
    }

    fun saveNotificationPrefs(settings: NotificationPrefs) {
        prefs.edit().putString(KEY_NOTIFICATION_PREFS, json.encodeToString(settings)).apply()
    }

    fun getReceiptAttachments(): Map<String, String> {
        val raw = prefs.getString(KEY_RECEIPT_ATTACHMENTS, null) ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, String>>(raw) }.getOrDefault(emptyMap())
    }

    fun setReceiptAttachment(transactionId: String, filePath: String?) {
        if (transactionId.isBlank()) return
        val current = getReceiptAttachments().toMutableMap()
        if (filePath.isNullOrBlank()) {
            current.remove(transactionId)
        } else {
            current[transactionId] = filePath
        }
        prefs.edit().putString(KEY_RECEIPT_ATTACHMENTS, json.encodeToString(current)).apply()
    }

    fun getWidgetSnapshot(): WidgetSnapshot {
        val raw = prefs.getString(KEY_WIDGET_SNAPSHOT, null) ?: return WidgetSnapshot()
        return runCatching { json.decodeFromString<WidgetSnapshot>(raw) }.getOrDefault(WidgetSnapshot())
    }

    fun saveWidgetSnapshot(snapshot: WidgetSnapshot) {
        prefs.edit().putString(KEY_WIDGET_SNAPSHOT, json.encodeToString(snapshot)).apply()
    }

    // =========================================================
    // MODO VISITANTE (DEMO LOCAL — Idêntico a db.js)
    // =========================================================

    private fun generateLocalId(prefix: String): String =
        "$prefix-${UUID.randomUUID()}"

    private fun createInitialDemoStore(): DemoStoreData {
        val today = LocalDate.now()
        val curYm = YearMonth.from(today)
        val prevYm = curYm.minusMonths(1)

        val curY = curYm.year
        val curM0 = curYm.monthValue - 1
        val prevY = prevYm.year
        val prevM0 = prevYm.monthValue - 1

        val curMK = FinanceEngine.getMonthKey(curY, curM0)
        fun clampCur(d: Int) = "%s-%02d".format(curMK, FinanceEngine.clampDayToMonth(curY, curM0, d))
        fun clampPrev(d: Int) =
            "%s-%02d".format(
                FinanceEngine.getMonthKey(prevY, prevM0),
                FinanceEngine.clampDayToMonth(prevY, prevM0, d)
            )

        val deadline = today.plusMonths(6).withDayOfMonth(15)
        val goalId = generateLocalId("goal")
        val nowIso = Instant.now().toString()

        return DemoStoreData(
            transactions = listOf(
                Transaction(
                    id = generateLocalId("tx"),
                    description = "Salário Mensal",
                    amount = 6500.0,
                    type = "income",
                    category = "Salário",
                    date = clampPrev(5),
                    dueDate = clampPrev(5),
                    paidStatus = "paid",
                    recurrence = "monthly",
                    createdAt = nowIso
                ),
                Transaction(
                    id = generateLocalId("tx"),
                    description = "Aluguel",
                    amount = 1950.0,
                    type = "expense",
                    category = "Moradia",
                    date = clampPrev(10),
                    dueDate = clampPrev(10),
                    paidStatus = "paid",
                    recurrence = "monthly",
                    createdAt = nowIso
                ),
                Transaction(
                    id = generateLocalId("tx"),
                    description = "Supermercado do Mês",
                    amount = 820.50,
                    type = "expense",
                    category = "Alimentação",
                    date = clampCur(8),
                    dueDate = clampCur(8),
                    paidStatus = "paid",
                    createdAt = nowIso
                ),
                Transaction(
                    id = generateLocalId("tx"),
                    description = "Conta de Energia",
                    amount = 245.90,
                    type = "expense",
                    category = "Moradia",
                    date = clampCur(22),
                    dueDate = clampCur(22),
                    paidStatus = "pending",
                    createdAt = nowIso
                ),
                Transaction(
                    id = generateLocalId("tx"),
                    description = "Transporte e Combustível",
                    amount = 380.0,
                    type = "expense",
                    category = "Transporte",
                    date = clampCur(12),
                    dueDate = clampCur(12),
                    paidStatus = "paid",
                    createdAt = nowIso
                ),
                Transaction(
                    id = generateLocalId("tx"),
                    description = "Cinema e Jantar",
                    amount = 210.0,
                    type = "expense",
                    category = "Lazer",
                    date = clampCur(15),
                    dueDate = clampCur(15),
                    paidStatus = "paid",
                    createdAt = nowIso
                )
            ),
            notes = listOf(
                Note(
                    id = generateLocalId("note"),
                    content = "Modo visitante ativo: suas alterações ficam salvas neste aparelho para você testar todos os recursos.",
                    createdAt = nowIso
                )
            ),
            budgets = listOf(
                Budget(id = generateLocalId("bgt"), category = "Alimentação", amount = 1200.0, month = curMK),
                Budget(id = generateLocalId("bgt"), category = "Moradia", amount = 2500.0, month = curMK),
                Budget(id = generateLocalId("bgt"), category = "Lazer", amount = 400.0, month = curMK)
            ),
            goals = listOf(
                Goal(
                    id = goalId,
                    name = "Reserva de Emergência",
                    targetAmount = 15000.0,
                    currentAmount = 5500.0,
                    deadline = FinanceEngine.formatDateISO(deadline),
                    createdAt = nowIso
                )
            ),
            goalContributions = listOf(
                GoalContribution(id = generateLocalId("ctr"), goalId = goalId, amount = 3500.0, date = clampPrev(15)),
                GoalContribution(id = generateLocalId("ctr"), goalId = goalId, amount = 2000.0, date = clampCur(5))
            ),
            accounts = FinanceEngine.DEFAULT_ACCOUNTS.map { acc ->
                when (acc.id) {
                    "nubank" -> acc.copy(balance = 2850.0)
                    "itau" -> acc.copy(balance = 1420.0)
                    "carteira" -> acc.copy(balance = 230.0)
                    else -> acc
                }
            }
        )
    }

    private fun readDemoStoreUnlocked(): DemoStoreData {
        val raw = prefs.getString(KEY_DEMO_STORE, null)
        if (!raw.isNullOrBlank()) {
            runCatching {
                val parsed = json.decodeFromString<DemoStoreData>(raw)
                return if (parsed.accounts.isEmpty()) {
                    parsed.copy(accounts = FinanceEngine.DEFAULT_ACCOUNTS)
                } else {
                    parsed
                }
            }
        }
        val seed = createInitialDemoStore()
        writeDemoStoreUnlocked(seed)
        return seed
    }

    private fun writeDemoStoreUnlocked(store: DemoStoreData) {
        prefs.edit().putString(KEY_DEMO_STORE, json.encodeToString(store)).apply()
    }

    // =========================================================
    // AUTENTICAÇÃO SUPABASE (Delegada ao SupabaseSessionClient)
    // =========================================================

    private fun readStoredSession(): AuthSession? =
        SupabaseSessionClient.readStoredSession(appContext)

    private fun saveSession(session: AuthSession?) =
        SupabaseSessionClient.saveSession(appContext, session)

    suspend fun loginWithEmail(email: String, password: String): AppUser =
        SupabaseSessionClient.loginWithEmail(appContext, email, password)

    suspend fun signUpWithEmail(fullName: String, email: String, password: String): SignUpOutcome =
        SupabaseSessionClient.signUpWithEmail(appContext, fullName, email, password)

    fun enterDemoMode(): AppUser {
        setDemoModeEnabled(true)
        return AppUser(
            id = "demo-user",
            email = "demo@demo.com",
            userMetadata = UserMetadata(fullName = "Visitante")
        )
    }

    suspend fun restoreSessionUser(): AppUser? = withContext(Dispatchers.IO) {
        if (isDemoMode) {
            return@withContext enterDemoMode()
        }
        val session = getValidSessionOrNull() ?: return@withContext null
        // Atualiza user_metadata (ex.: contas sincronizadas na web) quando houver internet
        runCatching { fetchRemoteAuthUser(session.accessToken) }
            .onSuccess { freshUser ->
                saveSession(session.copy(user = freshUser))
                return@withContext freshUser
            }
        session.user
    }

    suspend fun logout() = SupabaseSessionClient.logout(appContext)

    private suspend fun getValidSessionOrNull(forceRefresh: Boolean = false): AuthSession? =
        SupabaseSessionClient.getValidSessionOrNull(appContext, forceRefresh)

    private fun fetchRemoteAuthUser(accessToken: String): AppUser =
        SupabaseSessionClient.fetchRemoteAuthUser(accessToken)

    private suspend fun requireSession(): AuthSession =
        SupabaseSessionClient.requireSession(appContext)

    private suspend fun executeAuthenticatedRequest(
        buildRequest: (AuthSession) -> Request
    ): String = SupabaseSessionClient.executeAuthenticatedRequest(appContext, buildRequest)

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun parseSupabaseError(rawBody: String, fallback: String): String =
        SupabaseSessionClient.parseSupabaseError(rawBody, fallback)

    // =========================================================
    // TRANSAÇÕES
    // =========================================================

    suspend fun fetchTransactions(): List<Transaction> = withContext(Dispatchers.IO) {
        if (isDemoMode) {
            return@withContext demoMutex.withLock {
                readDemoStoreUnlocked().transactions.sortedByDescending { it.date }
            }
        }

        val raw = executeAuthenticatedRequest { session ->
            Request.Builder()
                .url("$baseUrl/rest/v1/transactions?select=*&user_id=eq.${enc(session.user.id)}&order=date.desc")
                .addHeader("apikey", anonKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .get()
                .build()
        }
        json.decodeFromString<List<Transaction>>(raw)
    }

    suspend fun insertTransaction(input: TransactionInput): Transaction = withContext(Dispatchers.IO) {
        val cleanDesc = input.description.trim()
        val cleanCat = input.category.ifBlank { "Outros" }
        val cleanType = FinanceEngine.normalizeTransactionType(input.type)
        val cleanStatus = FinanceEngine.normalizeStatus(input.paidStatus)

        if (isDemoMode) {
            return@withContext demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                val created = Transaction(
                    id = generateLocalId("tx"),
                    description = cleanDesc,
                    amount = input.amount,
                    type = cleanType,
                    category = cleanCat,
                    date = input.date,
                    dueDate = input.dueDate?.takeIf { it.isNotBlank() },
                    paidStatus = cleanStatus,
                    recurrence = input.recurrence?.takeIf { it.isNotBlank() },
                    recurrenceEnd = input.recurrenceEnd?.takeIf { it.isNotBlank() },
                    parentId = input.parentId?.takeIf { it.isNotBlank() },
                    createdAt = Instant.now().toString()
                )
                writeDemoStoreUnlocked(store.copy(transactions = listOf(created) + store.transactions))
                created
            }
        }

        val raw = executeAuthenticatedRequest { session ->
            val payload = buildJsonArray {
                add(buildJsonObject {
                    put("user_id", session.user.id)
                    put("description", cleanDesc)
                    put("amount", input.amount)
                    put("type", cleanType)
                    put("category", cleanCat)
                    put("date", input.date)
                    put("paid_status", cleanStatus)
                    putNullable("due_date", input.dueDate)
                    putNullable("recurrence", input.recurrence)
                    putNullable("recurrence_end", input.recurrenceEnd)
                    putNullable("parent_id", input.parentId)
                })
            }.toString()

            Request.Builder()
                .url("$baseUrl/rest/v1/transactions")
                .addHeader("apikey", anonKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .addHeader("Content-Type", "application/json")
                .addHeader("Prefer", "return=representation")
                .post(payload.toRequestBody(jsonMediaType))
                .build()
        }
        json.decodeFromString<List<Transaction>>(raw).first()
    }

    suspend fun insertTransactionsBatch(inputs: List<TransactionInput>): List<Transaction> =
        withContext(Dispatchers.IO) {
            if (inputs.isEmpty()) return@withContext emptyList()
            if (inputs.size == 1) return@withContext listOf(insertTransaction(inputs.first()))

            if (isDemoMode) {
                return@withContext demoMutex.withLock {
                    val store = readDemoStoreUnlocked()
                    val nowIso = Instant.now().toString()
                    val created = inputs.map { inp ->
                        Transaction(
                            id = generateLocalId("tx"),
                            description = inp.description.trim(),
                            amount = inp.amount,
                            type = FinanceEngine.normalizeTransactionType(inp.type),
                            category = inp.category.ifBlank { "Outros" },
                            date = inp.date,
                            dueDate = inp.dueDate?.takeIf { it.isNotBlank() },
                            paidStatus = FinanceEngine.normalizeStatus(inp.paidStatus),
                            recurrence = inp.recurrence?.takeIf { it.isNotBlank() },
                            recurrenceEnd = inp.recurrenceEnd?.takeIf { it.isNotBlank() },
                            parentId = inp.parentId?.takeIf { it.isNotBlank() },
                            createdAt = nowIso
                        )
                    }
                    writeDemoStoreUnlocked(store.copy(transactions = created + store.transactions))
                    created
                }
            }

            val raw = executeAuthenticatedRequest { session ->
                val payload = buildJsonArray {
                    for (inp in inputs) {
                        add(buildJsonObject {
                            put("user_id", session.user.id)
                            put("description", inp.description.trim())
                            put("amount", inp.amount)
                            put("type", FinanceEngine.normalizeTransactionType(inp.type))
                            put("category", inp.category.ifBlank { "Outros" })
                            put("date", inp.date)
                            put("paid_status", FinanceEngine.normalizeStatus(inp.paidStatus))
                            putNullable("due_date", inp.dueDate)
                            putNullable("recurrence", inp.recurrence)
                            putNullable("recurrence_end", inp.recurrenceEnd)
                            putNullable("parent_id", inp.parentId)
                        })
                    }
                }.toString()

                Request.Builder()
                    .url("$baseUrl/rest/v1/transactions")
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${session.accessToken}")
                    .addHeader("Content-Type", "application/json")
                    .addHeader("Prefer", "return=representation")
                    .post(payload.toRequestBody(jsonMediaType))
                    .build()
            }
            json.decodeFromString<List<Transaction>>(raw)
        }

    suspend fun markTransactionsPaidByIds(ids: List<String>) = withContext(Dispatchers.IO) {
        val cleanIds = ids.filter { it.isNotBlank() }.toSet()
        if (cleanIds.isEmpty()) return@withContext

        if (isDemoMode) {
            demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                val next = store.transactions.map {
                    if (cleanIds.contains(it.id)) it.copy(paidStatus = "paid") else it
                }
                writeDemoStoreUnlocked(store.copy(transactions = next))
            }
            return@withContext
        }

        val payload = buildJsonObject { put("paid_status", "paid") }.toString()
        for (id in cleanIds) {
            executeAuthenticatedRequest { session ->
                Request.Builder()
                    .url("$baseUrl/rest/v1/transactions?id=eq.${enc(id)}&user_id=eq.${enc(session.user.id)}")
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${session.accessToken}")
                    .addHeader("Content-Type", "application/json")
                    .patch(payload.toRequestBody(jsonMediaType))
                    .build()
            }
        }
    }

    suspend fun updateTransaction(id: String, input: TransactionInput): Transaction? =
        withContext(Dispatchers.IO) {
            val cleanDesc = input.description.trim()
            val cleanCat = input.category.ifBlank { "Outros" }
            val cleanType = FinanceEngine.normalizeTransactionType(input.type)
            val cleanStatus = FinanceEngine.normalizeStatus(input.paidStatus)

            if (isDemoMode) {
                return@withContext demoMutex.withLock {
                    val store = readDemoStoreUnlocked()
                    var updatedItem: Transaction? = null
                    val nextList = store.transactions.map { t ->
                        if (t.id == id) {
                            t.copy(
                                description = cleanDesc,
                                amount = input.amount,
                                type = cleanType,
                                category = cleanCat,
                                date = input.date,
                                dueDate = input.dueDate?.takeIf { it.isNotBlank() },
                                paidStatus = cleanStatus,
                                recurrence = input.recurrence?.takeIf { it.isNotBlank() },
                                recurrenceEnd = input.recurrenceEnd?.takeIf { it.isNotBlank() }
                            ).also { updatedItem = it }
                        } else t
                    }
                    writeDemoStoreUnlocked(store.copy(transactions = nextList))
                    updatedItem
                }
            }

            val raw = executeAuthenticatedRequest { session ->
                val payload = buildJsonObject {
                    put("description", cleanDesc)
                    put("amount", input.amount)
                    put("type", cleanType)
                    put("category", cleanCat)
                    put("date", input.date)
                    put("paid_status", cleanStatus)
                    putNullable("due_date", input.dueDate)
                    putNullable("recurrence", input.recurrence)
                    putNullable("recurrence_end", input.recurrenceEnd)
                }.toString()

                Request.Builder()
                    .url("$baseUrl/rest/v1/transactions?id=eq.${enc(id)}&user_id=eq.${enc(session.user.id)}")
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${session.accessToken}")
                    .addHeader("Content-Type", "application/json")
                    .addHeader("Prefer", "return=representation")
                    .patch(payload.toRequestBody(jsonMediaType))
                    .build()
            }
            json.decodeFromString<List<Transaction>>(raw).firstOrNull()
        }

    suspend fun toggleTransactionPaidStatus(tx: Transaction): Transaction? =
        withContext(Dispatchers.IO) {
            val nextStatus = if (FinanceEngine.normalizeStatus(tx.paidStatus) == "paid") "pending" else "paid"
            if (isDemoMode) {
                return@withContext demoMutex.withLock {
                    val store = readDemoStoreUnlocked()
                    var updated: Transaction? = null
                    val next = store.transactions.map {
                        if (it.id == tx.id) it.copy(paidStatus = nextStatus).also { u -> updated = u } else it
                    }
                    writeDemoStoreUnlocked(store.copy(transactions = next))
                    updated
                }
            }

            val raw = executeAuthenticatedRequest { session ->
                val payload = buildJsonObject { put("paid_status", nextStatus) }.toString()
                Request.Builder()
                    .url("$baseUrl/rest/v1/transactions?id=eq.${enc(tx.id)}&user_id=eq.${enc(session.user.id)}")
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${session.accessToken}")
                    .addHeader("Content-Type", "application/json")
                    .addHeader("Prefer", "return=representation")
                    .patch(payload.toRequestBody(jsonMediaType))
                    .build()
            }
            json.decodeFromString<List<Transaction>>(raw).firstOrNull()
        }

    suspend fun removeTransaction(id: String) = withContext(Dispatchers.IO) {
        if (isDemoMode) {
            demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                writeDemoStoreUnlocked(store.copy(transactions = store.transactions.filterNot { it.id == id }))
            }
            return@withContext
        }

        executeAuthenticatedRequest { session ->
            Request.Builder()
                .url("$baseUrl/rest/v1/transactions?id=eq.${enc(id)}&user_id=eq.${enc(session.user.id)}")
                .addHeader("apikey", anonKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .delete()
                .build()
        }
    }

    suspend fun removeTransactionAndFuture(target: Transaction) = withContext(Dispatchers.IO) {
        if (isDemoMode) {
            demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                if (!target.recurrence.isNullOrBlank() && target.parentId.isNullOrBlank()) {
                    val filtered = store.transactions.filterNot { t ->
                        t.id == target.id || (t.parentId == target.id && t.date >= target.date)
                    }
                    writeDemoStoreUnlocked(store.copy(transactions = filtered))
                } else if (!target.parentId.isNullOrBlank()) {
                    val pid = target.parentId
                    val targetDate = target.date.take(10)
                    val stopStr = FinanceEngine.parseIsoDate(targetDate)
                        ?.minusDays(1)
                        ?.let { FinanceEngine.formatDateISO(it) }

                    val next = store.transactions
                        .filterNot { t -> t.parentId == pid && t.date >= targetDate }
                        .mapNotNull { t ->
                            if (t.id == pid && stopStr != null) {
                                if (stopStr >= t.date.take(10)) t.copy(recurrenceEnd = stopStr) else null
                            } else t
                        }
                    writeDemoStoreUnlocked(store.copy(transactions = next))
                } else {
                    writeDemoStoreUnlocked(store.copy(transactions = store.transactions.filterNot { it.id == target.id }))
                }
            }
            return@withContext
        }

        if (!target.recurrence.isNullOrBlank() && target.parentId.isNullOrBlank()) {
            executeAuthenticatedRequest { session ->
                Request.Builder()
                    .url(
                        "$baseUrl/rest/v1/transactions?user_id=eq.${enc(session.user.id)}" +
                            "&parent_id=eq.${enc(target.id)}&date=gte.${enc(target.date.take(10))}"
                    )
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${session.accessToken}")
                    .delete()
                    .build()
            }
            removeTransaction(target.id)
            return@withContext
        }

        if (!target.parentId.isNullOrBlank()) {
            val pid = target.parentId
            val targetDate = target.date.take(10)
            val tplRaw = executeAuthenticatedRequest { session ->
                Request.Builder()
                    .url("$baseUrl/rest/v1/transactions?select=*&id=eq.${enc(pid)}&user_id=eq.${enc(session.user.id)}")
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${session.accessToken}")
                    .get()
                    .build()
            }
            val template = json.decodeFromString<List<Transaction>>(tplRaw).firstOrNull()

            executeAuthenticatedRequest { session ->
                Request.Builder()
                    .url(
                        "$baseUrl/rest/v1/transactions?user_id=eq.${enc(session.user.id)}" +
                            "&parent_id=eq.${enc(pid)}&date=gte.${enc(targetDate)}"
                    )
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${session.accessToken}")
                    .delete()
                    .build()
            }

            if (template != null) {
                val stopStr = FinanceEngine.parseIsoDate(targetDate)
                    ?.minusDays(1)
                    ?.let { FinanceEngine.formatDateISO(it) }
                if (stopStr != null && stopStr >= template.date.take(10)) {
                    executeAuthenticatedRequest { session ->
                        val payload = buildJsonObject { put("recurrence_end", stopStr) }.toString()
                        Request.Builder()
                            .url("$baseUrl/rest/v1/transactions?id=eq.${enc(template.id)}&user_id=eq.${enc(session.user.id)}")
                            .addHeader("apikey", anonKey)
                            .addHeader("Authorization", "Bearer ${session.accessToken}")
                            .addHeader("Content-Type", "application/json")
                            .patch(payload.toRequestBody(jsonMediaType))
                            .build()
                    }
                } else {
                    removeTransaction(template.id)
                }
            }
            return@withContext
        }

        removeTransaction(target.id)
    }

    suspend fun replicateTransactionsToNextMonth(
        monthTransactions: List<Transaction>,
        targetYear: Int,
        targetMonthZeroBased: Int
    ): List<Transaction> = withContext(Dispatchers.IO) {
        if (monthTransactions.isEmpty()) return@withContext emptyList()

        if (isDemoMode) {
            return@withContext demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                val created = monthTransactions.map { t ->
                    val nextDate = FinanceEngine.getNextMonthDateString(t.date, targetYear, targetMonthZeroBased)
                    val nextDue = t.dueDate?.let {
                        FinanceEngine.getNextMonthDateString(it, targetYear, targetMonthZeroBased)
                    }
                    Transaction(
                        id = generateLocalId("tx"),
                        description = t.description,
                        amount = t.amount,
                        category = t.category,
                        type = t.type,
                        paidStatus = "pending",
                        date = nextDate,
                        dueDate = nextDue,
                        createdAt = "${nextDate}T12:00:00.000Z"
                    )
                }
                writeDemoStoreUnlocked(store.copy(transactions = created + store.transactions))
                created
            }
        }

        val raw = executeAuthenticatedRequest { session ->
            val payload = buildJsonArray {
                for (t in monthTransactions) {
                    val nextDate = FinanceEngine.getNextMonthDateString(t.date, targetYear, targetMonthZeroBased)
                    val nextDue = t.dueDate?.let {
                        FinanceEngine.getNextMonthDateString(it, targetYear, targetMonthZeroBased)
                    }
                    add(buildJsonObject {
                        put("user_id", session.user.id)
                        put("description", t.description)
                        put("amount", t.amount)
                        put("category", t.category)
                        put("type", t.type)
                        put("paid_status", "pending")
                        put("date", nextDate)
                        putNullable("due_date", nextDue)
                        put("created_at", "${nextDate}T12:00:00.000Z")
                    })
                }
            }.toString()

            Request.Builder()
                .url("$baseUrl/rest/v1/transactions")
                .addHeader("apikey", anonKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .addHeader("Content-Type", "application/json")
                .addHeader("Prefer", "return=representation")
                .post(payload.toRequestBody(jsonMediaType))
                .build()
        }
        json.decodeFromString<List<Transaction>>(raw)
    }

    suspend fun materializeRecurrences(
        targetYear: Int,
        targetMonthZeroBased: Int,
        sinceYearMonth: YearMonth? = null
    ): List<Transaction> = withContext(Dispatchers.IO) {
        val targetYm = YearMonth.of(targetYear, targetMonthZeroBased + 1)
        val monthsToEvaluate = mutableListOf<YearMonth>()
        if (sinceYearMonth != null) {
            var cursor = sinceYearMonth.plusMonths(1)
            while (!cursor.isAfter(targetYm)) {
                monthsToEvaluate.add(cursor)
                cursor = cursor.plusMonths(1)
            }
            if (!monthsToEvaluate.contains(targetYm)) {
                monthsToEvaluate.add(targetYm)
            }
        } else {
            monthsToEvaluate.add(targetYm)
        }

        if (isDemoMode) {
            return@withContext demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                val templates = store.transactions.filter {
                    !it.recurrence.isNullOrBlank() && it.parentId.isNullOrBlank()
                }
                if (templates.isEmpty()) return@withLock emptyList()

                val existingKeys = store.transactions
                    .filter { !it.parentId.isNullOrBlank() && it.date.isNotBlank() }
                    .map { "${it.parentId}:${it.date.take(10)}" }
                    .toMutableSet()

                val allCreated = mutableListOf<Transaction>()
                for (ym in monthsToEvaluate) {
                    val y = ym.year
                    val m0 = ym.monthValue - 1
                    for (tpl in templates) {
                        val occs = FinanceEngine.generateOccurrencesForMonth(tpl, y, m0)
                        for (occ in occs) {
                            val key = "${tpl.id}:${occ.date}"
                            if (!existingKeys.add(key)) continue
                            allCreated.add(
                                Transaction(
                                    id = generateLocalId("tx"),
                                    description = tpl.description,
                                    amount = tpl.amount,
                                    type = tpl.type,
                                    category = tpl.category,
                                    paidStatus = "pending",
                                    date = occ.date,
                                    dueDate = occ.dueDate,
                                    parentId = tpl.id,
                                    createdAt = Instant.now().toString()
                                )
                            )
                        }
                    }
                }
                if (allCreated.isNotEmpty()) {
                    writeDemoStoreUnlocked(store.copy(transactions = allCreated + store.transactions))
                }
                allCreated
            }
        }

        val tplRaw = executeAuthenticatedRequest { session ->
            Request.Builder()
                .url(
                    "$baseUrl/rest/v1/transactions?select=*&user_id=eq.${enc(session.user.id)}" +
                        "&recurrence=not.is.null&parent_id=is.null"
                )
                .addHeader("apikey", anonKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .get()
                .build()
        }
        val templates = json.decodeFromString<List<Transaction>>(tplRaw)
        if (templates.isEmpty()) return@withContext emptyList()

        val allCreated = mutableListOf<Transaction>()
        for (ym in monthsToEvaluate) {
            val y = ym.year
            val m0 = ym.monthValue - 1
            val mk = FinanceEngine.getMonthKey(y, m0)
            val firstDay = "$mk-01"
            val lastDay = "%s-%02d".format(mk, FinanceEngine.getDaysInMonth(y, m0))

            val existingRaw = executeAuthenticatedRequest { session ->
                Request.Builder()
                    .url(
                        "$baseUrl/rest/v1/transactions?select=id,parent_id,date&user_id=eq.${enc(session.user.id)}" +
                            "&parent_id=not.is.null&date=gte.$firstDay&date=lte.$lastDay"
                    )
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${session.accessToken}")
                    .get()
                    .build()
            }
            val existing = json.decodeFromString<List<Transaction>>(existingRaw)
            val existingKeys = existing.map { "${it.parentId}:${it.date.take(10)}" }.toMutableSet()

            val payloads = mutableListOf<Pair<Transaction, OccurrenceDate>>()
            for (tpl in templates) {
                val occs = FinanceEngine.generateOccurrencesForMonth(tpl, y, m0)
                for (occ in occs) {
                    val key = "${tpl.id}:${occ.date}"
                    if (existingKeys.add(key)) {
                        payloads.add(tpl to occ)
                    }
                }
            }

            if (payloads.isNotEmpty()) {
                val createdRaw = executeAuthenticatedRequest { session ->
                    val arr = buildJsonArray {
                        for ((tpl, occ) in payloads) {
                            add(buildJsonObject {
                                put("user_id", session.user.id)
                                put("description", tpl.description)
                                put("amount", tpl.amount)
                                put("type", tpl.type)
                                put("category", tpl.category)
                                put("paid_status", "pending")
                                put("date", occ.date)
                                put("due_date", occ.dueDate)
                                put("parent_id", tpl.id)
                            })
                        }
                    }.toString()

                    Request.Builder()
                        .url("$baseUrl/rest/v1/transactions")
                        .addHeader("apikey", anonKey)
                        .addHeader("Authorization", "Bearer ${session.accessToken}")
                        .addHeader("Content-Type", "application/json")
                        .addHeader("Prefer", "return=representation")
                        .post(arr.toRequestBody(jsonMediaType))
                        .build()
                }
                allCreated.addAll(json.decodeFromString<List<Transaction>>(createdRaw))
            }
        }

        allCreated
    }

    // =========================================================
    // ANOTAÇÕES
    // =========================================================

    suspend fun fetchNotes(): List<Note> = withContext(Dispatchers.IO) {
        if (isDemoMode) {
            return@withContext demoMutex.withLock { readDemoStoreUnlocked().notes }
        }
        val raw = executeAuthenticatedRequest { session ->
            Request.Builder()
                .url("$baseUrl/rest/v1/notes?select=*&user_id=eq.${enc(session.user.id)}&order=created_at.desc")
                .addHeader("apikey", anonKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .get()
                .build()
        }
        json.decodeFromString<List<Note>>(raw)
    }

    suspend fun insertNote(content: String): Note = withContext(Dispatchers.IO) {
        val clean = content.trim()
        if (isDemoMode) {
            return@withContext demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                val note = Note(
                    id = generateLocalId("note"),
                    content = clean,
                    createdAt = Instant.now().toString()
                )
                writeDemoStoreUnlocked(store.copy(notes = listOf(note) + store.notes))
                note
            }
        }
        val raw = executeAuthenticatedRequest { session ->
            val payload = buildJsonArray {
                add(buildJsonObject {
                    put("user_id", session.user.id)
                    put("content", clean)
                })
            }.toString()
            Request.Builder()
                .url("$baseUrl/rest/v1/notes")
                .addHeader("apikey", anonKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .addHeader("Content-Type", "application/json")
                .addHeader("Prefer", "return=representation")
                .post(payload.toRequestBody(jsonMediaType))
                .build()
        }
        json.decodeFromString<List<Note>>(raw).first()
    }

    suspend fun updateNote(id: String, content: String): Note? = withContext(Dispatchers.IO) {
        val clean = content.trim()
        if (isDemoMode) {
            return@withContext demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                var updated: Note? = null
                val next = store.notes.map {
                    if (it.id == id) it.copy(content = clean).also { u -> updated = u } else it
                }
                writeDemoStoreUnlocked(store.copy(notes = next))
                updated
            }
        }
        val raw = executeAuthenticatedRequest { session ->
            val payload = buildJsonObject { put("content", clean) }.toString()
            Request.Builder()
                .url("$baseUrl/rest/v1/notes?id=eq.${enc(id)}&user_id=eq.${enc(session.user.id)}")
                .addHeader("apikey", anonKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .addHeader("Content-Type", "application/json")
                .addHeader("Prefer", "return=representation")
                .patch(payload.toRequestBody(jsonMediaType))
                .build()
        }
        json.decodeFromString<List<Note>>(raw).firstOrNull()
    }

    suspend fun removeNote(id: String) = withContext(Dispatchers.IO) {
        if (isDemoMode) {
            demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                writeDemoStoreUnlocked(store.copy(notes = store.notes.filterNot { it.id == id }))
            }
            return@withContext
        }
        executeAuthenticatedRequest { session ->
            Request.Builder()
                .url("$baseUrl/rest/v1/notes?id=eq.${enc(id)}&user_id=eq.${enc(session.user.id)}")
                .addHeader("apikey", anonKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .delete()
                .build()
        }
    }

    // =========================================================
    // ORÇAMENTOS
    // =========================================================

    suspend fun fetchBudgets(monthKey: String): List<Budget> = withContext(Dispatchers.IO) {
        if (isDemoMode) {
            return@withContext demoMutex.withLock {
                readDemoStoreUnlocked().budgets.filter { it.month == monthKey }
            }
        }
        val raw = executeAuthenticatedRequest { session ->
            Request.Builder()
                .url(
                    "$baseUrl/rest/v1/budgets?select=*&user_id=eq.${enc(session.user.id)}" +
                        "&month=eq.${enc(monthKey)}"
                )
                .addHeader("apikey", anonKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .get()
                .build()
        }
        json.decodeFromString<List<Budget>>(raw)
    }

    suspend fun upsertBudget(category: String, amount: Double, monthKey: String): Budget? =
        withContext(Dispatchers.IO) {
            val cleanCat = category.trim()
            if (isDemoMode) {
                return@withContext demoMutex.withLock {
                    val store = readDemoStoreUnlocked()
                    val existing = store.budgets.find { it.category == cleanCat && it.month == monthKey }
                    if (existing != null) {
                        val updated = existing.copy(amount = amount)
                        val next = store.budgets.map { if (it.id == existing.id) updated else it }
                        writeDemoStoreUnlocked(store.copy(budgets = next))
                        updated
                    } else {
                        val created = Budget(
                            id = generateLocalId("bgt"),
                            category = cleanCat,
                            amount = amount,
                            month = monthKey
                        )
                        writeDemoStoreUnlocked(store.copy(budgets = store.budgets + created))
                        created
                    }
                }
            }

            val raw = executeAuthenticatedRequest { session ->
                val payload = buildJsonObject {
                    put("user_id", session.user.id)
                    put("category", cleanCat)
                    put("amount", amount)
                    put("month", monthKey)
                }.toString()

                Request.Builder()
                    .url("$baseUrl/rest/v1/budgets?on_conflict=user_id,category,month")
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${session.accessToken}")
                    .addHeader("Content-Type", "application/json")
                    .addHeader("Prefer", "resolution=merge-duplicates,return=representation")
                    .post(payload.toRequestBody(jsonMediaType))
                    .build()
            }
            json.decodeFromString<List<Budget>>(raw).firstOrNull()
        }

    suspend fun removeBudget(id: String) = withContext(Dispatchers.IO) {
        if (isDemoMode) {
            demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                writeDemoStoreUnlocked(store.copy(budgets = store.budgets.filterNot { it.id == id }))
            }
            return@withContext
        }
        executeAuthenticatedRequest { session ->
            Request.Builder()
                .url("$baseUrl/rest/v1/budgets?id=eq.${enc(id)}&user_id=eq.${enc(session.user.id)}")
                .addHeader("apikey", anonKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .delete()
                .build()
        }
    }

    // =========================================================
    // METAS E APORTES
    // =========================================================

    suspend fun fetchGoals(): List<Goal> = withContext(Dispatchers.IO) {
        if (isDemoMode) {
            return@withContext demoMutex.withLock { readDemoStoreUnlocked().goals }
        }
        val raw = executeAuthenticatedRequest { session ->
            Request.Builder()
                .url("$baseUrl/rest/v1/goals?select=*&user_id=eq.${enc(session.user.id)}&order=created_at.desc")
                .addHeader("apikey", anonKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .get()
                .build()
        }
        json.decodeFromString<List<Goal>>(raw)
    }

    suspend fun insertGoal(
        name: String,
        targetAmount: Double,
        initialAmount: Double,
        deadline: String?
    ): Goal = withContext(Dispatchers.IO) {
        val cleanName = name.trim()
        val cleanDeadline = deadline?.takeIf { it.isNotBlank() }

        if (isDemoMode) {
            return@withContext demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                val goalId = generateLocalId("goal")
                val goal = Goal(
                    id = goalId,
                    name = cleanName,
                    targetAmount = targetAmount,
                    currentAmount = initialAmount.coerceAtLeast(0.0),
                    deadline = cleanDeadline,
                    createdAt = Instant.now().toString()
                )
                val extraContrib = if (initialAmount > 0.0) {
                    listOf(
                        GoalContribution(
                            id = generateLocalId("ctr"),
                            goalId = goalId,
                            amount = initialAmount,
                            date = FinanceEngine.formatDateISO()
                        )
                    )
                } else emptyList()

                writeDemoStoreUnlocked(
                    store.copy(
                        goals = listOf(goal) + store.goals,
                        goalContributions = extraContrib + store.goalContributions
                    )
                )
                goal
            }
        }

        val raw = executeAuthenticatedRequest { session ->
            val payload = buildJsonArray {
                add(buildJsonObject {
                    put("user_id", session.user.id)
                    put("name", cleanName)
                    put("target_amount", targetAmount)
                    put("current_amount", 0.0)
                    putNullable("deadline", cleanDeadline)
                })
            }.toString()
            Request.Builder()
                .url("$baseUrl/rest/v1/goals")
                .addHeader("apikey", anonKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .addHeader("Content-Type", "application/json")
                .addHeader("Prefer", "return=representation")
                .post(payload.toRequestBody(jsonMediaType))
                .build()
        }
        val created = json.decodeFromString<List<Goal>>(raw).first()
        if (initialAmount > 0.0) {
            insertGoalContribution(created.id, initialAmount, FinanceEngine.formatDateISO())
            recalculateGoalTotal(created.id)
            return@withContext created.copy(currentAmount = initialAmount)
        }
        created
    }

    suspend fun removeGoal(id: String) = withContext(Dispatchers.IO) {
        if (isDemoMode) {
            demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                writeDemoStoreUnlocked(
                    store.copy(
                        goals = store.goals.filterNot { it.id == id },
                        goalContributions = store.goalContributions.filterNot { it.goalId == id }
                    )
                )
            }
            return@withContext
        }
        executeAuthenticatedRequest { session ->
            Request.Builder()
                .url("$baseUrl/rest/v1/goals?id=eq.${enc(id)}&user_id=eq.${enc(session.user.id)}")
                .addHeader("apikey", anonKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .delete()
                .build()
        }
    }

    suspend fun fetchGoalContributions(goalId: String): List<GoalContribution> =
        withContext(Dispatchers.IO) {
            if (isDemoMode) {
                return@withContext demoMutex.withLock {
                    readDemoStoreUnlocked()
                        .goalContributions
                        .filter { it.goalId == goalId }
                        .sortedByDescending { it.date }
                }
            }
            val raw = executeAuthenticatedRequest { session ->
                Request.Builder()
                    .url(
                        "$baseUrl/rest/v1/goal_contributions?select=*&goal_id=eq.${enc(goalId)}" +
                            "&user_id=eq.${enc(session.user.id)}&order=date.desc"
                    )
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${session.accessToken}")
                    .get()
                    .build()
            }
            json.decodeFromString<List<GoalContribution>>(raw)
        }

    suspend fun insertGoalContribution(goalId: String, amount: Double, date: String): GoalContribution =
        withContext(Dispatchers.IO) {
            if (isDemoMode) {
                return@withContext demoMutex.withLock {
                    val store = readDemoStoreUnlocked()
                    val ctr = GoalContribution(
                        id = generateLocalId("ctr"),
                        goalId = goalId,
                        amount = amount,
                        date = date
                    )
                    writeDemoStoreUnlocked(store.copy(goalContributions = listOf(ctr) + store.goalContributions))
                    ctr
                }
            }
            val raw = executeAuthenticatedRequest { session ->
                val payload = buildJsonArray {
                    add(buildJsonObject {
                        put("user_id", session.user.id)
                        put("goal_id", goalId)
                        put("amount", amount)
                        put("date", date)
                    })
                }.toString()
                Request.Builder()
                    .url("$baseUrl/rest/v1/goal_contributions")
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${session.accessToken}")
                    .addHeader("Content-Type", "application/json")
                    .addHeader("Prefer", "return=representation")
                    .post(payload.toRequestBody(jsonMediaType))
                    .build()
            }
            json.decodeFromString<List<GoalContribution>>(raw).first()
        }

    suspend fun updateGoalContribution(id: String, amount: Double, date: String): GoalContribution? =
        withContext(Dispatchers.IO) {
            if (isDemoMode) {
                return@withContext demoMutex.withLock {
                    val store = readDemoStoreUnlocked()
                    var updated: GoalContribution? = null
                    val next = store.goalContributions.map {
                        if (it.id == id) it.copy(amount = amount, date = date).also { u -> updated = u } else it
                    }
                    writeDemoStoreUnlocked(store.copy(goalContributions = next))
                    updated
                }
            }
            val raw = executeAuthenticatedRequest { session ->
                val payload = buildJsonObject {
                    put("amount", amount)
                    put("date", date)
                }.toString()
                Request.Builder()
                    .url("$baseUrl/rest/v1/goal_contributions?id=eq.${enc(id)}&user_id=eq.${enc(session.user.id)}")
                    .addHeader("apikey", anonKey)
                    .addHeader("Authorization", "Bearer ${session.accessToken}")
                    .addHeader("Content-Type", "application/json")
                    .addHeader("Prefer", "return=representation")
                    .patch(payload.toRequestBody(jsonMediaType))
                    .build()
            }
            json.decodeFromString<List<GoalContribution>>(raw).firstOrNull()
        }

    suspend fun removeGoalContribution(id: String) = withContext(Dispatchers.IO) {
        if (isDemoMode) {
            demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                writeDemoStoreUnlocked(
                    store.copy(goalContributions = store.goalContributions.filterNot { it.id == id })
                )
            }
            return@withContext
        }
        executeAuthenticatedRequest { session ->
            Request.Builder()
                .url("$baseUrl/rest/v1/goal_contributions?id=eq.${enc(id)}&user_id=eq.${enc(session.user.id)}")
                .addHeader("apikey", anonKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .delete()
                .build()
        }
    }

    suspend fun recalculateGoalTotal(goalId: String): Double = withContext(Dispatchers.IO) {
        val contribs = fetchGoalContributions(goalId)
        val total = contribs.sumOf { it.amount }
        if (isDemoMode) {
            demoMutex.withLock {
                val store = readDemoStoreUnlocked()
                val nextGoals = store.goals.map {
                    if (it.id == goalId) it.copy(currentAmount = total) else it
                }
                writeDemoStoreUnlocked(store.copy(goals = nextGoals))
            }
            return@withContext total
        }

        executeAuthenticatedRequest { session ->
            val payload = buildJsonObject { put("current_amount", total) }.toString()
            Request.Builder()
                .url("$baseUrl/rest/v1/goals?id=eq.${enc(goalId)}&user_id=eq.${enc(session.user.id)}")
                .addHeader("apikey", anonKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .addHeader("Content-Type", "application/json")
                .patch(payload.toRequestBody(jsonMediaType))
                .build()
        }
        total
    }

    // =========================================================
    // CONTAS BANCÁRIAS (Sincronizadas com user_metadata.monthly_accounts)
    // =========================================================

    private fun sanitizeAccounts(list: List<BankAccount>?): List<BankAccount> {
        if (list.isNullOrEmpty()) return FinanceEngine.DEFAULT_ACCOUNTS
        val valid = list.filter { it.name.isNotBlank() }.mapIndexed { idx, acc ->
            BankAccount(
                id = acc.id.ifBlank { "acc-$idx-${System.currentTimeMillis()}" },
                name = acc.name.trim().take(32),
                icon = if (acc.icon.startsWith("ri-")) acc.icon else "ri-bank-line",
                balance = if (acc.balance.isFinite()) acc.balance else 0.0
            )
        }
        return valid.ifEmpty { FinanceEngine.DEFAULT_ACCOUNTS }
    }

    suspend fun fetchAccounts(): List<BankAccount> = withContext(Dispatchers.IO) {
        if (isDemoMode) {
            return@withContext demoMutex.withLock {
                sanitizeAccounts(readDemoStoreUnlocked().accounts)
            }
        }

        val session = getValidSessionOrNull()
        val userId = session?.user?.id ?: "anon"
        val localKey = "vaulta-accounts-v2:$userId"

        val remoteUser = session?.let {
            runCatching { fetchRemoteAuthUser(it.accessToken) }.getOrNull() ?: it.user
        }
        val remoteAccounts = remoteUser?.userMetadata?.monthlyAccounts
        if (!remoteAccounts.isNullOrEmpty()) {
            val normalized = sanitizeAccounts(remoteAccounts)
            prefs.edit().putString(localKey, json.encodeToString(normalized)).apply()
            return@withContext normalized
        }

        val localRaw = prefs.getString(localKey, null)
        if (!localRaw.isNullOrBlank()) {
            runCatching {
                return@withContext sanitizeAccounts(json.decodeFromString<List<BankAccount>>(localRaw))
            }
        }

        FinanceEngine.DEFAULT_ACCOUNTS
    }

    suspend fun saveAccounts(accounts: List<BankAccount>): List<BankAccount> =
        withContext(Dispatchers.IO) {
            val normalized = sanitizeAccounts(accounts)
            if (isDemoMode) {
                demoMutex.withLock {
                    val store = readDemoStoreUnlocked()
                    writeDemoStoreUnlocked(store.copy(accounts = normalized))
                }
                return@withContext normalized
            }

            val session = getValidSessionOrNull()
            val userId = session?.user?.id ?: "anon"
            val localKey = "vaulta-accounts-v2:$userId"
            prefs.edit().putString(localKey, json.encodeToString(normalized)).apply()

            if (session != null) {
                runCatching {
                    executeAuthenticatedRequest { activeSession ->
                        val payload = buildJsonObject {
                            put("data", buildJsonObject {
                                put("monthly_accounts", json.encodeToJsonElement(normalized))
                            })
                        }.toString()
                        Request.Builder()
                            .url("$baseUrl/auth/v1/user")
                            .addHeader("apikey", anonKey)
                            .addHeader("Authorization", "Bearer ${activeSession.accessToken}")
                            .addHeader("Content-Type", "application/json")
                            .put(payload.toRequestBody(jsonMediaType))
                            .build()
                    }
                }
            }

            normalized
        }

    // =========================================================
    // ASSISTENTE IA (#2 FATURA/EXTRATO + #6 FALA/TEXTO LIVRE)
    // =========================================================

    suspend fun parseFinanceTextWithAi(
        text: String,
        todayIso: String,
        accountNames: List<String>,
        existingTransactions: List<Transaction>
    ): AiFinanceParseResult = withContext(Dispatchers.IO) {
        val cleanText = text.trim()
        require(cleanText.length >= 3) { "Descreva ao menos um lançamento." }
        val today = FinanceEngine.parseIsoDate(todayIso) ?: LocalDate.now()

        if (isDemoMode) {
            return@withContext AiAutomationEngine.fallbackParseFinanceText(cleanText, existingTransactions, today)
        }

        val payload = buildJsonObject {
            put("mode", "finance_text")
            put("text", cleanText.take(12_000))
            put("today", todayIso)
            put("accounts", buildJsonArray {
                accountNames.take(12).forEach { add(JsonPrimitive(it)) }
            })
        }.toString()

        return@withContext try {
            val rawResp = invokeAiParseEndpoint(payload, timeoutSeconds = 35L)
            val parsed = AiAutomationEngine.parseFinanceAiResponse(
                responseJson = rawResp,
                mode = "finance_text",
                existingTransactions = existingTransactions,
                today = today
            )
            if (parsed.items.isNotEmpty()) parsed
            else AiAutomationEngine.fallbackParseFinanceText(cleanText, existingTransactions, today)
        } catch (e: ApiException) {
            if (e.statusCode == 401 || e.statusCode == 503 || e.statusCode == 400) throw e
            val fallback = AiAutomationEngine.fallbackParseFinanceText(cleanText, existingTransactions, today)
            if (fallback.items.isNotEmpty()) {
                fallback.copy(infoBanner = "Edge Function 'ai-parse' indisponível agora — interpretado localmente.")
            } else {
                throw e
            }
        } catch (e: Exception) {
            val fallback = AiAutomationEngine.fallbackParseFinanceText(cleanText, existingTransactions, today)
            if (fallback.items.isNotEmpty()) {
                fallback.copy(infoBanner = "Sem resposta da nuvem — interpretado localmente.")
            } else {
                throw e
            }
        }
    }

    suspend fun parseStatementWithAi(
        attachments: List<AiUploadedAttachment>,
        rawText: String?,
        bankHint: String?,
        dueDateOverride: String?,
        todayIso: String,
        existingTransactions: List<Transaction>
    ): AiFinanceParseResult = withContext(Dispatchers.IO) {
        val cleanText = rawText?.trim().orEmpty()
        val today = FinanceEngine.parseIsoDate(todayIso) ?: LocalDate.now()

        if (isDemoMode) {
            val ym = YearMonth.from(today)
            fun dayStr(d: Int) = "%04d-%02d-%02d".format(ym.year, ym.monthValue, FinanceEngine.clampDayToMonth(ym.year, ym.monthValue - 1, d))
            val dueStr = dueDateOverride?.takeIf { it.isNotBlank() } ?: dayStr(20)
            val demoJson = buildJsonObject {
                put("issuer_bank", bankHint?.ifBlank { null } ?: "Nubank (Demo)")
                put("statement_due_date", dueStr)
                put("statement_total", 1013.80)
                put("transactions", buildJsonArray {
                    add(buildJsonObject {
                        put("description", "Supermercado do Mês")
                        put("raw_description", "SUPERMERCADO DO MES RJ")
                        put("amount", 820.50)
                        put("type", "expense")
                        put("category", "Alimentação")
                        put("date", dayStr(8))
                        put("due_date", dueStr)
                        put("paid_status", "pending")
                    })
                    add(buildJsonObject {
                        put("description", "Uber Viagem")
                        put("raw_description", "UBER *TRIP HELP.UBER.COM")
                        put("amount", 38.90)
                        put("type", "expense")
                        put("category", "Transporte")
                        put("date", dayStr(11))
                        put("due_date", dueStr)
                        put("paid_status", "pending")
                    })
                    add(buildJsonObject {
                        put("description", "iFood Lanches")
                        put("raw_description", "IFD*BRASIL RESTAURANTES")
                        put("amount", 64.50)
                        put("type", "expense")
                        put("category", "Alimentação")
                        put("date", dayStr(13))
                        put("due_date", dueStr)
                        put("paid_status", "pending")
                    })
                    add(buildJsonObject {
                        put("description", "Amazon Prime (03/10)")
                        put("raw_description", "AMZ*MARKETPLACE PARC 03/10")
                        put("amount", 89.90)
                        put("type", "expense")
                        put("category", "Outros")
                        put("date", dayStr(6))
                        put("due_date", dueStr)
                        put("paid_status", "pending")
                        put("installment_label", "03/10")
                    })
                })
            }.toString()
            return@withContext AiAutomationEngine.parseFinanceAiResponse(
                responseJson = demoJson,
                mode = "statement_import",
                existingTransactions = existingTransactions,
                today = today
            ).copy(usedLocalFallback = true, infoBanner = "Simulação de fatura (Modo Visitante).")
        }

        require(attachments.isNotEmpty() || cleanText.length >= 10) {
            "Envie um PDF, imagens da fatura ou cole o texto do extrato."
        }
        require(attachments.size <= 4) { "Envie no máximo 4 arquivos por importação." }

        var totalBase64Chars = 0
        val filesJson = buildJsonArray {
            for (att in attachments) {
                val b64 = android.util.Base64.encodeToString(att.bytes, android.util.Base64.NO_WRAP)
                totalBase64Chars += b64.length
                add(buildJsonObject {
                    put("base64", b64)
                    put("mime_type", att.mimeType)
                })
            }
        }
        require(totalBase64Chars <= 7_500_000) {
            "Os arquivos ultrapassam o limite (~5,5 MB). Envie menos páginas ou comprima o PDF."
        }

        val payload = buildJsonObject {
            put("mode", "statement_import")
            put("files", filesJson)
            if (cleanText.isNotEmpty()) put("text", cleanText.take(45_000))
            if (!bankHint.isNullOrBlank()) put("bank_hint", bankHint.trim())
            if (!dueDateOverride.isNullOrBlank()) put("due_date_override", dueDateOverride.trim())
            put("today", todayIso)
        }.toString()

        val rawResp = invokeAiParseEndpoint(payload, timeoutSeconds = 60L)
        return@withContext AiAutomationEngine.parseFinanceAiResponse(
            responseJson = rawResp,
            mode = "statement_import",
            existingTransactions = existingTransactions,
            today = today
        )
    }

    private suspend fun invokeAiParseEndpoint(payloadJson: String, timeoutSeconds: Long): String {
        val aiClient = httpClient.newBuilder()
            .callTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .writeTimeout(35, TimeUnit.SECONDS)
            .build()

        var session = SupabaseSessionClient.requireSession(appContext)
        fun buildReq(token: String) = Request.Builder()
            .url("$baseUrl/functions/v1/ai-parse")
            .addHeader("apikey", anonKey)
            .addHeader("Authorization", "Bearer $token")
            .addHeader("Content-Type", "application/json")
            .post(payloadJson.toRequestBody(jsonMediaType))
            .build()

        return aiClient.newCall(buildReq(session.accessToken)).execute().use { resp ->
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
                            "Erro ${retryResp.code} ao chamar IA."
                        )
                        throw ApiException(msg, retryResp.code)
                    }
                    retryRaw
                }
            } else {
                val msg = if (resp.code == 404) {
                    "Edge Function 'ai-parse' ainda não publicada no Supabase."
                } else {
                    SupabaseSessionClient.parseSupabaseError(raw, "Erro ${resp.code} ao interpretar com IA.")
                }
                throw ApiException(msg, resp.code)
            }
        }
    }

    private fun JsonObjectBuilder.putNullable(key: String, value: String?) {
        if (value.isNullOrBlank()) {
            put(key, JsonNull)
        } else {
            put(key, value)
        }
    }

    companion object {
        private const val KEY_DEMO_MODE = "vaulta_demo_mode"
        private const val KEY_DEMO_STORE = "vaulta-demo-store-v1"
        private const val KEY_AUTH_SESSION = "vaulta_supabase_session"
        private const val KEY_DARK_THEME = "vaulta_dark_theme"
        private const val KEY_SOUND_ENABLED = "vaulta_sound_enabled"
        private const val KEY_PAYDAY_DAY = "vaulta-payday-day"
        private const val KEY_PAYDAY_MODE = "vaulta-payday-mode"
        private const val KEY_LAST_NOTIFICATION_DATE = "vaulta-last-notification-date"
        private const val KEY_PRIVACY_MODE = "vaulta_privacy_mode"
        private const val KEY_BIOMETRIC_ENABLED = "vaulta_biometric_enabled"
        private const val KEY_NOTIFICATION_PREFS = "vaulta_notification_prefs"
        private const val KEY_RECEIPT_ATTACHMENTS = "vaulta_receipt_attachments"
        private const val KEY_WIDGET_SNAPSHOT = "vaulta_widget_snapshot"
    }
}
