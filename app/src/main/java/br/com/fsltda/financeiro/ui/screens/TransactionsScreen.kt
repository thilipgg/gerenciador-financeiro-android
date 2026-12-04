package br.com.fsltda.financeiro.ui.screens

import android.app.DatePickerDialog
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import br.com.fsltda.financeiro.domain.FinanceEngine
import br.com.fsltda.financeiro.model.*
import br.com.fsltda.financeiro.ui.MainUiState
import br.com.fsltda.financeiro.ui.components.GlassCard
import br.com.fsltda.financeiro.ui.components.MonthSelectorBar
import br.com.fsltda.financeiro.ui.theme.FsTheme
import br.com.fsltda.financeiro.util.ReceiptStorageHelper
import coil.compose.AsyncImage
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale

@Composable
fun TransactionsScreen(
    state: MainUiState,
    filteredTransactions: List<Transaction>,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onSearchChange: (String) -> Unit,
    onTypeFilterChange: (String) -> Unit,
    onStatusFilterChange: (String) -> Unit,
    onSortChange: (SortField) -> Unit,
    onTogglePaid: (Transaction) -> Unit,
    onEditTransaction: (Transaction) -> Unit,
    onDeleteTransaction: (Transaction, Boolean) -> Unit,
    onQuickDelete: (Transaction) -> Unit,
    onDuplicate: (Transaction) -> Unit,
    onReplicateNextMonth: () -> Unit
) {
    val c = FsTheme.colors
    var txPendingDelete by remember { mutableStateOf<Transaction?>(null) }
    var showReplicateConfirm by remember { mutableStateOf(false) }
    var viewingReceiptPath by remember { mutableStateOf<String?>(null) }
    var actionsTx by remember { mutableStateOf<Transaction?>(null) }
    val haptic = LocalHapticFeedback.current

    val listEntries = remember(filteredTransactions, state.sortField) {
        buildListEntries(filteredTransactions, grouped = state.sortField == SortField.DUE_DATE)
    }

    val monthCount = remember(state.transactions, state.selectedYear, state.selectedMonth) {
        state.transactions.count {
            FinanceEngine.isTransactionInMonth(it, state.selectedYear, state.selectedMonth)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            MonthSelectorBar(
                year = state.selectedYear,
                monthZeroBased = state.selectedMonth,
                onPrevMonth = onPrevMonth,
                onNextMonth = onNextMonth
            )
        }

        // Busca, Filtros e Replicar Mês
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = {
                        Text("Buscar lançamento...", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                    },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = c.primary) },
                    trailingIcon = {
                        if (state.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchChange("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Limpar")
                            }
                        }
                    },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf("all" to "Todos", "expense" to "Despesas", "income" to "Receitas").forEach { (k, label) ->
                        FilterChip(
                            selected = state.typeFilter == k,
                            onClick = { onTypeFilterChange(k) },
                            label = { Text(label, fontSize = 12.sp, maxLines = 1) }
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(20.dp)
                            .background(c.border)
                    )
                    listOf(
                        "all" to "Todos status",
                        "pending" to "Pendentes",
                        "paid" to "Pagos",
                        "overdue" to "Vencidos"
                    ).forEach { (k, label) ->
                        FilterChip(
                            selected = state.statusFilter == k,
                            onClick = { onStatusFilterChange(k) },
                            label = { Text(label, fontSize = 12.sp, maxLines = 1) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    var sortMenuOpen by remember { mutableStateOf(false) }
                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { sortMenuOpen = true },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(38.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "${state.sortField.label} ${if (state.sortAscending) "↑" else "↓"}",
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        DropdownMenu(expanded = sortMenuOpen, onDismissRequest = { sortMenuOpen = false }) {
                            SortField.entries.forEach { field ->
                                val selected = state.sortField == field
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (selected) "${field.label} ${if (state.sortAscending) "↑" else "↓"}" else field.label,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    onClick = {
                                        onSortChange(field)
                                        sortMenuOpen = false
                                    }
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = { showReplicateConfirm = true },
                        enabled = monthCount > 0 && !state.isSubmitting,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Replicar mês", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        if (filteredTransactions.isEmpty()) {
            item {
                GlassCard(modifier = Modifier.fillMaxWidth(), padding = 26.dp) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ReceiptLong,
                            contentDescription = null,
                            tint = c.textMuted,
                            modifier = Modifier.size(38.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Nenhum lançamento encontrado",
                            color = c.textMain,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "Toque em + para registrar. Toque em um lançamento para editá-lo.",
                            color = c.textMuted,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        } else {
            items(
                items = listEntries,
                key = { entry ->
                    when (entry) {
                        is ListEntry.Header -> "h_${entry.key}"
                        is ListEntry.Item -> entry.tx.id
                    }
                }
            ) { entry ->
                when (entry) {
                    is ListEntry.Header -> GroupHeader(entry, hideValues = state.isPrivacyMode)
                    is ListEntry.Item -> {
                        val tx = entry.tx
                        val receiptPath = state.receiptAttachments[tx.id]?.takeIf { File(it).exists() }
                        SwipeableTransactionCard(
                            tx = tx,
                            onQuickDelete = { onQuickDelete(tx) },
                            onTogglePaid = { onTogglePaid(tx) }
                        ) {
                            TransactionItemCard(
                                tx = tx,
                                hideValues = state.isPrivacyMode,
                                receiptPath = receiptPath,
                                onViewReceipt = { if (receiptPath != null) viewingReceiptPath = receiptPath },
                                onTogglePaid = { onTogglePaid(tx) },
                                onEdit = { onEditTransaction(tx) },
                                onLongPress = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    actionsTx = tx
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    actionsTx?.let { target ->
        TransactionActionsSheet(
            tx = target,
            hideValues = state.isPrivacyMode,
            onDismiss = { actionsTx = null },
            onEdit = { actionsTx = null; onEditTransaction(target) },
            onTogglePaid = { actionsTx = null; onTogglePaid(target) },
            onDuplicate = { actionsTx = null; onDuplicate(target) },
            onDelete = { actionsTx = null; txPendingDelete = target }
        )
    }

    viewingReceiptPath?.let { path ->
        ReceiptViewerDialog(
            filePath = path,
            onDismiss = { viewingReceiptPath = null }
        )
    }

    if (showReplicateConfirm) {
        val nextYm = YearMonth.of(state.selectedYear, state.selectedMonth + 1).plusMonths(1)
        val nextName = "${FinanceEngine.FULL_MONTHS_PT[nextYm.monthValue - 1]} de ${nextYm.year}"
        AlertDialog(
            onDismissRequest = { showReplicateConfirm = false },
            title = { Text("Replicar no próximo mês?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Deseja copiar $monthCount lançamento(s) deste mês para $nextName com status Pendente?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showReplicateConfirm = false
                        onReplicateNextMonth()
                    }
                ) {
                    Text("Replicar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showReplicateConfirm = false }) {
                    Text("Cancelar")
                }
            }
        )
    }

    txPendingDelete?.let { target ->
        val isRecurring = !target.recurrence.isNullOrBlank() || !target.parentId.isNullOrBlank()
        AlertDialog(
            onDismissRequest = { txPendingDelete = null },
            title = {
                Text(
                    text = if (isRecurring) "Excluir lançamento recorrente" else "Excluir lançamento?",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = if (isRecurring) {
                        "\"${target.description}\" faz parte de uma recorrência. Como deseja excluir?"
                    } else {
                        "Tem certeza que deseja excluir \"${target.description}\"?"
                    }
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (isRecurring) {
                        OutlinedButton(
                            onClick = {
                                onDeleteTransaction(target, false)
                                txPendingDelete = null
                            }
                        ) {
                            Text("Só este", fontSize = 12.sp)
                        }
                        Button(
                            colors = ButtonDefaults.buttonColors(containerColor = c.danger, contentColor = Color.White),
                            onClick = {
                                onDeleteTransaction(target, true)
                                txPendingDelete = null
                            }
                        ) {
                            Text("Este e próximos", fontSize = 12.sp)
                        }
                    } else {
                        TextButton(
                            onClick = {
                                onDeleteTransaction(target, false)
                                txPendingDelete = null
                            }
                        ) {
                            Text("Excluir", color = c.danger, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { txPendingDelete = null }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TransactionItemCard(
    tx: Transaction,
    hideValues: Boolean,
    receiptPath: String?,
    onViewReceipt: () -> Unit,
    onTogglePaid: () -> Unit,
    onEdit: () -> Unit,
    onLongPress: () -> Unit
) {
    val c = FsTheme.colors
    val isIncome = FinanceEngine.normalizeTransactionType(tx.type) == "income"
    val isPaid = FinanceEngine.normalizeStatus(tx.paidStatus) == "paid"
    val isOverdue = FinanceEngine.isOverdueTransaction(tx)
    val recurrenceLabel = FinanceEngine.describeRecurrence(tx.recurrence, tx.recurrenceEnd)

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = c.bgCard,
        border = BorderStroke(
            width = 1.dp,
            color = if (isOverdue) c.danger.copy(alpha = 0.55f) else c.border
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .combinedClickable(onClick = onEdit, onLongClick = onLongPress)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = if (isIncome) c.successSoft else c.primarySoft,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(text = FinanceEngine.categoryEmoji(tx.category), fontSize = 18.sp)
                        }
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tx.description,
                            color = c.textMain,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                append(tx.category)
                                append(" • ")
                                append(FinanceEngine.formatDateBR(tx.date))
                                if (!tx.dueDate.isNullOrBlank() && tx.dueDate != tx.date) {
                                    append(" (Venc. ${FinanceEngine.formatDateBR(tx.dueDate)})")
                                }
                            },
                            color = c.textMuted,
                            fontSize = 11.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Text(
                    text = if (hideValues) {
                        FinanceEngine.MASKED_MONEY
                    } else {
                        "${if (isIncome) "+" else "-"}${FinanceEngine.formatCurrency(tx.amount)}"
                    },
                    color = if (isIncome) c.success else c.danger,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        onClick = onTogglePaid,
                        color = when {
                            isPaid -> c.successSoft
                            isOverdue -> c.dangerSoft
                            else -> c.warningSoft
                        },
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isPaid) Icons.Rounded.CheckCircle else Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = when {
                                    isPaid -> c.success
                                    isOverdue -> c.danger
                                    else -> c.warning
                                },
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = when {
                                    isPaid -> "Pago"
                                    isOverdue -> "Vencido"
                                    else -> "Pendente"
                                },
                                color = when {
                                    isPaid -> c.success
                                    isOverdue -> c.danger
                                    else -> c.warning
                                },
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        }
                    }

                    if (recurrenceLabel.isNotBlank() || !tx.parentId.isNullOrBlank()) {
                        Surface(
                            color = c.primarySoft,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.Repeat,
                                    contentDescription = null,
                                    tint = c.primary,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = recurrenceLabel.ifBlank { "Recorrente" },
                                    color = c.primary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    if (receiptPath != null) {
                        Surface(
                            onClick = onViewReceipt,
                            color = c.bgInput,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.AttachFile,
                                    contentDescription = "Ver comprovante",
                                    tint = c.info,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                Text(
                                    text = "Recibo",
                                    color = c.info,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

            }
        }
    }
}

private sealed class ListEntry {
    data class Header(
        val key: String,
        val label: String,
        val count: Int,
        val pendingExpenses: Double,
        val isOverdue: Boolean,
        val isToday: Boolean
    ) : ListEntry()

    data class Item(val tx: Transaction) : ListEntry()
}

private fun effectiveDueDate(tx: Transaction): LocalDate? {
    val raw = tx.dueDate?.takeIf { it.isNotBlank() } ?: tx.date
    return runCatching { LocalDate.parse(raw.take(10)) }.getOrNull()
}

private fun groupKeyFor(tx: Transaction, today: LocalDate): String {
    val isPaid = FinanceEngine.normalizeStatus(tx.paidStatus) == "paid"
    val due = effectiveDueDate(tx)
    return when {
        due == null -> "sem-data"
        !isPaid && FinanceEngine.isOverdueTransaction(tx, today) -> "vencidas"
        else -> due.toString()
    }
}

private fun groupLabelFor(key: String, today: LocalDate): String {
    return when (key) {
        "vencidas" -> "Vencidas"
        "sem-data" -> "Sem data"
        else -> {
            val d = LocalDate.parse(key)
            val weekday = d.dayOfWeek.getDisplayName(DateTextStyle.SHORT, Locale("pt", "BR")).trimEnd('.')
            val short = "$weekday, %02d/%02d".format(d.dayOfMonth, d.monthValue)
            when (d) {
                today -> "Hoje • $short"
                today.plusDays(1) -> "Amanhã • $short"
                today.minusDays(1) -> "Ontem • $short"
                else -> short
            }
        }
    }
}

private fun buildListEntries(txs: List<Transaction>, grouped: Boolean): List<ListEntry> {
    if (!grouped) return txs.map { ListEntry.Item(it) }
    val today = LocalDate.now()
    val out = mutableListOf<ListEntry>()
    var i = 0
    while (i < txs.size) {
        val key = groupKeyFor(txs[i], today)
        var j = i
        while (j < txs.size && groupKeyFor(txs[j], today) == key) j++
        val chunk = txs.subList(i, j)
        val pending = chunk.filter {
            FinanceEngine.normalizeTransactionType(it.type) == "expense" &&
                FinanceEngine.normalizeStatus(it.paidStatus) != "paid"
        }.sumOf { it.amount }
        out += ListEntry.Header(
            key = key,
            label = groupLabelFor(key, today),
            count = chunk.size,
            pendingExpenses = pending,
            isOverdue = key == "vencidas",
            isToday = key == today.toString()
        )
        chunk.forEach { out += ListEntry.Item(it) }
        i = j
    }
    return out
}

@Composable
private fun GroupHeader(header: ListEntry.Header, hideValues: Boolean) {
    val c = FsTheme.colors
    val tint = when {
        header.isOverdue -> c.danger
        header.isToday -> c.primary
        else -> c.textMuted
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, start = 4.dp, end = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "${header.label}  ·  ${header.count}",
            color = tint,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (header.pendingExpenses > 0.0) {
            Text(
                text = "A pagar " + FinanceEngine.formatMaskedCurrency(header.pendingExpenses, hideValues),
                color = c.textMuted,
                fontSize = 11.sp,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeableTransactionCard(
    tx: Transaction,
    onQuickDelete: () -> Unit,
    onTogglePaid: () -> Unit,
    content: @Composable () -> Unit
) {
    val c = FsTheme.colors
    val isPaid = FinanceEngine.normalizeStatus(tx.paidStatus) == "paid"
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.EndToStart -> {
                    onQuickDelete()
                    true
                }
                SwipeToDismissBoxValue.StartToEnd -> {
                    onTogglePaid()
                    false
                }
                else -> false
            }
        }
    )
    SwipeToDismissBox(
        state = dismissState,
        backgroundContent = {
            val dir = dismissState.dismissDirection
            val toRight = dir == SwipeToDismissBoxValue.StartToEnd
            val toLeft = dir == SwipeToDismissBoxValue.EndToStart
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        when {
                            toLeft -> c.danger
                            toRight -> c.success
                            else -> Color.Transparent
                        }
                    )
                    .padding(horizontal = 22.dp),
                contentAlignment = if (toRight) Alignment.CenterStart else Alignment.CenterEnd
            ) {
                if (toLeft) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Excluir", tint = Color.White)
                } else if (toRight) {
                    Icon(
                        if (isPaid) Icons.Rounded.Schedule else Icons.Rounded.CheckCircle,
                        contentDescription = if (isPaid) "Marcar como pendente" else "Marcar como pago",
                        tint = Color.White
                    )
                }
            }
        },
        content = { content() }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TransactionActionsSheet(
    tx: Transaction,
    hideValues: Boolean,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onTogglePaid: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    val c = FsTheme.colors
    val isIncome = FinanceEngine.normalizeTransactionType(tx.type) == "income"
    val isPaid = FinanceEngine.normalizeStatus(tx.paidStatus) == "paid"
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.bgCard) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = tx.description,
                color = c.textMain,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (hideValues) FinanceEngine.MASKED_MONEY else
                    "${if (isIncome) "+" else "-"}${FinanceEngine.formatCurrency(tx.amount)}",
                color = if (isIncome) c.success else c.danger,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.sp
            )
            Spacer(modifier = Modifier.height(10.dp))
            SheetActionRow(Icons.Rounded.EditNote, "Editar / anexar recibo", c.textMain, onEdit)
            SheetActionRow(
                if (isPaid) Icons.Rounded.Schedule else Icons.Rounded.CheckCircle,
                if (isPaid) "Marcar como pendente" else if (isIncome) "Marcar como recebido" else "Marcar como pago",
                c.textMain,
                onTogglePaid
            )
            SheetActionRow(Icons.Rounded.ContentCopy, "Duplicar (como pendente)", c.textMain, onDuplicate)
            SheetActionRow(Icons.Rounded.DeleteOutline, "Excluir…", c.danger, onDelete)
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.width(14.dp))
        Text(label, color = tint, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ReceiptViewerDialog(
    filePath: String,
    onDismiss: () -> Unit
) {
    val c = FsTheme.colors
    val context = LocalContext.current
    val file = remember(filePath) { File(filePath) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = c.bgCard,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, c.border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Comprovante / Recibo",
                    color = c.textMain,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
                AsyncImage(
                    model = file,
                    contentDescription = "Comprovante",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 380.dp)
                        .clip(RoundedCornerShape(14.dp))
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                val uri = ReceiptStorageHelper.uriForReceiptFile(context, file)
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "image/*"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(sendIntent, "Compartilhar comprovante"))
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Compartilhar")
                    }
                    Button(onClick = onDismiss) {
                        Text("Fechar")
                    }
                }
            }
        }
    }
}

@Composable
fun TransactionFormDialog(
    initialTransaction: Transaction?,
    initialDraft: SharedTransactionDraft? = null,
    initialReceiptPath: String? = null,
    selectedYear: Int,
    selectedMonthZeroBased: Int,
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onSave: (editId: String?, input: TransactionInput, installmentsCount: Int, amountIsTotal: Boolean, receiptPath: String?) -> Unit
) {
    val c = FsTheme.colors
    val context = LocalContext.current

    val defaultDate = remember(selectedYear, selectedMonthZeroBased) {
        val today = LocalDate.now()
        val day = FinanceEngine.clampDayToMonth(selectedYear, selectedMonthZeroBased, today.dayOfMonth)
        "%04d-%02d-%02d".format(selectedYear, selectedMonthZeroBased + 1, day)
    }

    var type by remember {
        mutableStateOf(
            initialTransaction?.let { FinanceEngine.normalizeTransactionType(it.type) }
                ?: initialDraft?.type?.let { FinanceEngine.normalizeTransactionType(it) }
                ?: "expense"
        )
    }
    var description by remember {
        mutableStateOf(initialTransaction?.description ?: initialDraft?.description.orEmpty())
    }
    var amountText by remember {
        mutableStateOf(
            initialTransaction?.amount?.let { "%.2f".format(it) }
                ?: initialDraft?.amount?.let { "%.2f".format(it) }
                ?: ""
        )
    }

    val presetCategories = if (type == "income") FinanceEngine.INCOME_CATEGORIES else FinanceEngine.EXPENSE_CATEGORIES
    val initCat = initialTransaction?.category
    var category by remember(type) {
        mutableStateOf(
            when {
                initCat != null && presetCategories.contains(initCat) -> initCat
                initCat != null -> "Outros"
                type == "expense" -> "Moradia"
                else -> "Salário"
            }
        )
    }
    var customCategory by remember {
        mutableStateOf(
            if (initCat != null && !presetCategories.contains(initCat)) initCat else ""
        )
    }

    val startIso = initialTransaction?.date?.take(10)
        ?: initialDraft?.date?.takeIf { it.isNotBlank() }
        ?: defaultDate

    var dateStr by remember { mutableStateOf(startIso) }
    var dueDateStr by remember {
        mutableStateOf(initialTransaction?.dueDate?.take(10) ?: startIso)
    }
    var paidStatus by remember {
        mutableStateOf(initialTransaction?.let { FinanceEngine.normalizeStatus(it.paidStatus) } ?: "pending")
    }
    var recurrence by remember { mutableStateOf(initialTransaction?.recurrence.orEmpty()) }
    var recurrenceEnd by remember { mutableStateOf(initialTransaction?.recurrenceEnd?.take(10).orEmpty()) }

    // Parcelamento (apenas ao criar novo lançamento)
    var installmentsCount by remember { mutableIntStateOf(1) }
    var amountIsTotal by remember { mutableStateOf(true) }
    var installmentsMenuExpanded by remember { mutableStateOf(false) }

    // Comprovante / Recibo (Câmera ou Galeria)
    var receiptPath by remember {
        mutableStateOf(initialReceiptPath ?: initialDraft?.receiptImagePath)
    }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { saved ->
        val file = pendingCameraFile
        if (saved && file != null && file.exists() && file.length() > 0L) {
            receiptPath = file.absolutePath
        }
    }

    val galleryReceiptLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            val copied = ReceiptStorageHelper.copyUriToInternalReceipt(context, uri)
            if (copied != null) {
                receiptPath = copied
            }
        }
    }

    var catMenuExpanded by remember { mutableStateOf(false) }
    var recMenuExpanded by remember { mutableStateOf(false) }

    fun pickDate(currentIso: String, onPicked: (String) -> Unit) {
        val base = FinanceEngine.parseIsoDate(currentIso) ?: LocalDate.now()
        DatePickerDialog(
            context,
            { _, y, m, d ->
                onPicked("%04d-%02d-%02d".format(y, m + 1, d))
            },
            base.year,
            base.monthValue - 1,
            base.dayOfMonth
        ).show()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initialTransaction != null) "Editar Lançamento" else "Novo Lançamento",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { type = "expense" },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (type == "expense") c.danger else c.bgInput,
                            contentColor = if (type == "expense") Color.White else c.textMuted
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Despesa", fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = { type = "income" },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (type == "income") c.success else c.bgInput,
                            contentColor = if (type == "income") Color.White else c.textMuted
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Receita", fontWeight = FontWeight.Bold)
                    }
                }

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Descrição") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = {
                        Text(
                            if (installmentsCount > 1) {
                                if (amountIsTotal) "Valor total da compra (R$)" else "Valor de cada parcela (R$)"
                            } else {
                                "Valor (R$)"
                            }
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Parcelamento (quando novo lançamento e sem recorrência)
                if (initialTransaction == null && recurrence.isBlank()) {
                    Box {
                        OutlinedButton(
                            onClick = { installmentsMenuExpanded = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.CreditCard, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (installmentsCount == 1) {
                                    "Pagamento: À vista (1x)"
                                } else {
                                    "Parcelado em ${installmentsCount}x"
                                }
                            )
                        }
                        DropdownMenu(
                            expanded = installmentsMenuExpanded,
                            onDismissRequest = { installmentsMenuExpanded = false },
                            modifier = Modifier.heightIn(max = 260.dp)
                        ) {
                            (1..24).forEach { n ->
                                DropdownMenuItem(
                                    text = { Text(if (n == 1) "À vista (1x)" else "${n}x mensais") },
                                    onClick = {
                                        installmentsCount = n
                                        installmentsMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    if (installmentsCount > 1) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = amountIsTotal,
                                onClick = { amountIsTotal = true },
                                label = { Text("Dividir total", fontSize = 11.sp) },
                                modifier = Modifier.weight(1f)
                            )
                            FilterChip(
                                selected = !amountIsTotal,
                                onClick = { amountIsTotal = false },
                                label = { Text("Valor da parcela", fontSize = 11.sp) },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        val rawAmt = FinanceEngine.parseAmount(amountText)
                        if (rawAmt > 0.0) {
                            val eachPreview = if (amountIsTotal) rawAmt / installmentsCount else rawAmt
                            val totalPreview = if (amountIsTotal) rawAmt else rawAmt * installmentsCount
                            Text(
                                text = "${installmentsCount}x de ~${FinanceEngine.formatCurrency(eachPreview)} (Total: ${FinanceEngine.formatCurrency(totalPreview)})",
                                color = c.primary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                // Categoria
                Box {
                    OutlinedButton(
                        onClick = { catMenuExpanded = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Categoria: ${FinanceEngine.categoryEmoji(category)} $category", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(expanded = catMenuExpanded, onDismissRequest = { catMenuExpanded = false }) {
                        presetCategories.forEach { opt ->
                            DropdownMenuItem(
                                text = { Text("${FinanceEngine.categoryEmoji(opt)} $opt") },
                                onClick = {
                                    category = opt
                                    catMenuExpanded = false
                                }
                            )
                        }
                    }
                }

                if (category == "Outros") {
                    OutlinedTextField(
                        value = customCategory,
                        onValueChange = { customCategory = it },
                        label = { Text("Nome da categoria (opcional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Datas
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { pickDate(dateStr) { dateStr = it } },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Data", fontSize = 10.sp, color = c.textMuted)
                            Text(FinanceEngine.formatDateBR(dateStr), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    OutlinedButton(
                        onClick = { pickDate(dueDateStr.ifBlank { dateStr }) { dueDateStr = it } },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Vencimento", fontSize = 10.sp, color = c.textMuted)
                            Text(
                                FinanceEngine.formatDateBR(dueDateStr.ifBlank { dateStr }),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                // Status Pago / Pendente
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = paidStatus == "paid",
                        onClick = { paidStatus = "paid" },
                        label = { Text("Pago / Recebido", fontSize = 12.sp) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = paidStatus == "pending",
                        onClick = { paidStatus = "pending" },
                        label = { Text("Pendente", fontSize = 12.sp) },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Recorrência (apenas quando 1x)
                if (installmentsCount == 1) {
                    Box {
                        val recLabel = FinanceEngine.RECURRENCE_OPTIONS.find { it.first == recurrence }?.second ?: "Não repetir"
                        OutlinedButton(
                            onClick = { recMenuExpanded = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Repeat, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Repetição: $recLabel", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        DropdownMenu(expanded = recMenuExpanded, onDismissRequest = { recMenuExpanded = false }) {
                            FinanceEngine.RECURRENCE_OPTIONS.forEach { (valKey, label) ->
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    onClick = {
                                        recurrence = valKey
                                        recMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    if (recurrence.isNotBlank()) {
                        OutlinedTextField(
                            value = recurrenceEnd,
                            onValueChange = { recurrenceEnd = it },
                            label = { Text("Repetir até AAAA-MM-DD (opcional)") },
                            placeholder = { Text("Deixe vazio para contínuo") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // Anexo de Comprovante / Recibo (Câmera ou Galeria)
                HorizontalDivider(color = c.border)
                Text(
                    text = "Comprovante / Recibo (opcional)",
                    color = c.textMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )

                if (!receiptPath.isNullOrBlank() && File(receiptPath!!).exists()) {
                    Surface(
                        color = c.bgInput,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AsyncImage(
                                    model = File(receiptPath!!),
                                    contentDescription = "Miniatura do comprovante",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text("Recibo anexado", color = c.success, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            IconButton(onClick = { receiptPath = null }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remover recibo", tint = c.danger)
                            }
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    val dest = ReceiptStorageHelper.createCameraReceiptFile(context)
                                    pendingCameraFile = dest
                                    val uri = ReceiptStorageHelper.uriForReceiptFile(context, dest)
                                    cameraLauncher.launch(uri)
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Câmera", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = { galleryReceiptLauncher.launch("image/*") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Galeria", fontSize = 12.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isSubmitting,
                onClick = {
                    val finalCategory = if (category == "Outros" && customCategory.isNotBlank()) {
                        customCategory.trim()
                    } else category

                    onSave(
                        initialTransaction?.id,
                        TransactionInput(
                            description = description,
                            amount = FinanceEngine.parseAmount(amountText),
                            type = type,
                            category = finalCategory,
                            date = dateStr,
                            dueDate = dueDateStr.takeIf { it.isNotBlank() },
                            paidStatus = paidStatus,
                            recurrence = if (installmentsCount > 1) null else recurrence.takeIf { it.isNotBlank() },
                            recurrenceEnd = if (installmentsCount > 1) null else recurrenceEnd.takeIf { recurrence.isNotBlank() && it.isNotBlank() }
                        ),
                        installmentsCount,
                        amountIsTotal,
                        receiptPath
                    )
                }
            ) {
                Text(if (isSubmitting) "Salvando..." else "Salvar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}
