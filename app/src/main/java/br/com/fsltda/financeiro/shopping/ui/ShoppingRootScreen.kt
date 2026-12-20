package br.com.fsltda.financeiro.shopping.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AddToHomeScreen
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.fsltda.financeiro.domain.FinanceEngine
import br.com.fsltda.financeiro.shopping.domain.ShoppingEngine
import br.com.fsltda.financeiro.shopping.model.PriceMode
import br.com.fsltda.financeiro.shopping.model.ShelfCompareOption
import br.com.fsltda.financeiro.shopping.model.ShoppingBudgetStatus
import br.com.fsltda.financeiro.shopping.model.ShoppingFilter
import br.com.fsltda.financeiro.shopping.model.ShoppingItem
import br.com.fsltda.financeiro.shopping.model.ShoppingList
import br.com.fsltda.financeiro.shopping.model.ShoppingSummary
import br.com.fsltda.financeiro.shopping.model.ShoppingTab
import br.com.fsltda.financeiro.ui.components.AppModeSwitcher
import br.com.fsltda.financeiro.ui.components.AppModule
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
fun ShoppingRootScreen(
    viewModel: ShoppingViewModel,
    onSwitchToFinance: () -> Unit,
    onPinShortcut: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val receiptState by viewModel.receiptState.collectAsState()
    val aiBatchState by viewModel.aiBatchState.collectAsState()
    val c = ShopTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var quickInput by remember { mutableStateOf("") }
    var cartSearchQuery by remember(state.activeListId) { mutableStateOf("") }
    var editingItemId by remember { mutableStateOf<String?>(null) }
    var detailsItemId by remember { mutableStateOf<String?>(null) }

    var showListForm by remember { mutableStateOf(false) }
    var editingList by remember { mutableStateOf<ShoppingList?>(null) }
    var listPendingDelete by remember { mutableStateOf<ShoppingList?>(null) }
    var showShareDialog by remember { mutableStateOf(false) }
    var showFinishDialog by remember { mutableStateOf(false) }
    var showScanReceiptSheet by remember { mutableStateOf(false) }
    var showPriceHistoryDialog by remember { mutableStateOf(false) }

    var showShelfComparator by remember { mutableStateOf(false) }
    var compareInitialOption by remember { mutableStateOf<ShelfCompareOption?>(null) }
    var compareTriggeredFromItem by remember { mutableStateOf(false) }
    var pendingCompareApply by remember { mutableStateOf<ShelfCompareOption?>(null) }

    // Fecha automaticamente o toast flutuante
    LaunchedEffect(state.toast?.id) {
        if (state.toast != null) {
            delay(2800)
            viewModel.dismissToast()
        }
    }

    // Impede que eventos Realtime sobrescrevam o item sendo editado na calculadora
    LaunchedEffect(editingItemId, detailsItemId) {
        viewModel.setEditingItemId(editingItemId ?: detailsItemId)
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (spoken.isNotBlank()) {
                viewModel.submitSmartQuickInput(spoken, sourceLabel = "Voz")
            }
        }
    }

    val launchVoiceAdd = remember(context) {
        {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Fale 1 item ou vários (ex.: Patinho 800g, 2 leites e pão)")
            }
            try {
                voiceLauncher.launch(intent)
            } catch (_: Exception) {
                viewModel.showToast("Reconhecimento de voz não disponível neste aparelho.", isError = true)
            }
        }
    }

    val submitQuickInput = {
        val clean = quickInput.trim()
        if (clean.isNotBlank()) {
            viewModel.submitSmartQuickInput(clean, sourceLabel = "Barra rápida")
            quickInput = ""
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ShoppingTechBackdrop()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .imePadding()
        ) {
            ShoppingTopHeader(
                state = state,
                onSwitchToFinance = onSwitchToFinance,
                onOpenComparator = {
                    compareInitialOption = null
                    compareTriggeredFromItem = false
                    showShelfComparator = true
                },
                onOpenScanReceipt = { showScanReceiptSheet = true },
                onToggleKeepScreenOn = viewModel::toggleKeepScreenOn,
                onToggleTheme = viewModel::toggleTheme,
                onOpenShare = { showShareDialog = true },
                onRefresh = viewModel::refreshAll
            )

            // Banners de notificação discreta do parceiro e fila offline
            AnimatedVisibility(visible = state.liveEventBanner != null) {
                state.liveEventBanner?.let { banner ->
                    Surface(
                        onClick = viewModel::dismissLiveBanner,
                        color = c.partnerCyan.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, c.partnerCyan.copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(c.partnerCyan)
                            )
                            Text(
                                text = banner,
                                color = c.textMain,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Fechar aviso",
                                tint = c.textMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            if (state.pendingMutationsCount > 0) {
                Surface(
                    color = c.accentSoft,
                    border = BorderStroke(1.dp, c.accent.copy(alpha = 0.4f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${state.pendingMutationsCount} alteração(ões) salva(s) offline — aguardando sinal",
                            color = c.accent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = viewModel::refreshAll,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("Sincronizar", color = c.accent, fontWeight = FontWeight.ExtraBold, fontSize = 11.5.sp)
                        }
                    }
                }
            }

            if (state.needsSqlSetup) {
                SqlSetupRequiredCard(
                    sqlScript = state.setupSqlScript,
                    onRetry = viewModel::refreshAll
                )
            }

            AnimatedVisibility(visible = aiBatchState.isLoading) {
                Surface(
                    color = c.accentSoft,
                    border = BorderStroke(1.dp, c.accent.copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = c.accent
                        )
                        Text(
                            text = aiBatchState.loadingLabel.ifBlank { "Organizando itens com IA..." },
                            color = c.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val isTabletLayout = maxWidth >= 600.dp

                if (isTabletLayout) {
                    ShoppingTabletMasterDetailLayout(
                        state = state,
                        receiptState = receiptState,
                        quickInput = quickInput,
                        onQuickInputChange = { quickInput = it },
                        onSubmitQuickInput = submitQuickInput,
                        onVoiceClick = launchVoiceAdd,
                        searchQuery = cartSearchQuery,
                        onSearchQueryChange = { cartSearchQuery = it },
                        onAddFromSearch = { queryText ->
                            viewModel.submitSmartQuickInput(queryText, sourceLabel = "Pesquisa")
                            cartSearchQuery = ""
                        },
                        onSelectList = viewModel::selectList,
                        onCreateListClick = {
                            editingList = null
                            showListForm = true
                        },
                        onEditListClick = { list ->
                            editingList = list
                            showListForm = true
                        },
                        onRepeatList = viewModel::repeatList,
                        onDeleteListRequest = { listPendingDelete = it },
                        onOpenShare = { showShareDialog = true },
                        onPinShortcut = onPinShortcut,
                        onSetFilter = viewModel::setFilter,
                        onToggleItemCheck = viewModel::toggleItemChecked,
                        onToggleItemClaim = viewModel::toggleClaimItem,
                        onOpenPriceSheet = { editingItemId = it.id },
                        onOpenDetailsEditor = { detailsItemId = it.id },
                        onOpenFinishTrip = { showFinishDialog = true },
                        onCopyShareCode = { code -> viewModel.showToast("Código $code copiado!") },
                        onOpenScanReceipt = { showScanReceiptSheet = true },
                        onSetXRayDays = viewModel::setCorridorXRayDays,
                        onOpenPriceHistory = { key ->
                            viewModel.openPriceHistoryForProduct(key)
                            showPriceHistoryDialog = true
                        },
                        onDeleteReceipt = viewModel::deleteReceipt,
                        onCreateReplenishmentList = { selected -> viewModel.createReplenishmentList(selected) },
                        onMarkReceiptsSqlConfigured = viewModel::markReceiptsSqlConfigured
                    )
                } else {
                    ShoppingPhoneOneHandLayout(
                        state = state,
                        receiptState = receiptState,
                        quickInput = quickInput,
                        onQuickInputChange = { quickInput = it },
                        onSubmitQuickInput = submitQuickInput,
                        onVoiceClick = launchVoiceAdd,
                        searchQuery = cartSearchQuery,
                        onSearchQueryChange = { cartSearchQuery = it },
                        onAddFromSearch = { queryText ->
                            viewModel.submitSmartQuickInput(queryText, sourceLabel = "Pesquisa")
                            cartSearchQuery = ""
                        },
                        onSelectTab = viewModel::selectTab,
                        onSelectList = viewModel::selectList,
                        onCreateListClick = {
                            editingList = null
                            showListForm = true
                        },
                        onEditListClick = { list ->
                            editingList = list
                            showListForm = true
                        },
                        onRepeatList = viewModel::repeatList,
                        onDeleteListRequest = { listPendingDelete = it },
                        onOpenShare = { showShareDialog = true },
                        onPinShortcut = onPinShortcut,
                        onSetFilter = viewModel::setFilter,
                        onToggleItemCheck = viewModel::toggleItemChecked,
                        onToggleItemClaim = viewModel::toggleClaimItem,
                        onOpenPriceSheet = { editingItemId = it.id },
                        onOpenDetailsEditor = { detailsItemId = it.id },
                        onOpenFinishTrip = { showFinishDialog = true },
                        onCopyShareCode = { code -> viewModel.showToast("Código $code copiado!") },
                        onOpenScanReceipt = { showScanReceiptSheet = true },
                        onSetXRayDays = viewModel::setCorridorXRayDays,
                        onOpenPriceHistory = { key ->
                            viewModel.openPriceHistoryForProduct(key)
                            showPriceHistoryDialog = true
                        },
                        onDeleteReceipt = viewModel::deleteReceipt,
                        onCreateReplenishmentList = { selected -> viewModel.createReplenishmentList(selected) },
                        onMarkReceiptsSqlConfigured = viewModel::markReceiptsSqlConfigured
                    )
                }
            }
        }

        // Toast flutuante discreto na base (acima da barra/dock, nunca cobrindo o cabeçalho)
        AnimatedVisibility(
            visible = state.toast != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = 144.dp, start = 18.dp, end = 18.dp)
        ) {
            state.toast?.let { toast ->
                Surface(
                    onClick = viewModel::dismissToast,
                    color = if (toast.isError) c.danger else c.bgElevated,
                    border = BorderStroke(1.dp, if (toast.isError) c.danger else c.accent.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(14.dp),
                    shadowElevation = 8.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (toast.isError) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = if (toast.isError) Color.White else c.accent,
                            modifier = Modifier.size(17.dp)
                        )
                        Text(
                            text = toast.message,
                            color = if (toast.isError) Color.White else c.textMain,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }
            }
        }
    }

    // Bottom Sheet de Preço & Kg/L por Item
    val liveEditingItem = remember(editingItemId, state.items) {
        editingItemId?.let { id -> state.items.firstOrNull { it.id == id } }
    }
    LaunchedEffect(editingItemId, liveEditingItem) {
        if (editingItemId != null && liveEditingItem == null) {
            editingItemId = null
        }
    }
    if (liveEditingItem != null) {
        ItemPriceCalculatorSheet(
            item = liveEditingItem,
            onDismiss = { editingItemId = null },
            onSavePriceAndQty = { qty, unit, unitPrice, priceMode, pkgSize, pkgUnit, alsoCheck ->
                viewModel.saveItemPriceAndQty(
                    item = liveEditingItem,
                    quantity = qty,
                    unit = unit,
                    unitPrice = unitPrice,
                    priceMode = priceMode,
                    packageSize = pkgSize,
                    packageUnit = pkgUnit,
                    alsoCheck = alsoCheck
                )
                editingItemId = null
            },
            onOpenDetailsEditor = {
                detailsItemId = liveEditingItem.id
            },
            onOpenCompareWithOption = { opt ->
                compareInitialOption = opt
                compareTriggeredFromItem = true
                showShelfComparator = true
            },
            pendingCompareApply = pendingCompareApply,
            onConsumeCompareApply = { pendingCompareApply = null }
        )
    }

    // Comparador de Prateleira Kg / Litro (Gatilho Opção 2 + encadeamento Opção 1)
    if (showShelfComparator) {
        ShelfUnitComparatorDialog(
            initialOptionA = compareInitialOption,
            isFromItemCalculator = compareTriggeredFromItem,
            onDismiss = { showShelfComparator = false },
            onApplyWinnerToItem = { winner ->
                pendingCompareApply = winner
                showShelfComparator = false
            },
            onAddWinnerToList = { name, winner ->
                viewModel.addOrUpdateNewItem(
                    name = name,
                    category = ShoppingEngine.inferCategory(name),
                    quantity = 1.0,
                    unit = "un",
                    unitPrice = winner.price,
                    priceMode = PriceMode.PER_UNIT,
                    packageSize = winner.amount,
                    packageUnit = winner.unit.ifBlank { "un" }
                )
                showShelfComparator = false
                viewModel.selectTab(ShoppingTab.CART)
            }
        )
    }

    // Editor de detalhes do item (Nome, Corredor, Observação, Excluir)
    val liveDetailsItem = remember(detailsItemId, state.items) {
        detailsItemId?.let { id -> state.items.firstOrNull { it.id == id } }
    }
    if (liveDetailsItem != null) {
        ItemDetailsEditorDialog(
            item = liveDetailsItem,
            onDismiss = { detailsItemId = null },
            onSave = { name, category, notes ->
                viewModel.updateItemDetails(liveDetailsItem, name, category, notes)
                detailsItemId = null
            },
            onDelete = {
                viewModel.deleteItem(liveDetailsItem)
                detailsItemId = null
                if (editingItemId == liveDetailsItem.id) editingItemId = null
            }
        )
    }

    if (showListForm) {
        ShoppingListFormDialog(
            editingList = editingList,
            isSubmitting = state.isSubmitting,
            onDismiss = { showListForm = false },
            onSave = { title, budget ->
                if (editingList == null) {
                    viewModel.createList(title, budget) { showListForm = false }
                } else {
                    viewModel.updateActiveListMeta(title, budget) { showListForm = false }
                }
            }
        )
    }

    if (showShareDialog) {
        ShareAndJoinDialog(
            activeList = state.activeList,
            isSubmitting = state.isSubmitting,
            onDismiss = { showShareDialog = false },
            onJoinByCode = { code ->
                viewModel.joinListByCode(code) { showShareDialog = false }
            }
        )
    }

    if (showFinishDialog && state.activeList != null) {
        val activeList = state.activeList!!
        FinishTripDialog(
            listTitle = activeList.title,
            cartTotal = state.summary.cartTotal,
            pendingCount = state.summary.pendingCount,
            isSubmitting = state.isSubmitting,
            alreadyExportedToFinance = !activeList.exportedTransactionId.isNullOrBlank(),
            onDismiss = { showFinishDialog = false },
            onConfirm = { carryUnchecked, exportToFinance ->
                viewModel.finishShoppingTrip(
                    carryUncheckedToNewList = carryUnchecked,
                    exportToFinance = exportToFinance
                ) {
                    showFinishDialog = false
                }
            }
        )
    }

    if (showScanReceiptSheet) {
        ScanReceiptEntrySheet(
            isParsingReceipt = receiptState.isParsingReceipt,
            parsingStatusLabel = receiptState.parsingStatusLabel,
            onDismiss = { showScanReceiptSheet = false },
            onQrOrKeySubmit = { raw ->
                showScanReceiptSheet = false
                scope.launch {
                    delay(180)
                    viewModel.startSefazQrOrKeyFlow(raw)
                }
            },
            onImageBytesReady = { bytes, mime ->
                viewModel.parseReceiptImageBytes(bytes, mime) {
                    showScanReceiptSheet = false
                }
            },
            onPastedTextSubmit = { rawText ->
                viewModel.parsePastedReceiptText(rawText) {
                    showScanReceiptSheet = false
                }
            },
            onShowError = { msg -> viewModel.showToast(msg, isError = true) }
        )
    }

    receiptState.activeSefazUrl?.let { sefazUrl ->
        SefazRjWebViewDialog(
            url = sefazUrl,
            accessKey = receiptState.activeSefazAccessKey,
            onDismiss = viewModel::dismissSefazWebView,
            onExtracted = { payloadJson ->
                viewModel.onSefazDomExtracted(payloadJson)
            },
            onSwitchToPhotoAi = {
                viewModel.dismissSefazWebView()
                showScanReceiptSheet = true
            }
        )
    }

    receiptState.pendingAuditReport?.let { auditReport ->
        ReceiptAuditAndFinishDialog(
            report = auditReport,
            activeList = state.activeList,
            isSaving = receiptState.isSavingReceipt,
            onDismiss = viewModel::dismissPendingAudit,
            onConfirm = { updateCart, exportFinance, financeCat, closeList ->
                viewModel.confirmAndSaveReceipt(
                    alsoUpdateCartPrices = updateCart,
                    alsoExportToFinance = exportFinance,
                    financeCategory = financeCat,
                    alsoCloseActiveList = closeList
                )
            }
        )
    }

    if (showPriceHistoryDialog || receiptState.selectedInsightProductKey != null) {
        PriceHistoryAndMarketsDialog(
            insights = receiptState.priceInsights,
            initialProductKey = receiptState.selectedInsightProductKey,
            onDismiss = {
                showPriceHistoryDialog = false
                viewModel.closePriceHistory()
            }
        )
    }

    if (!aiBatchState.isLoading && aiBatchState.items.isNotEmpty()) {
        AiShoppingBatchDialog(
            batchState = aiBatchState,
            onToggleItem = viewModel::toggleAiShoppingItem,
            onCycleCategory = viewModel::cycleAiShoppingCategory,
            onDismiss = viewModel::dismissAiShoppingBatch,
            onConfirm = viewModel::confirmAiShoppingBatch
        )
    }

    listPendingDelete?.let { listToDelete ->
        AlertDialog(
            onDismissRequest = { listPendingDelete = null },
            containerColor = c.bgCard,
            title = { Text("Excluir lista?", color = c.textMain, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "Deseja excluir \"${listToDelete.title}\" e todos os seus itens?",
                    color = c.textMuted,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteList(listToDelete.id)
                        listPendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = c.danger, contentColor = Color.White)
                ) {
                    Text("Excluir", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { listPendingDelete = null }) {
                    Text("Cancelar", color = c.textMuted)
                }
            }
        )
    }
}

@Composable
private fun ShoppingTopHeader(
    state: ShoppingUiState,
    onSwitchToFinance: () -> Unit,
    onOpenComparator: () -> Unit,
    onOpenScanReceipt: () -> Unit,
    onToggleKeepScreenOn: () -> Unit,
    onToggleTheme: () -> Unit,
    onOpenShare: () -> Unit,
    onRefresh: () -> Unit
) {
    val c = ShopTheme.colors
    var utilDrawerOpen by remember { mutableStateOf(false) }
    val hasActiveUtility = state.keepScreenOn || state.onlinePartnerNames.isNotEmpty() || state.isLoading

    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    if (c.isDark) Color(0xFF0B1120).copy(alpha = 0.88f)
                    else Color.White.copy(alpha = 0.90f)
                )
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(Brush.linearGradient(listOf(c.accent, c.accentSecondary))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ShoppingCart,
                            contentDescription = null,
                            tint = c.onAccent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "F.S. Compras",
                                color = c.textMain,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 15.sp,
                                letterSpacing = 0.4.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (state.isDemoMode) {
                                Surface(
                                    color = c.accentSoft,
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text(
                                        text = "DEMO",
                                        color = c.accent,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        val (dotColor, statusText) = when (state.liveConnectionStatus) {
                            LiveSyncStatus.LIVE -> c.success to if (state.onlinePartnerNames.isNotEmpty()) {
                                "Ao vivo • ${state.onlinePartnerNames.joinToString(", ")}"
                            } else {
                                "Ao vivo"
                            }
                            LiveSyncStatus.POLLING -> c.accent to "Sync 5s"
                            LiveSyncStatus.DEMO -> c.partnerCyan to "Modo Demonstração"
                            LiveSyncStatus.OFFLINE -> c.danger to "Offline (cache local)"
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                            Text(
                                text = statusText,
                                color = c.textMuted,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // 3 controles limpos à direita: Nota, Kg/L e Gaveta ⋯
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .height(36.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(c.accentSoft)
                            .border(1.dp, c.accent.copy(alpha = 0.45f), RoundedCornerShape(11.dp))
                            .clickable(onClick = onOpenScanReceipt)
                            .padding(horizontal = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.QrCodeScanner,
                                contentDescription = "Ler Cupom Fiscal",
                                tint = c.accent,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Nota",
                                color = c.accent,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .height(36.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(c.bgElevated)
                            .border(1.dp, c.border, RoundedCornerShape(11.dp))
                            .clickable(onClick = onOpenComparator)
                            .padding(horizontal = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Scale,
                                contentDescription = "Comparador Kg/L",
                                tint = c.textMain,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Kg/L",
                                color = c.textMain,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                        }
                    }

                    Box {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (utilDrawerOpen) c.accentSoft else c.bgElevated)
                                .border(
                                    width = 1.dp,
                                    color = if (utilDrawerOpen) c.accent.copy(alpha = 0.6f) else c.border,
                                    shape = RoundedCornerShape(11.dp)
                                )
                                .clickable { utilDrawerOpen = !utilDrawerOpen },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreHoriz,
                                contentDescription = "Mais utilidades",
                                tint = if (utilDrawerOpen) c.accent else c.textMain,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        if (hasActiveUtility && !utilDrawerOpen) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 4.dp, end = 4.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (state.onlinePartnerNames.isNotEmpty()) c.partnerCyan else c.accent)
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = utilDrawerOpen) {
                Surface(
                    color = c.bgElevated,
                    border = BorderStroke(1.dp, c.border),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HeaderUtilityChip(
                            icon = Icons.Rounded.Lightbulb,
                            label = "Tela",
                            active = state.keepScreenOn,
                            activeTint = c.accent,
                            onClick = onToggleKeepScreenOn,
                            modifier = Modifier.weight(1f)
                        )
                        HeaderUtilityChip(
                            icon = if (state.isDarkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            label = "Tema",
                            active = false,
                            activeTint = c.accent,
                            onClick = onToggleTheme,
                            modifier = Modifier.weight(1f)
                        )
                        HeaderUtilityChip(
                            icon = Icons.Rounded.Group,
                            label = "Casal",
                            active = state.onlinePartnerNames.isNotEmpty(),
                            activeTint = c.partnerCyan,
                            onClick = onOpenShare,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(onClick = onRefresh)
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (state.isLoading) {
                                    CircularProgressIndicator(
                                        color = c.accent,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(14.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = "Atualizar",
                                        tint = c.textMuted,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                                Text(
                                    text = "Sync",
                                    color = if (state.isLoading) c.accent else c.textMuted,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // Linha 2 unificada: mesmo AppModeSwitcher largura total do módulo Finanças
            AppModeSwitcher(
                activeModule = AppModule.SHOPPING,
                shoppingPendingCount = state.summary.pendingCount,
                trackBg = c.bgInput,
                trackBorder = c.border,
                financeAccent = c.financeGreen,
                financeSoft = c.financeGreenSoft,
                shoppingAccent = c.accent,
                shoppingSoft = c.accentSoft,
                shoppingOnAccent = c.onAccent,
                textMuted = c.textMuted,
                onSelectFinance = onSwitchToFinance,
                onSelectShopping = {},
                modifier = Modifier.fillMaxWidth(),
                financeAccentSecondary = if (c.isDark) Color(0xFF22D3EE) else Color(0xFF0891B2),
                shoppingAccentSecondary = c.accentSecondary,
                financeOnAccent = c.onSuccess
            )
        }
        HorizontalDivider(color = c.border.copy(alpha = 0.55f), thickness = 1.dp)
    }
}

@Composable
private fun HeaderUtilityChip(
    icon: ImageVector,
    label: String,
    active: Boolean,
    activeTint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = ShopTheme.colors
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) activeTint.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) activeTint else c.textMuted,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = label,
                color = if (active) activeTint else c.textMuted,
                fontSize = 11.sp,
                fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ShoppingPhoneOneHandLayout(
    state: ShoppingUiState,
    receiptState: ReceiptFeatureState,
    quickInput: String,
    onQuickInputChange: (String) -> Unit,
    onSubmitQuickInput: () -> Unit,
    onVoiceClick: () -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onAddFromSearch: (String) -> Unit,
    onSelectTab: (ShoppingTab) -> Unit,
    onSelectList: (String) -> Unit,
    onCreateListClick: () -> Unit,
    onEditListClick: (ShoppingList) -> Unit,
    onRepeatList: (ShoppingList) -> Unit,
    onDeleteListRequest: (ShoppingList) -> Unit,
    onOpenShare: () -> Unit,
    onPinShortcut: () -> Unit,
    onSetFilter: (ShoppingFilter) -> Unit,
    onToggleItemCheck: (ShoppingItem) -> Unit,
    onToggleItemClaim: (ShoppingItem) -> Unit,
    onOpenPriceSheet: (ShoppingItem) -> Unit,
    onOpenDetailsEditor: (ShoppingItem) -> Unit,
    onOpenFinishTrip: () -> Unit,
    onCopyShareCode: (String) -> Unit,
    onOpenScanReceipt: () -> Unit,
    onSetXRayDays: (Int) -> Unit,
    onOpenPriceHistory: (String?) -> Unit,
    onDeleteReceipt: (String) -> Unit,
    onCreateReplenishmentList: (List<br.com.fsltda.financeiro.shopping.model.ReplenishmentSuggestion>) -> Unit,
    onMarkReceiptsSqlConfigured: () -> Unit
) {
    val c = ShopTheme.colors
    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when (state.activeTab) {
                ShoppingTab.LISTS -> {
                    ShoppingListsTabContent(
                        state = state,
                        onSelectList = onSelectList,
                        onCreateListClick = onCreateListClick,
                        onEditListClick = onEditListClick,
                        onRepeatList = onRepeatList,
                        onDeleteListRequest = onDeleteListRequest,
                        onOpenShare = onOpenShare,
                        onPinShortcut = onPinShortcut,
                        onCopyShareCode = onCopyShareCode
                    )
                }

                ShoppingTab.CART -> {
                    ShoppingCartPhoneTabContent(
                        state = state,
                        itemPriceHints = receiptState.itemPriceHints,
                        searchQuery = searchQuery,
                        onSearchQueryChange = onSearchQueryChange,
                        onAddFromSearch = onAddFromSearch,
                        onSwitchToLists = { onSelectTab(ShoppingTab.LISTS) },
                        onOpenShare = onOpenShare,
                        onSetFilter = onSetFilter,
                        onToggleItemCheck = onToggleItemCheck,
                        onToggleItemClaim = onToggleItemClaim,
                        onOpenPriceSheet = onOpenPriceSheet,
                        onOpenDetailsEditor = onOpenDetailsEditor,
                        onOpenFinishTrip = onOpenFinishTrip
                    )
                }

                ShoppingTab.SUMMARY -> {
                    ShoppingSummaryTabContent(
                        state = state,
                        receiptState = receiptState,
                        onOpenFinishTrip = onOpenFinishTrip,
                        onOpenShare = onOpenShare,
                        onOpenScanReceipt = onOpenScanReceipt,
                        onSetXRayDays = onSetXRayDays,
                        onOpenPriceHistory = onOpenPriceHistory,
                        onDeleteReceipt = onDeleteReceipt,
                        onCreateReplenishmentList = onCreateReplenishmentList,
                        onMarkReceiptsSqlConfigured = onMarkReceiptsSqlConfigured
                    )
                }
            }
        }

        // Deck fosco unificado na base (1-mão): barra rápida 1B + Dock 3 abas
        Surface(
            color = if (c.isDark) Color(0xFF0B1120).copy(alpha = 0.92f) else Color.White.copy(alpha = 0.94f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(color = c.border.copy(alpha = 0.6f), thickness = 1.dp)
                if (state.activeTab == ShoppingTab.CART) {
                    QuickAddItemBar(
                        value = quickInput,
                        onValueChange = onQuickInputChange,
                        onSubmit = onSubmitQuickInput,
                        onVoiceClick = onVoiceClick,
                        embeddedInDeck = true
                    )
                }
                ShoppingBottomDock(
                    activeTab = state.activeTab,
                    listsCount = state.lists.size,
                    pendingCount = state.summary.pendingCount,
                    onSelectTab = onSelectTab,
                    embeddedInDeck = true
                )
            }
        }
    }
}

@Composable
private fun ShoppingTabletMasterDetailLayout(
    state: ShoppingUiState,
    receiptState: ReceiptFeatureState,
    quickInput: String,
    onQuickInputChange: (String) -> Unit,
    onSubmitQuickInput: () -> Unit,
    onVoiceClick: () -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onAddFromSearch: (String) -> Unit,
    onSelectList: (String) -> Unit,
    onCreateListClick: () -> Unit,
    onEditListClick: (ShoppingList) -> Unit,
    onRepeatList: (ShoppingList) -> Unit,
    onDeleteListRequest: (ShoppingList) -> Unit,
    onOpenShare: () -> Unit,
    onPinShortcut: () -> Unit,
    onSetFilter: (ShoppingFilter) -> Unit,
    onToggleItemCheck: (ShoppingItem) -> Unit,
    onToggleItemClaim: (ShoppingItem) -> Unit,
    onOpenPriceSheet: (ShoppingItem) -> Unit,
    onOpenDetailsEditor: (ShoppingItem) -> Unit,
    onOpenFinishTrip: () -> Unit,
    onCopyShareCode: (String) -> Unit,
    onOpenScanReceipt: () -> Unit,
    onSetXRayDays: (Int) -> Unit,
    onOpenPriceHistory: (String?) -> Unit,
    onDeleteReceipt: (String) -> Unit,
    onCreateReplenishmentList: (List<br.com.fsltda.financeiro.shopping.model.ReplenishmentSuggestion>) -> Unit,
    onMarkReceiptsSqlConfigured: () -> Unit
) {
    val c = ShopTheme.colors
    val context = LocalContext.current

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Painel Esquerdo: Lista Ativa, Contabilidade Interna, Notas Fiscais, Inteligência, Membros e Minhas Listas
        Column(
            modifier = Modifier
                .width(340.dp)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CartHudSummaryCard(
                activeList = state.activeList,
                summary = state.summary,
                onlinePartnerNames = state.onlinePartnerNames,
                onListHeaderClick = {},
                onOpenShare = onOpenShare,
                onOpenFinishTrip = onOpenFinishTrip
            )

            if (receiptState.needsReceiptsSqlSetup) {
                ReceiptsSqlSetupMiniCard(
                    sqlScript = receiptState.receiptsSetupSql,
                    onRetry = onMarkReceiptsSqlConfigured
                )
            }

            ReceiptsHubCard(
                receipts = receiptState.receipts,
                onOpenScanReceipt = onOpenScanReceipt,
                onDeleteReceipt = onDeleteReceipt
            )

            MemberBreakdownCard(
                summary = state.summary,
                currentUserId = state.currentUserId
            )

            Surface(
                color = c.bgCard,
                border = BorderStroke(1.dp, c.border),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Suas Listas", color = c.textMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        TextButton(onClick = onCreateListClick) {
                            Text("+ Nova", color = c.accent, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                        }
                    }

                    state.lists.forEach { list ->
                        val selected = list.id == state.activeList?.id
                        Surface(
                            onClick = { onSelectList(list.id) },
                            color = if (selected) c.accentSoft else c.bgElevated,
                            border = BorderStroke(1.dp, if (selected) c.accent else c.border),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = list.title,
                                        color = if (selected) c.accent else c.textMain,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (list.status == "completed") {
                                            "Concluída • ${FinanceEngine.formatCurrency(list.finalTotal ?: 0.0)}"
                                        } else {
                                            "Código: ${list.shareCode}"
                                        },
                                        color = c.textMuted,
                                        fontSize = 10.5.sp
                                    )
                                }
                                Row {
                                    if (list.shareCode.isNotBlank()) {
                                        IconButton(
                                            onClick = {
                                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                cm.setPrimaryClip(ClipData.newPlainText("Código F.S. Compras", list.shareCode))
                                                onCopyShareCode(list.shareCode)
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(Icons.Rounded.ContentCopy, "Copiar código", tint = c.textMuted, modifier = Modifier.size(14.dp))
                                        }
                                    }
                                    IconButton(onClick = { onEditListClick(list) }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Rounded.Edit, null, tint = c.textMuted, modifier = Modifier.size(15.dp))
                                    }
                                    IconButton(onClick = { onRepeatList(list) }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Rounded.Repeat, null, tint = c.textMuted, modifier = Modifier.size(15.dp))
                                    }
                                }
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onPinShortcut,
                            border = BorderStroke(1.dp, c.border),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Atalho Home", color = c.textMain, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (state.activeList != null && state.activeList?.status == "active") {
                            Button(
                                onClick = onOpenFinishTrip,
                                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Encerrar ✓", fontWeight = FontWeight.Bold, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            if (state.activeList != null && state.summary.byCategory.isNotEmpty()) {
                CategoryBreakdownCard(summary = state.summary)
            }

            CorridorXRayCard(
                xRay = receiptState.corridorXRay,
                selectedDays = receiptState.corridorXRayDays,
                onSelectDays = onSetXRayDays
            )

            PriceHistorySummaryCard(
                insights = receiptState.priceInsights,
                onOpenPriceHistory = onOpenPriceHistory
            )

            if (receiptState.replenishmentSuggestions.isNotEmpty()) {
                SmartReplenishmentCard(
                    suggestions = receiptState.replenishmentSuggestions,
                    onCreateList = onCreateReplenishmentList
                )
            }
        }

        // Painel Direito: Corredores em Grade 2 Colunas + Barra Rápida
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChipsRow(
                    activeFilter = state.filter,
                    summary = state.summary,
                    onSetFilter = onSetFilter,
                    modifier = Modifier.weight(1f)
                )
                state.activeList?.let { active ->
                    IconButton(onClick = { onDeleteListRequest(active) }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Excluir lista", tint = c.textMuted)
                    }
                }
            }

            val filteredItems = remember(state.items, searchQuery) {
                ShoppingEngine.filterItemsByQuery(state.items, searchQuery)
            }
            val groupedCorridors = remember(filteredItems, state.filter) {
                buildCorridorSections(filteredItems, state.filter)
            }
            val visibleMatchCount = remember(groupedCorridors) {
                groupedCorridors.sumOf { it.items.size }
            }

            if (state.activeList != null) {
                CartSearchBar(
                    query = searchQuery,
                    onQueryChange = onSearchQueryChange,
                    matchCount = visibleMatchCount,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                )
            }

            if (groupedCorridors.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyShoppingCartCard(
                        hasActiveList = state.activeList != null,
                        filter = state.filter,
                        searchQuery = searchQuery,
                        onClearSearch = { onSearchQueryChange("") },
                        onAddSearchedItem = if (state.activeList != null) onAddFromSearch else null,
                        onCreateList = onCreateListClick
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 12.dp)
                ) {
                    groupedCorridors.forEach { section ->
                        item(
                            key = "hdr_${section.key}",
                            span = { GridItemSpan(2) }
                        ) {
                            CorridorSectionHeader(section = section)
                        }
                        gridItems(
                            items = section.items,
                            key = { it.id }
                        ) { item ->
                            ShoppingItemCard(
                                item = item,
                                currentUserId = state.currentUserId,
                                priceHint = receiptState.itemPriceHints[item.id],
                                onToggleCheck = { onToggleItemCheck(item) },
                                onToggleClaim = { onToggleItemClaim(item) },
                                onOpenPrice = { onOpenPriceSheet(item) },
                                onOpenDetails = { onOpenDetailsEditor(item) }
                            )
                        }
                    }
                }
            }

            QuickAddItemBar(
                value = quickInput,
                onValueChange = onQuickInputChange,
                onSubmit = onSubmitQuickInput,
                onVoiceClick = onVoiceClick
            )
        }
    }
}

@Composable
private fun ShoppingCartPhoneTabContent(
    state: ShoppingUiState,
    itemPriceHints: Map<String, br.com.fsltda.financeiro.shopping.model.ItemPriceHint> = emptyMap(),
    searchQuery: String = "",
    onSearchQueryChange: (String) -> Unit = {},
    onAddFromSearch: (String) -> Unit = {},
    onSwitchToLists: () -> Unit,
    onOpenShare: () -> Unit,
    onSetFilter: (ShoppingFilter) -> Unit,
    onToggleItemCheck: (ShoppingItem) -> Unit,
    onToggleItemClaim: (ShoppingItem) -> Unit,
    onOpenPriceSheet: (ShoppingItem) -> Unit,
    onOpenDetailsEditor: (ShoppingItem) -> Unit,
    onOpenFinishTrip: () -> Unit
) {
    val c = ShopTheme.colors
    val filteredItems = remember(state.items, searchQuery) {
        ShoppingEngine.filterItemsByQuery(state.items, searchQuery)
    }
    val groupedCorridors = remember(filteredItems, state.filter) {
        buildCorridorSections(filteredItems, state.filter)
    }
    val visibleMatchCount = remember(groupedCorridors) {
        groupedCorridors.sumOf { it.items.size }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "hud_summary") {
            CartHudSummaryCard(
                activeList = state.activeList,
                summary = state.summary,
                onlinePartnerNames = state.onlinePartnerNames,
                onListHeaderClick = onSwitchToLists,
                onOpenShare = onOpenShare,
                onOpenFinishTrip = onOpenFinishTrip
            )
        }

        if (state.activeList != null) {
            item(key = "cart_search_bar") {
                CartSearchBar(
                    query = searchQuery,
                    onQueryChange = onSearchQueryChange,
                    matchCount = visibleMatchCount,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        item(key = "filters_row") {
            FilterChipsRow(
                activeFilter = state.filter,
                summary = state.summary,
                onSetFilter = onSetFilter,
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (groupedCorridors.isEmpty()) {
            item(key = "empty_cart") {
                EmptyShoppingCartCard(
                    hasActiveList = state.activeList != null,
                    filter = state.filter,
                    searchQuery = searchQuery,
                    onClearSearch = { onSearchQueryChange("") },
                    onAddSearchedItem = if (state.activeList != null) onAddFromSearch else null,
                    onCreateList = onSwitchToLists
                )
            }
        } else {
            groupedCorridors.forEach { section ->
                item(key = "hdr_${section.key}") {
                    CorridorSectionHeader(section = section)
                }
                items(
                    items = section.items,
                    key = { it.id }
                ) { item ->
                    ShoppingItemCard(
                        item = item,
                        currentUserId = state.currentUserId,
                        priceHint = itemPriceHints[item.id],
                        onToggleCheck = { onToggleItemCheck(item) },
                        onToggleClaim = { onToggleItemClaim(item) },
                        onOpenPrice = { onOpenPriceSheet(item) },
                        onOpenDetails = { onOpenDetailsEditor(item) }
                    )
                }
            }
        }
    }
}

@Composable
private fun CartHudSummaryCard(
    activeList: ShoppingList?,
    summary: ShoppingSummary,
    onlinePartnerNames: List<String>,
    onListHeaderClick: () -> Unit,
    onOpenShare: () -> Unit,
    onOpenFinishTrip: (() -> Unit)? = null
) {
    val c = ShopTheme.colors
    val cardBorderBrush = if (c.isDark) {
        Brush.linearGradient(
            colors = listOf(
                c.accent.copy(alpha = 0.36f),
                c.accentSecondary.copy(alpha = 0.28f),
                c.border.copy(alpha = 0.55f)
            )
        )
    } else {
        Brush.linearGradient(colors = listOf(Color(0xFFBFDBFE), Color(0xFFC7D2FE)))
    }
    val heroBrush = Brush.linearGradient(
        colors = if (c.isDark) {
            listOf(
                Color(0xFF1E3A8A).copy(alpha = 0.52f),
                Color(0xFF312E81).copy(alpha = 0.42f)
            )
        } else {
            listOf(
                Color(0xFFDBEAFE),
                Color(0xFFEEF2FF)
            )
        }
    )

    Surface(
        color = Color.Transparent,
        border = BorderStroke(1.dp, cardBorderBrush),
        shape = RoundedCornerShape(22.dp),
        shadowElevation = if (c.isDark) 8.dp else 3.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(heroBrush)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onListHeaderClick)
                        .padding(vertical = 2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = activeList?.title ?: "Nenhuma lista ativa",
                            color = c.textMain,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = c.textMuted,
                            modifier = Modifier.size(16.dp)
                        )
                        if (activeList?.status == "completed") {
                            Surface(color = c.successSoft, shape = RoundedCornerShape(6.dp)) {
                                Text(
                                    text = "Concluída",
                                    color = c.success,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = if (onlinePartnerNames.isNotEmpty()) {
                            "● ${onlinePartnerNames.joinToString(", ")} comprando junto • ${summary.checkedCount}/${summary.totalItems}"
                        } else if (activeList != null) {
                            "Toque para trocar de lista • ${summary.checkedCount}/${summary.totalItems} no carrinho"
                        } else {
                            "Crie uma lista ou entre com código do casal"
                        },
                        color = if (onlinePartnerNames.isNotEmpty()) c.partnerCyan else c.textMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (activeList != null && activeList.shareCode.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .height(30.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(c.accentSoft)
                            .border(1.dp, c.accent.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                            .clickable(onClick = onOpenShare)
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = null,
                                tint = c.accent,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = activeList.shareCode,
                                color = c.accent,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "NO CARRINHO",
                        color = c.textMuted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = FinanceEngine.formatCurrency(summary.cartTotal),
                        color = c.textMain,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 26.sp,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (summary.checkedCount > 0 && activeList?.status == "active" && onOpenFinishTrip != null) {
                        Box(
                            modifier = Modifier
                                .height(30.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(c.financeGreenSoft)
                                .border(1.dp, c.financeGreen.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                                .clickable(onClick = onOpenFinishTrip)
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Encerrar ✓",
                                color = c.financeGreen,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 11.5.sp,
                                maxLines = 1
                            )
                        }
                    }

                    if (summary.budgetLimit != null && summary.budgetRemaining != null) {
                        val remColor = when (summary.budgetStatus) {
                            ShoppingBudgetStatus.OVER -> c.danger
                            ShoppingBudgetStatus.WARNING -> Color(0xFFFBBF24)
                            else -> c.success
                        }
                        Text(
                            text = if (summary.budgetRemaining >= 0) "Sobra: ${FinanceEngine.formatCurrency(summary.budgetRemaining)}" else "Acima: ${FinanceEngine.formatCurrency(kotlin.math.abs(summary.budgetRemaining))}",
                            color = remColor,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 11.5.sp,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            text = if (summary.remainingEstimatedTotal > 0) {
                                "Faltam ${summary.pendingCount} • Proj. ${FinanceEngine.formatCurrency(summary.projectedTotal)}"
                            } else {
                                "Faltam ${summary.pendingCount} itens"
                            },
                            color = c.textMuted,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (summary.budgetLimit != null) {
                val progress = (summary.budgetUsagePercent / 100f).coerceIn(0f, 1f)
                val barBrush = when (summary.budgetStatus) {
                    ShoppingBudgetStatus.OVER -> Brush.horizontalGradient(listOf(c.danger, c.danger))
                    ShoppingBudgetStatus.WARNING -> Brush.horizontalGradient(listOf(Color(0xFFFBBF24), Color(0xFFF59E0B)))
                    else -> Brush.horizontalGradient(listOf(c.accent, c.accentSecondary))
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(c.bgInput)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(999.dp))
                                .background(barBrush)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${summary.budgetUsagePercent}% da meta (${FinanceEngine.formatCurrency(summary.budgetLimit)})",
                            color = c.textMuted,
                            fontSize = 10.5.sp,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Faltam ${summary.pendingCount}",
                            color = c.textMuted,
                            fontSize = 10.5.sp,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                            maxLines = 1
                        )
                    }
                }
            }

            if (summary.missingPriceInCartCount > 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.accentSoft)
                        .border(1.dp, c.accent.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "⚠ ${summary.missingPriceInCartCount} item(ns) no carrinho sem preço informado (toque em + Preço)",
                        color = c.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterChipsRow(
    activeFilter: ShoppingFilter,
    summary: ShoppingSummary,
    onSetFilter: (ShoppingFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = ShopTheme.colors
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ShoppingFilter.entries.forEach { filter ->
            val count = when (filter) {
                ShoppingFilter.ALL -> summary.totalItems
                ShoppingFilter.PENDING -> summary.pendingCount
                ShoppingFilter.CHECKED -> summary.checkedCount
            }
            val selected = activeFilter == filter
            Box(
                modifier = Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (selected) c.accentSoft else c.bgCard)
                    .border(1.dp, if (selected) c.accent else c.border, RoundedCornerShape(999.dp))
                    .clickable { onSetFilter(filter) }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "${filter.label} ($count)",
                    color = if (selected) c.accent else c.textMuted,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 12.sp,
                    maxLines = 1
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShoppingItemCard(
    item: ShoppingItem,
    currentUserId: String,
    priceHint: br.com.fsltda.financeiro.shopping.model.ItemPriceHint? = null,
    onToggleCheck: () -> Unit,
    onToggleClaim: () -> Unit,
    onOpenPrice: () -> Unit,
    onOpenDetails: () -> Unit
) {
    val c = ShopTheme.colors
    val subtotal = ShoppingEngine.computeItemSubtotal(item)
    val normTag = ShoppingEngine.computeItemNormalizedTag(item)
    val isClaimedBySomeone = !item.checked && !item.claimingBy.isNullOrBlank()
    val isClaimedByMe = isClaimedBySomeone && item.claimingBy == currentUserId
    val claimTint = if (isClaimedByMe) c.partnerCyan else c.partnerCoral

    val stripeColor = when {
        item.checked -> c.success
        isClaimedBySomeone -> claimTint
        else -> c.accent
    }
    val cardBorder = when {
        item.checked -> c.success.copy(alpha = 0.28f)
        isClaimedBySomeone -> claimTint.copy(alpha = 0.55f)
        else -> c.border
    }

    Surface(
        color = if (item.checked) {
            c.bgCard.copy(alpha = if (c.isDark) 0.62f else 0.78f)
        } else {
            c.bgCard.copy(alpha = if (c.isDark) 0.86f else 0.94f)
        },
        border = BorderStroke(1.dp, cardBorder),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (item.checked) 0.78f else 1f)
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = onOpenPrice,
                onLongClick = onOpenDetails
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            Box(
                modifier = Modifier
                    .width(3.5.dp)
                    .fillMaxHeight()
                    .background(stripeColor)
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Alvo de toque amplo (40dp) envolvendo o círculo visual (28dp)
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onToggleCheck),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(if (item.checked) c.success else c.bgElevated)
                            .border(
                                width = 1.5.dp,
                                color = if (item.checked) c.success else c.border,
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (item.checked) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Desmarcar item",
                                tint = c.onSuccess,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = item.name,
                        color = if (item.checked) c.textMuted else c.textMain,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        textDecoration = if (item.checked) TextDecoration.LineThrough else TextDecoration.None,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            color = c.bgElevated,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = ShoppingEngine.formatQuantity(item.quantity, item.unit),
                                color = c.textMain,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }

                        if (normTag != null) {
                            Surface(
                                color = c.financeGreenSoft,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = normTag.formattedTag,
                                    color = c.financeGreen,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }

                        if (priceHint != null) {
                            val hintBg = when {
                                priceHint.isHigherThanHistory -> c.dangerSoft
                                priceHint.isLowerThanHistory -> c.successSoft
                                else -> c.bgElevated
                            }
                            val hintFg = when {
                                priceHint.isHigherThanHistory -> c.danger
                                priceHint.isLowerThanHistory -> c.success
                                else -> c.textMuted
                            }
                            Surface(
                                color = hintBg,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = priceHint.text,
                                    color = hintFg,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }

                        if (item.checked && !item.checkedByName.isNullOrBlank()) {
                            Text(
                                text = "✓ ${item.checkedByName}",
                                color = c.success,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    if (!item.notes.isNullOrBlank()) {
                        Text(
                            text = item.notes,
                            color = c.textMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (subtotal > 0.0) c.bgElevated else c.accentSoft)
                            .border(
                                width = 1.dp,
                                color = if (subtotal > 0.0) c.border else c.accent.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable(onClick = onOpenPrice)
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = if (subtotal > 0.0) FinanceEngine.formatCurrency(subtotal) else "+ Preço",
                                color = if (subtotal > 0.0) c.textMain else c.accent,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 12.5.sp,
                                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                                maxLines = 1
                            )
                            val effQty = ShoppingEngine.effectiveBillingQuantity(item.quantity, item.unit)
                            if (subtotal > 0.0 && PriceMode.fromStorage(item.priceMode) == PriceMode.PER_UNIT && abs(effQty - 1.0) > 0.001) {
                                Text(
                                    text = "${FinanceEngine.formatCurrency(item.unitPrice)}/${ShoppingEngine.pricingUnitLabel(item.unit)}",
                                    color = c.textMuted,
                                    fontSize = 9.5.sp,
                                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    if (!item.checked) {
                        if (isClaimedBySomeone) {
                            Box(
                                modifier = Modifier
                                    .height(24.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(claimTint.copy(alpha = 0.16f))
                                    .border(1.dp, claimTint.copy(alpha = 0.65f), RoundedCornerShape(999.dp))
                                    .clickable(onClick = onToggleClaim)
                                    .padding(horizontal = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (isClaimedByMe) "● Você" else "● ${item.claimingByName?.substringBefore(" ") ?: "Parceiro"}",
                                    color = claimTint,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(c.bgElevated)
                                    .border(1.dp, c.border, CircleShape)
                                    .clickable(onClick = onToggleClaim),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PersonOutline,
                                    contentDescription = "Marcar que estou pegando",
                                    tint = c.textMuted,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CorridorSectionHeader(section: CorridorSection) {
    val c = ShopTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = section.title,
            color = if (section.isCheckedBucket) c.success else c.textMuted,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 12.sp
        )
        Text(
            text = "${section.items.size} ${if (section.items.size == 1) "item" else "itens"}",
            color = c.textMuted,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun CartSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    matchCount: Int,
    modifier: Modifier = Modifier
) {
    val c = ShopTheme.colors
    val keyboard = LocalSoftwareKeyboardController.current
    val hasQuery = query.isNotBlank()

    Surface(
        color = if (c.isDark) c.bgCard.copy(alpha = 0.88f) else c.bgCard,
        border = BorderStroke(
            width = 1.dp,
            color = if (hasQuery) c.accent.copy(alpha = 0.6f) else c.border
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.height(44.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = "Pesquisar item",
                tint = if (hasQuery) c.accent else c.textMuted,
                modifier = Modifier.size(18.dp)
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = "Pesquisar item ou corredor...",
                        color = c.textMuted.copy(alpha = 0.78f),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = c.textMain,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    cursorBrush = SolidColor(c.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (hasQuery) {
                Surface(
                    color = if (matchCount > 0) c.accentSoft else c.dangerSoft,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = "$matchCount",
                        color = if (matchCount > 0) c.accent else c.danger,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(c.bgElevated)
                        .clickable { onQueryChange("") },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Limpar pesquisa",
                        tint = c.textMuted,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyShoppingCartCard(
    hasActiveList: Boolean,
    filter: ShoppingFilter,
    searchQuery: String = "",
    onClearSearch: () -> Unit = {},
    onAddSearchedItem: ((String) -> Unit)? = null,
    onCreateList: () -> Unit
) {
    val c = ShopTheme.colors
    val trimmedQuery = searchQuery.trim()
    val isSearching = hasActiveList && trimmedQuery.isNotEmpty()

    Surface(
        color = c.bgCard,
        border = BorderStroke(1.dp, c.border),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp)
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(text = when {
                isSearching -> "🔎"
                !hasActiveList -> "🛒"
                else -> "✨"
            }, fontSize = 28.sp)
            Text(
                text = when {
                    !hasActiveList -> "Nenhuma lista selecionada"
                    isSearching -> "Nenhum item encontrado para \"$trimmedQuery\""
                    filter == ShoppingFilter.CHECKED -> "Nenhum item no carrinho ainda"
                    filter == ShoppingFilter.PENDING -> "Tudo já foi colocado no carrinho!"
                    else -> "Lista pronta para começar"
                },
                color = c.textMain,
                fontWeight = FontWeight.Bold,
                fontSize = 14.5.sp,
                textAlign = TextAlign.Center
            )
            Text(
                text = when {
                    !hasActiveList -> "Crie uma nova lista ou entre com o código compartilhado."
                    isSearching -> "Tente outro termo, limpe a busca ou adicione \"$trimmedQuery\" direto na lista."
                    else -> "Digite ou fale na barra abaixo (ex.: \"Patinho 800g 44,90\") ou use Kg/L no topo para comparar marcas."
                },
                color = c.textMuted,
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            )
            if (isSearching) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onClearSearch,
                        border = BorderStroke(1.dp, c.border),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Limpar busca", color = c.textMain, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    }
                    if (onAddSearchedItem != null) {
                        Button(
                            onClick = { onAddSearchedItem(trimmedQuery) },
                            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("+ Adicionar", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            } else if (!hasActiveList) {
                Button(
                    onClick = onCreateList,
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Ver ou Criar Lista", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun QuickAddItemBar(
    value: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onVoiceClick: () -> Unit,
    embeddedInDeck: Boolean = false
) {
    val c = ShopTheme.colors
    val hasText = value.isNotBlank()

    val barContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (embeddedInDeck) 12.dp else 10.dp,
                    vertical = if (embeddedInDeck) 6.dp else 7.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                placeholder = {
                    Text(
                        text = "Digite, cole ou fale itens...",
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                singleLine = false,
                maxLines = 3,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSubmit() }),
                shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = c.bgInput,
                    unfocusedContainerColor = c.bgInput,
                    focusedBorderColor = c.accent,
                    unfocusedBorderColor = c.border,
                    cursorColor = c.accent
                ),
                modifier = Modifier.weight(1f)
            )

            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .then(
                        if (hasText) {
                            Modifier.background(Brush.linearGradient(listOf(c.accent, c.accentSecondary)))
                        } else {
                            Modifier
                                .background(c.bgElevated)
                                .border(1.dp, c.border, CircleShape)
                        }
                    )
                    .clickable(onClick = { if (hasText) onSubmit() else onVoiceClick() }),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = hasText,
                    transitionSpec = {
                        (fadeIn() + scaleIn(initialScale = 0.8f)) togetherWith
                            (fadeOut() + scaleOut(targetScale = 0.8f))
                    },
                    label = "quick_action_icon"
                ) { showSend ->
                    if (showSend) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "Enviar item ou lista",
                            tint = c.onAccent,
                            modifier = Modifier.size(20.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = "Adicionar por voz",
                            tint = c.accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }

    if (embeddedInDeck) {
        barContent()
    } else {
        Surface(
            color = if (c.isDark) c.bgCard.copy(alpha = 0.86f) else c.bgCard.copy(alpha = 0.94f),
            border = BorderStroke(1.dp, c.border),
            shape = RoundedCornerShape(20.dp),
            shadowElevation = if (c.isDark) 6.dp else 2.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp)
        ) {
            barContent()
        }
    }
}

@Composable
private fun ShoppingBottomDock(
    activeTab: ShoppingTab,
    listsCount: Int,
    pendingCount: Int,
    onSelectTab: (ShoppingTab) -> Unit,
    embeddedInDeck: Boolean = false
) {
    val c = ShopTheme.colors
    val rowContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (embeddedInDeck) 10.dp else 6.dp,
                    vertical = if (embeddedInDeck) 5.dp else 6.dp
                ),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            DockTabButton(
                label = if (listsCount > 0) "Listas ($listsCount)" else "Listas",
                icon = Icons.AutoMirrored.Rounded.FormatListBulleted,
                selected = activeTab == ShoppingTab.LISTS,
                onClick = { onSelectTab(ShoppingTab.LISTS) },
                modifier = Modifier.weight(1f)
            )
            DockTabButton(
                label = if (pendingCount > 0) "Carrinho ($pendingCount)" else "Carrinho",
                icon = Icons.Rounded.ShoppingCart,
                selected = activeTab == ShoppingTab.CART,
                onClick = { onSelectTab(ShoppingTab.CART) },
                modifier = Modifier.weight(1f)
            )
            DockTabButton(
                label = "Resumo",
                icon = Icons.Rounded.PieChart,
                selected = activeTab == ShoppingTab.SUMMARY,
                onClick = { onSelectTab(ShoppingTab.SUMMARY) },
                modifier = Modifier.weight(1f)
            )
        }
    }

    if (embeddedInDeck) {
        rowContent()
    } else {
        val dockBorder = Brush.verticalGradient(
            colors = listOf(
                c.accent.copy(alpha = if (c.isDark) 0.34f else 0.24f),
                c.border
            )
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                color = if (c.isDark) Color(0xFF0B1120).copy(alpha = 0.90f) else Color.White.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, dockBorder),
                shape = RoundedCornerShape(28.dp),
                shadowElevation = if (c.isDark) 14.dp else 6.dp,
                modifier = Modifier
                    .widthIn(max = 500.dp)
                    .fillMaxWidth()
            ) {
                rowContent()
            }
        }
    }
}

@Composable
private fun DockTabButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = ShopTheme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(if (selected) c.accentSoft else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) c.accent else c.textMuted,
            modifier = Modifier.size(21.dp)
        )
        Text(
            text = label,
            color = if (selected) c.accent else c.textMuted,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontSize = 10.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ShoppingListsTabContent(
    state: ShoppingUiState,
    onSelectList: (String) -> Unit,
    onCreateListClick: () -> Unit,
    onEditListClick: (ShoppingList) -> Unit,
    onRepeatList: (ShoppingList) -> Unit,
    onDeleteListRequest: (ShoppingList) -> Unit,
    onOpenShare: () -> Unit,
    onPinShortcut: () -> Unit,
    onCopyShareCode: (String) -> Unit
) {
    val c = ShopTheme.colors
    val context = LocalContext.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "couple_sync_card") {
            Surface(
                color = c.bgCard,
                border = BorderStroke(1.dp, c.accent.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Casal Sincronizado", color = c.accent, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                    Text(
                        text = "Suas finanças ficam 100% separadas, mas a lista de compras sincroniza em tempo real entre Android, Tablet e iPhone / Web.",
                        color = c.textMuted,
                        fontSize = 12.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onOpenShare,
                            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Share, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Convidar / Código",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onPinShortcut,
                            border = BorderStroke(1.dp, c.border),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.AddToHomeScreen, null, tint = c.textMain, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "Ícone Home",
                                color = c.textMain,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        item(key = "lists_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Minhas Listas", color = c.textMain, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                Button(
                    onClick = onCreateListClick,
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Nova Lista", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                }
            }
        }

        items(state.lists, key = { it.id }) { list ->
            val isActive = list.id == state.activeList?.id
            Surface(
                onClick = { onSelectList(list.id) },
                color = if (isActive) c.accentSoft else c.bgCard,
                border = BorderStroke(1.dp, if (isActive) c.accent else c.border),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = list.title,
                                    color = if (isActive) c.accent else c.textMain,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (isActive) {
                                    Surface(
                                        color = c.accent.copy(alpha = 0.18f),
                                        border = BorderStroke(1.dp, c.accent.copy(alpha = 0.5f)),
                                        shape = RoundedCornerShape(999.dp)
                                    ) {
                                        Text(
                                            text = "Ativa",
                                            color = c.accent,
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = if (list.status == "completed") {
                                    "Concluída • Total final ${FinanceEngine.formatCurrency(list.finalTotal ?: 0.0)}"
                                } else {
                                    val metaStr = list.budgetLimit?.let { " • Meta ${FinanceEngine.formatCurrency(it)}" }.orEmpty()
                                    "Código ${list.shareCode}$metaStr"
                                },
                                color = c.textMuted,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (list.shareCode.isNotBlank()) {
                            IconButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Código F.S. Compras", list.shareCode))
                                    onCopyShareCode(list.shareCode)
                                }
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copiar código", tint = c.textMuted, modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onSelectList(list.id) },
                            border = BorderStroke(1.dp, c.border),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("Abrir", color = c.textMain, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { onRepeatList(list) },
                            border = BorderStroke(1.dp, c.border),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("Repetir", color = c.textMain, fontSize = 11.5.sp, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { onEditListClick(list) },
                            border = BorderStroke(1.dp, c.border),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("Editar", color = c.textMain, fontSize = 11.5.sp, maxLines = 1)
                        }
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { onDeleteListRequest(list) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Excluir lista", tint = c.danger, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShoppingSummaryTabContent(
    state: ShoppingUiState,
    receiptState: ReceiptFeatureState,
    onOpenFinishTrip: () -> Unit,
    onOpenShare: () -> Unit,
    onOpenScanReceipt: () -> Unit,
    onSetXRayDays: (Int) -> Unit,
    onOpenPriceHistory: (String?) -> Unit,
    onDeleteReceipt: (String) -> Unit,
    onCreateReplenishmentList: (List<br.com.fsltda.financeiro.shopping.model.ReplenishmentSuggestion>) -> Unit,
    onMarkReceiptsSqlConfigured: () -> Unit
) {
    val c = ShopTheme.colors
    val summary = state.summary

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (receiptState.needsReceiptsSqlSetup) {
            item(key = "receipts_sql_setup") {
                ReceiptsSqlSetupMiniCard(
                    sqlScript = receiptState.receiptsSetupSql,
                    onRetry = onMarkReceiptsSqlConfigured
                )
            }
        }

        item(key = "receipts_hub_card") {
            ReceiptsHubCard(
                receipts = receiptState.receipts,
                onOpenScanReceipt = onOpenScanReceipt,
                onDeleteReceipt = onDeleteReceipt
            )
        }

        item(key = "totals_card") {
            Surface(
                color = c.bgCard,
                border = BorderStroke(1.dp, c.border),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = state.activeList?.title ?: "Resumo da Compra",
                        color = c.textMain,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        SummaryStatBox("No Carrinho", FinanceEngine.formatCurrency(summary.cartTotal), c.accent, Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        SummaryStatBox("Projeção Total", FinanceEngine.formatCurrency(summary.projectedTotal), c.textMain, Modifier.weight(1f))
                    }
                    if (summary.budgetLimit != null && summary.budgetRemaining != null) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            SummaryStatBox("Meta Definida", FinanceEngine.formatCurrency(summary.budgetLimit), c.textMuted, Modifier.weight(1f))
                            Spacer(Modifier.width(8.dp))
                            val remColor = if (summary.budgetRemaining < 0) c.danger else c.success
                            SummaryStatBox(
                                if (summary.budgetRemaining < 0) "Excedeu" else "Restante",
                                FinanceEngine.formatCurrency(kotlin.math.abs(summary.budgetRemaining)),
                                remColor,
                                Modifier.weight(1f)
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onOpenShare,
                            border = BorderStroke(1.dp, c.border),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Convidar Casal", color = c.textMain, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (state.activeList?.status == "active") {
                            Button(
                                onClick = onOpenFinishTrip,
                                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Encerrar Compra ✓", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }

        item(key = "corridor_xray_card") {
            CorridorXRayCard(
                xRay = receiptState.corridorXRay,
                selectedDays = receiptState.corridorXRayDays,
                onSelectDays = onSetXRayDays
            )
        }

        item(key = "price_history_card") {
            PriceHistorySummaryCard(
                insights = receiptState.priceInsights,
                onOpenPriceHistory = onOpenPriceHistory
            )
        }

        if (receiptState.replenishmentSuggestions.isNotEmpty()) {
            item(key = "smart_replenishment_card") {
                SmartReplenishmentCard(
                    suggestions = receiptState.replenishmentSuggestions,
                    onCreateList = onCreateReplenishmentList
                )
            }
        }

        if (summary.byMember.isNotEmpty()) {
            item(key = "member_breakdown") {
                MemberBreakdownCard(summary = summary, currentUserId = state.currentUserId)
            }
        }

        if (summary.byCategory.isNotEmpty()) {
            item(key = "category_breakdown") {
                CategoryBreakdownCard(summary = summary)
            }
        }

        item(key = "isolated_notice") {
            Text(
                text = "Contabilidade interna do supermercado — independente das contas do Gestor Financeiro.",
                color = c.textMuted,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun ReceiptsSqlSetupMiniCard(
    sqlScript: String,
    onRetry: () -> Unit
) {
    val c = ShopTheme.colors
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }

    Surface(
        color = c.bgCard,
        border = BorderStroke(1.dp, c.accent.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Ativar Módulo de Notas Fiscais no Supabase",
                color = c.accent,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.sp
            )
            Text(
                text = "Rode supabase/shopping_receipts_schema.sql no SQL Editor do Supabase para salvar NFC-e e histórico de preços na nuvem.",
                color = c.textMuted,
                fontSize = 11.5.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("F.S. Compras Receipts SQL", sqlScript))
                        copied = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                    shape = RoundedCornerShape(11.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (copied) "SQL Copiado ✓" else "Copiar SQL Notas", fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                }
                OutlinedButton(onClick = onRetry, shape = RoundedCornerShape(11.dp)) {
                    Text("Tentar", color = c.textMain, fontSize = 11.5.sp)
                }
            }
        }
    }
}

@Composable
private fun ReceiptsHubCard(
    receipts: List<br.com.fsltda.financeiro.shopping.model.ShoppingReceipt>,
    onOpenScanReceipt: () -> Unit,
    onDeleteReceipt: (String) -> Unit
) {
    val c = ShopTheme.colors
    Surface(
        color = c.bgCard,
        border = BorderStroke(1.dp, c.financeGreen.copy(alpha = 0.4f)),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Notas Fiscais (NFC-e RJ)", color = c.textMain, fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
                    Text("QR Code gratuito no celular ou Foto IA", color = c.textMuted, fontSize = 11.sp)
                }
                Button(
                    onClick = onOpenScanReceipt,
                    colors = ButtonDefaults.buttonColors(containerColor = c.financeGreen, contentColor = c.onSuccess),
                    shape = RoundedCornerShape(11.dp),
                    contentPadding = PaddingValues(horizontal = 11.dp, vertical = 7.dp)
                ) {
                    Icon(Icons.Rounded.QrCodeScanner, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Ler Nota", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                }
            }

            if (receipts.isEmpty()) {
                Text(
                    text = "Nenhum cupom importado ainda. Escaneie no caixa para auditar preços e alimentar o histórico.",
                    color = c.textMuted,
                    fontSize = 11.5.sp
                )
            } else {
                receipts.take(5).forEach { rec ->
                    Surface(
                        color = c.bgElevated,
                        border = BorderStroke(1.dp, c.border),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = rec.storeName,
                                    color = c.textMain,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val srcLabel = when (rec.source) {
                                    "ai_photo" -> "Foto IA"
                                    "pasted_text" -> "Texto"
                                    else -> "QR RJ"
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "${rec.issuedAt.take(10)} • $srcLabel",
                                        color = c.textMuted,
                                        fontSize = 10.5.sp
                                    )
                                    if (!rec.exportedTransactionId.isNullOrBlank()) {
                                        Surface(color = c.financeGreenSoft, shape = RoundedCornerShape(6.dp)) {
                                            Text(
                                                text = "Finanças ✓",
                                                color = c.financeGreen,
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                text = FinanceEngine.formatCurrency(rec.totalAmount),
                                color = c.accent,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.sp
                            )
                            IconButton(
                                onClick = { onDeleteReceipt(rec.id) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, "Excluir nota", tint = c.textMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CorridorXRayCard(
    xRay: br.com.fsltda.financeiro.shopping.model.CorridorXRay,
    selectedDays: Int,
    onSelectDays: (Int) -> Unit
) {
    val c = ShopTheme.colors
    Surface(
        color = c.bgCard,
        border = BorderStroke(1.dp, c.border),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Raio-X por Corredor", color = c.textMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(
                        text = "${xRay.receiptCount} cupom(ns) • ${FinanceEngine.formatCurrency(xRay.totalSpent)}",
                        color = c.textMuted,
                        fontSize = 11.sp
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(30, 90).forEach { days ->
                        val active = selectedDays == days
                        Surface(
                            onClick = { onSelectDays(days) },
                            color = if (active) c.accentSoft else c.bgElevated,
                            border = BorderStroke(1.dp, if (active) c.accent else c.border),
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = "${days}d",
                                color = if (active) c.accent else c.textMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            if (xRay.rows.isEmpty()) {
                Text(
                    text = "Sem gastos de notas fiscais nos últimos ${selectedDays} dias.",
                    color = c.textMuted,
                    fontSize = 11.5.sp
                )
            } else {
                xRay.rows.take(6).forEach { row ->
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                text = "${ShoppingEngine.aisleEmoji(row.category)} ${row.category}",
                                color = c.textMain,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${FinanceEngine.formatCurrency(row.totalAmount)} (${row.percent}%)",
                                color = c.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(c.bgElevated)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth((row.percent / 100f).coerceIn(0f, 1f))
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(c.accent)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PriceHistorySummaryCard(
    insights: List<br.com.fsltda.financeiro.shopping.model.ProductPriceInsight>,
    onOpenPriceHistory: (String?) -> Unit
) {
    val c = ShopTheme.colors
    Surface(
        color = c.bgCard,
        border = BorderStroke(1.dp, c.border),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Histórico & Mercados (RJ)", color = c.textMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text("Onde compensou comprar mais barato", color = c.textMuted, fontSize = 11.sp)
                }
                TextButton(
                    onClick = { onOpenPriceHistory(null) },
                    enabled = insights.isNotEmpty()
                ) {
                    Text("Ver Gráficos", color = c.accent, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                }
            }

            if (insights.isEmpty()) {
                Text(
                    text = "Salve notas fiscais para comparar preços entre Guanabara, Mundial, Zona Sul e outros.",
                    color = c.textMuted,
                    fontSize = 11.5.sp
                )
            } else {
                insights.take(4).forEach { ins ->
                    Surface(
                        onClick = { onOpenPriceHistory(ins.productKey) },
                        color = c.bgElevated,
                        border = BorderStroke(1.dp, c.border),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ins.displayName,
                                    color = c.textMain,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Melhor: ${ins.cheapestStore}",
                                    color = c.textMuted,
                                    fontSize = 10.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "${FinanceEngine.formatCurrency(ins.minPrice)}/${ins.baseUnitLabel}",
                                color = c.financeGreen,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 12.5.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartReplenishmentCard(
    suggestions: List<br.com.fsltda.financeiro.shopping.model.ReplenishmentSuggestion>,
    onCreateList: (List<br.com.fsltda.financeiro.shopping.model.ReplenishmentSuggestion>) -> Unit
) {
    val c = ShopTheme.colors
    var selectedMap by remember(suggestions) {
        mutableStateOf(suggestions.associate { it.productKey to it.isDue })
    }
    val chosen = suggestions.filter { selectedMap[it.productKey] == true }

    Surface(
        color = c.bgCard,
        border = BorderStroke(1.dp, c.partnerCyan.copy(alpha = 0.4f)),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Reposição Inteligente", color = c.partnerCyan, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                    Text("Baseado no ciclo das suas últimas compras", color = c.textMuted, fontSize = 11.sp)
                }
            }

            suggestions.take(6).forEach { sug ->
                val isChecked = selectedMap[sug.productKey] == true
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(11.dp))
                        .background(c.bgElevated)
                        .clickable {
                            selectedMap = selectedMap.toMutableMap().apply { put(sug.productKey, !isChecked) }
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Checkbox(
                        checked = isChecked,
                        onCheckedChange = { checked ->
                            selectedMap = selectedMap.toMutableMap().apply { put(sug.productKey, checked) }
                        }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${sug.name} (${ShoppingEngine.formatQuantity(sug.suggestedQuantity, sug.suggestedUnit)})",
                            color = c.textMain,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (sug.isDue) "Ciclo ~${sug.avgCycleDays}d (há ${sug.daysSinceLast}d)" else "Última há ${sug.daysSinceLast}d • ciclo ~${sug.avgCycleDays}d",
                            color = if (sug.isDue) c.accent else c.textMuted,
                            fontSize = 10.5.sp
                        )
                    }
                    if (sug.estimatedUnitPrice > 0.0) {
                        Text(
                            text = FinanceEngine.formatCurrency(sug.estimatedUnitPrice),
                            color = c.textMuted,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Button(
                onClick = { onCreateList(chosen) },
                enabled = chosen.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = c.partnerCyan, contentColor = c.onAccent),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "+ Criar Lista (${chosen.size} ${if (chosen.size == 1) "item" else "itens"})",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 12.5.sp
                )
            }
        }
    }
}

@Composable
private fun SummaryStatBox(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    val c = ShopTheme.colors
    Surface(
        color = c.bgElevated,
        border = BorderStroke(1.dp, c.border),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(label, color = c.textMuted, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(value, color = valueColor, fontSize = 15.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun MemberBreakdownCard(
    summary: ShoppingSummary,
    currentUserId: String
) {
    val c = ShopTheme.colors
    Surface(
        color = c.bgCard,
        border = BorderStroke(1.dp, c.border),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Quem Pegou / Subtotal", color = c.textMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            if (summary.byMember.isEmpty()) {
                Text("Marque itens no carrinho para acompanhar quem pegou cada item.", color = c.textMuted, fontSize = 12.sp)
            } else {
                summary.byMember.forEach { member ->
                    val ratio = if (summary.cartTotal > 0.0) (member.checkedAmount / summary.cartTotal).toFloat().coerceIn(0f, 1f) else 0f
                    val isMe = member.memberId == currentUserId
                    val barColor = if (isMe) c.partnerCyan else c.accent
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${member.memberName} (${member.checkedCount})",
                                color = c.textMain,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = FinanceEngine.formatCurrency(member.checkedAmount),
                                color = barColor,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 12.5.sp,
                                maxLines = 1
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(c.bgElevated)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(ratio)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(barColor)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryBreakdownCard(summary: ShoppingSummary) {
    val c = ShopTheme.colors
    Surface(
        color = c.bgCard,
        border = BorderStroke(1.dp, c.border),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Por Corredor", color = c.textMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            summary.byCategory.forEach { cat ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${ShoppingEngine.aisleEmoji(cat.category)} ${cat.category} (${cat.checkedCount}/${cat.totalCount})",
                        color = c.textMain,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = FinanceEngine.formatCurrency(cat.checkedAmount),
                        color = c.accent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private data class CorridorSection(
    val key: String,
    val title: String,
    val isCheckedBucket: Boolean,
    val items: List<ShoppingItem>
)

private fun buildCorridorSections(
    items: List<ShoppingItem>,
    filter: ShoppingFilter
): List<CorridorSection> {
    val pending = items.filter { !it.checked }
    val checked = items.filter { it.checked }

    val orderIndex = ShoppingEngine.AISLE_CATEGORIES
        .mapIndexed { idx, name -> name to idx }
        .toMap()

    val sections = mutableListOf<CorridorSection>()

    if (filter == ShoppingFilter.ALL || filter == ShoppingFilter.PENDING) {
        pending
            .groupBy { it.category.ifBlank { "Geral" } }
            .entries
            .sortedBy { orderIndex[it.key] ?: Int.MAX_VALUE }
            .forEach { (cat, group) ->
                sections.add(
                    CorridorSection(
                        key = "pending_$cat",
                        title = "${ShoppingEngine.aisleEmoji(cat)} $cat",
                        isCheckedBucket = false,
                        items = group.sortedBy { it.name.lowercase() }
                    )
                )
            }
    }

    if ((filter == ShoppingFilter.ALL || filter == ShoppingFilter.CHECKED) && checked.isNotEmpty()) {
        sections.add(
            CorridorSection(
                key = "checked_bucket",
                title = "✓ No Carrinho",
                isCheckedBucket = true,
                items = checked.sortedByDescending { it.checkedAt ?: it.updatedAt.orEmpty() }
            )
        )
    }

    return sections
}
