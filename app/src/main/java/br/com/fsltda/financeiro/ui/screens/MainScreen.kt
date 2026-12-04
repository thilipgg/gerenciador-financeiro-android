package br.com.fsltda.financeiro.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.fsltda.financeiro.model.DashboardTab
import br.com.fsltda.financeiro.model.Transaction
import br.com.fsltda.financeiro.ui.MainViewModel
import br.com.fsltda.financeiro.ui.components.AppTopHeader
import br.com.fsltda.financeiro.ui.components.FsLogoBadge
import br.com.fsltda.financeiro.ui.theme.FsTheme
import br.com.fsltda.financeiro.ui.theme.GerenciadorFinanceiroTheme
import kotlinx.coroutines.delay

@Composable
fun MainAppRoot(viewModel: MainViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(state.toast?.id) {
        if (state.toast != null) {
            delay(3200)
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
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthenticatedDashboardShell(
    viewModel: MainViewModel,
    state: br.com.fsltda.financeiro.ui.MainUiState
) {
    val c = FsTheme.colors
    val context = LocalContext.current

    var showTransactionModal by remember { mutableStateOf(false) }
    var editingTransaction by remember { mutableStateOf<Transaction?>(null) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showAvatarDialog by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }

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

    Scaffold(
        containerColor = c.bgApp,
        topBar = {
            Column {
                AppTopHeader(
                    user = state.user!!,
                    isDemoMode = state.isDemoMode,
                    avatarUri = state.avatarUri,
                    isDarkTheme = state.isDarkTheme,
                    isSoundEnabled = state.isSoundEnabled,
                    notificationsGranted = state.notificationsGranted,
                    onAvatarClick = { showAvatarDialog = true },
                    onNotificationsClick = {
                        if (state.notificationsGranted) {
                            viewModel.refreshNotificationPermissionState()
                            viewModel.showToast("Notificações de vencimento já estão ativas.")
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            viewModel.refreshNotificationPermissionState()
                        }
                    },
                    onExportClick = { showExportDialog = true },
                    onSoundToggle = viewModel::toggleSound,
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
                ExtendedFloatingActionButton(
                    onClick = {
                        editingTransaction = null
                        showTransactionModal = true
                    },
                    containerColor = c.primary,
                    contentColor = Color.White,
                    shape = RoundedCornerShape(16.dp),
                    icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                    text = { Text("Lançar", fontWeight = FontWeight.Bold) }
                )
            }
        },
        bottomBar = {
            NavigationBar(
                containerColor = c.bgCard,
                tonalElevation = 0.dp
            ) {
                DashboardTab.entries.forEach { tab ->
                    val selected = state.activeTab == tab
                    val icon = when (tab) {
                        DashboardTab.OVERVIEW -> Icons.Rounded.BarChart
                        DashboardTab.TRANSACTIONS -> Icons.AutoMirrored.Rounded.ReceiptLong
                        DashboardTab.MONTHLY -> Icons.Rounded.AccountBalanceWallet
                        DashboardTab.NOTES -> Icons.AutoMirrored.Rounded.StickyNote2
                    }
                    NavigationBarItem(
                        selected = selected,
                        onClick = { viewModel.selectTab(tab) },
                        icon = { Icon(icon, contentDescription = tab.label) },
                        label = {
                            Text(
                                text = tab.label,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = c.primary,
                            selectedTextColor = c.primary,
                            indicatorColor = c.primarySoft,
                            unselectedIconColor = c.textMuted,
                            unselectedTextColor = c.textMuted
                        )
                    )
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
                        showTransactionModal = true
                    },
                    onDeleteTransaction = viewModel::deleteTransaction,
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
        TransactionFormDialog(
            initialTransaction = editingTransaction,
            selectedYear = state.selectedYear,
            selectedMonthZeroBased = state.selectedMonth,
            isSubmitting = state.isSubmitting,
            onDismiss = {
                showTransactionModal = false
                editingTransaction = null
            },
            onSave = { editId, input ->
                viewModel.saveTransaction(editId, input) {
                    showTransactionModal = false
                    editingTransaction = null
                }
            }
        )
    }

    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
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
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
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
