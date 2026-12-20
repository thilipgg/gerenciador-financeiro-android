package br.com.fsltda.financeiro.shopping.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import br.com.fsltda.financeiro.domain.AiAutomationEngine
import br.com.fsltda.financeiro.domain.FinanceEngine
import br.com.fsltda.financeiro.model.AiShoppingBatchState
import br.com.fsltda.financeiro.shopping.data.ReceiptsSchemaMissingException
import br.com.fsltda.financeiro.shopping.data.ShoppingRealtimeClient
import br.com.fsltda.financeiro.shopping.data.ShoppingRealtimeEvent
import br.com.fsltda.financeiro.shopping.data.ShoppingRepository
import br.com.fsltda.financeiro.shopping.data.ShoppingSchemaMissingException
import br.com.fsltda.financeiro.shopping.domain.ReceiptEngine
import br.com.fsltda.financeiro.shopping.domain.ShoppingEngine
import br.com.fsltda.financeiro.shopping.domain.ShoppingExpenseExportPayload
import br.com.fsltda.financeiro.shopping.domain.ShoppingFinanceBridge
import br.com.fsltda.financeiro.shopping.model.CorridorXRay
import br.com.fsltda.financeiro.shopping.model.ItemPriceHint
import br.com.fsltda.financeiro.shopping.model.PriceMode
import br.com.fsltda.financeiro.shopping.model.ProductPriceInsight
import br.com.fsltda.financeiro.shopping.model.ReceiptAuditReport
import br.com.fsltda.financeiro.shopping.model.ReplenishmentSuggestion
import br.com.fsltda.financeiro.shopping.model.ShoppingCacheSnapshot
import br.com.fsltda.financeiro.shopping.model.ShoppingFilter
import br.com.fsltda.financeiro.shopping.model.ShoppingItem
import br.com.fsltda.financeiro.shopping.model.ShoppingList
import br.com.fsltda.financeiro.shopping.model.ShoppingMember
import br.com.fsltda.financeiro.shopping.model.ShoppingReceipt
import br.com.fsltda.financeiro.shopping.model.ShoppingReceiptItem
import br.com.fsltda.financeiro.shopping.model.ShoppingSummary
import br.com.fsltda.financeiro.shopping.model.ShoppingTab
import br.com.fsltda.financeiro.util.SoundManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.UUID

enum class LiveSyncStatus {
    LIVE,
    POLLING,
    OFFLINE,
    DEMO
}

data class ShoppingToast(
    val id: Long = System.currentTimeMillis(),
    val message: String,
    val isError: Boolean = false
)

data class ShoppingUiState(
    val isLoading: Boolean = true,
    val isSubmitting: Boolean = false,
    val isDarkTheme: Boolean = true,
    val isDemoMode: Boolean = false,
    val keepScreenOn: Boolean = false,
    val currentUserId: String = "",
    val currentUserName: String = "Você",
    val activeTab: ShoppingTab = ShoppingTab.CART,
    val filter: ShoppingFilter = ShoppingFilter.ALL,
    val lists: List<ShoppingList> = emptyList(),
    val activeListId: String? = null,
    val members: List<ShoppingMember> = emptyList(),
    val items: List<ShoppingItem> = emptyList(),
    val summary: ShoppingSummary = ShoppingSummary(),
    val onlinePartnerNames: List<String> = emptyList(),
    val liveConnectionStatus: LiveSyncStatus = LiveSyncStatus.OFFLINE,
    val liveEventBanner: String? = null,
    val pendingMutationsCount: Int = 0,
    val needsSqlSetup: Boolean = false,
    val setupSqlScript: String = "",
    val toast: ShoppingToast? = null
) {
    val activeList: ShoppingList?
        get() = lists.firstOrNull { it.id == activeListId } ?: lists.firstOrNull { it.status == "active" }
}

class ShoppingViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ShoppingRepository(application)
    private val soundManager = SoundManager(application).apply {
        enabled = repository.isSoundEnabled()
    }

    private val _uiState = MutableStateFlow(
        ShoppingUiState(
            isDarkTheme = repository.isDarkTheme(),
            isDemoMode = repository.isDemoMode,
            setupSqlScript = repository.loadSetupSql(),
            liveConnectionStatus = if (repository.isDemoMode) LiveSyncStatus.DEMO else LiveSyncStatus.OFFLINE
        )
    )
    val uiState: StateFlow<ShoppingUiState> = _uiState.asStateFlow()

    private val realtimeClient = ShoppingRealtimeClient(
        scope = viewModelScope,
        tokenProvider = { repository.currentValidAccessToken() },
        onEvent = ::handleRealtimeEvent
    )

    private var pollingJob: Job? = null
    private var liveBannerJob: Job? = null
    private var wsFailures = 0
    private var isForeground = false
    private var editingItemId: String? = null

    init {
        val user = repository.currentLocalUser()
        val cached = repository.readCache()
        val savedActiveId = repository.getLastActiveListId()
        val chosenListId = savedActiveId?.takeIf { id -> cached.lists.any { it.id == id } }
            ?: cached.lists.firstOrNull { it.status == "active" }?.id
            ?: cached.lists.firstOrNull()?.id
        val cachedItems = chosenListId?.let { cached.itemsByList[it].orEmpty() }.orEmpty()
        val cachedList = cached.lists.firstOrNull { it.id == chosenListId }

        _uiState.update {
            it.copy(
                currentUserId = user?.id.orEmpty(),
                currentUserName = user?.displayName ?: "Você",
                lists = cached.lists,
                activeListId = chosenListId,
                members = chosenListId?.let { id -> cached.membersByList[id].orEmpty() }.orEmpty(),
                items = cachedItems,
                summary = ShoppingEngine.computeSummary(cachedItems, cachedList?.budgetLimit)
            )
        }
    }

    private val _receiptState = MutableStateFlow(
        ReceiptFeatureState(receiptsSetupSql = repository.loadReceiptsSetupSql())
    )
    val receiptState: StateFlow<ReceiptFeatureState> = _receiptState.asStateFlow()

    private val _aiBatchState = MutableStateFlow(AiShoppingBatchState())
    val aiBatchState: StateFlow<AiShoppingBatchState> = _aiBatchState.asStateFlow()

    fun onForegroundStart(initialShareCode: String? = null) {
        isForeground = true
        val user = repository.currentLocalUser()
        soundManager.enabled = repository.isSoundEnabled()
        val cachedSnapshot = repository.readCache()
        _uiState.update {
            it.copy(
                isDarkTheme = repository.isDarkTheme(),
                isDemoMode = repository.isDemoMode,
                currentUserId = user?.id.orEmpty(),
                currentUserName = user?.displayName ?: "Você",
                liveConnectionStatus = if (repository.isDemoMode) LiveSyncStatus.DEMO else it.liveConnectionStatus
            )
        }
        if (cachedSnapshot.receipts.isNotEmpty() || cachedSnapshot.receiptItems.isNotEmpty()) {
            updateReceiptDerivedState(cachedSnapshot.receipts, cachedSnapshot.receiptItems)
        }
        viewModelScope.launch {
            if (!initialShareCode.isNullOrBlank()) {
                joinListByCodeInternal(initialShareCode, silent = true)
            }
            refreshAll()
        }
    }

    fun onBackgroundStop() {
        isForeground = false
        realtimeClient.disconnect()
        pollingJob?.cancel()
        pollingJob = null
    }

    override fun onCleared() {
        onBackgroundStop()
        super.onCleared()
    }

    fun setEditingItemId(itemId: String?) {
        editingItemId = itemId
    }

    fun selectTab(tab: ShoppingTab) {
        if (_uiState.value.activeTab != tab) {
            soundManager.playClick()
            _uiState.update { it.copy(activeTab = tab) }
        }
    }

    fun setFilter(filter: ShoppingFilter) {
        soundManager.playClick()
        _uiState.update { it.copy(filter = filter) }
    }

    fun toggleKeepScreenOn() {
        soundManager.playClick()
        val next = !_uiState.value.keepScreenOn
        _uiState.update { it.copy(keepScreenOn = next) }
        showToast(if (next) "Modo Mercado: tela mantida acesa." else "Tela liberada para apagar normalmente.")
    }

    fun toggleTheme() {
        soundManager.playClick()
        val next = !_uiState.value.isDarkTheme
        repository.setDarkTheme(next)
        _uiState.update { it.copy(isDarkTheme = next) }
    }

    fun dismissToast() {
        _uiState.update { it.copy(toast = null) }
    }

    fun dismissLiveBanner() {
        _uiState.update { it.copy(liveEventBanner = null) }
    }

    fun showToast(message: String, isError: Boolean = false) {
        _uiState.update { it.copy(toast = ShoppingToast(message = message, isError = isError)) }
    }

    // =========================================================
    // CARREGAMENTO & SINCRONIZAÇÃO HÍBRIDA
    // =========================================================

    fun refreshAll() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                if (!repository.isDemoMode) {
                    repository.flushPendingMutations()
                }
                val fetchedLists = repository.fetchLists()
                val activeLists = fetchedLists.filter { it.status != "archived" }
                val currentId = _uiState.value.activeListId
                val nextActiveId = currentId?.takeIf { id -> activeLists.any { it.id == id } }
                    ?: activeLists.firstOrNull { it.status == "active" }?.id
                    ?: activeLists.firstOrNull()?.id

                repository.setLastActiveListId(nextActiveId)

                val members = if (nextActiveId != null) repository.fetchMembers(nextActiveId) else emptyList()
                val remoteItems = if (nextActiveId != null) repository.fetchItems(nextActiveId) else emptyList()
                val pendingIds = if (nextActiveId != null) repository.pendingItemIdsForList(nextActiveId) else emptySet()
                val mergedItems = if (nextActiveId == _uiState.value.activeListId) {
                    ShoppingEngine.mergeRemoteItems(_uiState.value.items, remoteItems, pendingIds)
                } else {
                    remoteItems
                }
                val pendingCount = repository.getPendingMutations().size
                val nextList = activeLists.firstOrNull { it.id == nextActiveId }

                _uiState.update {
                    it.copy(
                        isLoading = false,
                        needsSqlSetup = false,
                        lists = activeLists,
                        activeListId = nextActiveId,
                        members = members,
                        items = mergedItems,
                        summary = ShoppingEngine.computeSummary(mergedItems, nextList?.budgetLimit),
                        pendingMutationsCount = pendingCount
                    )
                }
                persistCurrentCache(activeLists, nextActiveId, members, mergedItems)
                refreshReceiptsInternal()

                if (isForeground && !repository.isDemoMode && nextActiveId != null) {
                    val uid = _uiState.value.currentUserId
                    if (uid.isNotBlank()) {
                        realtimeClient.connect(nextActiveId, uid)
                    }
                }
            } catch (_: ShoppingSchemaMissingException) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        needsSqlSetup = true,
                        liveConnectionStatus = LiveSyncStatus.OFFLINE
                    )
                }
            } catch (e: Exception) {
                val pendingCount = repository.getPendingMutations().size
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        pendingMutationsCount = pendingCount,
                        liveConnectionStatus = if (repository.isDemoMode) LiveSyncStatus.DEMO else LiveSyncStatus.OFFLINE
                    )
                }
                if (e.message?.isNotBlank() == true) {
                    showToast("Offline ou falha ao atualizar: usando cache local.", isError = true)
                }
            }
        }
    }

    fun selectList(listId: String) {
        if (listId == _uiState.value.activeListId && _uiState.value.activeTab == ShoppingTab.CART) return
        soundManager.playClick()
        repository.setLastActiveListId(listId)
        val cached = repository.readCache()
        val cachedItems = cached.itemsByList[listId].orEmpty()
        val cachedMembers = cached.membersByList[listId].orEmpty()
        val targetList = _uiState.value.lists.firstOrNull { it.id == listId }

        _uiState.update {
            it.copy(
                activeListId = listId,
                activeTab = ShoppingTab.CART,
                items = cachedItems,
                members = cachedMembers,
                summary = ShoppingEngine.computeSummary(cachedItems, targetList?.budgetLimit),
                onlinePartnerNames = emptyList()
            )
        }
        refreshAll()
    }

    private fun handleRealtimeEvent(event: ShoppingRealtimeEvent) {
        viewModelScope.launch {
            when (event) {
                is ShoppingRealtimeEvent.Connected -> {
                    wsFailures = 0
                    pollingJob?.cancel()
                    pollingJob = null
                    _uiState.update {
                        it.copy(
                            liveConnectionStatus = if (repository.isDemoMode) LiveSyncStatus.DEMO else LiveSyncStatus.LIVE
                        )
                    }
                    // Fecha eventuais lacunas de desconexão após reconectar
                    reconcileActiveListOnly()
                }
                is ShoppingRealtimeEvent.Disconnected -> {
                    if (!isForeground || repository.isDemoMode) return@launch
                    wsFailures++
                    if (wsFailures >= 2) {
                        _uiState.update { it.copy(liveConnectionStatus = LiveSyncStatus.POLLING) }
                        ensureFallbackPolling()
                    } else {
                        _uiState.update { it.copy(liveConnectionStatus = LiveSyncStatus.OFFLINE) }
                    }
                }
                is ShoppingRealtimeEvent.PresenceChanged -> {
                    val myId = _uiState.value.currentUserId
                    val partnerIds = event.onlineUserIds.filter { it != myId }
                    val partnerNames = partnerIds.map { pid ->
                        _uiState.value.members.firstOrNull { it.userId == pid }?.displayName?.ifBlank { null }
                            ?: "Parceiro(a)"
                    }.distinct()
                    _uiState.update { it.copy(onlinePartnerNames = partnerNames) }
                }
                is ShoppingRealtimeEvent.ItemChanged -> {
                    val activeId = _uiState.value.activeListId ?: return@launch
                    val pendingIds = repository.pendingItemIdsForList(activeId)
                    val myId = _uiState.value.currentUserId

                    if (event.eventType == "DELETE" && event.deletedItemId != null) {
                        if (event.deletedItemId in pendingIds) return@launch
                        val nextItems = _uiState.value.items.filterNot { it.id == event.deletedItemId }
                        updateItemsInState(nextItems)
                        return@launch
                    }

                    val incoming = event.item ?: return@launch
                    if (incoming.listId != activeId) return@launch
                    if (incoming.id in pendingIds || incoming.id == editingItemId) return@launch

                    val currentList = _uiState.value.items.toMutableList()
                    val existingIdx = currentList.indexOfFirst { it.id == incoming.id }
                    val prev = if (existingIdx >= 0) currentList[existingIdx] else null
                    if (existingIdx >= 0) currentList[existingIdx] = incoming else currentList.add(incoming)

                    updateItemsInState(currentList)

                    // Avisa discretamente no topo quando o cônjuge faz uma ação
                    val actorId = incoming.updatedBy ?: incoming.checkedBy ?: incoming.claimingBy
                    if (!actorId.isNullOrBlank() && actorId != myId) {
                        val bannerMsg = buildLivePartnerBanner(prev, incoming)
                        if (bannerMsg != null) triggerLiveBanner(bannerMsg)
                    }
                }
            }
        }
    }

    private fun buildLivePartnerBanner(prev: ShoppingItem?, next: ShoppingItem): String? {
        if (next.checked && prev?.checked != true) {
            val who = next.checkedByName?.takeIf { it.isNotBlank() } ?: "Parceiro(a)"
            val priceTag = if (next.unitPrice > 0.0) {
                " — ${br.com.fsltda.financeiro.domain.FinanceEngine.formatCurrency(ShoppingEngine.computeItemSubtotal(next))}"
            } else ""
            return "$who pegou ${next.name}$priceTag"
        }
        if (!next.checked && !next.claimingByName.isNullOrBlank() && prev?.claimingBy != next.claimingBy) {
            return "${next.claimingByName} está pegando ${next.name}"
        }
        if (prev == null) {
            return "Novo item adicionado na lista: ${next.name}"
        }
        if (prev.unitPrice != next.unitPrice && next.unitPrice > 0.0) {
            val who = _uiState.value.members.firstOrNull { it.userId == next.updatedBy }?.displayName ?: "Parceiro(a)"
            return "$who atualizou ${next.name} para ${br.com.fsltda.financeiro.domain.FinanceEngine.formatCurrency(next.unitPrice)}"
        }
        return null
    }

    private fun triggerLiveBanner(message: String) {
        liveBannerJob?.cancel()
        _uiState.update { it.copy(liveEventBanner = message) }
        liveBannerJob = viewModelScope.launch {
            delay(4500L)
            _uiState.update { it.copy(liveEventBanner = null) }
        }
    }

    private fun ensureFallbackPolling() {
        if (pollingJob?.isActive == true) return
        pollingJob = viewModelScope.launch {
            while (isActive && isForeground && !repository.isDemoMode) {
                delay(4500L)
                reconcileActiveListOnly()
            }
        }
    }

    private suspend fun reconcileActiveListOnly() {
        val listId = _uiState.value.activeListId ?: return
        try {
            repository.flushPendingMutations()
            val remote = repository.fetchItems(listId)
            val members = repository.fetchMembers(listId)
            val pendingIds = repository.pendingItemIdsForList(listId)
            val merged = ShoppingEngine.mergeRemoteItems(_uiState.value.items, remote, pendingIds)
            val pendingCount = repository.getPendingMutations().size
            val activeList = _uiState.value.activeList
            _uiState.update {
                it.copy(
                    members = members,
                    items = merged,
                    summary = ShoppingEngine.computeSummary(merged, activeList?.budgetLimit),
                    pendingMutationsCount = pendingCount
                )
            }
            persistCurrentCache(_uiState.value.lists, listId, members, merged)
        } catch (_: Exception) {
            // Silencioso no background/polling para não incomodar no supermercado
        }
    }

    // =========================================================
    // AÇÕES DE LISTAS & COMPARTILHAMENTO
    // =========================================================

    fun createList(title: String, budgetLimit: Double?, onCreated: (() -> Unit)? = null) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true) }
            try {
                val created = repository.createList(title, budgetLimit)
                soundManager.playSuccess()
                val nextLists = listOf(created) + _uiState.value.lists
                repository.setLastActiveListId(created.id)
                _uiState.update {
                    it.copy(
                        isSubmitting = false,
                        lists = nextLists,
                        activeListId = created.id,
                        activeTab = ShoppingTab.CART,
                        items = emptyList(),
                        summary = ShoppingEngine.computeSummary(emptyList(), created.budgetLimit)
                    )
                }
                showToast("Lista \"${created.title}\" criada! Código: ${created.shareCode}")
                onCreated?.invoke()
                refreshAll()
            } catch (e: ShoppingSchemaMissingException) {
                _uiState.update { it.copy(isSubmitting = false, needsSqlSetup = true) }
                showToast(e.message ?: "Configure o SQL no Supabase.", isError = true)
            } catch (e: Exception) {
                _uiState.update { it.copy(isSubmitting = false) }
                showToast(e.message ?: "Erro ao criar lista.", isError = true)
            }
        }
    }

    fun updateActiveListMeta(title: String, budgetLimit: Double?, onSaved: (() -> Unit)? = null) {
        val active = _uiState.value.activeList ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true) }
            try {
                val updated = repository.updateList(
                    listId = active.id,
                    title = title,
                    budgetLimit = budgetLimit,
                    clearBudget = budgetLimit == null || budgetLimit <= 0.0
                )
                soundManager.playSuccess()
                val nextLists = _uiState.value.lists.map { if (it.id == updated.id) updated else it }
                _uiState.update {
                    it.copy(
                        isSubmitting = false,
                        lists = nextLists,
                        summary = ShoppingEngine.computeSummary(it.items, updated.budgetLimit)
                    )
                }
                showToast("Lista atualizada!")
                onSaved?.invoke()
            } catch (e: Exception) {
                _uiState.update { it.copy(isSubmitting = false) }
                showToast(e.message ?: "Erro ao atualizar lista.", isError = true)
            }
        }
    }

    fun joinListByCode(code: String, onSuccess: (() -> Unit)? = null) {
        viewModelScope.launch {
            val ok = joinListByCodeInternal(code, silent = false)
            if (ok) {
                onSuccess?.invoke()
                refreshAll()
            }
        }
    }

    private suspend fun joinListByCodeInternal(code: String, silent: Boolean): Boolean {
        val clean = code.trim().uppercase()
        if (clean.length < 4) {
            if (!silent) showToast("Informe o código de convite (ex.: FS-7K9M).", isError = true)
            return false
        }
        _uiState.update { it.copy(isSubmitting = true) }
        return try {
            val joined = repository.joinListByCode(clean, _uiState.value.currentUserName)
            repository.setLastActiveListId(joined.id)
            soundManager.playSuccess()
            val mergedLists = (_uiState.value.lists.filterNot { it.id == joined.id } + joined)
                .sortedByDescending { it.updatedAt ?: it.createdAt.orEmpty() }
            _uiState.update {
                it.copy(
                    isSubmitting = false,
                    lists = mergedLists,
                    activeListId = joined.id,
                    activeTab = ShoppingTab.CART
                )
            }
            showToast("Conectado à lista \"${joined.title}\"!")
            true
        } catch (e: ShoppingSchemaMissingException) {
            _uiState.update { it.copy(isSubmitting = false, needsSqlSetup = true) }
            if (!silent) showToast(e.message ?: "Configure o SQL no Supabase.", isError = true)
            false
        } catch (e: Exception) {
            _uiState.update { it.copy(isSubmitting = false) }
            if (!silent) showToast(e.message ?: "Não foi possível entrar com esse código.", isError = true)
            false
        }
    }

    fun repeatList(sourceList: ShoppingList) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true) }
            try {
                val sourceItems = if (sourceList.id == _uiState.value.activeListId) {
                    _uiState.value.items
                } else {
                    repository.fetchItems(sourceList.id)
                }
                val created = repository.repeatList(sourceList, sourceItems)
                repository.setLastActiveListId(created.id)
                soundManager.playSuccess()
                _uiState.update {
                    it.copy(
                        isSubmitting = false,
                        activeListId = created.id,
                        activeTab = ShoppingTab.CART
                    )
                }
                showToast("Lista \"${created.title}\" pronta com ${sourceItems.size} itens!")
                refreshAll()
            } catch (e: Exception) {
                _uiState.update { it.copy(isSubmitting = false) }
                showToast(e.message ?: "Erro ao repetir lista.", isError = true)
            }
        }
    }

    fun finishShoppingTrip(
        carryUncheckedToNewList: Boolean,
        exportToFinance: Boolean = false,
        financeCategory: String = "Alimentação",
        onDone: (() -> Unit)? = null
    ) {
        val active = _uiState.value.activeList ?: return
        val total = _uiState.value.summary.cartTotal
        val checkedCount = _uiState.value.items.count { it.checked }
        val unchecked = _uiState.value.items.filter { !it.checked }

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true) }
            try {
                repository.updateList(
                    listId = active.id,
                    status = "completed",
                    finalTotal = total
                )
                if (carryUncheckedToNewList && unchecked.isNotEmpty()) {
                    val nextList = repository.repeatList(
                        sourceList = active,
                        sourceItems = unchecked,
                        newTitle = "${active.title} (Restante)"
                    )
                    repository.setLastActiveListId(nextList.id)
                    _uiState.update { it.copy(activeListId = nextList.id) }
                }

                var exportSummaryMsg = ""
                if (exportToFinance &&
                    ShoppingFinanceBridge.ENABLE_FINANCE_EXPORT &&
                    total > 0.0 &&
                    active.exportedTransactionId.isNullOrBlank()
                ) {
                    runCatching {
                        repository.exportShoppingExpenseToFinance(
                            ShoppingExpenseExportPayload(
                                listId = active.id,
                                title = active.title,
                                totalAmount = total,
                                dateIso = Instant.now().toString().take(10),
                                suggestedCategory = financeCategory,
                                itemCount = checkedCount
                            )
                        )
                    }.onSuccess { tx ->
                        exportSummaryMsg = " Lançado no Finanças (${FinanceEngine.formatCurrency(tx.amount)})!"
                    }.onFailure { err ->
                        exportSummaryMsg = " (Aviso Finanças: ${err.message})"
                    }
                }

                soundManager.playSuccess()
                _uiState.update { it.copy(isSubmitting = false) }
                showToast("Compra encerrada!$exportSummaryMsg")
                onDone?.invoke()
                refreshAll()
            } catch (e: Exception) {
                _uiState.update { it.copy(isSubmitting = false) }
                showToast(e.message ?: "Erro ao encerrar compra.", isError = true)
            }
        }
    }

    fun deleteList(listId: String) {
        viewModelScope.launch {
            try {
                repository.deleteList(listId)
                val nextLists = _uiState.value.lists.filterNot { it.id == listId }
                val nextActiveId = nextLists.firstOrNull { it.status == "active" }?.id ?: nextLists.firstOrNull()?.id
                repository.setLastActiveListId(nextActiveId)
                _uiState.update { it.copy(lists = nextLists, activeListId = nextActiveId) }
                showToast("Lista removida.")
                refreshAll()
            } catch (e: Exception) {
                showToast(e.message ?: "Erro ao excluir lista.", isError = true)
            }
        }
    }

    // =========================================================
    // AÇÕES OTIMISTAS DE ITENS (0ms NA TELA)
    // =========================================================

    fun submitSmartQuickInput(rawInput: String, sourceLabel: String = "Fala / Texto") {
        val clean = rawInput.trim()
        if (clean.isBlank()) return
        if (!AiAutomationEngine.shouldRouteShoppingInputToAi(clean)) {
            quickAddItem(clean)
            return
        }
        if (_aiBatchState.value.isLoading) return

        viewModelScope.launch {
            _aiBatchState.value = AiShoppingBatchState(
                isLoading = true,
                loadingLabel = "Organizando itens com IA...",
                sourceLabel = sourceLabel,
                rawText = clean
            )
            try {
                val (items, usedFallback) = repository.parseShoppingTextWithAi(clean)
                if (items.isEmpty()) {
                    _aiBatchState.value = AiShoppingBatchState()
                    showToast("Não consegui separar itens dessa frase. Tente separar por vírgula.", isError = true)
                } else {
                    soundManager.playClick()
                    _aiBatchState.value = AiShoppingBatchState(
                        isLoading = false,
                        sourceLabel = sourceLabel,
                        usedLocalFallback = usedFallback,
                        rawText = clean,
                        items = items
                    )
                }
            } catch (e: Exception) {
                _aiBatchState.value = AiShoppingBatchState()
                showToast(e.message ?: "Erro ao interpretar lista.", isError = true)
            }
        }
    }

    fun toggleAiShoppingItem(itemId: String) {
        _aiBatchState.update { cur ->
            cur.copy(
                items = cur.items.map { if (it.id == itemId) it.copy(selected = !it.selected) else it }
            )
        }
    }

    fun cycleAiShoppingCategory(itemId: String) {
        _aiBatchState.update { cur ->
            cur.copy(
                items = cur.items.map { item ->
                    if (item.id != itemId) item
                    else {
                        val cats = ShoppingEngine.AISLE_CATEGORIES
                        val idx = cats.indexOfFirst { it.equals(item.category, ignoreCase = true) }
                        item.copy(category = cats[(idx + 1) % cats.size])
                    }
                }
            )
        }
    }

    fun dismissAiShoppingBatch() {
        _aiBatchState.value = AiShoppingBatchState()
    }

    fun confirmAiShoppingBatch() {
        val selected = _aiBatchState.value.items.filter { it.selected && it.name.isNotBlank() }
        if (selected.isEmpty()) {
            dismissAiShoppingBatch()
            return
        }
        val insertAll = {
            selected.forEach { it ->
                addOrUpdateNewItem(
                    name = it.name,
                    category = it.category,
                    quantity = it.quantity,
                    unit = it.unit,
                    unitPrice = it.unitPrice,
                    priceMode = PriceMode.fromStorage(it.priceMode),
                    packageSize = it.packageSize,
                    packageUnit = it.packageUnit
                )
            }
            dismissAiShoppingBatch()
            soundManager.playSuccess()
            showToast("${selected.size} ${if (selected.size == 1) "item adicionado" else "itens adicionados"} à lista!")
        }

        if (_uiState.value.activeList == null) {
            createList("Compra do Mês", null) { insertAll() }
        } else {
            insertAll()
        }
    }

    fun quickAddItem(rawInput: String) {
        val parsed = ShoppingEngine.parseQuickItemInput(rawInput)
        if (parsed.name.isBlank()) return
        addOrUpdateNewItem(
            name = parsed.name,
            category = parsed.category,
            quantity = parsed.quantity,
            unit = parsed.unit,
            unitPrice = parsed.unitPrice,
            priceMode = parsed.priceMode,
            packageSize = parsed.packageSize,
            packageUnit = parsed.packageUnit
        )
    }

    fun addOrUpdateNewItem(
        name: String,
        category: String,
        quantity: Double = 1.0,
        unit: String = "un",
        unitPrice: Double = 0.0,
        priceMode: PriceMode = PriceMode.PER_UNIT,
        packageSize: Double? = null,
        packageUnit: String? = null
    ) {
        val activeList = _uiState.value.activeList
        if (activeList == null) {
            createList("Compra do Mês", null) {
                addOrUpdateNewItem(name, category, quantity, unit, unitPrice, priceMode, packageSize, packageUnit)
            }
            return
        }

        val uid = _uiState.value.currentUserId.ifBlank { null }
        val nowIso = Instant.now().toString()
        val cleanPkgSize = packageSize?.takeIf { it > 0.0 }
        val cleanPkgUnit = if (cleanPkgSize != null) packageUnit?.takeIf { it.isNotBlank() } else null
        val newItem = ShoppingItem(
            id = UUID.randomUUID().toString(),
            listId = activeList.id,
            name = name.trim(),
            category = category.ifBlank { ShoppingEngine.inferCategory(name) },
            quantity = quantity.coerceAtLeast(0.001),
            unit = unit.ifBlank { "un" },
            unitPrice = ShoppingEngine.roundMoney(unitPrice.coerceAtLeast(0.0)),
            priceMode = priceMode.storageValue,
            packageSize = cleanPkgSize,
            packageUnit = cleanPkgUnit,
            checked = false,
            createdBy = uid,
            updatedBy = uid,
            createdAt = nowIso,
            updatedAt = nowIso
        )

        soundManager.playClick()
        val nextItems = _uiState.value.items + newItem
        updateItemsInState(nextItems)

        viewModelScope.launch {
            try {
                val saved = repository.insertItem(newItem)
                val synced = _uiState.value.items.map { if (it.id == newItem.id) saved else it }
                updateItemsInState(synced)
                refreshPendingCount()
            } catch (e: Exception) {
                showToast(e.message ?: "Erro ao salvar item.", isError = true)
            }
        }
    }

    fun toggleItemChecked(item: ShoppingItem) {
        val nextChecked = !item.checked
        val uid = _uiState.value.currentUserId.ifBlank { "local" }
        val uName = _uiState.value.currentUserName
        val nowIso = Instant.now().toString()

        if (nextChecked) soundManager.playSuccess() else soundManager.playClick()

        val nextItems = _uiState.value.items.map {
            if (it.id != item.id) it
            else it.copy(
                checked = nextChecked,
                checkedBy = if (nextChecked) uid else null,
                checkedByName = if (nextChecked) uName else null,
                checkedAt = if (nextChecked) nowIso else null,
                claimingBy = null,
                claimingByName = null,
                updatedBy = uid,
                updatedAt = nowIso
            )
        }
        updateItemsInState(nextItems)

        viewModelScope.launch {
            try {
                repository.patchItemCheck(item.listId, item.id, nextChecked, uid, uName)
                refreshPendingCount()
            } catch (e: Exception) {
                showToast(e.message ?: "Falha ao atualizar item.", isError = true)
            }
        }
    }

    fun toggleClaimItem(item: ShoppingItem) {
        if (item.checked) return
        val uid = _uiState.value.currentUserId.ifBlank { "local" }
        val uName = _uiState.value.currentUserName
        val isMine = item.claimingBy == uid
        val nextClaimBy = if (isMine) null else uid
        val nextClaimName = if (isMine) null else uName
        val nowIso = Instant.now().toString()

        soundManager.playClick()
        val nextItems = _uiState.value.items.map {
            if (it.id != item.id) it
            else it.copy(
                claimingBy = nextClaimBy,
                claimingByName = nextClaimName,
                updatedBy = uid,
                updatedAt = nowIso
            )
        }
        updateItemsInState(nextItems)

        viewModelScope.launch {
            try {
                repository.patchItemClaim(item.listId, item.id, nextClaimBy, nextClaimName, uid)
                refreshPendingCount()
            } catch (e: Exception) {
                showToast(e.message ?: "Falha ao sinalizar item.", isError = true)
            }
        }
    }

    fun saveItemPriceAndQty(
        item: ShoppingItem,
        quantity: Double,
        unit: String,
        unitPrice: Double,
        priceMode: PriceMode,
        packageSize: Double?,
        packageUnit: String?,
        alsoCheck: Boolean?
    ) {
        val uid = _uiState.value.currentUserId.ifBlank { "local" }
        val uName = _uiState.value.currentUserName
        val nowIso = Instant.now().toString()
        val safeQty = quantity.coerceAtLeast(0.001)
        val safeUnit = unit.ifBlank { "un" }
        val safePrice = ShoppingEngine.roundMoney(unitPrice.coerceAtLeast(0.0))
        val safePkgSize = packageSize?.takeIf { s -> s > 0.0 }
        val safePkgUnit = if (safePkgSize != null) packageUnit?.takeIf { u -> u.isNotBlank() } else null

        if (alsoCheck == true) soundManager.playSuccess() else soundManager.playClick()

        val nextItems = _uiState.value.items.map {
            if (it.id != item.id) it
            else it.copy(
                quantity = safeQty,
                unit = safeUnit,
                unitPrice = safePrice,
                priceMode = priceMode.storageValue,
                packageSize = safePkgSize,
                packageUnit = safePkgUnit,
                checked = alsoCheck ?: it.checked,
                checkedBy = when (alsoCheck) {
                    true -> uid
                    false -> null
                    null -> it.checkedBy
                },
                checkedByName = when (alsoCheck) {
                    true -> uName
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
                updatedBy = uid,
                updatedAt = nowIso
            )
        }
        updateItemsInState(nextItems)

        viewModelScope.launch {
            try {
                repository.patchItemPriceAndQty(
                    listId = item.listId,
                    itemId = item.id,
                    quantity = safeQty,
                    unit = safeUnit,
                    unitPrice = safePrice,
                    priceMode = priceMode.storageValue,
                    packageSize = safePkgSize,
                    packageUnit = safePkgUnit,
                    alsoCheck = alsoCheck,
                    userId = uid,
                    userName = uName
                )
                refreshPendingCount()
            } catch (e: Exception) {
                showToast(e.message ?: "Falha ao salvar preço.", isError = true)
            }
        }
    }

    fun updateItemDetails(item: ShoppingItem, name: String, category: String, notes: String?) {
        if (name.isBlank()) return
        val uid = _uiState.value.currentUserId.ifBlank { "local" }
        val nowIso = Instant.now().toString()
        soundManager.playClick()

        val nextItems = _uiState.value.items.map {
            if (it.id != item.id) it
            else it.copy(
                name = name.trim(),
                category = category,
                notes = notes?.trim()?.ifBlank { null },
                updatedBy = uid,
                updatedAt = nowIso
            )
        }
        updateItemsInState(nextItems)

        viewModelScope.launch {
            try {
                repository.patchItemDetails(item.listId, item.id, name, category, notes, uid)
                refreshPendingCount()
            } catch (e: Exception) {
                showToast(e.message ?: "Erro ao atualizar item.", isError = true)
            }
        }
    }

    fun deleteItem(item: ShoppingItem) {
        soundManager.playDelete()
        val nextItems = _uiState.value.items.filterNot { it.id == item.id }
        updateItemsInState(nextItems)

        viewModelScope.launch {
            try {
                repository.deleteItem(item.listId, item.id)
                refreshPendingCount()
            } catch (e: Exception) {
                showToast(e.message ?: "Erro ao excluir item.", isError = true)
            }
        }
    }

    // =========================================================
    // NOTAS FISCAIS, HISTÓRICO DE PREÇOS, RAIO-X & REPOSIÇÃO
    // =========================================================

    fun refreshReceipts() {
        viewModelScope.launch {
            refreshReceiptsInternal()
        }
    }

    fun markReceiptsSqlConfigured() {
        _receiptState.update { it.copy(needsReceiptsSqlSetup = false) }
        refreshReceipts()
    }

    private suspend fun refreshReceiptsInternal() {
        try {
            val (receipts, receiptItems) = repository.fetchReceiptsWithItems()
            _receiptState.update { it.copy(needsReceiptsSqlSetup = false) }
            updateReceiptDerivedState(receipts, receiptItems)
            persistCurrentCache(
                lists = _uiState.value.lists,
                activeListId = _uiState.value.activeListId,
                members = _uiState.value.members,
                items = _uiState.value.items,
                receiptsOverride = receipts,
                receiptItemsOverride = receiptItems
            )
        } catch (_: ReceiptsSchemaMissingException) {
            _receiptState.update { it.copy(needsReceiptsSqlSetup = true) }
        } catch (_: Exception) {
            // Mantém dados em cache sem interromper compras no corredor
        }
    }

    private fun updateReceiptDerivedState(
        receipts: List<ShoppingReceipt>,
        receiptItems: List<ShoppingReceiptItem>,
        cartItems: List<ShoppingItem> = _uiState.value.items,
        daysWindow: Int = _receiptState.value.corridorXRayDays
    ) {
        val insights = ReceiptEngine.computeProductPriceInsights(receipts, receiptItems)
        val hints = ReceiptEngine.computeItemPriceHints(cartItems, insights)
        val xRay = ReceiptEngine.computeCorridorXRay(receipts, receiptItems, daysWindow)
        val replenishment = ReceiptEngine.computeReplenishmentSuggestions(receipts, receiptItems, cartItems)

        _receiptState.update {
            it.copy(
                receipts = receipts,
                receiptItems = receiptItems,
                priceInsights = insights,
                itemPriceHints = hints,
                corridorXRayDays = daysWindow,
                corridorXRay = xRay,
                replenishmentSuggestions = replenishment
            )
        }
    }

    fun setCorridorXRayDays(days: Int) {
        val cleanDays = if (days >= 90) 90 else 30
        val current = _receiptState.value
        val xRay = ReceiptEngine.computeCorridorXRay(current.receipts, current.receiptItems, cleanDays)
        _receiptState.update {
            it.copy(corridorXRayDays = cleanDays, corridorXRay = xRay)
        }
    }

    fun openPriceHistoryForProduct(productKey: String?) {
        soundManager.playClick()
        _receiptState.update {
            it.copy(selectedInsightProductKey = productKey ?: it.priceInsights.firstOrNull()?.productKey)
        }
    }

    fun closePriceHistory() {
        _receiptState.update { it.copy(selectedInsightProductKey = null) }
    }

    fun startSefazQrOrKeyFlow(rawQrOrKey: String) {
        val key = ReceiptEngine.extractAccessKey(rawQrOrKey)
        val url = ReceiptEngine.resolveSefazUrl(rawQrOrKey)
        if (url == null) {
            showToast("QR Code ou chave de 44 dígitos inválida. Cole o link da SEFAZ-RJ ou 44 números.", isError = true)
            return
        }
        val uf = ReceiptEngine.extractStateUfFromAccessKey(key)
        if (uf != null && uf != "RJ") {
            showToast("Nota identificada para UF $uf — tentando abrir no portal.")
        }
        _receiptState.update {
            it.copy(
                activeSefazUrl = url,
                activeSefazAccessKey = key
            )
        }
    }

    fun dismissSefazWebView() {
        _receiptState.update {
            it.copy(activeSefazUrl = null, activeSefazAccessKey = null)
        }
    }

    fun onSefazDomExtracted(payloadJson: String) {
        val currentUrl = _receiptState.value.activeSefazUrl
        val draft = ReceiptEngine.parseSefazDomPayload(payloadJson, currentUrl)
        if (draft == null || draft.items.isEmpty()) {
            showToast(
                "Não foi possível extrair itens dessa tela. Tente aguardar carregar ou usar 'Colar Texto' / 'Foto IA'.",
                isError = true
            )
            return
        }
        soundManager.playSuccess()
        val audit = ReceiptEngine.auditCartAgainstReceipt(
            cartItems = _uiState.value.items,
            draft = draft,
            historicalInsights = _receiptState.value.priceInsights
        )
        _receiptState.update {
            it.copy(
                activeSefazUrl = null,
                activeSefazAccessKey = null,
                pendingAuditReport = audit
            )
        }
    }

    fun parsePastedReceiptText(rawText: String, onParsed: (() -> Unit)? = null) {
        val draft = ReceiptEngine.parseSefazPlainText(rawText, source = "pasted_text")
        if (draft == null || draft.items.isEmpty()) {
            showToast("Nenhum item encontrado no texto colado. Confira se copiou os produtos da nota.", isError = true)
            return
        }
        soundManager.playSuccess()
        val audit = ReceiptEngine.auditCartAgainstReceipt(
            cartItems = _uiState.value.items,
            draft = draft,
            historicalInsights = _receiptState.value.priceInsights
        )
        _receiptState.update { it.copy(pendingAuditReport = audit) }
        onParsed?.invoke()
    }

    fun parseReceiptImageBytes(
        imageBytes: ByteArray,
        mimeType: String = "image/jpeg",
        onParsed: (() -> Unit)? = null
    ) {
        viewModelScope.launch {
            _receiptState.update {
                it.copy(
                    isParsingReceipt = true,
                    parsingStatusLabel = "Lendo cupom fiscal com Gemini Flash..."
                )
            }
            try {
                val draft = repository.parseReceiptPhotoViaEdgeFunction(imageBytes, mimeType)
                val audit = ReceiptEngine.auditCartAgainstReceipt(
                    cartItems = _uiState.value.items,
                    draft = draft,
                    historicalInsights = _receiptState.value.priceInsights
                )
                soundManager.playSuccess()
                _receiptState.update {
                    it.copy(
                        isParsingReceipt = false,
                        parsingStatusLabel = "",
                        pendingAuditReport = audit
                    )
                }
                onParsed?.invoke()
            } catch (e: Exception) {
                _receiptState.update {
                    it.copy(isParsingReceipt = false, parsingStatusLabel = "")
                }
                showToast(e.message ?: "Falha ao analisar foto da nota.", isError = true)
            }
        }
    }

    fun dismissPendingAudit() {
        _receiptState.update { it.copy(pendingAuditReport = null, isSavingReceipt = false) }
    }

    fun confirmAndSaveReceipt(
        alsoUpdateCartPrices: Boolean,
        alsoExportToFinance: Boolean,
        financeCategory: String = "Alimentação",
        alsoCloseActiveList: Boolean = false,
        onDone: (() -> Unit)? = null
    ) {
        val report = _receiptState.value.pendingAuditReport ?: return
        val draft = report.draft
        val activeList = _uiState.value.activeList

        viewModelScope.launch {
            _receiptState.update { it.copy(isSavingReceipt = true) }
            try {
                val matchedByIndex = mutableMapOf<Int, String>()
                report.rows.forEach { row ->
                    val rItem = row.receiptItem
                    val cItem = row.cartItem
                    if (rItem != null && cItem != null) {
                        val idx = draft.items.indexOf(rItem)
                        if (idx >= 0) matchedByIndex[idx] = cItem.id
                    }
                }

                val (savedReceipt, savedItems) = repository.saveReceiptWithItems(
                    listId = activeList?.id,
                    draft = draft,
                    matchedCartItemByIndex = matchedByIndex
                )

                if (alsoUpdateCartPrices && activeList != null) {
                    val uid = _uiState.value.currentUserId.ifBlank { "local" }
                    val uName = _uiState.value.currentUserName
                    val nowIso = Instant.now().toString()
                    val matchedPairs = report.rows.mapNotNull { row ->
                        val c = row.cartItem
                        val r = row.receiptItem
                        if (c != null && r != null && r.totalPrice > 0.0) c to r else null
                    }
                    if (matchedPairs.isNotEmpty()) {
                        val mapById = matchedPairs.associate { (c, r) -> c.id to r }
                        val nextCart = _uiState.value.items.map { item ->
                            val r = mapById[item.id] ?: return@map item
                            val cleanQty = r.quantity.coerceAtLeast(0.001)
                            val effPrice = if (r.unitPrice > 0.0) r.unitPrice
                            else ShoppingEngine.roundMoney(r.totalPrice / cleanQty)
                            item.copy(
                                quantity = cleanQty,
                                unit = r.unit.ifBlank { item.unit },
                                unitPrice = ShoppingEngine.roundMoney(effPrice),
                                priceMode = PriceMode.PER_UNIT.storageValue,
                                checked = true,
                                checkedBy = item.checkedBy ?: uid,
                                checkedByName = item.checkedByName ?: uName,
                                checkedAt = item.checkedAt ?: nowIso,
                                claimingBy = null,
                                claimingByName = null,
                                updatedBy = uid,
                                updatedAt = nowIso
                            )
                        }
                        updateItemsInState(nextCart)

                        matchedPairs.forEach { (cartItem, recItem) ->
                            val cleanQty = recItem.quantity.coerceAtLeast(0.001)
                            val effPrice = if (recItem.unitPrice > 0.0) recItem.unitPrice
                            else ShoppingEngine.roundMoney(recItem.totalPrice / cleanQty)
                            repository.patchItemPriceAndQty(
                                listId = cartItem.listId,
                                itemId = cartItem.id,
                                quantity = cleanQty,
                                unit = recItem.unit.ifBlank { cartItem.unit },
                                unitPrice = ShoppingEngine.roundMoney(effPrice),
                                priceMode = PriceMode.PER_UNIT.storageValue,
                                packageSize = recItem.packageSize ?: cartItem.packageSize,
                                packageUnit = recItem.packageUnit ?: cartItem.packageUnit,
                                alsoCheck = true,
                                userId = uid,
                                userName = uName
                            )
                        }
                    }
                }

                if (alsoCloseActiveList && activeList != null && activeList.status == "active") {
                    val finalTotal = if (draft.totalAmount > 0.0) draft.totalAmount else _uiState.value.summary.cartTotal
                    repository.updateList(
                        listId = activeList.id,
                        status = "completed",
                        finalTotal = finalTotal
                    )
                }

                var financeMsg: String? = null
                var financeErr: String? = null
                if (alsoExportToFinance && ShoppingFinanceBridge.ENABLE_FINANCE_EXPORT) {
                    val exportAmount = if (draft.totalAmount > 0.0) draft.totalAmount else report.cartTotal
                    runCatching {
                        repository.exportShoppingExpenseToFinance(
                            ShoppingExpenseExportPayload(
                                listId = activeList?.id.orEmpty(),
                                title = activeList?.title ?: draft.storeName,
                                totalAmount = exportAmount,
                                dateIso = draft.issuedAtIso.take(10),
                                suggestedCategory = financeCategory,
                                itemCount = draft.items.size,
                                storeName = draft.storeName,
                                accessKey = draft.accessKey,
                                discountAmount = draft.discountAmount,
                                receiptId = savedReceipt.id
                            )
                        )
                    }.onSuccess { tx ->
                        financeMsg = FinanceEngine.formatCurrency(tx.amount)
                    }.onFailure { err ->
                        financeErr = err.message
                    }
                }

                soundManager.playSuccess()
                _receiptState.update { it.copy(isSavingReceipt = false, pendingAuditReport = null) }
                val toastMsg = when {
                    financeMsg != null -> "Nota salva (${savedItems.size} itens) e lançada no Finanças ($financeMsg)!"
                    financeErr != null -> "Nota salva (${savedItems.size} itens). Finanças: $financeErr"
                    else -> "Nota salva no histórico (${savedItems.size} itens)!"
                }
                showToast(toastMsg)
                onDone?.invoke()
                refreshReceiptsInternal()
                refreshAll()
            } catch (e: ReceiptsSchemaMissingException) {
                _receiptState.update { it.copy(isSavingReceipt = false, needsReceiptsSqlSetup = true) }
                showToast(e.message ?: "Execute o SQL de Notas Fiscais no Supabase.", isError = true)
            } catch (e: Exception) {
                _receiptState.update { it.copy(isSavingReceipt = false) }
                showToast(e.message ?: "Erro ao salvar cupom fiscal.", isError = true)
            }
        }
    }

    fun deleteReceipt(receiptId: String) {
        viewModelScope.launch {
            try {
                repository.deleteReceipt(receiptId)
                val nextReceipts = _receiptState.value.receipts.filterNot { it.id == receiptId }
                val nextItems = _receiptState.value.receiptItems.filterNot { it.receiptId == receiptId }
                updateReceiptDerivedState(nextReceipts, nextItems)
                persistCurrentCache(
                    lists = _uiState.value.lists,
                    activeListId = _uiState.value.activeListId,
                    members = _uiState.value.members,
                    items = _uiState.value.items,
                    receiptsOverride = nextReceipts,
                    receiptItemsOverride = nextItems
                )
                soundManager.playDelete()
                showToast("Cupom removido do histórico.")
            } catch (e: Exception) {
                showToast(e.message ?: "Erro ao excluir cupom.", isError = true)
            }
        }
    }

    fun createReplenishmentList(
        selectedSuggestions: List<ReplenishmentSuggestion>,
        onDone: (() -> Unit)? = null
    ) {
        if (selectedSuggestions.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true) }
            try {
                val estimatedTotal = ShoppingEngine.roundMoney(
                    selectedSuggestions.sumOf {
                        ShoppingEngine.effectiveBillingQuantity(it.suggestedQuantity, it.suggestedUnit) * it.estimatedUnitPrice
                    } * 1.15
                ).takeIf { it > 0.0 }
                val created = repository.createList("Reposição Inteligente", estimatedTotal)
                val uid = _uiState.value.currentUserId.ifBlank { null }
                selectedSuggestions.forEach { sug ->
                    repository.insertItem(
                        ShoppingItem(
                            id = UUID.randomUUID().toString(),
                            listId = created.id,
                            name = sug.name,
                            category = sug.category,
                            quantity = sug.suggestedQuantity.coerceAtLeast(0.001),
                            unit = sug.suggestedUnit.ifBlank { "un" },
                            unitPrice = 0.0,
                            priceMode = PriceMode.PER_UNIT.storageValue,
                            lastUnitPrice = sug.estimatedUnitPrice.takeIf { it > 0.0 },
                            checked = false,
                            createdBy = uid,
                            updatedBy = uid
                        )
                    )
                }
                repository.setLastActiveListId(created.id)
                soundManager.playSuccess()
                _uiState.update {
                    it.copy(
                        isSubmitting = false,
                        activeListId = created.id,
                        activeTab = ShoppingTab.CART
                    )
                }
                showToast("Lista \"Reposição Inteligente\" criada com ${selectedSuggestions.size} itens!")
                onDone?.invoke()
                refreshAll()
            } catch (e: Exception) {
                _uiState.update { it.copy(isSubmitting = false) }
                showToast(e.message ?: "Erro ao criar lista de reposição.", isError = true)
            }
        }
    }

    private fun updateItemsInState(nextItems: List<ShoppingItem>) {
        val activeList = _uiState.value.activeList
        _uiState.update {
            it.copy(
                items = nextItems,
                summary = ShoppingEngine.computeSummary(nextItems, activeList?.budgetLimit)
            )
        }
        updateReceiptDerivedState(
            receipts = _receiptState.value.receipts,
            receiptItems = _receiptState.value.receiptItems,
            cartItems = nextItems
        )
        persistCurrentCache(_uiState.value.lists, activeList?.id, _uiState.value.members, nextItems)
    }

    private suspend fun refreshPendingCount() {
        val count = repository.getPendingMutations().size
        _uiState.update { it.copy(pendingMutationsCount = count) }
    }

    private fun persistCurrentCache(
        lists: List<ShoppingList>,
        activeListId: String?,
        members: List<ShoppingMember>,
        items: List<ShoppingItem>,
        receiptsOverride: List<ShoppingReceipt>? = null,
        receiptItemsOverride: List<ShoppingReceiptItem>? = null
    ) {
        val prev = repository.readCache()
        val nextItemsMap = prev.itemsByList.toMutableMap()
        val nextMembersMap = prev.membersByList.toMutableMap()
        if (!activeListId.isNullOrBlank()) {
            nextItemsMap[activeListId] = items
            nextMembersMap[activeListId] = members
        }
        repository.saveCache(
            ShoppingCacheSnapshot(
                lists = lists,
                itemsByList = nextItemsMap,
                membersByList = nextMembersMap,
                receipts = receiptsOverride ?: prev.receipts,
                receiptItems = receiptItemsOverride ?: prev.receiptItems
            )
        )
    }
}

data class ReceiptFeatureState(
    val receipts: List<ShoppingReceipt> = emptyList(),
    val receiptItems: List<ShoppingReceiptItem> = emptyList(),
    val priceInsights: List<ProductPriceInsight> = emptyList(),
    val itemPriceHints: Map<String, ItemPriceHint> = emptyMap(),
    val corridorXRayDays: Int = 30,
    val corridorXRay: CorridorXRay = CorridorXRay(30, 0, 0.0, emptyList()),
    val replenishmentSuggestions: List<ReplenishmentSuggestion> = emptyList(),
    val needsReceiptsSqlSetup: Boolean = false,
    val receiptsSetupSql: String = "",
    val isParsingReceipt: Boolean = false,
    val parsingStatusLabel: String = "",
    val activeSefazUrl: String? = null,
    val activeSefazAccessKey: String? = null,
    val pendingAuditReport: ReceiptAuditReport? = null,
    val isSavingReceipt: Boolean = false,
    val selectedInsightProductKey: String? = null
)
