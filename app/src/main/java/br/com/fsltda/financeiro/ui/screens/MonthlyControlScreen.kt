package br.com.fsltda.financeiro.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.fsltda.financeiro.domain.FinanceEngine
import br.com.fsltda.financeiro.model.AccountLiquidityShare
import br.com.fsltda.financeiro.model.BankAccount
import br.com.fsltda.financeiro.model.ControlPendingBill
import br.com.fsltda.financeiro.model.MonthlyControlHealth
import br.com.fsltda.financeiro.model.PaydayAllowanceInfo
import br.com.fsltda.financeiro.model.PaydayMode
import br.com.fsltda.financeiro.model.Transaction
import br.com.fsltda.financeiro.ui.MainUiState
import br.com.fsltda.financeiro.ui.components.GlassCard
import br.com.fsltda.financeiro.ui.components.MonthSelectorBar
import br.com.fsltda.financeiro.ui.components.accountIconVector
import br.com.fsltda.financeiro.ui.theme.FsTheme
import kotlin.math.abs
import kotlin.math.max

private enum class ControlSubTab(val label: String, val icon: ImageVector) {
    RITMO("Ritmo", Icons.Rounded.CalendarMonth),
    CONTAS("Contas", Icons.Rounded.AccountBalance),
    SAUDE("Saúde", Icons.Rounded.Shield)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MonthlyControlScreen(
    state: MainUiState,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onAccountBalanceChange: (String, Double) -> Unit,
    onAddAccount: (String, String, Double, () -> Unit) -> Unit,
    onRemoveAccount: (String) -> Unit,
    onPaydayDayChange: (Int) -> Unit,
    onPaydayModeChange: (PaydayMode) -> Unit,
    onTogglePaid: (Transaction) -> Unit
) {
    val c = FsTheme.colors

    val health = remember(
        state.transactions,
        state.accounts,
        state.selectedYear,
        state.selectedMonth,
        state.paydayDay
    ) {
        FinanceEngine.calculateMonthlyControlHealth(
            transactions = state.transactions,
            accounts = state.accounts,
            year = state.selectedYear,
            monthZeroBased = state.selectedMonth,
            payday = state.paydayDay
        )
    }

    val allowance = remember(
        health.totalBankBalance,
        health.pendingExpensesTotal,
        state.paydayDay,
        state.paydayMode
    ) {
        FinanceEngine.calculatePaydayAllowance(
            totalBankBalance = health.totalBankBalance,
            pendingExpenses = health.pendingExpensesTotal,
            payday = state.paydayDay,
            useAfterPending = state.paydayMode == PaydayMode.AFTER_PENDING
        )
    }

    val actualDailySpend = remember(state.transactions, state.selectedYear, state.selectedMonth) {
        val monthExpenses = state.transactions
            .filter {
                FinanceEngine.normalizeTransactionType(it.type) == "expense" &&
                    FinanceEngine.isTransactionInMonth(it, state.selectedYear, state.selectedMonth)
            }
            .sumOf { it.amount }
        val today = java.time.LocalDate.now()
        val ym = java.time.YearMonth.of(state.selectedYear, state.selectedMonth + 1)
        val elapsedDays = when {
            ym.year == today.year && ym.monthValue == today.monthValue -> today.dayOfMonth
            else -> ym.lengthOfMonth()
        }.coerceAtLeast(1)
        monthExpenses / elapsedDays.toDouble()
    }

    val accountPalette = remember(c.isDark) {
        listOf(
            c.primary,
            c.info,
            c.warning,
            Color(0xFF60A5FA),
            Color(0xFFA78BFA),
            Color(0xFFFB7185)
        )
    }

    var activeSubTab by rememberSaveable { mutableStateOf(ControlSubTab.RITMO) }
    var expandedAccountId by rememberSaveable { mutableStateOf<String?>(null) }
    var showAddAccountDialog by remember { mutableStateOf(false) }
    var accountPendingDelete by remember { mutableStateOf<BankAccount?>(null) }
    var showPaydaySelector by remember { mutableStateOf(false) }
    var showAllPendingBills by rememberSaveable { mutableStateOf(false) }

    val urgentBills = remember(health.pendingBills) {
        health.pendingBills.filter { it.isOverdue || it.isBeforeNextPayday }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                MonthSelectorBar(
                    year = state.selectedYear,
                    monthZeroBased = state.selectedMonth,
                    onPrevMonth = onPrevMonth,
                    onNextMonth = onNextMonth
                )
            }

            // Hero Fixo Compacto — Saldo Livre + Limite/Dia
            item {
                CfoControlHero(
                    health = health,
                    allowance = allowance,
                    isPrivacyMode = state.isPrivacyMode
                )
            }

            // 3 Sub-abas Modulares (Ritmo · Contas · Saúde)
            item {
                CfoSubTabSwitcher(
                    activeSubTab = activeSubTab,
                    pendingCount = urgentBills.size.takeIf { it > 0 } ?: health.pendingBills.size,
                    hasUrgentBills = urgentBills.isNotEmpty(),
                    onSelect = { activeSubTab = it }
                )
            }

            when (activeSubTab) {
                ControlSubTab.RITMO -> {
                    item {
                        CfoRitmoPanel(
                            state = state,
                            allowance = allowance,
                            actualDailySpend = actualDailySpend,
                            showPaydaySelector = showPaydaySelector,
                            onShowPaydaySelector = { showPaydaySelector = it },
                            onPaydayDayChange = onPaydayDayChange,
                            onPaydayModeChange = onPaydayModeChange
                        )
                    }
                }

                ControlSubTab.CONTAS -> {
                    item {
                        LiquidityDistributionCard(
                            health = health,
                            palette = accountPalette,
                            isPrivacyMode = state.isPrivacyMode
                        )
                    }

                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "Saldos das Contas (${state.accounts.size})",
                                    color = c.textMain,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    style = TextStyle(fontFeatureSettings = "tnum")
                                )
                                Text(
                                    text = "Toque em uma conta para ajustar ou remover",
                                    color = c.textMuted,
                                    fontSize = 11.sp
                                )
                            }
                            FilledTonalButton(
                                onClick = { showAddAccountDialog = true },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Nova", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    items(
                        items = health.accountShares,
                        key = { it.account.id }
                    ) { share ->
                        val colorIdx = health.accountShares.indexOfFirst { it.account.id == share.account.id }
                            .coerceAtLeast(0)
                        val stripeColor = accountPalette[colorIdx % accountPalette.size]
                        BankAccountModularCard(
                            share = share,
                            stripeColor = stripeColor,
                            isExpanded = expandedAccountId == share.account.id,
                            hideValues = state.isPrivacyMode,
                            canRemove = state.accounts.size > 1,
                            onToggleExpand = {
                                expandedAccountId = if (expandedAccountId == share.account.id) null else share.account.id
                            },
                            onBalanceEdited = { onAccountBalanceChange(share.account.id, it) },
                            onRemove = { accountPendingDelete = share.account }
                        )
                    }
                }

                ControlSubTab.SAUDE -> {
                    item {
                        HealthDiagnosticCard(
                            health = health,
                            paydayDay = state.paydayDay,
                            isPrivacyMode = state.isPrivacyMode
                        )
                    }

                    val displayedBills = if (showAllPendingBills || urgentBills.isEmpty()) {
                        health.pendingBills
                    } else {
                        urgentBills
                    }
                    val hasLaterBills = health.pendingBills.size > urgentBills.size
                    val laterCount = health.pendingBills.size - urgentBills.size

                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (showAllPendingBills || !hasLaterBills) {
                                    "Obrigações do Mês (${displayedBills.size})"
                                } else if (urgentBills.isNotEmpty()) {
                                    "Urgentes até dia ${"%02d".format(state.paydayDay)} (${urgentBills.size})"
                                } else {
                                    "Após o pagamento (${laterCount})"
                                },
                                color = c.textMain,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                modifier = Modifier.weight(1f)
                            )
                            if (hasLaterBills && urgentBills.isNotEmpty()) {
                                Surface(
                                    onClick = { showAllPendingBills = !showAllPendingBills },
                                    color = if (showAllPendingBills) c.primarySoft else c.bgCard,
                                    border = BorderStroke(1.dp, if (showAllPendingBills) c.primary else c.border),
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text(
                                        text = if (showAllPendingBills) "Só urgentes" else "Ver todas (${health.pendingBills.size})",
                                        color = if (showAllPendingBills) c.primary else c.textMuted,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (health.pendingBills.isEmpty()) {
                        item {
                            Surface(
                                color = c.successSoft,
                                border = BorderStroke(1.dp, c.success.copy(alpha = 0.35f)),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = c.success,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "Nenhuma conta pendente neste mês.",
                                        color = c.success,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    } else {
                        if (urgentBills.isEmpty() && !showAllPendingBills) {
                            item {
                                Surface(
                                    color = c.successSoft,
                                    border = BorderStroke(1.dp, c.success.copy(alpha = 0.35f)),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "Nenhuma conta urgente até o dia ${"%02d".format(state.paydayDay)}.",
                                            color = c.success,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(onClick = { showAllPendingBills = true }) {
                                            Text("Ver $laterCount", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                        if (urgentBills.isNotEmpty() || showAllPendingBills) {
                            items(
                                items = displayedBills,
                                key = { it.transaction.id }
                            ) { bill ->
                                PendingBillControlRow(
                                    bill = bill,
                                    hideValues = state.isPrivacyMode,
                                    onPay = { onTogglePaid(bill.transaction) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddAccountDialog) {
        AddAccountDialog(
            onDismiss = { showAddAccountDialog = false },
            onSave = { name, icon, bal ->
                onAddAccount(name, icon, bal) { showAddAccountDialog = false }
            }
        )
    }

    accountPendingDelete?.let { acc ->
        AlertDialog(
            onDismissRequest = { accountPendingDelete = null },
            containerColor = c.bgCard,
            title = { Text("Remover conta?") },
            text = { Text("Deseja remover a conta \"${acc.name}\"?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (expandedAccountId == acc.id) expandedAccountId = null
                        onRemoveAccount(acc.id)
                        accountPendingDelete = null
                    }
                ) {
                    Text("Remover", color = c.danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { accountPendingDelete = null }) { Text("Cancelar") }
            }
        )
    }
}

@Composable
private fun CfoControlHero(
    health: MonthlyControlHealth,
    allowance: PaydayAllowanceInfo,
    isPrivacyMode: Boolean
) {
    val c = FsTheme.colors
    GlassCard(auroraHero = true, padding = 16.dp, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    text = "SALDO LIVRE",
                    color = c.textMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.7.sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = FinanceEngine.formatMaskedCurrency(health.freeBalance, isPrivacyMode, signed = true),
                    color = if (health.freeBalance >= 0.0) c.success else c.danger,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 22.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Contas ${FinanceEngine.formatMaskedCurrency(health.totalBankBalance, isPrivacyMode, signed = true)} · Pend. −${FinanceEngine.formatMaskedCurrency(health.pendingExpensesTotal, isPrivacyMode)}",
                    color = c.textMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "LIMITE/DIA (${allowance.daysUntilPayday}d)",
                    color = c.textMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = FinanceEngine.formatMaskedCurrency(allowance.dailyAllowance, isPrivacyMode),
                    color = if (allowance.isDeficit || allowance.safeBase == 0.0) c.danger else c.info,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 18.sp,
                    maxLines = 1,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    color = c.bgCard.copy(alpha = if (c.isDark) 0.72f else 0.90f),
                    border = BorderStroke(1.dp, c.border),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = "Até ${allowance.nextPaydayShort}",
                        color = c.textMain,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CfoSubTabSwitcher(
    activeSubTab: ControlSubTab,
    pendingCount: Int,
    hasUrgentBills: Boolean,
    onSelect: (ControlSubTab) -> Unit
) {
    val c = FsTheme.colors
    Surface(
        color = c.bgCard,
        border = BorderStroke(1.dp, c.border),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ControlSubTab.entries.forEach { tab ->
                val selected = tab == activeSubTab
                Surface(
                    color = if (selected) c.primarySoft else Color.Transparent,
                    border = if (selected) BorderStroke(1.dp, c.primary.copy(alpha = 0.35f)) else null,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onSelect(tab) }
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 9.dp, horizontal = 6.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = null,
                            tint = if (selected) c.primary else c.textMuted,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = tab.label,
                            color = if (selected) c.primary else c.textMuted,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (tab == ControlSubTab.SAUDE && pendingCount > 0) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Surface(
                                color = if (hasUrgentBills) c.dangerSoft else c.warningSoft,
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    text = "$pendingCount",
                                    color = if (hasUrgentBills) c.danger else c.warning,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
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
private fun CfoRitmoPanel(
    state: MainUiState,
    allowance: PaydayAllowanceInfo,
    actualDailySpend: Double,
    showPaydaySelector: Boolean,
    onShowPaydaySelector: (Boolean) -> Unit,
    onPaydayDayChange: (Int) -> Unit,
    onPaydayModeChange: (PaydayMode) -> Unit
) {
    val c = FsTheme.colors
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = "Controle até Dia ${"%02d".format(state.paydayDay)}",
                    color = c.textMain,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
                Text(
                    text = "Próx. pagto ${allowance.nextPaydayFull}",
                    color = c.primary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Surface(
                    color = c.bgElevated,
                    border = BorderStroke(1.dp, c.border),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = state.paydayDay > 1) {
                            onPaydayDayChange((state.paydayDay - 1).coerceIn(1, 28))
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "−",
                            color = if (state.paydayDay > 1) c.textMain else c.textMuted.copy(alpha = 0.4f),
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }
                }

                Box {
                    OutlinedButton(
                        onClick = { onShowPaydaySelector(true) },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text(
                            text = "Dia ${"%02d".format(state.paydayDay)} ▾",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }
                    DropdownMenu(
                        expanded = showPaydaySelector,
                        onDismissRequest = { onShowPaydaySelector(false) },
                        modifier = Modifier.heightIn(max = 260.dp)
                    ) {
                        (1..28).forEach { d ->
                            DropdownMenuItem(
                                text = { Text("Dia ${"%02d".format(d)}") },
                                onClick = {
                                    onPaydayDayChange(d)
                                    onShowPaydaySelector(false)
                                }
                            )
                        }
                    }
                }

                Surface(
                    color = c.bgElevated,
                    border = BorderStroke(1.dp, c.border),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = state.paydayDay < 28) {
                            onPaydayDayChange((state.paydayDay + 1).coerceIn(1, 28))
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "+",
                            color = if (state.paydayDay < 28) c.textMain else c.textMuted.copy(alpha = 0.4f),
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Seletor segmentado de base (Contas vs Após pendências)
        Surface(
            color = c.bgInput,
            border = BorderStroke(1.dp, c.border),
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(
                    PaydayMode.ACCOUNTS to "Saldo em contas",
                    PaydayMode.AFTER_PENDING to "Após pendências"
                ).forEach { (mode, title) ->
                    val selected = state.paydayMode == mode
                    Surface(
                        color = if (selected) c.primarySoft else Color.Transparent,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { onPaydayModeChange(mode) }
                    ) {
                        Text(
                            text = title,
                            color = if (selected) c.primary else c.textMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(vertical = 7.dp, horizontal = 8.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (allowance.isDeficit) {
            Surface(
                color = c.dangerSoft,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Saldo insuficiente (${FinanceEngine.formatMaskedCurrency(allowance.baseAmount, state.isPrivacyMode, signed = true)}). Evite novos gastos até ${allowance.nextPaydayFull}.",
                    color = c.danger,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    modifier = Modifier.padding(10.dp)
                )
            }
        } else {
            Text(
                text = "Base disponível: ${FinanceEngine.formatMaskedCurrency(allowance.baseAmount, state.isPrivacyMode, signed = true)} até ${allowance.nextPaydayFull}",
                color = c.textMuted,
                fontSize = 12.sp,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = c.bgInput,
                border = BorderStroke(1.dp, c.border),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                val overDailyPace = allowance.isDeficit || (allowance.dailyAllowance >= 0.0 && actualDailySpend > allowance.dailyAllowance + 0.01)
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "Ritmo real/dia",
                        color = c.textMuted,
                        fontSize = 11.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = FinanceEngine.formatMaskedCurrency(actualDailySpend, state.isPrivacyMode),
                        color = if (overDailyPace) c.danger else c.success,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 17.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                    Text(
                        text = when {
                            allowance.isDeficit -> "acima do saldo"
                            overDailyPace -> "acima do limite/dia"
                            else -> "dentro do limite/dia"
                        },
                        color = if (overDailyPace) c.danger else c.textMuted,
                        fontSize = 10.sp
                    )
                }
            }

            Surface(
                color = c.bgInput,
                border = BorderStroke(1.dp, c.border),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = if (allowance.daysUntilPayday <= 7) "Restante" else "Semanal (7d)",
                        color = c.textMuted,
                        fontSize = 11.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = FinanceEngine.formatMaskedCurrency(allowance.weeklyAllowance, state.isPrivacyMode),
                        color = if (allowance.isDeficit || allowance.safeBase == 0.0) c.danger else c.info,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 17.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                    Text(
                        text = if (allowance.daysUntilPayday <= 7) "até o pagamento" else "por bloco de 7 dias",
                        color = c.textMuted,
                        fontSize = 10.sp
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Ciclo: ${allowance.prevPaydayShort} → ${allowance.nextPaydayShort}",
                color = c.textMuted,
                fontSize = 11.sp,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
            Text(
                text = "${allowance.cycleElapsedPct}% percorrido",
                color = c.textMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }
        Spacer(modifier = Modifier.height(5.dp))
        LinearProgressIndicator(
            progress = { (allowance.cycleElapsedPct / 100f).coerceIn(0f, 1f) },
            color = c.primary,
            trackColor = c.border,
            gapSize = 0.dp,
            drawStopIndicator = {},
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(999.dp))
        )

        if (allowance.weeklySlices.isNotEmpty()) {
            Spacer(modifier = Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                allowance.weeklySlices.forEachIndexed { idx, slice ->
                    val isFirst = idx == 0
                    Surface(
                        color = if (isFirst) c.primarySoft.copy(alpha = if (c.isDark) 0.55f else 0.72f) else c.bgInput,
                        border = BorderStroke(
                            1.dp,
                            if (isFirst) c.primary.copy(alpha = 0.38f) else c.border
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "${slice.label} (${slice.days} ${if (slice.days == 1) "dia" else "dias"})",
                                    color = if (isFirst) c.primary else c.textMain,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    style = TextStyle(fontFeatureSettings = "tnum")
                                )
                                Text(
                                    text = slice.rangeLabel,
                                    color = c.textMuted,
                                    fontSize = 11.sp,
                                    style = TextStyle(fontFeatureSettings = "tnum")
                                )
                            }
                            Text(
                                text = FinanceEngine.formatMaskedCurrency(slice.amount, state.isPrivacyMode),
                                color = c.textMain,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.sp,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiquidityDistributionCard(
    health: MonthlyControlHealth,
    palette: List<Color>,
    isPrivacyMode: Boolean
) {
    val c = FsTheme.colors
    val positiveSum = remember(health.accountShares) {
        health.accountShares.sumOf { max(0.0, it.account.balance) }
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Distribuição de Liquidez",
                color = c.textMain,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
            Text(
                text = FinanceEngine.formatMaskedCurrency(health.totalBankBalance, isPrivacyMode, signed = true),
                color = if (health.totalBankBalance >= 0.0) c.success else c.danger,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.sp,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(c.bgInput)
        ) {
            if (positiveSum > 0.0) {
                health.accountShares.forEachIndexed { idx, share ->
                    val bal = max(0.0, share.account.balance)
                    if (bal > 0.0) {
                        Box(
                            modifier = Modifier
                                .weight((bal / positiveSum).toFloat().coerceAtLeast(0.02f))
                                .fillMaxHeight()
                                .background(palette[idx % palette.size])
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        val visibleLegend = remember(health.accountShares) {
            if (health.accountShares.size <= 6) {
                health.accountShares.mapIndexed { idx, share ->
                    Triple(share.account.name, share.sharePercent, palette[idx % palette.size])
                }
            } else {
                val topFive = health.accountShares.take(5).mapIndexed { idx, share ->
                    Triple(share.account.name, share.sharePercent, palette[idx % palette.size])
                }
                val othersPct = (100 - topFive.sumOf { it.second }).coerceAtLeast(0)
                topFive + Triple("Outros", othersPct, c.textMuted)
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            visibleLegend.forEach { (name, pct, dotColor) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Text(
                        text = "$name $pct%",
                        color = c.textMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
            }
        }
    }
}

@Composable
private fun BankAccountModularCard(
    share: AccountLiquidityShare,
    stripeColor: Color,
    isExpanded: Boolean,
    hideValues: Boolean,
    canRemove: Boolean,
    onToggleExpand: () -> Unit,
    onBalanceEdited: (Double) -> Unit,
    onRemove: () -> Unit
) {
    val c = FsTheme.colors
    val account = share.account
    var textValue by remember(account.id) {
        mutableStateOf(if (account.balance == 0.0) "" else "%.2f".format(account.balance).replace('.', ','))
    }
    LaunchedEffect(account.id, account.balance) {
        if (abs(FinanceEngine.parseAmount(textValue) - account.balance) > 0.005) {
            textValue = if (account.balance == 0.0) "" else "%.2f".format(account.balance).replace('.', ',')
        }
    }

    Surface(
        color = if (c.isDark) c.bgCard.copy(alpha = 0.88f) else c.bgCard,
        border = BorderStroke(1.dp, if (isExpanded) stripeColor.copy(alpha = 0.65f) else c.border),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .drawBehind {
                drawRect(
                    color = stripeColor,
                    size = Size(3.5.dp.toPx(), size.height)
                )
            }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = c.bgElevated,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = accountIconVector(account.icon),
                            contentDescription = null,
                            tint = stripeColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = account.name,
                        color = c.textMain,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${share.sharePercent}% do total",
                        color = c.textMuted,
                        fontSize = 11.sp,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }

                Text(
                    text = FinanceEngine.formatMaskedCurrency(account.balance, hideValues, signed = true),
                    color = if (account.balance >= 0.0) c.success else c.danger,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )

                Icon(
                    imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.Edit,
                    contentDescription = if (isExpanded) "Recolher" else "Editar saldo",
                    tint = if (isExpanded) stripeColor else c.textMuted,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HorizontalDivider(color = c.border.copy(alpha = 0.7f))

                    if (hideValues) {
                        Text(
                            text = "Desative o modo privacidade (👁) para editar o saldo.",
                            color = c.warning,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    } else {
                        OutlinedTextField(
                            value = textValue,
                            onValueChange = { raw ->
                                textValue = raw
                                onBalanceEdited(FinanceEngine.parseAmount(raw))
                            },
                            label = { Text("Saldo em conta (R$)", fontSize = 12.sp) },
                            placeholder = { Text("0,00", fontSize = 12.sp) },
                            textStyle = TextStyle(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            QuickAdjustChip(
                                label = "−R$ 100",
                                containerColor = c.dangerSoft,
                                contentColor = c.danger,
                                modifier = Modifier.weight(1f)
                            ) {
                                onBalanceEdited(max(0.0, account.balance - 100.0))
                            }
                            QuickAdjustChip(
                                label = "+R$ 100",
                                containerColor = c.successSoft,
                                contentColor = c.success,
                                modifier = Modifier.weight(1f)
                            ) {
                                onBalanceEdited(account.balance + 100.0)
                            }
                            QuickAdjustChip(
                                label = "+R$ 500",
                                containerColor = c.successSoft,
                                contentColor = c.success,
                                modifier = Modifier.weight(1f)
                            ) {
                                onBalanceEdited(account.balance + 500.0)
                            }
                        }
                    }

                    if (canRemove) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = onRemove,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = null,
                                    tint = c.danger,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Remover conta", color = c.danger, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickAdjustChip(
    label: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            color = contentColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
            style = TextStyle(fontFeatureSettings = "tnum"),
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp)
        )
    }
}

@Composable
private fun HealthDiagnosticCard(
    health: MonthlyControlHealth,
    paydayDay: Int,
    isPrivacyMode: Boolean
) {
    val c = FsTheme.colors
    val (statusLabel, statusFg, statusBg) = when {
        health.freeBalance < 0.0 || health.commitmentPercent > 75 -> Triple("Alerta", c.danger, c.dangerSoft)
        health.commitmentPercent > 45 || (health.runwayMonths != null && health.runwayMonths < 2.0) -> Triple("Atenção", c.warning, c.warningSoft)
        else -> Triple("Saudável", c.success, c.successSoft)
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Diagnóstico de Saúde",
                color = c.textMain,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
            Surface(
                color = statusBg,
                border = BorderStroke(1.dp, statusFg.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(999.dp)
            ) {
                Text(
                    text = statusLabel,
                    color = statusFg,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = c.bgInput,
                border = BorderStroke(1.dp, c.border),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("Fôlego Reserva", color = c.textMuted, fontSize = 11.sp)
                    Spacer(modifier = Modifier.height(4.dp))
                    val runwayText = if (isPrivacyMode && health.runwayMonths != null) {
                        "••• meses"
                    } else {
                        health.runwayMonths?.let {
                            String.format(FinanceEngine.LOCALE_PT_BR, "%.1f meses", it)
                        } ?: "—"
                    }
                    val runwayColor = when {
                        health.runwayMonths == null -> c.textMuted
                        health.runwayMonths >= 3.0 -> c.success
                        health.runwayMonths >= 1.5 -> c.warning
                        else -> c.danger
                    }
                    Text(
                        text = runwayText,
                        color = runwayColor,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 17.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                    Text(
                        text = if (health.usedEssentialCategoriesOnly) "gastos essenciais/mês" else "média mensal de gastos",
                        color = c.textMuted,
                        fontSize = 10.sp
                    )
                }
            }

            Surface(
                color = c.bgInput,
                border = BorderStroke(1.dp, c.border),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("Comprometido", color = c.textMuted, fontSize = 11.sp)
                    Spacer(modifier = Modifier.height(4.dp))
                    val commitColor = when {
                        health.commitmentPercent > 75 -> c.danger
                        health.commitmentPercent > 45 -> c.warning
                        else -> c.success
                    }
                    Text(
                        text = "${health.commitmentPercent}%",
                        color = commitColor,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 17.sp,
                        maxLines = 1,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                    Text(
                        text = "${FinanceEngine.formatMaskedCurrency(health.pendingExpensesTotal, isPrivacyMode)} / ${FinanceEngine.formatMaskedCurrency(health.totalBankBalance, isPrivacyMode)}",
                        color = c.textMuted,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        val restOfMonth = max(0.0, health.pendingExpensesTotal - health.pendingBeforePaydayTotal)
        Surface(
            color = c.bgInput,
            border = BorderStroke(1.dp, c.border),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Vence até dia ${"%02d".format(paydayDay)}",
                        color = c.textMuted,
                        fontSize = 11.sp,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                    Text(
                        text = FinanceEngine.formatMaskedCurrency(health.pendingBeforePaydayTotal, isPrivacyMode),
                        color = if (health.pendingBeforePaydayTotal > 0.0) c.danger else c.success,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }

                Column(horizontalAlignment = Alignment.End, modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Restante do mês",
                        color = c.textMuted,
                        fontSize = 11.sp
                    )
                    Text(
                        text = FinanceEngine.formatMaskedCurrency(restOfMonth, isPrivacyMode),
                        color = c.textMain,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
            }
        }
    }
}

@Composable
private fun PendingBillControlRow(
    bill: ControlPendingBill,
    hideValues: Boolean,
    onPay: () -> Unit
) {
    val c = FsTheme.colors
    val stripeColor = if (bill.isOverdue || bill.isBeforeNextPayday) c.danger else c.warning
    val dueBadgeText = when {
        bill.isOverdue -> "Vencida (${bill.dueDateShort})"
        bill.isBeforeNextPayday -> "Dia ${bill.dueDateShort} · Antes pagto"
        else -> "Dia ${bill.dueDateShort} · Próx. ciclo"
    }

    Surface(
        color = if (c.isDark) c.bgCard.copy(alpha = 0.88f) else c.bgCard,
        border = BorderStroke(1.dp, c.border),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .drawBehind {
                drawRect(
                    color = stripeColor,
                    size = Size(3.5.dp.toPx(), size.height)
                )
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 10.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = bill.transaction.description,
                    color = c.textMain,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${bill.transaction.category.ifBlank { "Outros" }} • $dueBadgeText",
                    color = if (bill.isOverdue || bill.isBeforeNextPayday) c.danger else c.textMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }

            Text(
                text = FinanceEngine.formatMaskedCurrency(bill.transaction.amount, hideValues),
                color = c.danger,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 13.sp,
                style = TextStyle(fontFeatureSettings = "tnum")
            )

            Surface(
                color = c.primarySoft,
                border = BorderStroke(1.dp, c.primary.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onPay)
            ) {
                Text(
                    text = "Pagar",
                    color = c.primary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun AddAccountDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, Double) -> Unit
) {
    val c = FsTheme.colors
    val iconChoices = listOf(
        "ri-bank-line" to "Banco",
        "ri-wallet-3-line" to "Carteira",
        "ri-smartphone-line" to "Conta Digital",
        "ri-bank-card-line" to "Cartão",
        "ri-safe-2-line" to "Reserva"
    )
    var name by remember { mutableStateOf("") }
    var selectedIcon by remember { mutableStateOf(iconChoices.first().first) }
    var balanceText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.bgCard,
        title = { Text("Nova Conta", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nome (ex.: C6 BANK)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = balanceText,
                    onValueChange = { balanceText = it },
                    label = { Text("Saldo atual (R$)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Ícone:", fontSize = 12.sp, color = c.textMuted)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    iconChoices.forEach { (remix, _) ->
                        FilterChip(
                            selected = selectedIcon == remix,
                            onClick = { selectedIcon = remix },
                            label = {
                                Icon(
                                    imageVector = accountIconVector(remix),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                shape = RoundedCornerShape(12.dp),
                onClick = {
                    onSave(name, selectedIcon, FinanceEngine.parseAmount(balanceText))
                }
            ) {
                Text("Adicionar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}
