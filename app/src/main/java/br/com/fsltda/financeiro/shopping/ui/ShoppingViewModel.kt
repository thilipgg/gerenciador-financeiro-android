package br.com.fsltda.financeiro.shopping.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import br.com.fsltda.financeiro.shopping.data.ShoppingRealtimeClient
import br.com.fsltda.financeiro.shopping.data.ShoppingRealtimeEvent
import br.com.fsltda.financeiro.shopping.data.ShoppingRepository
import br.com.fsltda.financeiro.shopping.data.ShoppingSchemaMissingException
import br.com.fsltda.financeiro.shopping.domain.ShoppingEngine
import br.com.fsltda.financeiro.shopping.model.PriceMode
import br.com.fsltda.financeiro.shopping.model.ShoppingCacheSnapshot
import br.com.fsltda.financeiro.shopping.model.ShoppingFilter
import br.com.fsltda.financeiro.shopping.model.ShoppingItem
import br.com.fsltda.financeiro.shopping.model.ShoppingList
import br.com.fsltda.financeiro.shopping.model.ShoppingMember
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

    fun onForegroundStart(initialShareCode: String? = null) {
        isForeground = true
        val user = repository.currentLocalUser()
        soundManager.enabled = repository.isSoundEnabled()
        _uiState.update {
            it.copy(
                isDarkTheme = repository.isDarkTheme(),
                isDemoMode = repository.isDemoMode,
                currentUserId = user?.id.orEmpty(),
                currentUserName = user?.displayName ?: "Você",
                liveConnectionStatus = if (repository.isDemoMode) LiveSyncStatus.DEMO else it.liveConnectionStatus
            )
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

    fun finishShoppingTrip(carryUncheckedToNewList: Boolean, onDone: (() -> Unit)? = null) {
        val active = _uiState.value.activeList ?: return
        val total = _uiState.value.summary.cartTotal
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
                soundManager.playSuccess()
                _uiState.update { it.copy(isSubmitting = false) }
                showToast("Compra encerrada e salva no histórico interno!")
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

    private fun updateItemsInState(nextItems: List<ShoppingItem>) {
        val activeList = _uiState.value.activeList
        _uiState.update {
            it.copy(
                items = nextItems,
                summary = ShoppingEngine.computeSummary(nextItems, activeList?.budgetLimit)
            )
        }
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
        items: List<ShoppingItem>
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
                membersByList = nextMembersMap
            )
        )
    }
}
