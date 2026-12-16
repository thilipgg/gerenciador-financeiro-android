package br.com.fsltda.financeiro

import br.com.fsltda.financeiro.domain.FinanceEngine
import br.com.fsltda.financeiro.model.Transaction
import br.com.fsltda.financeiro.ui.MainUiState
import br.com.fsltda.financeiro.ui.MainViewModel
import br.com.fsltda.financeiro.ui.screens.ListEntry
import br.com.fsltda.financeiro.ui.screens.buildTransactionListEntries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TransactionsLogicTest {

    @Test
    fun buildTransactionListEntries_mergesNonConsecutiveOverdueWithoutDuplicateHeaderKeys() {
        val today = LocalDate.of(2026, 12, 4)
        val txs = listOf(
            Transaction(
                id = "tx-1",
                description = "Água",
                amount = 100.0,
                type = "expense",
                category = "Moradia",
                date = "2026-12-01",
                dueDate = "2026-12-01",
                paidStatus = "pending"
            ),
            Transaction(
                id = "tx-2",
                description = "Internet",
                amount = 120.0,
                type = "expense",
                category = "Moradia",
                date = "2026-12-02",
                dueDate = "2026-12-02",
                paidStatus = "paid"
            ),
            Transaction(
                id = "tx-3",
                description = "Energia",
                amount = 250.0,
                type = "expense",
                category = "Moradia",
                date = "2026-12-03",
                dueDate = "2026-12-03",
                paidStatus = "pending"
            )
        )

        val entries = buildTransactionListEntries(txs, grouped = true, today = today)
        val headers = entries.filterIsInstance<ListEntry.Header>()

        // Garante que não existem chaves duplicadas (que causavam crash no LazyColumn)
        assertEquals(headers.map { it.key }.distinct().size, headers.size)
        assertEquals(2, headers.size)

        // "Vencidas" aparece primeiro agrupando tx-1 e tx-3
        val overdueHeader = headers.first()
        assertEquals("vencidas", overdueHeader.key)
        assertEquals(2, overdueHeader.count)
        assertEquals(350.0, overdueHeader.pendingExpenses, 0.001)
        assertTrue(overdueHeader.isOverdue)
    }

    @Test
    fun repeatedPaidStatusToggle_alternatesBetweenPaidAndPendingCorrectly() {
        val today = LocalDate.of(2026, 12, 4)
        var list = listOf(
            Transaction(
                id = "tx-toggle",
                description = "Aluguel",
                amount = 1440.81,
                type = "expense",
                category = "Moradia",
                date = "2026-12-02",
                dueDate = "2026-12-02",
                paidStatus = "pending"
            )
        )

        fun toggleById(id: String) {
            val latest = list.first { it.id == id }
            val nextStatus = if (FinanceEngine.normalizeStatus(latest.paidStatus) == "paid") "pending" else "paid"
            list = list.map { if (it.id == id) it.copy(paidStatus = nextStatus) else it }
        }

        // Estado inicial: vencida e pendente
        assertTrue(FinanceEngine.isOverdueTransaction(list.first(), today))
        assertEquals("vencidas", buildTransactionListEntries(list, true, today).filterIsInstance<ListEntry.Header>().first().key)

        // 1º deslize: pendente -> pago
        toggleById("tx-toggle")
        assertEquals("paid", list.first().paidStatus)
        assertFalse(FinanceEngine.isOverdueTransaction(list.first(), today))
        assertEquals("2026-12-02", buildTransactionListEntries(list, true, today).filterIsInstance<ListEntry.Header>().first().key)

        // 2º deslize: pago -> pendente novamente
        toggleById("tx-toggle")
        assertEquals("pending", list.first().paidStatus)
        assertTrue(FinanceEngine.isOverdueTransaction(list.first(), today))
        assertEquals("vencidas", buildTransactionListEntries(list, true, today).filterIsInstance<ListEntry.Header>().first().key)

        // 3º deslize: pendente -> pago novamente
        toggleById("tx-toggle")
        assertEquals("paid", list.first().paidStatus)
    }

    @Test
    fun buildTransactionListEntries_ungroupedEmitsNoHeaders() {
        val txs = listOf(
            Transaction(id = "1", description = "A", amount = 10.0, date = "2026-12-04"),
            Transaction(id = "2", description = "B", amount = 20.0, date = "2026-12-05")
        )
        val entries = buildTransactionListEntries(txs, grouped = false)
        assertTrue(entries.filterIsInstance<ListEntry.Header>().isEmpty())
        assertEquals(2, entries.filterIsInstance<ListEntry.Item>().size)
    }

    @Test
    fun pendingFilter_removesPaidItemOnceFeedbackStampExpires() {
        val paidItem = Transaction(
            id = "tx-1",
            description = "Energia",
            amount = 245.0,
            type = "expense",
            category = "Moradia",
            date = "2026-12-10",
            dueDate = "2026-12-18",
            paidStatus = "paid"
        )
        val pendingItem = Transaction(
            id = "tx-2",
            description = "Internet",
            amount = 120.0,
            type = "expense",
            category = "Moradia",
            date = "2026-12-10",
            dueDate = "2026-12-22",
            paidStatus = "pending"
        )

        val duringFeedbackState = MainUiState(
            selectedYear = 2026,
            selectedMonth = 11,
            statusFilter = "pending",
            transactions = listOf(paidItem, pendingItem),
            recentlyToggledFeedback = mapOf("tx-1" to "paid")
        )
        val duringFeedbackIds = MainViewModel.filterMonthTransactions(duringFeedbackState).map { it.id }
        assertEquals(listOf("tx-1", "tx-2"), duringFeedbackIds)

        // Quando o selo de 480ms expira, transactions não muda, apenas recentlyToggledFeedback é limpo:
        // tx-1 deve sair imediatamente da lista filtrada para pendentes.
        val afterFeedbackState = duringFeedbackState.copy(recentlyToggledFeedback = emptyMap())
        val afterFeedbackIds = MainViewModel.filterMonthTransactions(afterFeedbackState).map { it.id }
        assertEquals(listOf("tx-2"), afterFeedbackIds)

        // Mesma garantia no filtro "paid": pendente sai após expirar o selo
        val paidFilterExpired = afterFeedbackState.copy(statusFilter = "paid")
        assertEquals(listOf("tx-1"), MainViewModel.filterMonthTransactions(paidFilterExpired).map { it.id })
    }
}
