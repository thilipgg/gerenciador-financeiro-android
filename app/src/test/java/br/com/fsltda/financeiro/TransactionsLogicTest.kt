package br.com.fsltda.financeiro

import br.com.fsltda.financeiro.domain.FinanceEngine
import br.com.fsltda.financeiro.model.Transaction
import br.com.fsltda.financeiro.ui.MainUiState
import br.com.fsltda.financeiro.ui.MainViewModel
import br.com.fsltda.financeiro.ui.screens.ListEntry
import br.com.fsltda.financeiro.ui.screens.SwipeAction
import br.com.fsltda.financeiro.ui.screens.SwipeGesturePolicy
import br.com.fsltda.financeiro.ui.screens.SwipeLockDecision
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

    @Test
    fun swipeLock_cancelsDiagonalAndVerticalScrollsWithoutTriggeringHorizontal() {
        val verticalScroll = SwipeGesturePolicy.evaluateSwipeLock(
            totalDx = 5f,
            totalDy = 35f,
            horizontalSlopPx = 60f,
            verticalCancelSlopPx = 28f
        )
        assertEquals(SwipeLockDecision.CANCEL_FOR_VERTICAL, verticalScroll)

        // Gesto diagonal típico de polegar rolando a tela (dx=45, dy=35 -> razão 1.28 < 1.8)
        val diagonalThumbScroll = SwipeGesturePolicy.evaluateSwipeLock(
            totalDx = 45f,
            totalDy = 35f,
            horizontalSlopPx = 60f,
            verticalCancelSlopPx = 28f
        )
        assertEquals(SwipeLockDecision.CANCEL_FOR_VERTICAL, diagonalThumbScroll)
    }

    @Test
    fun swipeLock_engagesOnlyForDeliberateHorizontalIntent() {
        val smallJitter = SwipeGesturePolicy.evaluateSwipeLock(
            totalDx = 30f,
            totalDy = 2f,
            horizontalSlopPx = 60f,
            verticalCancelSlopPx = 28f
        )
        assertEquals(SwipeLockDecision.UNDECIDED, smallJitter)

        val deliberateHorizontal = SwipeGesturePolicy.evaluateSwipeLock(
            totalDx = 65f,
            totalDy = 15f,
            horizontalSlopPx = 60f,
            verticalCancelSlopPx = 28f
        )
        assertEquals(SwipeLockDecision.LOCK_HORIZONTAL, deliberateHorizontal)
    }

    @Test
    fun swipeThresholds_requireFullDistanceAndIgnoreShortFlicks() {
        val payThreshold = SwipeGesturePolicy.payThresholdPx(cardWidthPx = 1000f, minPx = 300f, maxPx = 560f)
        val deleteThreshold = SwipeGesturePolicy.deleteThresholdPx(cardWidthPx = 1000f, minPx = 350f, maxPx = 650f)
        assertEquals(420f, payThreshold, 0.01f)
        assertEquals(500f, deleteThreshold, 0.01f)

        // Soltar antes da distância real (mesmo após passar 35% ou -45%) NÃO dispara ação
        assertEquals(SwipeAction.NONE, SwipeGesturePolicy.resolveArmedAction(350f, payThreshold, deleteThreshold))
        assertEquals(SwipeAction.NONE, SwipeGesturePolicy.resolveArmedAction(-450f, payThreshold, deleteThreshold))

        assertEquals(SwipeAction.TOGGLE_PAID, SwipeGesturePolicy.resolveArmedAction(420f, payThreshold, deleteThreshold))
        assertEquals(SwipeAction.QUICK_DELETE, SwipeGesturePolicy.resolveArmedAction(-500f, payThreshold, deleteThreshold))
    }

    @Test
    fun swipeResistance_tracks1to1BeforeThresholdAndDampsBeyondIt() {
        val payT = 420f
        val delT = 500f
        val maxDrag = 620f

        assertEquals(0f, SwipeGesturePolicy.applyDragResistance(0f, payT, delT, maxDrag), 0.01f)
        assertEquals(200f, SwipeGesturePolicy.applyDragResistance(200f, payT, delT, maxDrag), 0.01f)
        assertEquals(420f, SwipeGesturePolicy.applyDragResistance(420f, payT, delT, maxDrag), 0.01f)

        // Além de 420f (ex: +100 -> 520f), aplica amortecimento 0.35 => 420 + 35 = 455f
        assertEquals(455f, SwipeGesturePolicy.applyDragResistance(520f, payT, delT, maxDrag), 0.01f)

        // Teto máximo rígido
        assertEquals(620f, SwipeGesturePolicy.applyDragResistance(2000f, payT, delT, maxDrag), 0.01f)
        assertEquals(-620f, SwipeGesturePolicy.applyDragResistance(-2000f, payT, delT, maxDrag), 0.01f)
    }
}
