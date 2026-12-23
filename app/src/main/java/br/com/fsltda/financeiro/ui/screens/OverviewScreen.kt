package br.com.fsltda.financeiro.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.fsltda.financeiro.domain.FinanceEngine
import br.com.fsltda.financeiro.model.*
import br.com.fsltda.financeiro.ui.MainUiState
import br.com.fsltda.financeiro.ui.components.*
import br.com.fsltda.financeiro.ui.theme.FsTheme
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverviewScreen(
    state: MainUiState,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onSaveBudget: (String, Double, () -> Unit) -> Unit,
    onDeleteBudget: (String) -> Unit,
    onCreateGoal: (String, Double, Double, String?, () -> Unit) -> Unit,
    onDeleteGoal: (String) -> Unit,
    onOpenGoalDeposits: (Goal) -> Unit,
    onCloseGoalDeposits: () -> Unit,
    onSaveGoalContribution: (String?, Double, String) -> Unit,
    onDeleteGoalContribution: (String) -> Unit,
    onOpenPendingTransactions: () -> Unit = {}
) {
    val c = FsTheme.colors

    val monthTx = remember(state.transactions, state.selectedYear, state.selectedMonth) {
        state.transactions.filter {
            FinanceEngine.isTransactionInMonth(it, state.selectedYear, state.selectedMonth)
        }
    }

    val totalIncome = remember(monthTx) {
        monthTx.filter { FinanceEngine.normalizeTransactionType(it.type) == "income" }.sumOf { it.amount }
    }
    val totalExpense = remember(monthTx) {
        monthTx.filter { FinanceEngine.normalizeTransactionType(it.type) == "expense" }.sumOf { it.amount }
    }
    val pendingExpense = remember(monthTx) {
        monthTx.filter {
            FinanceEngine.normalizeTransactionType(it.type) == "expense" &&
                FinanceEngine.normalizeStatus(it.paidStatus) == "pending"
        }.sumOf { it.amount }
    }
    val monthBalance = totalIncome - totalExpense

    val barPoints = remember(state.transactions, state.selectedYear, state.selectedMonth) {
        FinanceEngine.buildMonthlyCashFlowHistory(state.transactions, state.selectedYear, state.selectedMonth, 6)
    }
    val categorySlices = remember(state.transactions, state.selectedYear, state.selectedMonth) {
        FinanceEngine.buildCategoryBreakdown(state.transactions, state.selectedYear, state.selectedMonth)
    }
    val insights = remember(state.transactions, state.budgets, state.selectedYear, state.selectedMonth) {
        FinanceEngine.generateInsights(
            transactions = state.transactions,
            year = state.selectedYear,
            monthZeroBased = state.selectedMonth,
            budgets = state.budgets
        )
    }
    val variationReport = remember(state.transactions, state.selectedYear, state.selectedMonth) {
        FinanceEngine.compareTransactionsMonthOverMonth(state.transactions, state.selectedYear, state.selectedMonth)
    }
    val budgetStatuses = remember(state.budgets, state.transactions, state.selectedYear, state.selectedMonth) {
        FinanceEngine.generateBudgetStatus(state.budgets, state.transactions, state.selectedYear, state.selectedMonth)
    }
    val totalBankBalance = remember(state.accounts) {
        state.accounts.sumOf { it.balance }
    }
    val projection = remember(state.transactions, state.selectedYear, state.selectedMonth, totalBankBalance) {
        FinanceEngine.projectCashFlow(
            transactions = state.transactions,
            year = state.selectedYear,
            monthZeroBased = state.selectedMonth,
            monthsAhead = 3,
            currentBankBalance = totalBankBalance
        )
    }

    var showBudgetDialog by remember { mutableStateOf(false) }
    var showGoalDialog by remember { mutableStateOf(false) }
    var showVariationSheet by remember { mutableStateOf(false) }
    var goalPendingDelete by remember { mutableStateOf<Goal?>(null) }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 116.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                MonthSelectorBar(
                    year = state.selectedYear,
                    monthZeroBased = state.selectedMonth,
                    onPrevMonth = onPrevMonth,
                    onNextMonth = onNextMonth,
                    variationReport = variationReport,
                    onVariationClick = { showVariationSheet = true }
                )
            }

            // KPIs do Mês — Hero Obsidian Tech com Sparkline
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        padding = 18.dp,
                        highlightAccent = true,
                        auroraHero = true
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = "SALDO DO MÊS",
                                    color = c.textMuted,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = FinanceEngine.formatMaskedCurrency(monthBalance, state.isPrivacyMode, signed = true),
                                    color = if (monthBalance >= 0) c.success else c.danger,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 30.sp,
                                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Surface(
                                color = if (monthBalance >= 0) c.successSoft else c.dangerSoft,
                                border = BorderStroke(
                                    1.dp,
                                    (if (monthBalance >= 0) c.success else c.danger).copy(alpha = 0.35f)
                                ),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(
                                    imageVector = if (monthBalance >= 0) {
                                        Icons.AutoMirrored.Rounded.TrendingUp
                                    } else {
                                        Icons.AutoMirrored.Rounded.TrendingDown
                                    },
                                    contentDescription = null,
                                    tint = if (monthBalance >= 0) c.success else c.danger,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        if (!state.isPrivacyMode) {
                            Spacer(modifier = Modifier.height(10.dp))
                            BalanceSparkline(
                                values = barPoints.map { it.income - it.expense },
                                positive = monthBalance >= 0.0
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        GlassCard(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            padding = 14.dp
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.ArrowDownward,
                                    contentDescription = null,
                                    tint = c.success,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Receitas", color = c.textMuted, fontSize = 12.sp)
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = FinanceEngine.formatMaskedCurrency(totalIncome, state.isPrivacyMode),
                                color = c.success,
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        GlassCard(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            padding = 14.dp
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.ArrowUpward,
                                    contentDescription = null,
                                    tint = c.danger,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Despesas", color = c.textMuted, fontSize = 12.sp)
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = FinanceEngine.formatMaskedCurrency(totalExpense, state.isPrivacyMode),
                                color = c.danger,
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (pendingExpense > 0.0) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Surface(
                                    onClick = onOpenPendingTransactions,
                                    color = c.warningSoft,
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text(
                                        text = "Pend.: ${FinanceEngine.formatMaskedCurrency(pendingExpense, state.isPrivacyMode)} →",
                                        color = c.warning,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Gráfico de Barras
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    MonthlyCashFlowBarChart(points = barPoints, hideValues = state.isPrivacyMode)
                }
            }

            // Gráfico Donut por Categoria
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    CategoryDonutChart(slices = categorySlices, hideValues = state.isPrivacyMode)
                }
            }

            // Radar do Mês (Alertas acionáveis sem redundância)
            if (insights.isNotEmpty() && !state.isPrivacyMode) {
                item {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = c.primary, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Radar do Mês", color = c.textMain, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            insights.forEach { item ->
                                val (bg, fg) = when (item.severity) {
                                    InsightSeverity.SUCCESS -> c.successSoft to c.success
                                    InsightSeverity.WARNING -> c.warningSoft to c.warning
                                    InsightSeverity.INFO -> c.primarySoft to c.info
                                }
                                Surface(
                                    color = bg,
                                    border = BorderStroke(1.dp, fg.copy(alpha = 0.28f)),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(item.title, color = fg, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(item.message, color = c.textMain, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Orçamentos por Categoria
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Orçamentos do Mês", color = c.textMain, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("Limites de gastos por categoria", color = c.textMuted, fontSize = 11.sp)
                        }
                        FilledTonalButton(
                            onClick = { showBudgetDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Definir", fontSize = 12.sp)
                        }
                    }

                Spacer(modifier = Modifier.height(12.dp))

                if (budgetStatuses.isEmpty()) {
                    Text(
                        text = "Nenhum orçamento configurado para este mês.",
                        color = c.textMuted,
                        fontSize = 13.sp
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        budgetStatuses.forEach { bs ->
                            val barColor = when (bs.health) {
                                BudgetHealth.DANGER -> c.danger
                                BudgetHealth.WARNING -> c.warning
                                BudgetHealth.OK -> c.success
                            }
                            Surface(
                                color = c.bgInput,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${FinanceEngine.categoryEmoji(bs.budget.category)} ${bs.budget.category}",
                                            color = c.textMain,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = "${bs.percentage.roundToInt()}%",
                                                color = barColor,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp
                                            )
                                            IconButton(
                                                onClick = { onDeleteBudget(bs.budget.id) },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Close,
                                                    contentDescription = "Remover orçamento",
                                                    tint = c.textMuted,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                    LinearProgressIndicator(
                                        progress = { (bs.percentage / 100.0).toFloat().coerceIn(0f, 1f) },
                                        color = barColor,
                                        trackColor = c.border,
                                        gapSize = 0.dp,
                                        drawStopIndicator = {},
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(7.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                    )
                                    Spacer(modifier = Modifier.height(5.dp))
                                    Text(
                                        text = "${FinanceEngine.formatMaskedCurrency(bs.spent, state.isPrivacyMode)} de ${FinanceEngine.formatMaskedCurrency(bs.budget.amount, state.isPrivacyMode)}",
                                        color = c.textMuted,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }

            // Metas Financeiras
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Metas Financeiras", color = c.textMain, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("Acompanhe objetivos e aportes", color = c.textMuted, fontSize = 11.sp)
                        }
                        FilledTonalButton(
                            onClick = { showGoalDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Flag, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Nova Meta", fontSize = 12.sp)
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    if (state.goals.isEmpty()) {
                        Text(
                            text = "Nenhuma meta cadastrada ainda.",
                            color = c.textMuted,
                            fontSize = 13.sp
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            state.goals.forEach { goal ->
                                val pct = if (goal.targetAmount > 0) {
                                    ((goal.currentAmount / goal.targetAmount) * 100.0).coerceAtLeast(0.0)
                                } else 0.0
                                val reached = goal.currentAmount >= goal.targetAmount && goal.targetAmount > 0

                                Surface(
                                    color = c.bgInput,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = goal.name,
                                                    color = c.textMain,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 14.sp
                                                )
                                                if (!goal.deadline.isNullOrBlank()) {
                                                    Text(
                                                        text = "Prazo: ${FinanceEngine.formatDateBR(goal.deadline)}",
                                                        color = c.textMuted,
                                                        fontSize = 11.sp
                                                    )
                                                }
                                            }
                                            Text(
                                                text = "${pct.roundToInt()}%",
                                                color = if (reached) c.success else c.primary,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 14.sp
                                            )
                                        }

                                        Spacer(modifier = Modifier.height(8.dp))

                                        LinearProgressIndicator(
                                            progress = { (pct / 100.0).toFloat().coerceIn(0f, 1f) },
                                            color = if (reached) c.success else c.primary,
                                            trackColor = c.border,
                                            gapSize = 0.dp,
                                            drawStopIndicator = {},
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(8.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                        )

                                        Spacer(modifier = Modifier.height(8.dp))

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "${FinanceEngine.formatMaskedCurrency(goal.currentAmount, state.isPrivacyMode)} / ${FinanceEngine.formatMaskedCurrency(goal.targetAmount, state.isPrivacyMode)}",
                                                color = c.textMuted,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f).padding(end = 6.dp)
                                            )
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                OutlinedButton(
                                                    onClick = { onOpenGoalDeposits(goal) },
                                                    shape = RoundedCornerShape(10.dp),
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                    modifier = Modifier.height(34.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Savings, contentDescription = null, modifier = Modifier.size(14.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Aportes", fontSize = 11.sp)
                                                }
                                                IconButton(
                                                    onClick = { goalPendingDelete = goal },
                                                    modifier = Modifier.size(36.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Rounded.DeleteOutline,
                                                        contentDescription = "Excluir meta",
                                                        tint = c.danger,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Projeção de Fluxo de Caixa
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    ProjectionLineChart(projection = projection, hideValues = state.isPrivacyMode)
                }
            }
        }
    }

    if (showBudgetDialog) {
        BudgetFormDialog(
            onDismiss = { showBudgetDialog = false },
            onSave = { cat, amt ->
                onSaveBudget(cat, amt) { showBudgetDialog = false }
            }
        )
    }

    if (showGoalDialog) {
        GoalFormDialog(
            onDismiss = { showGoalDialog = false },
            onSave = { name, target, initial, deadline ->
                onCreateGoal(name, target, initial, deadline) { showGoalDialog = false }
            }
        )
    }

    goalPendingDelete?.let { goal ->
        AlertDialog(
            onDismissRequest = { goalPendingDelete = null },
            containerColor = c.bgCard,
            title = { Text("Excluir meta?") },
            text = { Text("Deseja excluir \"${goal.name}\" e todo o histórico de aportes?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteGoal(goal.id)
                        goalPendingDelete = null
                    }
                ) {
                    Text("Excluir", color = c.danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { goalPendingDelete = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    state.activeGoalForDeposits?.let { activeGoal ->
        GoalDepositsBottomSheet(
            goal = activeGoal,
            contributions = state.activeGoalContributions,
            onDismiss = onCloseGoalDeposits,
            onSaveContribution = onSaveGoalContribution,
            onDeleteContribution = onDeleteGoalContribution
        )
    }

    if (showVariationSheet) {
        VariationBottomSheet(
            report = variationReport,
            onDismiss = { showVariationSheet = false }
        )
    }
}

@Composable
private fun BudgetFormDialog(
    onDismiss: () -> Unit,
    onSave: (String, Double) -> Unit
) {
    val c = FsTheme.colors
    var selectedCategory by remember { mutableStateOf(FinanceEngine.EXPENSE_CATEGORIES.first()) }
    var customCategory by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.bgCard,
        title = { Text("Definir Orçamento Mensal", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box {
                    OutlinedButton(
                        onClick = { expanded = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("${FinanceEngine.categoryEmoji(selectedCategory)} $selectedCategory")
                    }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        FinanceEngine.EXPENSE_CATEGORIES.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text("${FinanceEngine.categoryEmoji(cat)} $cat") },
                                onClick = {
                                    selectedCategory = cat
                                    expanded = false
                                }
                            )
                        }
                    }
                }

                if (selectedCategory == "Outros") {
                    OutlinedTextField(
                        value = customCategory,
                        onValueChange = { customCategory = it },
                        label = { Text("Categoria personalizada") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Limite mensal (R$)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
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
                    val finalCat = if (selectedCategory == "Outros" && customCategory.isNotBlank()) {
                        customCategory.trim()
                    } else selectedCategory
                    onSave(finalCat, FinanceEngine.parseAmount(amountText))
                }
            ) {
                Text("Salvar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
private fun GoalFormDialog(
    onDismiss: () -> Unit,
    onSave: (String, Double, Double, String?) -> Unit
) {
    val c = FsTheme.colors
    var name by remember { mutableStateOf("") }
    var targetText by remember { mutableStateOf("") }
    var initialText by remember { mutableStateOf("") }
    var deadlineText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.bgCard,
        title = { Text("Nova Meta Financeira", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nome da meta (ex.: Reserva)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = targetText,
                    onValueChange = { targetText = it },
                    label = { Text("Valor alvo (R$)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = initialText,
                    onValueChange = { initialText = it },
                    label = { Text("Valor já guardado (opcional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = deadlineText,
                    onValueChange = { deadlineText = it },
                    label = { Text("Prazo AAAA-MM-DD (opcional)") },
                    placeholder = { Text("2027-06-15") },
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
                    onSave(
                        name,
                        FinanceEngine.parseAmount(targetText),
                        FinanceEngine.parseAmount(initialText),
                        deadlineText.trim().takeIf { it.isNotBlank() }
                    )
                }
            ) {
                Text("Criar Meta")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GoalDepositsBottomSheet(
    goal: Goal,
    contributions: List<GoalContribution>,
    onDismiss: () -> Unit,
    onSaveContribution: (String?, Double, String) -> Unit,
    onDeleteContribution: (String) -> Unit
) {
    val c = FsTheme.colors
    val remaining = (goal.targetAmount - goal.currentAmount).coerceAtLeast(0.0)
    val suggestedMonthly = remember(goal) {
        val dl = FinanceEngine.parseIsoDate(goal.deadline)
        val today = LocalDate.now()
        if (dl != null && remaining > 0) {
            val monthsDiff = (dl.year - today.year) * 12 + (dl.monthValue - today.monthValue)
            if (monthsDiff > 0) remaining / (monthsDiff + 1) else remaining
        } else null
    }

    var editingId by remember(goal.id) { mutableStateOf<String?>(null) }
    var amountText by remember(goal.id) {
        mutableStateOf(suggestedMonthly?.let { "%.2f".format(it) }.orEmpty())
    }
    var dateText by remember(goal.id) { mutableStateOf(FinanceEngine.formatDateISO()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = c.bgCard
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Aportes — ${goal.name}",
                color = c.textMain,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp
            )

            Surface(
                color = c.primarySoft,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = when {
                        remaining <= 0.0 -> "Parabéns! Você já atingiu esta meta!"
                        suggestedMonthly != null ->
                            "Faltam ${FinanceEngine.formatCurrency(remaining)}. Sugestão: ${FinanceEngine.formatCurrency(suggestedMonthly)}/mês até o prazo."
                        else -> "Faltam ${FinanceEngine.formatCurrency(remaining)} para atingir o objetivo."
                    },
                    color = c.textMain,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(12.dp)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Valor (R$)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = dateText,
                    onValueChange = { dateText = it },
                    label = { Text("Data") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (editingId != null) {
                    OutlinedButton(
                        onClick = {
                            editingId = null
                            amountText = ""
                            dateText = FinanceEngine.formatDateISO()
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cancelar edição")
                    }
                }
                Button(
                    onClick = {
                        val amt = FinanceEngine.parseAmount(amountText)
                        val cleanDate = dateText.trim()
                        onSaveContribution(editingId, amt, cleanDate)
                        if (amt > 0.0 && cleanDate.isNotBlank()) {
                            editingId = null
                            amountText = ""
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (editingId != null) "Salvar Alteração" else "Registrar Aporte")
                }
            }

            HorizontalDivider(color = c.border)

            Text(
                text = "Histórico de Aportes (${contributions.size})",
                color = c.textMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )

            if (contributions.isEmpty()) {
                Text("Nenhum aporte registrado ainda.", color = c.textMuted, fontSize = 13.sp)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    contributions.forEach { ctr ->
                        Surface(
                            onClick = {
                                editingId = ctr.id
                                amountText = ctr.amount.toString()
                                dateText = ctr.date.take(10)
                            },
                            color = c.bgInput,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = FinanceEngine.formatCurrency(ctr.amount),
                                        color = c.success,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                    Text(
                                        text = FinanceEngine.formatDateBR(ctr.date),
                                        color = c.textMuted,
                                        fontSize = 11.sp
                                    )
                                }
                                IconButton(
                                    onClick = { onDeleteContribution(ctr.id) },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Excluir", tint = c.danger, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VariationBottomSheet(
    report: VariationReport,
    onDismiss: () -> Unit
) {
    val c = FsTheme.colors
    var dirFilter by remember { mutableStateOf("all") }
    var search by remember { mutableStateOf("") }

    val filtered = remember(report, dirFilter, search) {
        val q = search.trim().lowercase(FinanceEngine.LOCALE_PT_BR)
        report.items.filter { item ->
            val matchDir = when (dirFilter) {
                "up" -> item.direction == VariationDirection.UP
                "down" -> item.direction == VariationDirection.DOWN
                else -> true
            }
            val matchSearch = q.isEmpty() ||
                item.description.lowercase(FinanceEngine.LOCALE_PT_BR).contains(q) ||
                item.category.lowercase(FinanceEngine.LOCALE_PT_BR).contains(q)
            matchDir && matchSearch
        }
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
                .imePadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Variação Mensal (${report.prevLabel} → ${report.curLabel})",
                color = c.textMain,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp
            )

            Surface(
                color = c.bgInput,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "↑ ${report.increasesCount} subiram  •  ↓ ${report.decreasesCount} caíram",
                        color = c.textMuted,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "${if (report.netDiff >= 0) "+" else ""}${FinanceEngine.formatSignedCurrency(report.netDiff)}",
                        color = if (report.netDiff > 0) c.danger else c.success,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("all" to "Todas", "up" to "Subiram", "down" to "Caíram").forEach { (key, label) ->
                    FilterChip(
                        selected = dirFilter == key,
                        onClick = { dirFilter = key },
                        label = { Text(label, fontSize = 12.sp) }
                    )
                }
            }

            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Filtrar conta...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )

            if (filtered.isEmpty()) {
                Text(
                    text = "Nenhuma conta recorrente comparável encontrada entre os dois meses.",
                    color = c.textMuted,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 14.dp)
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    filtered.forEach { item ->
                        val badgeColor = when (item.direction) {
                            VariationDirection.UP -> c.danger
                            VariationDirection.DOWN -> c.success
                            VariationDirection.SAME -> c.textMuted
                        }
                        val pctSign = when {
                            item.pct > 0 -> "+"
                            item.pct < 0 -> "-"
                            else -> ""
                        }
                        Surface(
                            color = c.bgInput,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, c.border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = item.description,
                                        color = c.textMain,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${FinanceEngine.formatCurrency(item.prevAmount)} → ${FinanceEngine.formatCurrency(item.curAmount)}",
                                        color = c.textMuted,
                                        fontSize = 11.sp
                                    )
                                }
                                Text(
                                    text = "$pctSign${abs(item.pct).roundToInt()}%",
                                    color = badgeColor,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
