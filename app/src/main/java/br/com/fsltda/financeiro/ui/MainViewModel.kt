package br.com.fsltda.financeiro.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import br.com.fsltda.financeiro.data.FinanceRepository
import br.com.fsltda.financeiro.domain.AiAutomationEngine
import br.com.fsltda.financeiro.domain.FinanceEngine
import br.com.fsltda.financeiro.model.*
import br.com.fsltda.financeiro.util.AppUpdateManager
import br.com.fsltda.financeiro.util.BiometricAuthHelper
import br.com.fsltda.financeiro.util.CsvExporter
import br.com.fsltda.financeiro.util.DueDateNotificationHelper
import br.com.fsltda.financeiro.util.SoundManager
import br.com.fsltda.financeiro.widget.FsFinanceWidgetProvider
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

enum class ToastTone { NEUTRAL, SUCCESS, WARNING, DANGER }

data class ToastBanner(
    val message: String,
    val isError: Boolean = false,
    val id: Long = System.nanoTime(),
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
    val tone: ToastTone = if (isError) ToastTone.DANGER else ToastTone.NEUTRAL
)

data class MainUiState(
    val isBootstrapping: Boolean = true,
    val isLoading: Boolean = false,
    val isSubmitting: Boolean = false,
    val user: AppUser? = null,
    val isDemoMode: Boolean = false,
    val isDarkTheme: Boolean = true,
    val isSoundEnabled: Boolean = true,
    val isPrivacyMode: Boolean = false,
    val isBiometricEnabled: Boolean = false,
    val isBiometricAvailable: Boolean = false,
    val isAppLocked: Boolean = false,
    val avatarUri: String? = null,
    val notificationsGranted: Boolean = false,
    val notificationPrefs: NotificationPrefs = NotificationPrefs(),

    val activeTab: DashboardTab = DashboardTab.OVERVIEW,
    val selectedYear: Int = LocalDate.now().year,
    val selectedMonth: Int = LocalDate.now().monthValue - 1, // 0..11

    val transactions: List<Transaction> = emptyList(),
    val receiptAttachments: Map<String, String> = emptyMap(),
    val budgets: List<Budget> = emptyList(),
    val goals: List<Goal> = emptyList(),
    val accounts: List<BankAccount> = FinanceEngine.DEFAULT_ACCOUNTS,
    val notes: List<Note> = emptyList(),

    // Filtros de Lançamentos
    val searchQuery: String = "",
    val typeFilter: String = "all",
    val statusFilter: String = "all",
    val sortField: SortField = SortField.DUE_DATE,
    val sortAscending: Boolean = true,

    // Controle Mensal — Pagamento
    val paydayDay: Int = 5,
    val paydayMode: PaydayMode = PaydayMode.ACCOUNTS,

    // Modal de Aportes de Meta
    val activeGoalForDeposits: Goal? = null,
    val activeGoalContributions: List<GoalContribution> = emptyList(),

    // Anotações
    val notesSearchQuery: String = "",

    // Rascunho recebido por Atalho ou Compartilhamento de Comprovante Pix
    val pendingSharedDraft: SharedTransactionDraft? = null,

    // Atualização interna do app (via GitHub)
    val availableUpdate: AppUpdateManager.RemoteVersion? = null,
    val showUpdateDialog: Boolean = false,
    val isCheckingUpdate: Boolean = false,
    val isDownloadingUpdate: Boolean = false,
    val updateDownloadProgress: Float = 0f,
    val downloadedUpdateFilePath: String? = null,
    val needsInstallPermissionPrompt: Boolean = false,

    // Feedback
    val recentlyToggledFeedback: Map<String, String> = emptyMap(),
    val toast: ToastBanner? = null
)

data class AiFinanceAssistantState(
    val isOpen: Boolean = false,
    val activeTab: Int = 0, // 0 = Falar / Colar, 1 = Fatura / Extrato
    val textInput: String = "",
    val statementTextInput: String = "",
    val bankHint: String = "",
    val dueDateOverride: String = "",
    val attachments: List<AiUploadedAttachment> = emptyList(),
    val isLoading: Boolean = false,
    val loadingLabel: String = "",
    val result: AiFinanceParseResult? = null,
    val isImporting: Boolean = false,
    val errorMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    val repository = FinanceRepository(application)
    val soundManager = SoundManager(application)

    private val initialBiometricEnabled = repository.isBiometricEnabled()
    private val biometricAvailable = BiometricAuthHelper.isAvailable(application)

    private val _uiState = MutableStateFlow(
        MainUiState(
            isDarkTheme = repository.isDarkTheme(),
            isSoundEnabled = repository.isSoundEnabled(),
            isPrivacyMode = repository.isPrivacyMode(),
            isBiometricEnabled = initialBiometricEnabled && biometricAvailable,
            isBiometricAvailable = biometricAvailable,
            isAppLocked = initialBiometricEnabled && biometricAvailable,
            notificationPrefs = repository.getNotificationPrefs(),
            receiptAttachments = repository.getReceiptAttachments(),
            paydayDay = repository.getPaydayDay(),
            paydayMode = repository.getPaydayMode(),
            notificationsGranted = DueDateNotificationHelper.hasNotificationPermission(application)
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _aiAssistantState = MutableStateFlow(AiFinanceAssistantState())
    val aiAssistantState: StateFlow<AiFinanceAssistantState> = _aiAssistantState.asStateFlow()

    private var accountsSaveJob: Job? = null
    private var monthChangeJob: Job? = null
    private val togglingTransactionIds = mutableSetOf<String>()

    init {
        soundManager.enabled = repository.isSoundEnabled()
        DueDateNotificationHelper.scheduleDailyWork(application)
        bootstrapSession()
        checkForAppUpdate(silent = true)
    }

    private fun bootstrapSession() {
        viewModelScope.launch {
            _uiState.update { it.copy(isBootstrapping = true) }
            val savedUser = runCatching { repository.restoreSessionUser() }.getOrNull()
            if (savedUser != null) {
                val avatar = repository.getSavedAvatar(savedUser.id)
                _uiState.update {
                    it.copy(
                        isBootstrapping = false,
                        user = savedUser,
                        isDemoMode = repository.isDemoMode,
                        avatarUri = avatar
                    )
                }
                loadAllDashboardData()
            } else {
                // Se não há sessão logada, não bloqueia a tela de login
                _uiState.update { it.copy(isBootstrapping = false, user = null, isAppLocked = false) }
            }
        }
    }

    private fun syncWidgetSnapshot(
        transactions: List<Transaction> = _uiState.value.transactions,
        accounts: List<BankAccount> = _uiState.value.accounts,
        paydayDay: Int = _uiState.value.paydayDay,
        paydayMode: PaydayMode = _uiState.value.paydayMode,
        privacyMode: Boolean = _uiState.value.isPrivacyMode
    ) {
        val snap = FinanceEngine.computeWidgetSnapshot(
            transactions = transactions,
            accounts = accounts,
            paydayDay = paydayDay,
            paydayMode = paydayMode,
            privacyMode = privacyMode
        )
        repository.saveWidgetSnapshot(snap)
        FsFinanceWidgetProvider.updateAllWidgets(getApplication())
    }

    // =========================================================
    // BIOMETRIA, PRIVACIDADE E NOTIFICAÇÕES
    // =========================================================

    fun unlockApp() {
        soundManager.playSuccess()
        _uiState.update { it.copy(isAppLocked = false) }
    }

    fun setBiometricLockEnabled(enabled: Boolean) {
        if (enabled && !BiometricAuthHelper.isAvailable(getApplication())) {
            showToast("Cadastre digital ou senha no aparelho antes de ativar.", isError = true)
            return
        }
        repository.setBiometricEnabled(enabled)
        soundManager.playClick()
        _uiState.update { it.copy(isBiometricEnabled = enabled, isAppLocked = false) }
        showToast(if (enabled) "Proteção por biometria ativada!" else "Proteção por biometria desativada.")
    }

    fun togglePrivacyMode() {
        soundManager.playClick()
        val next = !_uiState.value.isPrivacyMode
        repository.setPrivacyMode(next)
        _uiState.update { it.copy(isPrivacyMode = next) }
        syncWidgetSnapshot(privacyMode = next)
    }

    fun refreshPrivacyModeFromPrefs() {
        val saved = repository.isPrivacyMode()
        if (saved != _uiState.value.isPrivacyMode) {
            _uiState.update { it.copy(isPrivacyMode = saved) }
        }
    }

    fun refreshNotificationPermissionState() {
        val granted = DueDateNotificationHelper.hasNotificationPermission(getApplication())
        _uiState.update { it.copy(notificationsGranted = granted) }
        if (granted) {
            DueDateNotificationHelper.scheduleDailyWork(getApplication())
            DueDateNotificationHelper.checkAndNotifyDueDates(
                getApplication(),
                repository,
                _uiState.value.transactions,
                force = false
            )
        }
    }

    fun updateNotificationPrefs(newPrefs: NotificationPrefs) {
        repository.saveNotificationPrefs(newPrefs)
        DueDateNotificationHelper.scheduleNextDailyAlarm(getApplication())
        soundManager.playSuccess()
        _uiState.update { it.copy(notificationPrefs = newPrefs) }
        showToast("Configurações de lembrete salvas (%02d:%02d).".format(newPrefs.reminderHour, newPrefs.reminderMinute))
    }

    fun sendTestNotificationNow() {
        val sent = DueDateNotificationHelper.checkAndNotifyDueDates(
            context = getApplication(),
            repository = repository,
            transactions = _uiState.value.transactions,
            force = true,
            sendTestIfNone = true
        )
        if (sent) {
            soundManager.playSuccess()
            showToast("Notificação enviada! Confira a barra superior do Android.")
        } else {
            showToast("Ative a permissão de notificações primeiro.", isError = true)
        }
    }

    // =========================================================
    // ATALHOS DO ÍCONE & COMPROVANTE PIX COMPARTILHADO
    // =========================================================

    fun openFromExternalDraft(draft: SharedTransactionDraft) {
        _uiState.update {
            it.copy(
                activeTab = DashboardTab.TRANSACTIONS,
                pendingSharedDraft = draft
            )
        }
    }

    fun consumePendingSharedDraft() {
        _uiState.update { it.copy(pendingSharedDraft = null) }
    }

    fun showToast(
        message: String,
        isError: Boolean = false,
        tone: ToastTone = if (isError) ToastTone.DANGER else ToastTone.NEUTRAL
    ) {
        _uiState.update { it.copy(toast = ToastBanner(message = message, isError = isError, tone = tone)) }
    }

    fun showUndoToast(
        message: String,
        actionLabel: String,
        tone: ToastTone = ToastTone.NEUTRAL,
        onAction: () -> Unit
    ) {
        _uiState.update {
            it.copy(
                toast = ToastBanner(
                    message = message,
                    actionLabel = actionLabel,
                    onAction = onAction,
                    tone = tone
                )
            )
        }
    }

    fun dismissToast() {
        _uiState.update { it.copy(toast = null) }
    }

    // =========================================================
    // AUTENTICAÇÃO
    // =========================================================

    fun loginWithEmail(email: String, password: String) {
        if (email.isBlank() || password.isBlank()) {
            showToast("Preencha e-mail e senha.", isError = true)
            return
        }
        if (_uiState.value.isSubmitting) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true) }
            try {
                val user = repository.loginWithEmail(email, password)
                soundManager.playSuccess()
                _uiState.update {
                    it.copy(
                        isSubmitting = false,
                        user = user,
                        isDemoMode = false,
                        isAppLocked = false,
                        avatarUri = repository.getSavedAvatar(user.id)
                    )
                }
                loadAllDashboardData()
            } catch (e: Exception) {
                val msg = e.message?.lowercase().orEmpty()
                val friendly = if (msg.contains("unable to resolve") || msg.contains("timeout") || msg.contains("network")) {
                    "Sem conexão com o Supabase. Verifique sua internet."
                } else {
                    e.message ?: "E-mail ou senha incorretos."
                }
                _uiState.update { it.copy(isSubmitting = false) }
                showToast(friendly, isError = true)
            }
        }
    }

    fun signUpWithEmail(fullName: String, email: String, password: String) {
        if (fullName.trim().length < 2) {
            showToast("Informe seu nome.", isError = true)
            return
        }
        if (email.isBlank() || !email.contains("@")) {
            showToast("Informe um e-mail válido.", isError = true)
            return
        }
        if (password.length < 6) {
            showToast("A senha deve ter pelo menos 6 caracteres.", isError = true)
            return
        }
        if (_uiState.value.isSubmitting) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true) }
            try {
                val result = repository.signUpWithEmail(fullName, email, password)
                soundManager.playSuccess()
                if (result.user != null && !result.requiresEmailConfirmation) {
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            user = result.user,
                            isDemoMode = false,
                            isAppLocked = false,
                            avatarUri = repository.getSavedAvatar(result.user.id)
                        )
                    }
                    loadAllDashboardData()
                    showToast("Conta criada! Bem-vindo(a), ${result.user.displayName}.")
                } else {
                    _uiState.update { it.copy(isSubmitting = false) }
                    showToast("Conta criada! Verifique seu e-mail para confirmar o acesso e depois clique em Entrar.")
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSubmitting = false) }
                showToast(e.message ?: "Não foi possível criar a conta.", isError = true)
            }
        }
    }

    fun enterVisitorMode() {
        val demoUser = repository.enterDemoMode()
        soundManager.playClick()
        _uiState.update {
            it.copy(
                user = demoUser,
                isDemoMode = true,
                isAppLocked = false,
                avatarUri = repository.getSavedAvatar(demoUser.id)
            )
        }
        loadAllDashboardData()
        showToast("Modo Visitante ativado com dados locais.")
    }

    fun logout() {
        viewModelScope.launch {
            soundManager.playClick()
            repository.logout()
            _uiState.update {
                it.copy(
                    user = null,
                    isDemoMode = false,
                    isAppLocked = false,
                    transactions = emptyList(),
                    budgets = emptyList(),
                    goals = emptyList(),
                    notes = emptyList(),
                    activeTab = DashboardTab.OVERVIEW
                )
            }
        }
    }

    // =========================================================
    // PREFERÊNCIAS & NAVEGAÇÃO
    // =========================================================

    fun toggleTheme() {
        soundManager.playClick()
        val next = !_uiState.value.isDarkTheme
        repository.setDarkTheme(next)
        _uiState.update { it.copy(isDarkTheme = next) }
    }

    fun toggleSound() {
        val next = !_uiState.value.isSoundEnabled
        repository.setSoundEnabled(next)
        soundManager.enabled = next
        if (next) soundManager.playClick()
        _uiState.update { it.copy(isSoundEnabled = next) }
        showToast(if (next) "Efeitos sonoros ativados." else "Efeitos sonoros silenciados.")
    }

    fun updateAvatar(uriOrUrl: String?) {
        val uid = _uiState.value.user?.id
        repository.setSavedAvatar(uid, uriOrUrl)
        soundManager.playSuccess()
        _uiState.update { it.copy(avatarUri = uriOrUrl) }
        showToast("Foto de perfil atualizada.")
    }

    fun selectTab(tab: DashboardTab) {
        if (_uiState.value.activeTab != tab) {
            soundManager.playClick()
            _uiState.update { it.copy(activeTab = tab) }
        }
    }

    fun changeMonth(offset: Int) {
        soundManager.playClick()
        val current = YearMonth.of(_uiState.value.selectedYear, _uiState.value.selectedMonth + 1)
        val next = current.plusMonths(offset.toLong())
        val nextY = next.year
        val nextM0 = next.monthValue - 1
        _uiState.update { it.copy(selectedYear = nextY, selectedMonth = nextM0) }

        monthChangeJob?.cancel()
        monthChangeJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                val created = repository.materializeRecurrences(nextY, nextM0, null)
                val tx = if (created.isNotEmpty()) repository.fetchTransactions() else _uiState.value.transactions
                val budgets = repository.fetchBudgets(FinanceEngine.getMonthKey(nextY, nextM0))
                if (_uiState.value.selectedYear == nextY && _uiState.value.selectedMonth == nextM0) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            transactions = tx,
                            budgets = budgets
                        )
                    }
                    syncWidgetSnapshot(transactions = tx)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false) }
                showToast("Falha ao atualizar mês: ${e.message}", isError = true)
            }
        }
    }

    fun loadAllDashboardData() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                val y = _uiState.value.selectedYear
                val m0 = _uiState.value.selectedMonth

                val lastSeen = repository.getLastMaterializedMonth()
                val sinceYm = lastSeen?.let {
                    val parts = it.split("-")
                    if (parts.size == 2) {
                        val ly = parts[0].toIntOrNull()
                        val lm = parts[1].toIntOrNull()
                        if (ly != null && lm != null) YearMonth.of(ly, lm) else null
                    } else null
                } ?: YearMonth.of(y, m0 + 1).minusMonths(1)

                runCatching { repository.materializeRecurrences(y, m0, sinceYm) }
                val monthKey = FinanceEngine.getMonthKey(y, m0)
                repository.setLastMaterializedMonth(monthKey)

                val tx = repository.fetchTransactions()
                val notes = repository.fetchNotes()
                val budgets = repository.fetchBudgets(monthKey)
                val goals = repository.fetchGoals()
                val accounts = repository.fetchAccounts()
                val receipts = repository.getReceiptAttachments()

                _uiState.update {
                    it.copy(
                        isLoading = false,
                        transactions = tx,
                        receiptAttachments = receipts,
                        notes = notes,
                        budgets = budgets,
                        goals = goals,
                        accounts = accounts
                    )
                }

                syncWidgetSnapshot(transactions = tx, accounts = accounts)
                DueDateNotificationHelper.checkAndNotifyDueDates(getApplication(), repository, tx)
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false) }
                showToast("Não foi possível carregar os dados: ${e.message}", isError = true)
            }
        }
    }

    // =========================================================
    // FILTROS E ORDENAÇÃO DE LANÇAMENTOS
    // =========================================================

    fun setSearchQuery(q: String) {
        _uiState.update { it.copy(searchQuery = q) }
    }

    fun setTypeFilter(type: String) {
        soundManager.playClick()
        _uiState.update { it.copy(typeFilter = type) }
    }

    fun setStatusFilter(status: String) {
        soundManager.playClick()
        _uiState.update { it.copy(statusFilter = status) }
    }

    fun setSorting(field: SortField) {
        soundManager.playClick()
        _uiState.update { state ->
            if (state.sortField == field) {
                state.copy(sortAscending = !state.sortAscending)
            } else {
                state.copy(sortField = field, sortAscending = true)
            }
        }
    }

    fun filteredMonthTransactions(state: MainUiState = _uiState.value): List<Transaction> =
        filterMonthTransactions(state)

    // =========================================================
    // CRUD DE LANÇAMENTOS (+ PARCELAMENTO 2x..24x + COMPROVANTE)
    // =========================================================

    fun saveTransaction(
        editId: String?,
        input: TransactionInput,
        installmentsCount: Int = 1,
        amountIsTotal: Boolean = true,
        receiptPath: String? = null,
        onComplete: () -> Unit
    ) {
        if (input.description.isBlank() || input.amount <= 0.0) {
            showToast("Preencha descrição e valor maior que zero.", isError = true)
            return
        }
        if (_uiState.value.isSubmitting) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true) }
            try {
                if (!editId.isNullOrBlank()) {
                    repository.updateTransaction(editId, input)
                    repository.setReceiptAttachment(editId, receiptPath)
                    showToast("Transação atualizada!")
                } else if (installmentsCount > 1) {
                    val batchInputs = FinanceEngine.buildInstallmentTransactions(
                        base = input,
                        installmentsCount = installmentsCount,
                        amountIsTotal = amountIsTotal
                    )
                    val createdList = repository.insertTransactionsBatch(batchInputs)
                    if (!receiptPath.isNullOrBlank() && createdList.isNotEmpty()) {
                        createdList.forEach { createdTx ->
                            repository.setReceiptAttachment(createdTx.id, receiptPath)
                        }
                    }
                    showToast("Compra parcelada em ${installmentsCount}x registrada!")
                } else {
                    val created = repository.insertTransaction(input)
                    if (created.id.isNotBlank()) {
                        repository.setReceiptAttachment(created.id, receiptPath)
                    }
                    showToast("Lançamento realizado!")
                }

                soundManager.playSuccess()
                val y = _uiState.value.selectedYear
                val m0 = _uiState.value.selectedMonth
                runCatching { repository.materializeRecurrences(y, m0, null) }
                val fresh = repository.fetchTransactions()
                val receipts = repository.getReceiptAttachments()
                _uiState.update {
                    it.copy(
                        isSubmitting = false,
                        transactions = fresh,
                        receiptAttachments = receipts
                    )
                }
                syncWidgetSnapshot(transactions = fresh)
                onComplete()
            } catch (e: Exception) {
                _uiState.update { it.copy(isSubmitting = false) }
                showToast("Erro ao salvar: ${e.message}", isError = true)
            }
        }
    }

    fun togglePaidStatus(tx: Transaction) {
        togglePaidStatusInternal(tx, fromUndo = false)
    }

    private fun togglePaidStatusInternal(tx: Transaction, fromUndo: Boolean) {
        if (!togglingTransactionIds.add(tx.id)) return
        // Resolve sempre a versão mais atual em memória para evitar toggle obsoleto ao deslizar várias vezes
        val latest = _uiState.value.transactions.find { it.id == tx.id } ?: tx
        val nextStatus = if (FinanceEngine.normalizeStatus(latest.paidStatus) == "paid") "pending" else "paid"
        val optimistic = latest.copy(paidStatus = nextStatus)

        if (nextStatus == "paid") {
            soundManager.playSuccess()
        } else {
            soundManager.playClick()
        }

        _uiState.update { st ->
            st.copy(
                transactions = st.transactions.map { if (it.id == latest.id) optimistic else it },
                recentlyToggledFeedback = st.recentlyToggledFeedback + (latest.id to nextStatus)
            )
        }

        if (!fromUndo) {
            var undoConsumed = false
            val tone = if (nextStatus == "paid") ToastTone.SUCCESS else ToastTone.WARNING
            val msg = if (nextStatus == "paid") {
                "\"${latest.description}\" marcado como Pago"
            } else {
                "\"${latest.description}\" marcado como Pendente"
            }
            showUndoToast(msg, "Desfazer", tone = tone) {
                if (!undoConsumed) {
                    undoConsumed = true
                    togglePaidStatusInternal(optimistic, fromUndo = true)
                }
            }
        } else {
            showToast("Alteração desfeita.", tone = ToastTone.NEUTRAL)
        }

        viewModelScope.launch {
            delay(480)
            _uiState.update { st ->
                if (st.recentlyToggledFeedback[latest.id] == nextStatus) {
                    st.copy(recentlyToggledFeedback = st.recentlyToggledFeedback - latest.id)
                } else {
                    st
                }
            }
        }

        viewModelScope.launch {
            try {
                val updated = repository.toggleTransactionPaidStatus(latest)
                val nextList = if (updated != null) {
                    _uiState.value.transactions.map { if (it.id == latest.id) updated else it }
                } else {
                    repository.fetchTransactions()
                }
                _uiState.update { it.copy(transactions = nextList) }
                syncWidgetSnapshot(transactions = nextList)
            } catch (e: Exception) {
                // Reverte o status otimista em caso de erro de rede
                _uiState.update { st ->
                    st.copy(
                        transactions = st.transactions.map { if (it.id == latest.id) latest else it },
                        recentlyToggledFeedback = st.recentlyToggledFeedback - latest.id
                    )
                }
                showToast("Erro ao alterar status: ${e.message}", isError = true)
            } finally {
                togglingTransactionIds.remove(tx.id)
            }
        }
    }

    fun deleteTransaction(tx: Transaction, deleteFutureRecurrences: Boolean) {
        viewModelScope.launch {
            try {
                if (deleteFutureRecurrences) {
                    repository.removeTransactionAndFuture(tx)
                } else {
                    repository.removeTransaction(tx.id)
                }
                repository.setReceiptAttachment(tx.id, null)
                soundManager.playDelete()
                val fresh = repository.fetchTransactions()
                _uiState.update {
                    it.copy(
                        transactions = fresh,
                        receiptAttachments = repository.getReceiptAttachments()
                    )
                }
                syncWidgetSnapshot(transactions = fresh)
                showToast("Lançamento excluído.", tone = ToastTone.DANGER)
            } catch (e: Exception) {
                showToast("Erro ao excluir: ${e.message}", isError = true)
            }
        }
    }

    /** Exclusão rápida por gesto (deslizar). Remove só este lançamento e oferece "Desfazer" imediato. */
    fun deleteTransactionWithUndo(tx: Transaction) {
        val latest = _uiState.value.transactions.find { it.id == tx.id } ?: tx
        val receipt = _uiState.value.receiptAttachments[latest.id]
        var undoConsumed = false
        var removeCompleted = false

        soundManager.playDelete()
        _uiState.update { st -> st.copy(transactions = st.transactions.filterNot { it.id == latest.id }) }

        showUndoToast("\"${latest.description}\" excluído", "Desfazer", tone = ToastTone.DANGER) {
            if (!undoConsumed) {
                undoConsumed = true
                if (removeCompleted) {
                    restoreTransaction(latest, receipt)
                } else {
                    _uiState.update { st ->
                        if (st.transactions.any { it.id == latest.id }) st
                        else st.copy(transactions = listOf(latest) + st.transactions)
                    }
                }
            }
        }

        viewModelScope.launch {
            try {
                repository.removeTransaction(latest.id)
                if (undoConsumed) {
                    restoreTransaction(latest, receipt)
                    return@launch
                }
                repository.setReceiptAttachment(latest.id, null)
                removeCompleted = true
                val fresh = repository.fetchTransactions()
                if (!undoConsumed) {
                    _uiState.update {
                        it.copy(transactions = fresh, receiptAttachments = repository.getReceiptAttachments())
                    }
                    syncWidgetSnapshot(transactions = fresh)
                } else {
                    restoreTransaction(latest, receipt)
                }
            } catch (e: Exception) {
                if (!undoConsumed) {
                    runCatching { repository.fetchTransactions() }.getOrNull()?.let { list ->
                        _uiState.update { it.copy(transactions = list) }
                    }
                    showToast("Erro ao excluir: ${e.message}", isError = true)
                }
            }
        }
    }

    private fun restoreTransaction(tx: Transaction, receiptPath: String?) {
        viewModelScope.launch {
            try {
                val created = repository.insertTransaction(tx.toInput(tx.paidStatus))
                if (!receiptPath.isNullOrBlank() && created.id.isNotBlank()) {
                    repository.setReceiptAttachment(created.id, receiptPath)
                }
                val fresh = repository.fetchTransactions()
                _uiState.update {
                    it.copy(transactions = fresh, receiptAttachments = repository.getReceiptAttachments())
                }
                syncWidgetSnapshot(transactions = fresh)
                showToast("Lançamento restaurado!")
            } catch (e: Exception) {
                showToast("Erro ao restaurar: ${e.message}", isError = true)
            }
        }
    }

    fun duplicateTransaction(tx: Transaction) {
        viewModelScope.launch {
            try {
                repository.insertTransaction(
                    tx.toInput("pending").copy(recurrence = null, recurrenceEnd = null, parentId = null)
                )
                soundManager.playSuccess()
                val fresh = repository.fetchTransactions()
                _uiState.update { it.copy(transactions = fresh) }
                syncWidgetSnapshot(transactions = fresh)
                showToast("Lançamento duplicado como Pendente.")
            } catch (e: Exception) {
                showToast("Erro ao duplicar: ${e.message}", isError = true)
            }
        }
    }

    private fun Transaction.toInput(status: String) = TransactionInput(
        description = description,
        amount = amount,
        type = type,
        category = category,
        date = date,
        dueDate = dueDate,
        paidStatus = status,
        recurrence = recurrence,
        recurrenceEnd = recurrenceEnd,
        parentId = parentId
    )

    fun replicateCurrentMonthToNext() {
        val state = _uiState.value
        val monthTx = state.transactions.filter {
            FinanceEngine.isTransactionInMonth(it, state.selectedYear, state.selectedMonth)
        }
        if (monthTx.isEmpty()) {
            showToast("Não há lançamentos neste mês para replicar.", isError = true)
            return
        }
        if (state.isSubmitting) return

        val nextYm = YearMonth.of(state.selectedYear, state.selectedMonth + 1).plusMonths(1)
        val targetY = nextYm.year
        val targetM0 = nextYm.monthValue - 1
        val targetMonthName = FinanceEngine.FULL_MONTHS_PT[targetM0]

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true) }
            try {
                repository.replicateTransactionsToNextMonth(monthTx, targetY, targetM0)
                soundManager.playSuccess()
                val fresh = repository.fetchTransactions()
                _uiState.update { it.copy(isSubmitting = false, transactions = fresh) }
                syncWidgetSnapshot(transactions = fresh)
                showToast("Lançamentos replicados em $targetMonthName/$targetY!")
            } catch (e: Exception) {
                _uiState.update { it.copy(isSubmitting = false) }
                showToast("Erro ao replicar: ${e.message}", isError = true)
            }
        }
    }

    // =========================================================
    // ORÇAMENTOS
    // =========================================================

    fun saveBudget(category: String, amount: Double, onComplete: () -> Unit) {
        if (category.isBlank() || amount <= 0.0) {
            showToast("Informe categoria e limite maior que zero.", isError = true)
            return
        }
        viewModelScope.launch {
            try {
                val mk = FinanceEngine.getMonthKey(_uiState.value.selectedYear, _uiState.value.selectedMonth)
                repository.upsertBudget(category, amount, mk)
                soundManager.playSuccess()
                val budgets = repository.fetchBudgets(mk)
                _uiState.update { it.copy(budgets = budgets) }
                showToast("Orçamento salvo.")
                onComplete()
            } catch (e: Exception) {
                showToast("Erro ao salvar orçamento: ${e.message}", isError = true)
            }
        }
    }

    fun deleteBudget(id: String) {
        viewModelScope.launch {
            try {
                repository.removeBudget(id)
                soundManager.playDelete()
                val mk = FinanceEngine.getMonthKey(_uiState.value.selectedYear, _uiState.value.selectedMonth)
                _uiState.update { it.copy(budgets = repository.fetchBudgets(mk)) }
                showToast("Orçamento removido.")
            } catch (e: Exception) {
                showToast("Erro ao remover orçamento: ${e.message}", isError = true)
            }
        }
    }

    // =========================================================
    // METAS E APORTES
    // =========================================================

    fun createGoal(name: String, target: Double, initial: Double, deadline: String?, onComplete: () -> Unit) {
        if (name.isBlank() || target <= 0.0) {
            showToast("Informe nome e valor alvo da meta.", isError = true)
            return
        }
        viewModelScope.launch {
            try {
                repository.insertGoal(name, target, initial, deadline)
                soundManager.playSuccess()
                _uiState.update { it.copy(goals = repository.fetchGoals()) }
                showToast("Meta criada!")
                onComplete()
            } catch (e: Exception) {
                showToast("Erro ao criar meta: ${e.message}", isError = true)
            }
        }
    }

    fun deleteGoal(id: String) {
        viewModelScope.launch {
            try {
                repository.removeGoal(id)
                soundManager.playDelete()
                _uiState.update {
                    it.copy(
                        goals = repository.fetchGoals(),
                        activeGoalForDeposits = if (it.activeGoalForDeposits?.id == id) null else it.activeGoalForDeposits
                    )
                }
                showToast("Meta removida.")
            } catch (e: Exception) {
                showToast("Erro ao remover meta: ${e.message}", isError = true)
            }
        }
    }

    fun openGoalDeposits(goal: Goal) {
        soundManager.playClick()
        _uiState.update { it.copy(activeGoalForDeposits = goal, activeGoalContributions = emptyList()) }
        viewModelScope.launch {
            runCatching { repository.fetchGoalContributions(goal.id) }
                .onSuccess { list ->
                    if (_uiState.value.activeGoalForDeposits?.id == goal.id) {
                        _uiState.update { it.copy(activeGoalContributions = list) }
                    }
                }
        }
    }

    fun closeGoalDeposits() {
        _uiState.update { it.copy(activeGoalForDeposits = null, activeGoalContributions = emptyList()) }
    }

    fun saveGoalContribution(editId: String?, amount: Double, date: String) {
        val goal = _uiState.value.activeGoalForDeposits ?: return
        if (amount <= 0.0 || date.isBlank()) {
            showToast("Informe valor e data válidos.", isError = true)
            return
        }
        viewModelScope.launch {
            try {
                if (!editId.isNullOrBlank()) {
                    repository.updateGoalContribution(editId, amount, date)
                    showToast("Aporte atualizado!")
                } else {
                    repository.insertGoalContribution(goal.id, amount, date)
                    showToast("Aporte registrado!")
                }
                soundManager.playSuccess()
                repository.recalculateGoalTotal(goal.id)
                val goals = repository.fetchGoals()
                val contribs = repository.fetchGoalContributions(goal.id)
                val updatedGoal = goals.find { it.id == goal.id }
                _uiState.update {
                    it.copy(
                        goals = goals,
                        activeGoalForDeposits = updatedGoal,
                        activeGoalContributions = contribs
                    )
                }
            } catch (e: Exception) {
                showToast("Erro ao salvar aporte: ${e.message}", isError = true)
            }
        }
    }

    fun deleteGoalContribution(contributionId: String) {
        val goal = _uiState.value.activeGoalForDeposits ?: return
        viewModelScope.launch {
            try {
                repository.removeGoalContribution(contributionId)
                soundManager.playDelete()
                repository.recalculateGoalTotal(goal.id)
                val goals = repository.fetchGoals()
                val contribs = repository.fetchGoalContributions(goal.id)
                val updatedGoal = goals.find { it.id == goal.id }
                _uiState.update {
                    it.copy(
                        goals = goals,
                        activeGoalForDeposits = updatedGoal,
                        activeGoalContributions = contribs
                    )
                }
                showToast("Aporte excluído.")
            } catch (e: Exception) {
                showToast("Erro ao excluir aporte: ${e.message}", isError = true)
            }
        }
    }

    // =========================================================
    // CONTAS BANCÁRIAS E LIMITE ATÉ O PAGAMENTO
    // =========================================================

    fun updateAccountBalance(accountId: String, newBalance: Double) {
        val next = _uiState.value.accounts.map {
            if (it.id == accountId) it.copy(balance = newBalance) else it
        }
        _uiState.update { it.copy(accounts = next) }
        syncWidgetSnapshot(accounts = next)

        accountsSaveJob?.cancel()
        accountsSaveJob = viewModelScope.launch {
            delay(450)
            runCatching { repository.saveAccounts(next) }
        }
    }

    fun addAccount(name: String, icon: String, balance: Double, onComplete: () -> Unit) {
        val cleanName = name.trim().uppercase(FinanceEngine.LOCALE_PT_BR)
        if (cleanName.isEmpty()) {
            showToast("Informe o nome da conta.", isError = true)
            return
        }
        accountsSaveJob?.cancel()
        viewModelScope.launch {
            try {
                val next = _uiState.value.accounts + BankAccount(
                    id = "acc-${System.currentTimeMillis()}",
                    name = cleanName,
                    icon = icon,
                    balance = balance
                )
                val saved = repository.saveAccounts(next)
                soundManager.playSuccess()
                _uiState.update { it.copy(accounts = saved) }
                syncWidgetSnapshot(accounts = saved)
                showToast("Conta \"$cleanName\" adicionada.")
                onComplete()
            } catch (e: Exception) {
                showToast("Erro ao adicionar conta: ${e.message}", isError = true)
            }
        }
    }

    fun removeAccount(accountId: String) {
        val current = _uiState.value.accounts
        if (current.size <= 1) {
            showToast("Mantenha pelo menos uma conta cadastrada.", isError = true)
            return
        }
        accountsSaveJob?.cancel()
        viewModelScope.launch {
            try {
                val next = current.filterNot { it.id == accountId }
                val saved = repository.saveAccounts(next)
                soundManager.playDelete()
                _uiState.update { it.copy(accounts = saved) }
                syncWidgetSnapshot(accounts = saved)
                showToast("Conta removida.")
            } catch (e: Exception) {
                showToast("Erro ao remover conta: ${e.message}", isError = true)
            }
        }
    }

    fun updatePaydayDay(day: Int) {
        val safe = day.coerceIn(1, 28)
        repository.setPaydayDay(safe)
        soundManager.playClick()
        _uiState.update { it.copy(paydayDay = safe) }
        syncWidgetSnapshot(paydayDay = safe)
    }

    fun updatePaydayMode(mode: PaydayMode) {
        repository.setPaydayMode(mode)
        soundManager.playClick()
        _uiState.update { it.copy(paydayMode = mode) }
        syncWidgetSnapshot(paydayMode = mode)
    }

    // =========================================================
    // ANOTAÇÕES
    // =========================================================

    fun setNotesSearchQuery(q: String) {
        _uiState.update { it.copy(notesSearchQuery = q) }
    }

    fun addNote(content: String, onComplete: () -> Unit) {
        if (content.isBlank()) {
            showToast("Digite uma anotação antes de salvar.", isError = true)
            return
        }
        viewModelScope.launch {
            try {
                repository.insertNote(content)
                soundManager.playSuccess()
                _uiState.update { it.copy(notes = repository.fetchNotes()) }
                showToast("Anotação salva!")
                onComplete()
            } catch (e: Exception) {
                showToast("Erro ao salvar nota: ${e.message}", isError = true)
            }
        }
    }

    fun editNote(id: String, content: String, onComplete: () -> Unit) {
        if (content.isBlank()) {
            showToast("A anotação não pode ficar vazia.", isError = true)
            return
        }
        viewModelScope.launch {
            try {
                repository.updateNote(id, content)
                soundManager.playSuccess()
                _uiState.update { it.copy(notes = repository.fetchNotes()) }
                showToast("Anotação atualizada!")
                onComplete()
            } catch (e: Exception) {
                showToast("Erro ao atualizar nota: ${e.message}", isError = true)
            }
        }
    }

    fun deleteNote(id: String) {
        viewModelScope.launch {
            try {
                repository.removeNote(id)
                soundManager.playDelete()
                _uiState.update { it.copy(notes = repository.fetchNotes()) }
                showToast("Anotação excluída.")
            } catch (e: Exception) {
                showToast("Erro ao excluir nota: ${e.message}", isError = true)
            }
        }
    }

    // =========================================================
    // EXPORTAÇÃO CSV
    // =========================================================

    fun exportMonthCsv() {
        val state = _uiState.value
        val list = state.transactions.filter {
            FinanceEngine.isTransactionInMonth(it, state.selectedYear, state.selectedMonth)
        }
        if (list.isEmpty()) {
            showToast("Não há lançamentos no mês selecionado.", isError = true)
            return
        }
        val mk = FinanceEngine.getMonthKey(state.selectedYear, state.selectedMonth)
        val csv = FinanceEngine.buildTransactionsCSV(list)
        if (CsvExporter.shareCsvFile(getApplication(), "fs-ltda-transacoes-$mk.csv", csv)) {
            soundManager.playSuccess()
        } else {
            showToast("Não foi possível exportar o arquivo CSV.", isError = true)
        }
    }

    fun exportAllTransactionsCsv() {
        val list = _uiState.value.transactions
        if (list.isEmpty()) {
            showToast("Nada para exportar.", isError = true)
            return
        }
        val csv = FinanceEngine.buildTransactionsCSV(list)
        val today = FinanceEngine.formatDateISO()
        if (CsvExporter.shareCsvFile(getApplication(), "fs-ltda-transacoes-completo-$today.csv", csv)) {
            soundManager.playSuccess()
        } else {
            showToast("Não foi possível exportar o arquivo CSV.", isError = true)
        }
    }

    fun exportNotesCsv() {
        val list = _uiState.value.notes
        if (list.isEmpty()) {
            showToast("Não há anotações para exportar.", isError = true)
            return
        }
        val csv = FinanceEngine.buildNotesCSV(list)
        val today = FinanceEngine.formatDateISO()
        if (CsvExporter.shareCsvFile(getApplication(), "fs-ltda-notas-$today.csv", csv)) {
            soundManager.playSuccess()
        } else {
            showToast("Não foi possível exportar as anotações.", isError = true)
        }
    }

    // =========================================================
    // ATUALIZAÇÃO INTERNA DO APP (SEM PRECISAR BAIXAR NO CHROME)
    // =========================================================

    fun checkForAppUpdate(silent: Boolean = false) {
        if (_uiState.value.isCheckingUpdate || _uiState.value.isDownloadingUpdate) return
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingUpdate = true) }
            try {
                if (silent) delay(1800)
                val remote = AppUpdateManager.checkForUpdate()
                if (remote != null) {
                    _uiState.update {
                        it.copy(
                            isCheckingUpdate = false,
                            availableUpdate = remote,
                            showUpdateDialog = true,
                            needsInstallPermissionPrompt = false
                        )
                    }
                } else {
                    _uiState.update { it.copy(isCheckingUpdate = false, availableUpdate = null) }
                    if (!silent) {
                        showToast("Você já está na versão mais recente (v${AppUpdateManager.currentVersionName}).")
                    }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isCheckingUpdate = false) }
                if (!silent) {
                    showToast("Não foi possível verificar atualização agora.", isError = true)
                }
            }
        }
    }

    fun openUpdateDialog() {
        val current = _uiState.value.availableUpdate
        if (current != null) {
            _uiState.update { it.copy(showUpdateDialog = true) }
        } else {
            checkForAppUpdate(silent = false)
        }
    }

    fun dismissUpdateDialog() {
        if (_uiState.value.isDownloadingUpdate) return
        _uiState.update { it.copy(showUpdateDialog = false) }
    }

    fun startUpdateDownload() {
        val remote = _uiState.value.availableUpdate ?: return
        if (_uiState.value.isDownloadingUpdate) return
        val ctx = getApplication<Application>()

        // Se já baixou este APK, só abre o instalador
        val existing = _uiState.value.downloadedUpdateFilePath?.let { File(it) }
        if (existing != null && existing.exists() && existing.name == "FS-LTDA-${remote.versionName}.apk") {
            installDownloadedUpdate()
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDownloadingUpdate = true,
                    updateDownloadProgress = 0f,
                    needsInstallPermissionPrompt = false
                )
            }
            try {
                val apkFile = AppUpdateManager.downloadApk(ctx, remote) { progress ->
                    _uiState.update { it.copy(updateDownloadProgress = progress) }
                }
                _uiState.update {
                    it.copy(
                        isDownloadingUpdate = false,
                        updateDownloadProgress = 1f,
                        downloadedUpdateFilePath = apkFile.absolutePath
                    )
                }
                installDownloadedUpdate()
            } catch (e: Exception) {
                _uiState.update { it.copy(isDownloadingUpdate = false, updateDownloadProgress = 0f) }
                showToast("Falha ao baixar atualização: ${e.message}", isError = true)
            }
        }
    }

    fun installDownloadedUpdate() {
        val ctx = getApplication<Application>()
        val file = _uiState.value.downloadedUpdateFilePath?.let { File(it) }
        if (file == null || !file.exists()) {
            startUpdateDownload()
            return
        }
        if (!AppUpdateManager.canInstallPackages(ctx)) {
            _uiState.update { it.copy(needsInstallPermissionPrompt = true) }
            AppUpdateManager.openInstallPermissionSettings(ctx)
            showToast("Ative 'Permitir desta fonte' e volte para concluir a atualização.")
            return
        }
        _uiState.update { it.copy(needsInstallPermissionPrompt = false) }
        if (!AppUpdateManager.launchInstaller(ctx, file)) {
            showToast("Não foi possível abrir o instalador do Android.", isError = true)
        }
    }

    // =========================================================
    // ASSISTENTE IA (#2 FATURA/EXTRATO + #6 FALA/TEXTO LIVRE)
    // =========================================================

    fun openAiAssistant(initialTab: Int = 0) {
        _aiAssistantState.update {
            it.copy(
                isOpen = true,
                activeTab = initialTab.coerceIn(0, 1),
                errorMessage = null
            )
        }
    }

    fun closeAiAssistant() {
        _aiAssistantState.update {
            if (it.isLoading || it.isImporting) it else it.copy(isOpen = false, errorMessage = null)
        }
    }

    fun setAiAssistantTab(tab: Int) {
        _aiAssistantState.update {
            it.copy(activeTab = tab.coerceIn(0, 1), errorMessage = null)
        }
    }

    fun updateAiTextInput(text: String) {
        _aiAssistantState.update { it.copy(textInput = text, errorMessage = null) }
    }

    fun appendAiVoiceText(spoken: String) {
        val clean = spoken.trim()
        if (clean.isEmpty()) return
        _aiAssistantState.update { cur ->
            val next = if (cur.textInput.isBlank()) clean else "${cur.textInput.trimEnd()}\n$clean"
            cur.copy(textInput = next, errorMessage = null)
        }
    }

    fun updateAiStatementTextInput(text: String) {
        _aiAssistantState.update { it.copy(statementTextInput = text, errorMessage = null) }
    }

    fun updateAiBankHint(bank: String) {
        _aiAssistantState.update { it.copy(bankHint = bank, errorMessage = null) }
    }

    fun updateAiDueDateOverride(dueDateIso: String) {
        _aiAssistantState.update { it.copy(dueDateOverride = dueDateIso, errorMessage = null) }
    }

    fun addAiAttachments(newFiles: List<AiUploadedAttachment>) {
        if (newFiles.isEmpty()) return
        _aiAssistantState.update { cur ->
            val merged = (cur.attachments + newFiles).take(4)
            cur.copy(attachments = merged, errorMessage = null)
        }
    }

    fun removeAiAttachment(attachmentId: String) {
        _aiAssistantState.update { cur ->
            cur.copy(attachments = cur.attachments.filterNot { it.id == attachmentId }, errorMessage = null)
        }
    }

    fun clearAiResult() {
        _aiAssistantState.update { it.copy(result = null, errorMessage = null) }
    }

    fun analyzeFinanceTextWithAi() {
        val cur = _aiAssistantState.value
        if (cur.isLoading || cur.isImporting) return
        val clean = cur.textInput.trim()
        if (clean.length < 3) {
            _aiAssistantState.update { it.copy(errorMessage = "Fale ou digite ao menos um lançamento.") }
            return
        }

        viewModelScope.launch {
            _aiAssistantState.update {
                it.copy(isLoading = true, loadingLabel = "Interpretando lançamentos com IA...", errorMessage = null)
            }
            try {
                val res = repository.parseFinanceTextWithAi(
                    text = clean,
                    todayIso = FinanceEngine.formatDateISO(LocalDate.now()),
                    accountNames = _uiState.value.accounts.map { it.name },
                    existingTransactions = _uiState.value.transactions
                )
                if (res.items.isEmpty()) {
                    _aiAssistantState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = "Não consegui identificar valores. Ex.: \"42 de Uber no Nubank e 180 de luz vence dia 15\"."
                        )
                    }
                } else {
                    soundManager.playClick()
                    _aiAssistantState.update { it.copy(isLoading = false, result = res, errorMessage = null) }
                }
            } catch (e: Exception) {
                _aiAssistantState.update {
                    it.copy(isLoading = false, errorMessage = e.message ?: "Erro ao analisar texto.")
                }
            }
        }
    }

    fun analyzeStatementWithAi() {
        val cur = _aiAssistantState.value
        if (cur.isLoading || cur.isImporting) return
        if (!repository.isDemoMode && cur.attachments.isEmpty() && cur.statementTextInput.trim().length < 10) {
            _aiAssistantState.update {
                it.copy(errorMessage = "Anexe o PDF ou prints da fatura (até 4), ou cole o texto do extrato.")
            }
            return
        }

        viewModelScope.launch {
            _aiAssistantState.update {
                it.copy(isLoading = true, loadingLabel = "Lendo fatura / extrato com Gemini...", errorMessage = null)
            }
            try {
                val res = repository.parseStatementWithAi(
                    attachments = cur.attachments,
                    rawText = cur.statementTextInput,
                    bankHint = cur.bankHint.ifBlank { null },
                    dueDateOverride = cur.dueDateOverride.ifBlank { null },
                    todayIso = FinanceEngine.formatDateISO(LocalDate.now()),
                    existingTransactions = _uiState.value.transactions
                )
                if (res.items.isEmpty()) {
                    _aiAssistantState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = "Nenhum lançamento encontrado no documento. Tente um print mais nítido ou o PDF original."
                        )
                    }
                } else {
                    soundManager.playClick()
                    _aiAssistantState.update { it.copy(isLoading = false, result = res, errorMessage = null) }
                }
            } catch (e: Exception) {
                _aiAssistantState.update {
                    it.copy(isLoading = false, errorMessage = e.message ?: "Erro ao ler fatura com IA.")
                }
            }
        }
    }

    fun toggleAiDraftSelection(itemId: String) {
        _aiAssistantState.update { cur ->
            val res = cur.result ?: return@update cur
            cur.copy(
                result = res.copy(
                    items = res.items.map { if (it.id == itemId) it.copy(selected = !it.selected) else it }
                )
            )
        }
    }

    fun toggleAiDraftType(itemId: String) {
        _aiAssistantState.update { cur ->
            val res = cur.result ?: return@update cur
            cur.copy(
                result = res.copy(
                    items = res.items.map { item ->
                        if (item.id != itemId) item
                        else {
                            val nextType = if (item.type == "income") "expense" else "income"
                            val nextCat = if (nextType == "income") "Outros" else item.category
                            item.copy(type = nextType, category = nextCat)
                        }
                    }
                )
            )
        }
    }

    fun cycleAiDraftCategory(itemId: String) {
        _aiAssistantState.update { cur ->
            val res = cur.result ?: return@update cur
            cur.copy(
                result = res.copy(
                    items = res.items.map { item ->
                        if (item.id != itemId) item
                        else {
                            val list = if (item.type == "income") FinanceEngine.INCOME_CATEGORIES else FinanceEngine.EXPENSE_CATEGORIES
                            val idx = list.indexOfFirst { it.equals(item.category, ignoreCase = true) }
                            val nextCat = list[(idx + 1) % list.size]
                            item.copy(category = nextCat)
                        }
                    }
                )
            )
        }
    }

    fun confirmImportAiFinanceItems() {
        val cur = _aiAssistantState.value
        val res = cur.result ?: return
        if (cur.isImporting) return
        val inputs = AiAutomationEngine.expandSelectedToTransactionInputs(res.items)
        if (inputs.isEmpty()) {
            _aiAssistantState.update { it.copy(errorMessage = "Marque ao menos 1 lançamento para importar.") }
            return
        }

        viewModelScope.launch {
            _aiAssistantState.update { it.copy(isImporting = true, errorMessage = null) }
            try {
                val created = repository.insertTransactionsBatch(inputs)
                soundManager.playSuccess()
                val y = _uiState.value.selectedYear
                val m0 = _uiState.value.selectedMonth
                runCatching { repository.materializeRecurrences(y, m0, null) }
                val fresh = repository.fetchTransactions()
                val receipts = repository.getReceiptAttachments()
                _uiState.update {
                    it.copy(
                        transactions = fresh,
                        receiptAttachments = receipts
                    )
                }
                syncWidgetSnapshot(transactions = fresh)
                _aiAssistantState.value = AiFinanceAssistantState(isOpen = false)
                showToast("${created.size} lançamento(s) importado(s)!")
            } catch (e: Exception) {
                _aiAssistantState.update {
                    it.copy(isImporting = false, errorMessage = e.message ?: "Erro ao salvar lançamentos.")
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        soundManager.release()
    }

    companion object {
        internal fun filterMonthTransactions(state: MainUiState): List<Transaction> {
            val monthTx = state.transactions.filter {
                FinanceEngine.isTransactionInMonth(it, state.selectedYear, state.selectedMonth)
            }
            val q = state.searchQuery.trim().lowercase(FinanceEngine.LOCALE_PT_BR)
            val filtered = monthTx.filter { tx ->
                val matchQuery = q.isEmpty() ||
                    tx.description.lowercase(FinanceEngine.LOCALE_PT_BR).contains(q) ||
                    tx.category.lowercase(FinanceEngine.LOCALE_PT_BR).contains(q)

                val normType = FinanceEngine.normalizeTransactionType(tx.type)
                val matchType = state.typeFilter == "all" || normType == state.typeFilter

                val normStatus = FinanceEngine.normalizeStatus(tx.paidStatus)
                val isOverdue = FinanceEngine.isOverdueTransaction(tx)
                val inStampFeedback = tx.id in state.recentlyToggledFeedback
                val matchStatus = inStampFeedback || when (state.statusFilter) {
                    "paid" -> normStatus == "paid"
                    "pending" -> normStatus == "pending"
                    "overdue" -> isOverdue
                    else -> true
                }

                matchQuery && matchType && matchStatus
            }

            val comparator = Comparator<Transaction> { a, b ->
                val cmp = when (state.sortField) {
                    SortField.AMOUNT -> a.amount.compareTo(b.amount)
                    SortField.DATE -> a.date.compareTo(b.date)
                    SortField.DUE_DATE -> {
                        val da = a.dueDate?.takeIf { it.isNotBlank() } ?: "9999-12-31"
                        val db = b.dueDate?.takeIf { it.isNotBlank() } ?: "9999-12-31"
                        val primary = da.compareTo(db)
                        if (primary != 0) primary else a.date.compareTo(b.date)
                    }
                    SortField.DESCRIPTION -> a.description.lowercase(FinanceEngine.LOCALE_PT_BR)
                        .compareTo(b.description.lowercase(FinanceEngine.LOCALE_PT_BR))
                }
                if (state.sortAscending) cmp else -cmp
            }

            return filtered.sortedWith(comparator)
        }
    }
}
