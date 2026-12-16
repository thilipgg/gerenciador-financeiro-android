package br.com.fsltda.financeiro.ui.screens

import android.app.DatePickerDialog
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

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
        buildTransactionListEntries(filteredTransactions, grouped = state.sortField == SortField.DUE_DATE)
    }

    val monthCount = remember(state.transactions, state.selectedYear, state.selectedMonth) {
        state.transactions.count {
            FinanceEngine.isTransactionInMonth(it, state.selectedYear, state.selectedMonth)
        }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 116.dp),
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
                                feedbackStamp = state.recentlyToggledFeedback[tx.id],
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
            containerColor = c.bgCard,
            title = { Text("Replicar no próximo mês?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Deseja copiar $monthCount lançamento(s) deste mês para $nextName com status Pendente?")
            },
            confirmButton = {
                Button(
                    shape = RoundedCornerShape(12.dp),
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
            containerColor = c.bgCard,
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
    feedbackStamp: String? = null,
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
    val targetBorderColor = when (feedbackStamp) {
        "paid" -> c.success
        "pending" -> c.warning
        else -> if (isOverdue) c.danger.copy(alpha = 0.55f) else c.border
    }
    val cardBorderColor by animateColorAsState(
        targetValue = targetBorderColor,
        label = "tx_card_feedback_border"
    )
    val stripeColor = when (feedbackStamp) {
        "paid" -> c.success
        "pending" -> c.warning
        else -> when {
            isIncome -> c.primary
            isPaid -> c.success
            isOverdue -> c.danger
            else -> c.warning
        }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (c.isDark) c.bgCard.copy(alpha = 0.86f) else c.bgCard.copy(alpha = 0.94f),
        border = BorderStroke(
            width = if (feedbackStamp != null) 1.5.dp else 1.dp,
            color = cardBorderColor
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .combinedClickable(onClick = onEdit, onLongClick = onLongPress)
        ) {
            Box(
                modifier = Modifier
                    .width(3.5.dp)
                    .fillMaxHeight()
                    .background(stripeColor)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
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

                    if (feedbackStamp != null) {
                        val stampPaid = feedbackStamp == "paid"
                        Surface(
                            color = if (stampPaid) c.successSoft else c.warningSoft,
                            border = BorderStroke(1.dp, if (stampPaid) c.success else c.warning),
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = if (stampPaid) Icons.Rounded.CheckCircle else Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    tint = if (stampPaid) c.success else c.warning,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = if (stampPaid) "PAGO" else "PENDENTE",
                                    color = if (stampPaid) c.success else c.warning,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    } else {
                        Text(
                            text = if (hideValues) {
                                FinanceEngine.MASKED_MONEY
                            } else {
                                "${if (isIncome) "+" else "-"}${FinanceEngine.formatCurrency(tx.amount)}"
                            },
                            color = if (isIncome) c.success else c.danger,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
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
}

internal sealed class ListEntry {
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

internal fun buildTransactionListEntries(
    txs: List<Transaction>,
    grouped: Boolean,
    today: LocalDate = LocalDate.now()
): List<ListEntry> {
    if (!grouped) return txs.map { ListEntry.Item(it) }
    val buckets = linkedMapOf<String, MutableList<Transaction>>()
    txs.forEach { tx ->
        val key = groupKeyFor(tx, today)
        buckets.getOrPut(key) { mutableListOf() }.add(tx)
    }
    // Mantém "Vencidas" sempre no topo quando existir, preservando a ordem das demais datas
    val orderedKeys = buildList {
        if (buckets.containsKey("vencidas")) add("vencidas")
        buckets.keys.forEach { if (it != "vencidas") add(it) }
    }
    val out = mutableListOf<ListEntry>()
    orderedKeys.forEach { key ->
        val chunk = buckets[key].orEmpty()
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

internal enum class SwipeLockDecision { UNDECIDED, LOCK_HORIZONTAL, CANCEL_FOR_VERTICAL }

internal enum class SwipeAction { NONE, TOGGLE_PAID, QUICK_DELETE }

internal object SwipeGesturePolicy {
    const val HORIZONTAL_ANGLE_RATIO = 1.8f
    const val PAY_THRESHOLD_FRACTION = 0.42f
    const val DELETE_THRESHOLD_FRACTION = 0.50f
    const val OVERDRAG_DAMPING = 0.35f

    fun evaluateSwipeLock(
        totalDx: Float,
        totalDy: Float,
        horizontalSlopPx: Float,
        verticalCancelSlopPx: Float,
        angleRatio: Float = HORIZONTAL_ANGLE_RATIO
    ): SwipeLockDecision {
        val absX = abs(totalDx)
        val absY = abs(totalDy)
        return when {
            absY >= verticalCancelSlopPx && absX < absY * angleRatio -> SwipeLockDecision.CANCEL_FOR_VERTICAL
            absX >= horizontalSlopPx && absX >= absY * angleRatio -> SwipeLockDecision.LOCK_HORIZONTAL
            else -> SwipeLockDecision.UNDECIDED
        }
    }

    fun payThresholdPx(cardWidthPx: Float, minPx: Float, maxPx: Float): Float =
        (cardWidthPx * PAY_THRESHOLD_FRACTION).coerceIn(minPx, maxPx)

    fun deleteThresholdPx(cardWidthPx: Float, minPx: Float, maxPx: Float): Float =
        (cardWidthPx * DELETE_THRESHOLD_FRACTION).coerceIn(minPx, maxPx)

    fun applyDragResistance(
        rawOffsetX: Float,
        payThresholdPx: Float,
        deleteThresholdPx: Float,
        maxDragPx: Float
    ): Float {
        if (rawOffsetX == 0f) return 0f
        val activeThreshold = if (rawOffsetX > 0f) payThresholdPx else deleteThresholdPx
        val absRaw = abs(rawOffsetX)
        val magnitude = if (absRaw <= activeThreshold) {
            absRaw
        } else {
            (activeThreshold + (absRaw - activeThreshold) * OVERDRAG_DAMPING).coerceAtMost(maxDragPx)
        }
        return if (rawOffsetX > 0f) magnitude else -magnitude
    }

    fun resolveArmedAction(
        offsetX: Float,
        payThresholdPx: Float,
        deleteThresholdPx: Float
    ): SwipeAction = when {
        offsetX >= payThresholdPx -> SwipeAction.TOGGLE_PAID
        offsetX <= -deleteThresholdPx -> SwipeAction.QUICK_DELETE
        else -> SwipeAction.NONE
    }
}

@Composable
private fun SwipeableTransactionCard(
    tx: Transaction,
    onQuickDelete: () -> Unit,
    onTogglePaid: () -> Unit,
    content: @Composable () -> Unit
) {
    val c = FsTheme.colors
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val isPaid = FinanceEngine.normalizeStatus(tx.paidStatus) == "paid"

    // rememberUpdatedState evita closure obsoleto em pointerInput,
    // permitindo deslizar várias vezes seguidas para marcar e desmarcar como pago.
    val currentOnTogglePaid by rememberUpdatedState(onTogglePaid)
    val currentOnQuickDelete by rememberUpdatedState(onQuickDelete)

    val offsetX = remember(tx.id) { Animatable(0f) }
    var cardWidthPx by remember { mutableFloatStateOf(0f) }

    val fallbackWidthPx = with(density) { 360.dp.toPx() }
    val minPayPx = with(density) { 110.dp.toPx() }
    val maxPayPx = with(density) { 185.dp.toPx() }
    val minDelPx = with(density) { 130.dp.toPx() }
    val maxDelPx = with(density) { 215.dp.toPx() }
    val overDragPadPx = with(density) { 24.dp.toPx() }
    val minHSlopPx = with(density) { 20.dp.toPx() }
    val minVSlopPx = with(density) { 10.dp.toPx() }

    val effectiveWidth = if (cardWidthPx > 0f) cardWidthPx else fallbackWidthPx
    val payThreshold = SwipeGesturePolicy.payThresholdPx(effectiveWidth, minPayPx, maxPayPx)
    val deleteThreshold = SwipeGesturePolicy.deleteThresholdPx(effectiveWidth, minDelPx, maxDelPx)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .onSizeChanged { cardWidthPx = it.width.toFloat() }
            .clip(RoundedCornerShape(18.dp))
    ) {
        if (abs(offsetX.value) > 1f) {
            val currentOffset = offsetX.value
            val toRight = currentOffset > 0f
            val toLeft = currentOffset < 0f
            val armedAction = SwipeGesturePolicy.resolveArmedAction(
                offsetX = currentOffset,
                payThresholdPx = payThreshold,
                deleteThresholdPx = deleteThreshold
            )
            val isArmed = armedAction != SwipeAction.NONE
            val bgColor by animateColorAsState(
                targetValue = when {
                    toRight && isArmed -> if (isPaid) c.warning else c.success
                    toRight -> if (isPaid) c.warningSoft else c.successSoft
                    toLeft && isArmed -> c.danger
                    toLeft -> c.dangerSoft
                    else -> Color.Transparent
                },
                label = "swipe_bg_color"
            )
            val fgColor = when {
                toRight && isArmed -> if (isPaid) Color(0xFF1F1600) else c.onSuccess
                toRight -> if (isPaid) c.warning else c.success
                toLeft && isArmed -> c.onDanger
                toLeft -> c.danger
                else -> Color.Transparent
            }
            val iconScale by animateFloatAsState(
                targetValue = if (isArmed) 1.22f else 0.92f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium
                ),
                label = "swipe_icon_scale"
            )

            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(18.dp))
                    .background(bgColor)
                    .then(
                        if (!isArmed && fgColor != Color.Transparent) {
                            Modifier.border(
                                BorderStroke(1.dp, fgColor.copy(alpha = 0.35f)),
                                RoundedCornerShape(18.dp)
                            )
                        } else {
                            Modifier
                        }
                    )
                    .padding(horizontal = 20.dp),
                contentAlignment = if (toRight) Alignment.CenterStart else Alignment.CenterEnd
            ) {
                if (toLeft) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (isArmed) "Solte p/ excluir" else "Arraste p/ excluir",
                            color = fgColor,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp
                        )
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = "Excluir",
                            tint = fgColor,
                            modifier = Modifier.scale(iconScale)
                        )
                    }
                } else if (toRight) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            if (isPaid) Icons.Rounded.Schedule else Icons.Rounded.CheckCircle,
                            contentDescription = if (isPaid) "Marcar como pendente" else "Marcar como pago",
                            tint = fgColor,
                            modifier = Modifier.scale(iconScale)
                        )
                        Text(
                            text = when {
                                isArmed && isPaid -> "Solte p/ pendente"
                                isArmed -> "Solte p/ pagar ✓"
                                isPaid -> "Arraste p/ pendente"
                                else -> "Arraste p/ pagar"
                            },
                            color = fgColor,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .pointerInput(tx.id) {
                    val hSlop = max(viewConfiguration.touchSlop * 2f, minHSlopPx)
                    val vSlop = max(viewConfiguration.touchSlop, minVSlopPx)
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val pointerId = down.id
                        var totalDx = 0f
                        var totalDy = 0f
                        var rawDragX = 0f
                        var lock = SwipeLockDecision.UNDECIDED
                        var lastArmed = SwipeAction.NONE
                        var cancelled = false

                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == pointerId }
                            if (change == null) {
                                cancelled = true
                                break
                            }
                            if (!change.pressed) {
                                if (lock == SwipeLockDecision.LOCK_HORIZONTAL) {
                                    change.consume()
                                }
                                break
                            }
                            if (lock == SwipeLockDecision.UNDECIDED && change.isConsumed) {
                                cancelled = true
                                break
                            }
                            val delta = change.positionChange()
                            totalDx += delta.x
                            totalDy += delta.y

                            if (lock == SwipeLockDecision.UNDECIDED) {
                                lock = SwipeGesturePolicy.evaluateSwipeLock(
                                    totalDx = totalDx,
                                    totalDy = totalDy,
                                    horizontalSlopPx = hSlop,
                                    verticalCancelSlopPx = vSlop
                                )
                                if (lock == SwipeLockDecision.CANCEL_FOR_VERTICAL) {
                                    cancelled = true
                                    break
                                }
                                if (lock == SwipeLockDecision.LOCK_HORIZONTAL) {
                                    scope.launch(start = CoroutineStart.UNDISPATCHED) { offsetX.stop() }
                                    rawDragX = 0f
                                    change.consume()
                                }
                            } else if (lock == SwipeLockDecision.LOCK_HORIZONTAL) {
                                change.consume()
                                rawDragX += delta.x
                                val w = if (cardWidthPx > 0f) cardWidthPx else fallbackWidthPx
                                val payT = SwipeGesturePolicy.payThresholdPx(w, minPayPx, maxPayPx)
                                val delT = SwipeGesturePolicy.deleteThresholdPx(w, minDelPx, maxDelPx)
                                val maxD = max(w * 0.62f, delT + overDragPadPx)
                                val damped = SwipeGesturePolicy.applyDragResistance(rawDragX, payT, delT, maxD)
                                scope.launch(start = CoroutineStart.UNDISPATCHED) { offsetX.snapTo(damped) }

                                val armed = SwipeGesturePolicy.resolveArmedAction(damped, payT, delT)
                                if (armed != SwipeAction.NONE && lastArmed == SwipeAction.NONE) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                lastArmed = armed
                            }
                        }

                        if (lock == SwipeLockDecision.LOCK_HORIZONTAL) {
                            val finalAction = if (!cancelled) lastArmed else SwipeAction.NONE
                            when (finalAction) {
                                SwipeAction.TOGGLE_PAID -> {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    currentOnTogglePaid()
                                }
                                SwipeAction.QUICK_DELETE -> {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    currentOnQuickDelete()
                                }
                                SwipeAction.NONE -> Unit
                            }
                            scope.launch {
                                offsetX.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(
                                        dampingRatio = if (finalAction == SwipeAction.NONE) {
                                            Spring.DampingRatioMediumBouncy
                                        } else {
                                            Spring.DampingRatioNoBouncy
                                        },
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                )
                            }
                        }
                    }
                }
        ) {
            content()
        }
    }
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
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 20.dp)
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
    val initType = initialTransaction?.let { FinanceEngine.normalizeTransactionType(it.type) }
    var category by remember(type) {
        mutableStateOf(
            when {
                initCat != null && initType == type && presetCategories.contains(initCat) -> initCat
                initCat != null && initType == type -> "Outros"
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
    var pendingCameraPath by rememberSaveable { mutableStateOf<String?>(null) }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { saved ->
        val file = pendingCameraPath?.let { File(it) }
        if (saved && file != null && file.exists() && file.length() > 0L) {
            receiptPath = file.absolutePath
        }
        pendingCameraPath = null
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

    val accent by animateColorAsState(
        targetValue = if (type == "income") c.success else c.danger,
        label = "accent"
    )
    val accentContent = if (type == "income") c.onSuccess else c.onDanger
    val rawAmountPreview = FinanceEngine.parseAmount(amountText)
    val recLabel = FinanceEngine.RECURRENCE_OPTIONS.find { it.first == recurrence }?.second ?: "Não repetir"
    val receiptExists = !receiptPath.isNullOrBlank() && File(receiptPath!!).exists()
    val amountFontSize = when {
        amountText.length > 10 -> 26.sp
        amountText.length > 7 -> 32.sp
        else -> 38.sp
    }

    fun submit() {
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

    BackHandler(onBack = onDismiss)

    // Renderizado como overlay em tela cheia dentro da Activity para garantir
    // systemBarsPadding(), navigationBarsPadding() e imePadding() confiáveis em todos os aparelhos.
    Surface(
        color = c.bgApp,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // ===== Barra superior =====
            Row(
                modifier = Modifier
                    .widthIn(max = 620.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Fechar", tint = c.textMain)
                }
                Text(
                    text = if (initialTransaction != null) "Editar lançamento" else "Novo lançamento",
                    color = c.textMain,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    modifier = Modifier.weight(1f)
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = 620.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // ===== Seletor Despesa / Receita (segmentado) =====
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(c.bgCard)
                        .border(1.dp, c.border, RoundedCornerShape(16.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        Triple("expense", "Despesa", Icons.Rounded.ArrowUpward),
                        Triple("income", "Receita", Icons.Rounded.ArrowDownward)
                    ).forEach { (key, label, icon) ->
                        val selected = type == key
                        val segColor = if (key == "income") c.success else c.danger
                        val segContent = if (key == "income") c.onSuccess else c.onDanger
                        val bg by animateColorAsState(if (selected) segColor else Color.Transparent, label = "seg")
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(bg)
                                .clickable { type = key }
                                .padding(vertical = 11.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                icon,
                                contentDescription = null,
                                tint = if (selected) segContent else c.textMuted,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                label,
                                color = if (selected) segContent else c.textMuted,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                    }
                }

                // ===== Valor em destaque =====
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(accent.copy(alpha = 0.10f))
                        .border(1.dp, accent.copy(alpha = 0.25f), RoundedCornerShape(22.dp))
                        .padding(vertical = 18.dp, horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = when {
                            installmentsCount > 1 && amountIsTotal -> "Valor total da compra"
                            installmentsCount > 1 -> "Valor de cada parcela"
                            type == "income" -> "Quanto você recebeu?"
                            else -> "Quanto custou?"
                        },
                        color = c.textMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("R$", color = accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.width(8.dp))
                        BasicTextField(
                            value = amountText,
                            onValueChange = { raw ->
                                amountText = raw.filter { it.isDigit() || it == ',' || it == '.' }.take(12)
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            textStyle = androidx.compose.ui.text.TextStyle(
                                color = accent,
                                fontSize = amountFontSize,
                                fontWeight = FontWeight.ExtraBold
                            ),
                            cursorBrush = SolidColor(accent),
                            modifier = Modifier.width(IntrinsicSize.Min),
                            decorationBox = { inner ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (amountText.isEmpty()) {
                                        Text(
                                            "0,00",
                                            color = accent.copy(alpha = 0.35f),
                                            fontSize = amountFontSize,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                    Box(modifier = Modifier.widthIn(min = 40.dp)) { inner() }
                                }
                            }
                        )
                    }
                    if (installmentsCount > 1 && rawAmountPreview > 0.0) {
                        val each = if (amountIsTotal) rawAmountPreview / installmentsCount else rawAmountPreview
                        val total = if (amountIsTotal) rawAmountPreview else rawAmountPreview * installmentsCount
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "${installmentsCount}x de ${FinanceEngine.formatCurrency(each)} · total ${FinanceEngine.formatCurrency(total)}",
                            color = c.textMuted,
                            fontSize = 12.sp
                        )
                    }
                }

                // ===== Descrição =====
                TextField(
                    value = description,
                    onValueChange = { description = it },
                    placeholder = { Text("Descrição (ex.: Conta de luz)") },
                    leadingIcon = { Icon(Icons.Rounded.EditNote, contentDescription = null, tint = c.textMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = c.bgCard,
                        unfocusedContainerColor = c.bgCard,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = accent
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, c.border, RoundedCornerShape(16.dp))
                )

                // ===== Categoria (chips com emoji) =====
                FormSectionLabel("Categoria")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presetCategories.forEach { opt ->
                        val selected = category == opt
                        Column(
                            modifier = Modifier
                                .widthIn(min = 88.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (selected) accent.copy(alpha = 0.16f) else c.bgCard)
                                .border(
                                    1.5.dp,
                                    if (selected) accent else c.border,
                                    RoundedCornerShape(16.dp)
                                )
                                .clickable { category = opt }
                                .padding(horizontal = 10.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(FinanceEngine.categoryEmoji(opt), fontSize = 22.sp)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                opt,
                                color = if (selected) c.textMain else c.textMuted,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (category == "Outros") {
                    TextField(
                        value = customCategory,
                        onValueChange = { customCategory = it },
                        placeholder = { Text("Nome da categoria (opcional)") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = c.bgCard,
                            unfocusedContainerColor = c.bgCard,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, c.border, RoundedCornerShape(16.dp))
                    )
                }

                // ===== Detalhes (lista estilo configurações) =====
                FormSectionLabel("Detalhes")
                Surface(
                    color = c.bgCard,
                    border = BorderStroke(1.dp, c.border),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        FormDetailRow(
                            icon = Icons.Rounded.CalendarMonth,
                            label = "Data",
                            value = FinanceEngine.formatDateBR(dateStr),
                            onClick = { pickDate(dateStr) { dateStr = it } }
                        )
                        FormDivider()
                        FormDetailRow(
                            icon = Icons.Rounded.Event,
                            label = "Vencimento",
                            value = FinanceEngine.formatDateBR(dueDateStr.ifBlank { dateStr }),
                            onClick = { pickDate(dueDateStr.ifBlank { dateStr }) { dueDateStr = it } }
                        )
                        FormDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { paidStatus = if (paidStatus == "paid") "pending" else "paid" }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FormRowIcon(Icons.Rounded.CheckCircle)
                            Text(
                                if (type == "income") "Já recebido" else "Já pago",
                                color = c.textMain,
                                fontSize = 14.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = paidStatus == "paid",
                                onCheckedChange = { paidStatus = if (it) "paid" else "pending" },
                                colors = SwitchDefaults.colors(
                                    checkedTrackColor = c.success,
                                    checkedThumbColor = c.onSuccess,
                                    uncheckedTrackColor = c.bgInput,
                                    uncheckedBorderColor = c.border,
                                    uncheckedThumbColor = c.textMuted
                                )
                            )
                        }

                        if (initialTransaction == null && recurrence.isBlank()) {
                            FormDivider()
                            Box {
                                FormDetailRow(
                                    icon = Icons.Rounded.CreditCard,
                                    label = "Pagamento",
                                    value = if (installmentsCount == 1) "À vista" else "${installmentsCount}x",
                                    onClick = { installmentsMenuExpanded = true }
                                )
                                DropdownMenu(
                                    expanded = installmentsMenuExpanded,
                                    onDismissRequest = { installmentsMenuExpanded = false },
                                    modifier = Modifier.heightIn(max = 280.dp)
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
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 52.dp, end = 16.dp, bottom = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilterChip(
                                        selected = amountIsTotal,
                                        onClick = { amountIsTotal = true },
                                        label = { Text("Dividir total", fontSize = 12.sp) }
                                    )
                                    FilterChip(
                                        selected = !amountIsTotal,
                                        onClick = { amountIsTotal = false },
                                        label = { Text("Valor da parcela", fontSize = 12.sp) }
                                    )
                                }
                            }
                        }

                        if (installmentsCount == 1) {
                            FormDivider()
                            Box {
                                FormDetailRow(
                                    icon = Icons.Rounded.Repeat,
                                    label = "Repetir",
                                    value = recLabel,
                                    onClick = { recMenuExpanded = true }
                                )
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
                                FormDivider()
                                FormDetailRow(
                                    icon = Icons.Rounded.EventBusy,
                                    label = "Repetir até",
                                    value = if (recurrenceEnd.isBlank()) "Sem fim" else FinanceEngine.formatDateBR(recurrenceEnd),
                                    onClick = { pickDate(recurrenceEnd.ifBlank { dateStr }) { recurrenceEnd = it } },
                                    trailing = if (recurrenceEnd.isNotBlank()) {
                                        {
                                            IconButton(onClick = { recurrenceEnd = "" }, modifier = Modifier.size(32.dp)) {
                                                Icon(Icons.Rounded.Close, contentDescription = "Sem fim", tint = c.textMuted, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    } else null
                                )
                            }
                        }
                    }
                }

                // ===== Comprovante =====
                FormSectionLabel("Comprovante (opcional)")
                if (receiptExists) {
                    Surface(
                        color = c.bgCard,
                        border = BorderStroke(1.dp, c.border),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(
                                model = File(receiptPath!!),
                                contentDescription = "Comprovante",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(12.dp))
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Recibo anexado", color = c.textMain, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text("Toque na lixeira para remover", color = c.textMuted, fontSize = 11.sp)
                            }
                            IconButton(onClick = { receiptPath = null }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remover recibo", tint = c.danger)
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ReceiptPickTile(
                            icon = Icons.Rounded.PhotoCamera,
                            label = "Tirar foto",
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        ) {
                            runCatching {
                                val dest = ReceiptStorageHelper.createCameraReceiptFile(context)
                                pendingCameraPath = dest.absolutePath
                                val uri = ReceiptStorageHelper.uriForReceiptFile(context, dest)
                                cameraLauncher.launch(uri)
                            }
                        }
                        ReceiptPickTile(
                            icon = Icons.Rounded.Image,
                            label = "Galeria",
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        ) {
                            galleryReceiptLauncher.launch("image/*")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }

            // ===== Botão salvar fixo no rodapé =====
            Surface(
                color = c.bgApp,
                modifier = Modifier
                    .widthIn(max = 620.dp)
                    .fillMaxWidth()
            ) {
                Button(
                    enabled = !isSubmitting,
                    onClick = { submit() },
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = accentContent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                        .height(54.dp)
                ) {
                    if (isSubmitting) {
                        CircularProgressIndicator(color = accentContent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    } else {
                        Icon(Icons.Rounded.Check, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            if (initialTransaction != null) "Salvar alterações"
                            else if (type == "income") "Adicionar receita" else "Adicionar despesa",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FormSectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        color = FsTheme.colors.textMuted,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
    )
}

@Composable
private fun FormRowIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    val c = FsTheme.colors
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(c.primarySoft),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = c.primary, modifier = Modifier.size(17.dp))
    }
    Spacer(modifier = Modifier.width(12.dp))
}

@Composable
private fun FormDivider() {
    HorizontalDivider(color = FsTheme.colors.border.copy(alpha = 0.6f), modifier = Modifier.padding(start = 60.dp))
}

@Composable
private fun FormDetailRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null
) {
    val c = FsTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FormRowIcon(icon)
        Text(label, color = c.textMain, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text(
            value,
            color = c.textMuted,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (trailing != null) {
            Spacer(modifier = Modifier.width(4.dp))
            trailing()
        } else {
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun ReceiptPickTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = FsTheme.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(c.bgCard)
            .border(1.dp, c.border, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = null, tint = c.primary, modifier = Modifier.size(24.dp))
        Spacer(modifier = Modifier.height(6.dp))
        Text(label, color = c.textMain, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}
