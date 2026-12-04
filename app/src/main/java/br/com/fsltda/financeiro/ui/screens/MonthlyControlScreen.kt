package br.com.fsltda.financeiro.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.fsltda.financeiro.domain.FinanceEngine
import br.com.fsltda.financeiro.model.BankAccount
import br.com.fsltda.financeiro.model.PaydayMode
import br.com.fsltda.financeiro.ui.MainUiState
import br.com.fsltda.financeiro.ui.components.GlassCard
import br.com.fsltda.financeiro.ui.components.MonthSelectorBar
import br.com.fsltda.financeiro.ui.components.accountIconVector
import br.com.fsltda.financeiro.ui.theme.FsTheme

@Composable
fun MonthlyControlScreen(
    state: MainUiState,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onAccountBalanceChange: (String, Double) -> Unit,
    onAddAccount: (String, String, Double, () -> Unit) -> Unit,
    onRemoveAccount: (String) -> Unit,
    onPaydayDayChange: (Int) -> Unit,
    onPaydayModeChange: (PaydayMode) -> Unit
) {
    val c = FsTheme.colors

    val pendingExpensesThisMonth = remember(state.transactions, state.selectedYear, state.selectedMonth) {
        state.transactions.filter {
            FinanceEngine.isTransactionInMonth(it, state.selectedYear, state.selectedMonth) &&
                FinanceEngine.normalizeTransactionType(it.type) == "expense" &&
                FinanceEngine.normalizeStatus(it.paidStatus) == "pending"
        }.sumOf { it.amount }
    }

    val totalBanks = remember(state.accounts) { state.accounts.sumOf { it.balance } }
    val finalBalance = totalBanks - pendingExpensesThisMonth

    val allowance = remember(totalBanks, pendingExpensesThisMonth, state.paydayDay, state.paydayMode) {
        FinanceEngine.calculatePaydayAllowance(
            totalBankBalance = totalBanks,
            pendingExpenses = pendingExpensesThisMonth,
            payday = state.paydayDay,
            useAfterPending = state.paydayMode == PaydayMode.AFTER_PENDING
        )
    }

    var showAddAccountDialog by remember { mutableStateOf(false) }
    var accountPendingDelete by remember { mutableStateOf<BankAccount?>(null) }
    var showPaydaySelector by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                MonthSelectorBar(
                    year = state.selectedYear,
                    monthZeroBased = state.selectedMonth,
                    onPrevMonth = onPrevMonth,
                    onNextMonth = onNextMonth
                )
            }

            // Resumo de Fechamento Mensal
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                            Text("Total em Contas", color = c.textMuted, fontSize = 11.sp)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = FinanceEngine.formatMaskedCurrency(totalBanks, state.isPrivacyMode, signed = true),
                                color = if (totalBanks >= 0) c.success else c.danger,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                        GlassCard(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            padding = 14.dp
                        ) {
                            Text("Pendências do Mês", color = c.textMuted, fontSize = 11.sp)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = FinanceEngine.formatMaskedCurrency(pendingExpensesThisMonth, state.isPrivacyMode),
                                color = if (pendingExpensesThisMonth > 0) c.danger else c.success,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                    }

                    GlassCard(modifier = Modifier.fillMaxWidth(), padding = 16.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text("Saldo Livre após Pendências", color = c.textMuted, fontSize = 12.sp)
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = FinanceEngine.formatMaskedCurrency(finalBalance, state.isPrivacyMode, signed = true),
                                    color = if (finalBalance >= 0) c.success else c.danger,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 22.sp,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.AccountBalanceWallet,
                                contentDescription = null,
                                tint = c.primary,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }
            }

            // Saldos por Conta Bancária
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Saldos das Contas", color = c.textMain, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("Sincronizado com sua conta na nuvem", color = c.textMuted, fontSize = 11.sp)
                        }
                        FilledTonalButton(
                            onClick = { showAddAccountDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Nova Conta", fontSize = 12.sp)
                        }
                    }

                Spacer(modifier = Modifier.height(12.dp))

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    state.accounts.forEach { acc ->
                        BankAccountRow(
                            account = acc,
                            hideValues = state.isPrivacyMode,
                            canRemove = state.accounts.size > 1,
                            onBalanceEdited = { onAccountBalanceChange(acc.id, it) },
                            onRemove = { accountPendingDelete = acc }
                        )
                    }
                }
            }
        }

        // Limite Diário e Semanal até o Pagamento
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Limite até o Pagamento",
                            color = c.textMain,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        val daysTxt = if (allowance.daysUntilPayday == 1) "Falta 1 dia" else "Faltam ${allowance.daysUntilPayday} dias"
                        Text(
                            text = "$daysTxt • Próx. pagamento em ${allowance.nextPaydayShort}",
                            color = c.primary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Box {
                        OutlinedButton(
                            onClick = { showPaydaySelector = true },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("Dia ${state.paydayDay}", fontSize = 12.sp)
                        }
                        DropdownMenu(
                            expanded = showPaydaySelector,
                            onDismissRequest = { showPaydaySelector = false },
                            modifier = Modifier.heightIn(max = 260.dp)
                        ) {
                            (1..28).forEach { d ->
                                DropdownMenuItem(
                                    text = { Text("Dia $d") },
                                    onClick = {
                                        onPaydayDayChange(d)
                                        showPaydaySelector = false
                                    }
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    FilterChip(
                        selected = state.paydayMode == PaydayMode.ACCOUNTS,
                        onClick = { onPaydayModeChange(PaydayMode.ACCOUNTS) },
                        label = { Text("Total em contas", fontSize = 11.sp) }
                    )
                    FilterChip(
                        selected = state.paydayMode == PaydayMode.AFTER_PENDING,
                        onClick = { onPaydayModeChange(PaydayMode.AFTER_PENDING) },
                        label = { Text("Após pendentes", fontSize = 11.sp) }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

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
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                } else {
                    Text(
                        text = "Base disponível: ${FinanceEngine.formatMaskedCurrency(allowance.baseAmount, state.isPrivacyMode, signed = true)} até ${allowance.nextPaydayFull}",
                        color = c.textMuted,
                        fontSize = 12.sp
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
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("Limite Diário", color = c.textMuted, fontSize = 11.sp)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = FinanceEngine.formatMaskedCurrency(allowance.dailyAllowance, state.isPrivacyMode),
                                color = if (allowance.isDeficit || allowance.safeBase == 0.0) c.danger else c.success,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                            Text(
                                text = "próximos ${allowance.daysUntilPayday} ${if (allowance.daysUntilPayday == 1) "dia" else "dias"}",
                                color = c.textMuted,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                    }

                    Surface(
                        color = c.bgInput,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("Ritmo Semanal", color = c.textMuted, fontSize = 11.sp)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = FinanceEngine.formatMaskedCurrency(allowance.weeklyAllowance, state.isPrivacyMode),
                                color = if (allowance.isDeficit || allowance.safeBase == 0.0) c.danger else c.primary,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (allowance.daysUntilPayday <= 7) {
                                    "restante do ciclo"
                                } else {
                                    "por bloco de 7 dias"
                                },
                                color = c.textMuted,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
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
                        fontSize = 11.sp
                    )
                    Text(
                        text = "${allowance.cycleElapsedPct}% percorrido",
                        color = c.textMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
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
                        allowance.weeklySlices.forEach { slice ->
                            Surface(
                                color = c.bgInput,
                                border = BorderStroke(1.dp, c.border),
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
                                            color = c.textMain,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 12.sp
                                        )
                                        Text(slice.rangeLabel, color = c.textMuted, fontSize = 11.sp)
                                    }
                                    Text(
                                        text = FinanceEngine.formatMaskedCurrency(slice.amount, state.isPrivacyMode),
                                        color = c.textMain,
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
private fun BankAccountRow(
    account: BankAccount,
    hideValues: Boolean,
    canRemove: Boolean,
    onBalanceEdited: (Double) -> Unit,
    onRemove: () -> Unit
) {
    val c = FsTheme.colors
    // Chaveado apenas por account.id para não resetar o cursor enquanto o usuário digita decimais
    var textValue by remember(account.id) {
        mutableStateOf(if (account.balance == 0.0) "" else "%.2f".format(account.balance).replace('.', ','))
    }
    LaunchedEffect(account.id, account.balance) {
        if (kotlin.math.abs(FinanceEngine.parseAmount(textValue) - account.balance) > 0.005) {
            textValue = if (account.balance == 0.0) "" else "%.2f".format(account.balance).replace('.', ',')
        }
    }

    Surface(
        color = c.bgInput,
        border = BorderStroke(1.dp, c.border),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = accountIconVector(account.icon),
                contentDescription = null,
                tint = c.primary,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = account.name,
                color = c.textMain,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (hideValues) {
                Text(
                    text = FinanceEngine.MASKED_MONEY,
                    color = c.textMuted,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            } else {
                OutlinedTextField(
                    value = textValue,
                    onValueChange = { raw ->
                        textValue = raw
                        onBalanceEdited(FinanceEngine.parseAmount(raw))
                    },
                    placeholder = { Text("R$ 0,00", fontSize = 12.sp) },
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.width(128.dp)
                )
            }
            if (canRemove) {
                IconButton(onClick = onRemove, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Remover", tint = c.textMuted, modifier = Modifier.size(16.dp))
                }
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
