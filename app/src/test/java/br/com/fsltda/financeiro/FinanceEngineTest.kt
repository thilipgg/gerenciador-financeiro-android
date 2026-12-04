package br.com.fsltda.financeiro

import br.com.fsltda.financeiro.domain.FinanceEngine
import br.com.fsltda.financeiro.model.Transaction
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
}
