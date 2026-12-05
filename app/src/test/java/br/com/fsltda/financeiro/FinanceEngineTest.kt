package br.com.fsltda.financeiro

import br.com.fsltda.financeiro.domain.FinanceEngine
import br.com.fsltda.financeiro.model.BankAccount
import br.com.fsltda.financeiro.model.DueAlertUrgency
import br.com.fsltda.financeiro.model.PaydayMode
import br.com.fsltda.financeiro.model.Transaction
import br.com.fsltda.financeiro.model.TransactionInput
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class FinanceEngineTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Test
    fun `parseAmount handles Brazilian and US decimal formats`() {
        assertEquals(1234.56, FinanceEngine.parseAmount("R$ 1.234,56"), 0.001)
        assertEquals(820.50, FinanceEngine.parseAmount("820,5"), 0.001)
        assertEquals(1500.75, FinanceEngine.parseAmount("1500.75"), 0.001)
        assertEquals(0.0, FinanceEngine.parseAmount(""), 0.001)
    }

    @Test
    fun `monthly recurrence clamps day 31 safely in February`() {
        val tpl = Transaction(
            id = "tpl-1",
            description = "Internet Fibra",
            amount = 129.90,
            type = "expense",
            category = "Moradia",
            date = "2026-01-31",
            dueDate = "2026-01-31",
            recurrence = "monthly"
        )
        val occFeb = FinanceEngine.generateOccurrencesForMonth(tpl, 2026, 1) // Fevereiro 2026
        assertEquals(1, occFeb.size)
        assertEquals("2026-02-28", occFeb.first().date)
        assertEquals("2026-02-28", occFeb.first().dueDate)
    }

    @Test
    fun `month over month comparison matches accent-insensitive descriptions`() {
        val txs = listOf(
            Transaction(id = "1", description = "Conta de Energia", amount = 200.0, type = "expense", date = "2026-11-10"),
            Transaction(id = "2", description = "conta de énergia ", amount = 250.0, type = "expense", date = "2026-12-10"),
            Transaction(id = "3", description = "Internet", amount = 120.0, type = "expense", date = "2026-11-15"),
            Transaction(id = "4", description = "Internet", amount = 99.0, type = "expense", date = "2026-12-15")
        )
        val report = FinanceEngine.compareTransactionsMonthOverMonth(txs, 2026, 11) // Dezembro 2026
        assertEquals(1, report.increasesCount)
        assertEquals(1, report.decreasesCount)
        assertEquals(29.0, report.netDiff, 0.01)
    }

    @Test
    fun `payday allowance computes daily and weekly slices accurately`() {
        val info = FinanceEngine.calculatePaydayAllowance(
            totalBankBalance = 2000.0,
            pendingExpenses = 600.0,
            payday = 15,
            useAfterPending = true,
            referenceDate = LocalDate.of(2026, 12, 5)
        )
        assertEquals(10, info.daysUntilPayday)
        assertEquals(1400.0, info.baseAmount, 0.01)
        assertEquals(140.0, info.dailyAllowance, 0.01)
        assertEquals(980.0, info.weeklyAllowance, 0.01)
        assertEquals(2, info.weeklySlices.size)
        assertEquals(7, info.weeklySlices[0].days)
        assertEquals(3, info.weeklySlices[1].days)
    }

    @Test
    fun `escapeCSV guards against formula injection`() {
        assertEquals("'=SUM(A1:A2)", FinanceEngine.escapeCSV("=SUM(A1:A2)"))
        assertEquals("'-cmd", FinanceEngine.escapeCSV("-cmd"))
        assertEquals("-150.25", FinanceEngine.escapeCSV("-150.25"))
        assertEquals("\"-150,25\"", FinanceEngine.escapeCSV("-150,25"))
        assertEquals("\"Aluguel; Condomínio\"", FinanceEngine.escapeCSV("Aluguel; Condomínio"))
    }

    @Test
    fun `Transaction serializer handles numeric bigint id and string numeric amount`() {
        val raw = """{"id": 98765, "description": "Luz", "amount": "245.90", "type": "expense", "category": "Moradia", "date": "2026-12-22", "paid_status": "pending"}"""
        val tx = json.decodeFromString<Transaction>(raw)
        assertEquals("98765", tx.id)
        assertEquals(245.90, tx.amount, 0.001)
    }

    @Test
    fun `buildInstallmentTransactions splits total with exact cents and clamps February`() {
        val base = TransactionInput(
            description = "Notebook",
            amount = 100.0,
            type = "expense",
            category = "Outros",
            date = "2026-01-31",
            dueDate = "2026-01-31",
            paidStatus = "paid",
            recurrence = null,
            recurrenceEnd = null
        )
        val parcels = FinanceEngine.buildInstallmentTransactions(base, installmentsCount = 3, amountIsTotal = true)
        assertEquals(3, parcels.size)
        assertEquals("Notebook (1/3)", parcels[0].description)
        assertEquals("Notebook (2/3)", parcels[1].description)
        assertEquals("2026-02-28", parcels[1].dueDate)
        assertEquals("paid", parcels[0].paidStatus)
        assertEquals("pending", parcels[1].paidStatus)
        assertEquals(100.0, parcels.sumOf { it.amount }, 0.001)
    }

    @Test
    fun `parseSharedReceiptText extracts Pix amount date type and recipient`() {
        val pixOut = """
            Comprovante de transferência Pix
            Valor: R$ 145,90
            Para: Supermercado Bom Preço
            Data: 04/12/2026
        """.trimIndent()
        val draftOut = FinanceEngine.parseSharedReceiptText(pixOut, LocalDate.of(2026, 12, 4))
        assertEquals("expense", draftOut.type)
        assertEquals(145.90, draftOut.amount ?: 0.0, 0.001)
        assertEquals("2026-12-04", draftOut.date)
        assertTrue(draftOut.description.contains("Supermercado Bom Preço"))

        val pixIn = "Você recebeu um Pix de R$ 500,00 em 04/12/2026"
        val draftIn = FinanceEngine.parseSharedReceiptText(pixIn, LocalDate.of(2026, 12, 4))
        assertEquals("income", draftIn.type)
        assertEquals(500.0, draftIn.amount ?: 0.0, 0.001)
    }

    @Test
    fun `computeWidgetSnapshot detects tomorrow due bill on day 4 for day 5 and respects privacy mode`() {
        val today = LocalDate.of(2026, 12, 4)
        val txs = listOf(
            Transaction(
                id = "1",
                description = "Internet Fibra",
                amount = 129.90,
                type = "expense",
                category = "Moradia",
                date = "2026-12-05",
                dueDate = "2026-12-05",
                paidStatus = "pending"
            )
        )
        val accs = listOf(BankAccount(id = "nubank", name = "NUBANK", balance = 1500.0))

        val snapVisible = FinanceEngine.computeWidgetSnapshot(
            transactions = txs,
            accounts = accs,
            paydayDay = 10,
            paydayMode = PaydayMode.AFTER_PENDING,
            privacyMode = false,
            today = today
        )
        assertTrue(snapVisible.hasAlert)
        assertEquals(-129.90, snapVisible.monthBalance, 0.01)
        assertEquals(1500.0, snapVisible.bankTotal, 0.01)
        assertEquals(6, snapVisible.sparklinePoints.size)
        assertEquals("Amanhã (05/12): Internet Fibra", snapVisible.nextDuePrefix)
        assertEquals(129.90, snapVisible.nextDueAmount ?: 0.0, 0.01)
        assertTrue(snapVisible.nextDueText.startsWith("Amanhã (05/12): Internet Fibra"))

        val snapPrivate = FinanceEngine.computeWidgetSnapshot(
            transactions = txs,
            accounts = accs,
            paydayDay = 10,
            paydayMode = PaydayMode.AFTER_PENDING,
            privacyMode = true,
            today = today
        )
        assertTrue(snapPrivate.nextDueText.contains(FinanceEngine.MASKED_MONEY))
    }

    @Test
    fun collectDueAlertsClassifiesUrgenciesAndFiltersPaidOrFarFuture() {
        val today = LocalDate.of(2026, 12, 4)
        val txs = listOf(
            Transaction(id = "1", description = "Cartão", amount = 450.0, type = "expense", date = "2026-12-01", dueDate = "2026-12-02", paidStatus = "pending"),
            Transaction(id = "2", description = "Energia", amount = 180.0, type = "expense", date = "2026-12-04", dueDate = "2026-12-04", paidStatus = "pending"),
            Transaction(id = "3", description = "Internet", amount = 119.9, type = "expense", date = "2026-12-05", dueDate = "2026-12-05", paidStatus = "pending"),
            Transaction(id = "4", description = "Aluguel", amount = 1500.0, type = "expense", date = "2026-12-09", dueDate = "2026-12-09", paidStatus = "pending"),
            Transaction(id = "5", description = "Já paga", amount = 90.0, type = "expense", date = "2026-12-04", dueDate = "2026-12-04", paidStatus = "paid"),
            Transaction(id = "6", description = "Receita", amount = 3000.0, type = "income", date = "2026-12-04", dueDate = "2026-12-04", paidStatus = "pending"),
            Transaction(id = "7", description = "Longe", amount = 200.0, type = "expense", date = "2026-12-25", dueDate = "2026-12-25", paidStatus = "pending")
        )

        val alerts = FinanceEngine.collectDueAlerts(txs, today = today, upcomingWindowDays = 7L)
        assertEquals(4, alerts.size)
        assertEquals(DueAlertUrgency.OVERDUE, alerts[0].urgency)
        assertEquals("Vencida há 2d", alerts[0].badgeLabel)
        assertEquals(DueAlertUrgency.TODAY, alerts[1].urgency)
        assertEquals("Vence hoje", alerts[1].badgeLabel)
        assertEquals(DueAlertUrgency.TOMORROW, alerts[2].urgency)
        assertEquals("Vence amanhã", alerts[2].badgeLabel)
        assertEquals(DueAlertUrgency.UPCOMING, alerts[3].urgency)
        assertTrue(alerts[3].badgeLabel.contains("09/12"))
    }
}

