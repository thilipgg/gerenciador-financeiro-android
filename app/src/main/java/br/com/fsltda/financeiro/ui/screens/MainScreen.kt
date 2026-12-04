package br.com.fsltda.financeiro.ui.screens

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.fsltda.financeiro.model.DashboardTab
import br.com.fsltda.financeiro.model.NotificationPrefs
import br.com.fsltda.financeiro.model.SharedTransactionDraft
import br.com.fsltda.financeiro.model.Transaction
import br.com.fsltda.financeiro.ui.MainUiState
import br.com.fsltda.financeiro.ui.MainViewModel
import br.com.fsltda.financeiro.ui.components.AppTopHeader
import br.com.fsltda.financeiro.ui.components.FsLogoBadge
import br.com.fsltda.financeiro.ui.components.GlassCard
import br.com.fsltda.financeiro.ui.components.ObsidianTechBackdrop
import br.com.fsltda.financeiro.ui.theme.FsTheme
import br.com.fsltda.financeiro.ui.theme.GerenciadorFinanceiroTheme
import br.com.fsltda.financeiro.util.AppUpdateManager
import br.com.fsltda.financeiro.util.BiometricAuthHelper
import kotlinx.coroutines.delay

@Composable
fun MainAppRoot(viewModel: MainViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(state.toast?.id) {
        if (state.toast != null) {
            delay(if (state.toast?.onAction != null) 6000 else 3200)
            viewModel.dismissToast()
        }
    }

    GerenciadorFinanceiroTheme(darkTheme = state.isDarkTheme) {
        val c = FsTheme.colors
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(c.bgApp)
        ) {
            when {
                state.isBootstrapping -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            FsLogoBadge(size = 64.dp)
                            Spacer(modifier = Modifier.height(16.dp))
                            CircularProgressIndicator(color = c.primary, strokeWidth = 3.dp)
                        }
                    }
                }
                state.user == null -> {
                    LoginScreen(
                        isSubmitting = state.isSubmitting,
                        onLogin = viewModel::loginWithEmail,
                        onVisitorLogin = viewModel::enterVisitorMode
                    )
                }
                state.isAppLocked -> {
                    BiometricLockScreen(
                        userName = state.user!!.displayName,
                        onUnlocked = viewModel::unlockApp,
                        onError = { msg -> viewModel.showToast(msg, isError = true) },
                        onLogout = viewModel::logout
                    )
                }
                else -> {
                    AuthenticatedDashboardShell(
                        viewModel = viewModel,
                        state = state
                    )
                }
            }

            // Toast flutuante nativo
            AnimatedVisibility(
                visible = state.toast != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 84.dp)
            ) {
                state.toast?.let { toast ->
                    Surface(
                        color = if (toast.isError) c.danger else c.bgElevated,
                        shape = RoundedCornerShape(14.dp),
                        shadowElevation = 8.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (toast.isError) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = if (toast.isError) Color.White else c.success,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = toast.message,
                                color = if (toast.isError) Color.White else c.textMain,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (toast.onAction != null && toast.actionLabel != null) {
                                Spacer(modifier = Modifier.width(8.dp))
                                TextButton(
                                    onClick = {
                                        toast.onAction.invoke()
                                        viewModel.dismissToast()
                                    }
                                ) {
                                    Text(toast.actionLabel, color = c.primary, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BiometricLockScreen(
    userName: String,
    onUnlocked: () -> Unit,
    onError: (String) -> Unit,
    onLogout: () -> Unit
) {
    val c = FsTheme.colors
    val context = LocalContext.current
    val activity = context as? FragmentActivity

    fun requestUnlock() {
        if (activity != null && BiometricAuthHelper.isAvailable(activity)) {
            BiometricAuthHelper.authenticate(
                activity = activity,
                onSuccess = onUnlocked,
                onError = onError
            )
        } else {
            onUnlocked()
        }
    }

    LaunchedEffect(Unit) {
        requestUnlock()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        GlassCard(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth(),
            padding = 28.dp
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                FsLogoBadge(size = 64.dp)
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "App Protegido",
                    color = c.textMain,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 22.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Olá, $userName. Confirme sua digital, reconhecimento facial ou senha do aparelho para continuar.",
                    color = c.textMuted,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(22.dp))
                Button(
                    onClick = ::requestUnlock,
                    colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(Icons.Rounded.Fingerprint, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Desbloquear Agora", fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.height(10.dp))
                TextButton(onClick = onLogout) {
                    Text("Trocar conta / Sair", color = c.textMuted, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun AuthenticatedDashboardShell(
    viewModel: MainViewModel,
    state: MainUiState
) {
    val c = FsTheme.colors
    val context = LocalContext.current

    var showTransactionModal by remember { mutableStateOf(false) }
    var editingTransaction by remember { mutableStateOf<Transaction?>(null) }
    var activeExternalDraft by remember { mutableStateOf<SharedTransactionDraft?>(null) }

    var showAndroidSettingsSheet by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showAvatarDialog by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }

    // Abre automaticamente o modal de lançamento quando o usuário vem de um Atalho do ícone ou Compartilhar Pix
    LaunchedEffect(state.pendingSharedDraft) {
        val draft = state.pendingSharedDraft
        if (draft != null) {
            editingTransaction = null
            activeExternalDraft = draft
            showTransactionModal = true
            viewModel.consumePendingSharedDraft()
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshNotificationPermissionState()
        if (granted) {
            viewModel.showToast("Alertas de vencimento ativados!")
        } else {
            viewModel.showToast("Permissão de notificações negada.", isError = true)
        }
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            viewModel.updateAvatar(uri.toString())
            showAvatarDialog = false
        }
    }

    val filteredTx = remember(
        state.transactions,
        state.selectedYear,
        state.selectedMonth,
        state.searchQuery,
        state.typeFilter,
        state.statusFilter,
        state.sortField,
        state.sortAscending
    ) {
        viewModel.filteredMonthTransactions(state)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ObsidianTechBackdrop()

        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                Column {
                    AppTopHeader(
                        user = state.user!!,
                        isDemoMode = state.isDemoMode,
                        avatarUri = state.avatarUri,
                        isDarkTheme = state.isDarkTheme,
                        isPrivacyMode = state.isPrivacyMode,
                        notificationsGranted = state.notificationsGranted,
                        hasAvailableUpdate = state.availableUpdate != null,
                        onAvatarClick = { showAvatarDialog = true },
                        onPrivacyToggle = viewModel::togglePrivacyMode,
                        onAndroidSettingsClick = { showAndroidSettingsSheet = true },
                        onExportClick = { showExportDialog = true },
                        onCheckUpdateClick = viewModel::openUpdateDialog,
                        onThemeToggle = viewModel::toggleTheme,
                        onLogoutClick = { showLogoutConfirm = true }
                    )
                    if (state.isLoading) {
                        LinearProgressIndicator(
                            color = c.primary,
                            trackColor = Color.Transparent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.5.dp)
                        )
                    }
                }
            },
            floatingActionButton = {
                if (state.activeTab == DashboardTab.OVERVIEW || state.activeTab == DashboardTab.TRANSACTIONS) {
                    FloatingActionButton(
                        onClick = {
                            editingTransaction = null
                            activeExternalDraft = null
                            showTransactionModal = true
                        },
                        containerColor = c.primary,
                        contentColor = c.onPrimary,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.size(54.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Novo lançamento", modifier = Modifier.size(26.dp))
                    }
                }
            },
            bottomBar = {
                // Dock flutuante em cápsula fosca — assinatura Obsidian Neon Tech
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val dockBorder = Brush.verticalGradient(
                        colors = listOf(
                            c.primary.copy(alpha = if (c.isDark) 0.34f else 0.22f),
                            c.border
                        )
                    )
                    Surface(
                        color = if (c.isDark) c.bgElevated.copy(alpha = 0.95f) else c.bgCard.copy(alpha = 0.98f),
                        shape = RoundedCornerShape(28.dp),
                        border = BorderStroke(1.dp, dockBorder),
                        shadowElevation = if (c.isDark) 14.dp else 6.dp,
                        modifier = Modifier
                            .widthIn(max = 500.dp)
                            .fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            DashboardTab.entries.forEach { tab ->
                                val selected = state.activeTab == tab
                                val icon = when (tab) {
                                    DashboardTab.OVERVIEW -> Icons.Rounded.BarChart
                                    DashboardTab.TRANSACTIONS -> Icons.AutoMirrored.Rounded.ReceiptLong
                                    DashboardTab.MONTHLY -> Icons.Rounded.AccountBalanceWallet
                                    DashboardTab.NOTES -> Icons.AutoMirrored.Rounded.StickyNote2
                                }
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(22.dp))
                                        .background(if (selected) c.primarySoft else Color.Transparent)
                                        .clickable { viewModel.selectTab(tab) }
                                        .padding(vertical = 8.dp, horizontal = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = tab.label,
                                        tint = if (selected) c.primary else c.textMuted,
                                        modifier = Modifier.size(21.dp)
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = tab.label,
                                        color = if (selected) c.primary else c.textMuted,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (state.activeTab) {
                DashboardTab.OVERVIEW -> OverviewScreen(
                    state = state,
                    onPrevMonth = { viewModel.changeMonth(-1) },
                    onNextMonth = { viewModel.changeMonth(1) },
                    onSaveBudget = viewModel::saveBudget,
                    onDeleteBudget = viewModel::deleteBudget,
                    onCreateGoal = viewModel::createGoal,
                    onDeleteGoal = viewModel::deleteGoal,
                    onOpenGoalDeposits = viewModel::openGoalDeposits,
                    onCloseGoalDeposits = viewModel::closeGoalDeposits,
                    onSaveGoalContribution = viewModel::saveGoalContribution,
                    onDeleteGoalContribution = viewModel::deleteGoalContribution
                )
                DashboardTab.TRANSACTIONS -> TransactionsScreen(
                    state = state,
                    filteredTransactions = filteredTx,
                    onPrevMonth = { viewModel.changeMonth(-1) },
                    onNextMonth = { viewModel.changeMonth(1) },
                    onSearchChange = viewModel::setSearchQuery,
                    onTypeFilterChange = viewModel::setTypeFilter,
                    onStatusFilterChange = viewModel::setStatusFilter,
                    onSortChange = viewModel::setSorting,
                    onTogglePaid = viewModel::togglePaidStatus,
                    onEditTransaction = { tx ->
                        editingTransaction = tx
                        activeExternalDraft = null
                        showTransactionModal = true
                    },
                    onDeleteTransaction = viewModel::deleteTransaction,
                    onQuickDelete = viewModel::deleteTransactionWithUndo,
                    onDuplicate = viewModel::duplicateTransaction,
                    onReplicateNextMonth = viewModel::replicateCurrentMonthToNext
                )
                DashboardTab.MONTHLY -> MonthlyControlScreen(
                    state = state,
                    onPrevMonth = { viewModel.changeMonth(-1) },
                    onNextMonth = { viewModel.changeMonth(1) },
                    onAccountBalanceChange = viewModel::updateAccountBalance,
                    onAddAccount = viewModel::addAccount,
                    onRemoveAccount = viewModel::removeAccount,
                    onPaydayDayChange = viewModel::updatePaydayDay,
                    onPaydayModeChange = viewModel::updatePaydayMode
                )
                DashboardTab.NOTES -> NotesScreen(
                    state = state,
                    onSearchChange = viewModel::setNotesSearchQuery,
                    onAddNote = viewModel::addNote,
                    onEditNote = viewModel::editNote,
                    onDeleteNote = viewModel::deleteNote
                )
            }
        }
    }

        if (showTransactionModal) {
            val currentReceipt = editingTransaction?.id?.let { state.receiptAttachments[it] }
            key(editingTransaction?.id, activeExternalDraft) {
                TransactionFormDialog(
                    initialTransaction = editingTransaction,
                    initialDraft = activeExternalDraft,
                    initialReceiptPath = currentReceipt,
                    selectedYear = state.selectedYear,
                    selectedMonthZeroBased = state.selectedMonth,
                    isSubmitting = state.isSubmitting,
                    onDismiss = {
                        showTransactionModal = false
                        editingTransaction = null
                        activeExternalDraft = null
                    },
                    onSave = { editId, input, installmentsCount, amountIsTotal, receiptPath ->
                        viewModel.saveTransaction(
                            editId = editId,
                            input = input,
                            installmentsCount = installmentsCount,
                            amountIsTotal = amountIsTotal,
                            receiptPath = receiptPath
                        ) {
                            showTransactionModal = false
                            editingTransaction = null
                            activeExternalDraft = null
                        }
                    }
                )
            }
        }
    }

    if (showAndroidSettingsSheet) {
        AndroidSettingsBottomSheet(
            state = state,
            onDismiss = { showAndroidSettingsSheet = false },
            onRequestNotificationPermission = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    viewModel.refreshNotificationPermissionState()
                }
            },
            onSaveNotificationPrefs = viewModel::updateNotificationPrefs,
            onSendTestNotification = viewModel::sendTestNotificationNow,
            onBiometricToggle = viewModel::setBiometricLockEnabled,
            onSoundToggle = viewModel::toggleSound,
            onCheckUpdateClick = {
                showAndroidSettingsSheet = false
                viewModel.openUpdateDialog()
            }
        )
    }

    if (state.showUpdateDialog && state.availableUpdate != null) {
        AppUpdateDialog(
            remote = state.availableUpdate,
            isDownloading = state.isDownloadingUpdate,
            progress = state.updateDownloadProgress,
            hasDownloadedFile = !state.downloadedUpdateFilePath.isNullOrBlank(),
            needsPermission = state.needsInstallPermissionPrompt,
            onDismiss = viewModel::dismissUpdateDialog,
            onDownloadOrInstall = {
                if (!state.downloadedUpdateFilePath.isNullOrBlank()) {
                    viewModel.installDownloadedUpdate()
                } else {
                    viewModel.startUpdateDownload()
                }
            }
        )
    }

    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            containerColor = c.bgCard,
            title = { Text("Exportar para CSV (Excel)", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Escolha o que deseja exportar e compartilhar:",
                        color = c.textMuted,
                        fontSize = 13.sp
                    )
                    Button(
                        onClick = {
                            showExportDialog = false
                            viewModel.exportMonthCsv()
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Lançamentos do mês selecionado")
                    }
                    OutlinedButton(
                        onClick = {
                            showExportDialog = false
                            viewModel.exportAllTransactionsCsv()
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Histórico completo de lançamentos")
                    }
                    OutlinedButton(
                        onClick = {
                            showExportDialog = false
                            viewModel.exportNotesCsv()
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Anotações salvas")
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showExportDialog = false }) {
                    Text("Fechar")
                }
            }
        )
    }

    if (showAvatarDialog) {
        var customUrl by remember { mutableStateOf(state.avatarUri.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showAvatarDialog = false },
            containerColor = c.bgCard,
            title = { Text("Foto de Perfil", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { imagePickerLauncher.launch(arrayOf("image/*")) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Escolher da Galeria")
                    }
                    OutlinedTextField(
                        value = customUrl,
                        onValueChange = { customUrl = it },
                        label = { Text("Ou link de imagem (https://...)") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    shape = RoundedCornerShape(12.dp),
                    onClick = {
                        viewModel.updateAvatar(customUrl.trim().takeIf { it.isNotBlank() })
                        showAvatarDialog = false
                    }
                ) {
                    Text("Salvar")
                }
            },
            dismissButton = {
                Row {
                    if (!state.avatarUri.isNullOrBlank()) {
                        TextButton(
                            onClick = {
                                viewModel.updateAvatar(null)
                                showAvatarDialog = false
                            }
                        ) {
                            Text("Remover", color = c.danger)
                        }
                    }
                    TextButton(onClick = { showAvatarDialog = false }) {
                        Text("Cancelar")
                    }
                }
            }
        )
    }

    if (showLogoutConfirm) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirm = false },
            containerColor = c.bgCard,
            title = { Text("Sair da conta?") },
            text = {
                Text(
                    if (state.isDemoMode) {
                        "Deseja sair do Modo Visitante? Seus dados de teste permanecem salvos neste aparelho."
                    } else {
                        "Deseja desconectar sua conta deste dispositivo?"
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLogoutConfirm = false
                        viewModel.logout()
                    }
                ) {
                    Text("Sair", color = c.danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirm = false }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AndroidSettingsBottomSheet(
    state: MainUiState,
    onDismiss: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onSaveNotificationPrefs: (NotificationPrefs) -> Unit,
    onSendTestNotification: () -> Unit,
    onBiometricToggle: (Boolean) -> Unit,
    onSoundToggle: () -> Unit,
    onCheckUpdateClick: () -> Unit
) {
    val c = FsTheme.colors
    val context = LocalContext.current

    var dayBefore by remember(state.notificationPrefs) { mutableStateOf(state.notificationPrefs.notifyDayBefore) }
    var onDueDate by remember(state.notificationPrefs) { mutableStateOf(state.notificationPrefs.notifyOnDueDate) }
    var overdue by remember(state.notificationPrefs) { mutableStateOf(state.notificationPrefs.notifyOverdue) }
    var hour by remember(state.notificationPrefs) { mutableIntStateOf(state.notificationPrefs.reminderHour) }
    var minute by remember(state.notificationPrefs) { mutableIntStateOf(state.notificationPrefs.reminderMinute) }

    fun persistNotificationChanges(
        nextDayBefore: Boolean = dayBefore,
        nextOnDue: Boolean = onDueDate,
        nextOverdue: Boolean = overdue,
        nextHour: Int = hour,
        nextMin: Int = minute
    ) {
        onSaveNotificationPrefs(
            NotificationPrefs(
                notifyDayBefore = nextDayBefore,
                notifyOnDueDate = nextOnDue,
                notifyOverdue = nextOverdue,
                reminderHour = nextHour,
                reminderMinute = nextMin
            )
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = c.bgCard
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Alertas & Recursos Android",
                color = c.textMain,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp
            )

            // 1. Notificações de Contas a Vencer
            Surface(
                color = c.bgInput,
                border = BorderStroke(1.dp, c.border),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        ) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = c.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text("Alertas de Vencimento", color = c.textMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(
                                    text = if (state.notificationsGranted) "Permissão ativa no Android" else "Permissão pendente",
                                    color = if (state.notificationsGranted) c.success else c.warning,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        if (!state.notificationsGranted) {
                            Button(
                                onClick = onRequestNotificationPermission,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Text("Permitir", fontSize = 12.sp)
                            }
                        }
                    }

                    SettingsSwitchRow(
                        title = "Avisar na véspera (1 dia antes)",
                        subtitle = "Ex.: dia 04 avisa contas que vencem dia 05",
                        checked = dayBefore,
                        onCheckedChange = {
                            dayBefore = it
                            persistNotificationChanges(nextDayBefore = it)
                        }
                    )

                    SettingsSwitchRow(
                        title = "Avisar no próprio dia do vencimento",
                        subtitle = "Lembrete com botão 'Marcar como Pago' na notificação",
                        checked = onDueDate,
                        onCheckedChange = {
                            onDueDate = it
                            persistNotificationChanges(nextOnDue = it)
                        }
                    )

                    SettingsSwitchRow(
                        title = "Avisar contas em atraso",
                        subtitle = "Alerta sobre despesas vencidas ainda pendentes",
                        checked = overdue,
                        onCheckedChange = {
                            overdue = it
                            persistNotificationChanges(nextOverdue = it)
                        }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                TimePickerDialog(
                                    context,
                                    { _, h, m ->
                                        hour = h
                                        minute = m
                                        persistNotificationChanges(nextHour = h, nextMin = m)
                                    },
                                    hour,
                                    minute,
                                    true
                                ).show()
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Horário: %02d:%02d".format(hour, minute), fontSize = 12.sp)
                        }

                        Button(
                            onClick = {
                                if (!state.notificationsGranted) {
                                    onRequestNotificationPermission()
                                } else {
                                    onSendTestNotification()
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Testar alerta", fontSize = 12.sp)
                        }
                    }
                }
            }

            // 2. Segurança Biométrica e Som
            Surface(
                color = c.bgInput,
                border = BorderStroke(1.dp, c.border),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SettingsSwitchRow(
                        title = "Bloqueio por Biometria / Senha",
                        subtitle = if (state.isBiometricAvailable) {
                            "Exigir digital ou rosto ao abrir o aplicativo"
                        } else {
                            "Configure uma digital ou bloqueio de tela no Android para usar"
                        },
                        checked = state.isBiometricEnabled,
                        onCheckedChange = onBiometricToggle
                    )

                    HorizontalDivider(color = c.border)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = null, tint = c.primary, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Efeitos sonoros do app", color = c.textMain, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Switch(checked = state.isSoundEnabled, onCheckedChange = { onSoundToggle() })
                    }
                }
            }

            // 3. Atualização do Aplicativo
            Surface(
                color = c.bgInput,
                border = BorderStroke(1.dp, c.border),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = "Atualização do App (v${AppUpdateManager.currentVersionName})",
                            color = c.textMain,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        Text(
                            text = if (state.availableUpdate != null) {
                                "Nova versão v${state.availableUpdate.versionName} pronta para instalar!"
                            } else {
                                "Verifica e baixa novas versões direto no app."
                            },
                            color = if (state.availableUpdate != null) c.success else c.textMuted,
                            fontSize = 11.sp
                        )
                    }
                    Button(
                        onClick = onCheckUpdateClick,
                        enabled = !state.isCheckingUpdate,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.availableUpdate != null) c.success else c.primary,
                            contentColor = c.onPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = when {
                                state.isCheckingUpdate -> "Checando..."
                                state.availableUpdate != null -> "Atualizar"
                                else -> "Verificar"
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // 4. Dicas de Recursos Nativos Android
            Surface(
                color = c.primarySoft,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("Dicas rápidas no Android:", color = c.primary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Text("• Widget: segure o dedo na tela inicial do celular → Widgets → F.S. LTDA.", color = c.textMain, fontSize = 11.sp)
                    Text("• Atalhos: segure o dedo no ícone do app para abrir direto Nova Despesa ou Nova Receita.", color = c.textMain, fontSize = 11.sp)
                    Text("• Pix rápido: ao pagar um Pix no banco, toque em Compartilhar → F.S. LTDA.", color = c.textMain, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun AppUpdateDialog(
    remote: AppUpdateManager.RemoteVersion,
    isDownloading: Boolean,
    progress: Float,
    hasDownloadedFile: Boolean,
    needsPermission: Boolean,
    onDismiss: () -> Unit,
    onDownloadOrInstall: () -> Unit
) {
    val c = FsTheme.colors
    AlertDialog(
        onDismissRequest = { if (!isDownloading) onDismiss() },
        containerColor = c.bgCard,
        icon = {
            Icon(
                Icons.Rounded.SystemUpdate,
                contentDescription = null,
                tint = c.primary,
                modifier = Modifier.size(30.dp)
            )
        },
        title = {
            Text(
                text = "Nova versão v${remote.versionName}",
                color = c.textMain,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Versão atual: v${AppUpdateManager.currentVersionName} → Nova: v${remote.versionName}",
                    color = c.primary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (remote.notes.isNotBlank()) {
                    Text(
                        text = remote.notes,
                        color = c.textMain,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                }
                if (isDownloading) {
                    val pct = (progress * 100).toInt().coerceIn(0, 100)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { progress.coerceIn(0f, 1f) },
                            color = c.primary,
                            trackColor = c.bgInput,
                            gapSize = 0.dp,
                            drawStopIndicator = {},
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(999.dp))
                        )
                        Text(
                            text = if (pct > 0) "Baixando atualização... $pct%" else "Conectando ao servidor...",
                            color = c.textMuted,
                            fontSize = 12.sp
                        )
                    }
                } else if (needsPermission) {
                    Surface(
                        color = c.warningSoft,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Na primeira vez, ative 'Permitir desta fonte' nas configurações do Android e toque em 'Instalar agora'.",
                            color = c.warning,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDownloadOrInstall,
                enabled = !isDownloading,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary)
            ) {
                Text(
                    text = when {
                        isDownloading -> "Baixando..."
                        hasDownloadedFile -> "Instalar agora"
                        else -> "Atualizar agora"
                    },
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            if (!isDownloading) {
                TextButton(onClick = onDismiss) {
                    Text("Depois", color = c.textMuted)
                }
            }
        }
    )
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val c = FsTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, color = c.textMain, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = c.textMuted, fontSize = 11.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
