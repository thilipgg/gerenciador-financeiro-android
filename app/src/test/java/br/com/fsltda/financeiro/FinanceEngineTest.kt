package br.com.fsltda.financeiro

import br.com.fsltda.financeiro.domain.FinanceEngine
import br.com.fsltda.financeiro.model.BankAccount
import br.com.fsltda.financeiro.model.Budget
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

    @Test
    fun `computeWidgetSnapshot computes free balance closing stats accurately`() {
        val today = LocalDate.of(2026, 12, 5)
        val txs = listOf(
            Transaction(id = "1", description = "Mercado Pago", amount = 2000.0, type = "expense", date = "2026-12-07", dueDate = "2026-12-07", paidStatus = "pending"),
            Transaction(id = "2", description = "Aluguel", amount = 1393.70, type = "expense", date = "2026-12-10", dueDate = "2026-12-10", paidStatus = "pending"),
            Transaction(id = "3", description = "Internet paga", amount = 120.0, type = "expense", date = "2026-12-02", dueDate = "2026-12-02", paidStatus = "paid"),
            Transaction(id = "4", description = "Salário", amount = 4000.0, type = "income", date = "2026-12-01", paidStatus = "paid"),
            Transaction(id = "5", description = "Próximo mês", amount = 500.0, type = "expense", date = "2027-01-05", dueDate = "2027-01-05", paidStatus = "pending")
        )
        val accs = listOf(
            BankAccount(id = "1", name = "Nubank", balance = 2947.00),
            BankAccount(id = "2", name = "Inter", balance = 1000.00)
        )

        val snap = FinanceEngine.computeWidgetSnapshot(
            transactions = txs,
            accounts = accs,
            paydayDay = 10,
            paydayMode = PaydayMode.AFTER_PENDING,
            privacyMode = false,
            today = today
        )

        assertEquals(3947.00, snap.bankTotal, 0.01)
        assertEquals(3393.70, snap.pendingMonthTotal, 0.01)
        assertEquals(2, snap.pendingMonthCount)
        assertEquals(553.30, snap.freeBalance, 0.01)
        assertEquals(86, snap.commitmentPercent)
        assertEquals(5, snap.daysUntilPayday)
    }

    @Test
    fun `computeWidgetSnapshot handles zero pending and deficit bank balances safely`() {
        val today = LocalDate.of(2026, 12, 5)

        val snapClear = FinanceEngine.computeWidgetSnapshot(
            transactions = emptyList(),
            accounts = listOf(BankAccount(id = "1", name = "Nubank", balance = 1200.0)),
            paydayDay = 10,
            paydayMode = PaydayMode.AFTER_PENDING,
            privacyMode = false,
            today = today
        )
        assertEquals(0.0, snapClear.pendingMonthTotal, 0.01)
        assertEquals(0, snapClear.pendingMonthCount)
        assertEquals(1200.0, snapClear.freeBalance, 0.01)
        assertEquals(0, snapClear.commitmentPercent)

        val snapZeroBank = FinanceEngine.computeWidgetSnapshot(
            transactions = listOf(
                Transaction(id = "1", description = "Luz", amount = 250.0, type = "expense", date = "2026-12-10", dueDate = "2026-12-10", paidStatus = "pending")
            ),
            accounts = listOf(BankAccount(id = "1", name = "Nubank", balance = 0.0)),
            paydayDay = 10,
            paydayMode = PaydayMode.AFTER_PENDING,
            privacyMode = false,
            today = today
        )
        assertEquals(-250.0, snapZeroBank.freeBalance, 0.01)
        assertEquals(100, snapZeroBank.commitmentPercent)

        val snapDeficit = FinanceEngine.computeWidgetSnapshot(
            transactions = listOf(
                Transaction(id = "1", description = "Fatura", amount = 1500.0, type = "expense", date = "2026-12-10", dueDate = "2026-12-10", paidStatus = "pending")
            ),
            accounts = listOf(BankAccount(id = "1", name = "Nubank", balance = 1000.0)),
            paydayDay = 10,
            paydayMode = PaydayMode.AFTER_PENDING,
            privacyMode = false,
            today = today
        )
        assertEquals(-500.0, snapDeficit.freeBalance, 0.01)
        assertEquals(150, snapDeficit.commitmentPercent)
    }

    @Test
    fun `WidgetSnapshot deserializes legacy payload without new closing fields`() {
        val legacyJson = """{"monthBalance": 591.16, "bankTotal": 3947.0, "freeBalance": 553.30, "dailyAllowance": 18.44}"""
        val decoded = json.decodeFromString<br.com.fsltda.financeiro.model.WidgetSnapshot>(legacyJson)
        assertEquals(553.30, decoded.freeBalance, 0.01)
        assertEquals(0.0, decoded.pendingMonthTotal, 0.01)
        assertEquals(0, decoded.pendingMonthCount)
        assertEquals(0, decoded.commitmentPercent)
        assertEquals(1, decoded.daysUntilPayday)
        assertTrue(decoded.upcomingDueItems.isEmpty())
    }

    @Test
    fun `computeWidgetSnapshot populates up to 3 upcoming unpaid due items sorted by date with urgency flags`() {
        val today = LocalDate.of(2026, 12, 5)
        val txs = listOf(
            Transaction(id = "1", description = "Fatura Atrasada", amount = 320.0, type = "expense", date = "2026-12-01", dueDate = "2026-12-03", paidStatus = "pending"),
            Transaction(id = "2", description = "Mercado Pago", amount = 681.07, type = "expense", date = "2026-12-06", dueDate = "2026-12-06", paidStatus = "pending"),
            Transaction(id = "3", description = "Aluguel", amount = 1500.0, type = "expense", date = "2026-12-10", dueDate = "2026-12-10", paidStatus = "pending"),
            Transaction(id = "4", description = "Internet Fibra", amount = 129.90, type = "expense", date = "2026-12-15", dueDate = "2026-12-15", paidStatus = "pending"),
            Transaction(id = "5", description = "Conta Paga", amount = 90.0, type = "expense", date = "2026-12-04", dueDate = "2026-12-04", paidStatus = "paid"),
            Transaction(id = "6", description = "Freela", amount = 800.0, type = "income", date = "2026-12-04", dueDate = "2026-12-04", paidStatus = "pending")
        )

        val snap = FinanceEngine.computeWidgetSnapshot(
            transactions = txs,
            accounts = listOf(BankAccount(id = "1", name = "Nubank", balance = 3947.0)),
            paydayDay = 10,
            paydayMode = PaydayMode.AFTER_PENDING,
            privacyMode = false,
            today = today
        )

        assertEquals(3, snap.upcomingDueItems.size)
        assertEquals("03/12", snap.upcomingDueItems[0].dateLabel)
        assertEquals("Fatura Atrasada", snap.upcomingDueItems[0].description)
        assertTrue(snap.upcomingDueItems[0].isOverdue)
        assertTrue(snap.upcomingDueItems[0].isUrgent)

        assertEquals("06/12", snap.upcomingDueItems[1].dateLabel)
        assertEquals("Mercado Pago", snap.upcomingDueItems[1].description)
        assertFalse(snap.upcomingDueItems[1].isOverdue)
        assertTrue(snap.upcomingDueItems[1].isUrgent)

        assertEquals("10/12", snap.upcomingDueItems[2].dateLabel)
        assertEquals("Aluguel", snap.upcomingDueItems[2].description)
        assertFalse(snap.upcomingDueItems[2].isOverdue)
        assertFalse(snap.upcomingDueItems[2].isUrgent)
    }

    @Test
    fun `calculateMonthlyControlHealth splits overdue before-payday and next-cycle bills accurately`() {
        val today = LocalDate.of(2026, 12, 15)
        val txs = listOf(
            Transaction(id = "1", description = "Água atrasada", amount = 120.0, type = "expense", category = "Moradia", date = "2026-12-01", dueDate = "2026-12-10", paidStatus = "pending"),
            Transaction(id = "2", description = "Internet Fibra", amount = 150.0, type = "expense", category = "Moradia", date = "2026-12-05", dueDate = "2026-12-22", paidStatus = "pending"),
            Transaction(id = "3", description = "Fatura Cartão", amount = 450.0, type = "expense", category = "Lazer", date = "2026-12-08", dueDate = "2027-01-05", paidStatus = "pending"),
            Transaction(id = "4", description = "Seguro Auto", amount = 300.0, type = "expense", category = "Transporte", date = "2026-12-10", dueDate = "2027-01-08", paidStatus = "pending"),
            Transaction(id = "5", description = "Mercado Pago", amount = 200.0, type = "expense", category = "Alimentação", date = "2026-12-05", dueDate = "2026-12-05", paidStatus = "paid")
        )
        val accounts = listOf(BankAccount(id = "nu", name = "NUBANK", balance = 2000.0))

        val health = FinanceEngine.calculateMonthlyControlHealth(
            transactions = txs,
            accounts = accounts,
            year = 2026,
            monthZeroBased = 11,
            payday = 5,
            referenceDate = today
        )

        assertEquals(2000.0, health.totalBankBalance, 0.01)
        assertEquals(1020.0, health.pendingExpensesTotal, 0.01)
        assertEquals(720.0, health.pendingBeforePaydayTotal, 0.01)
        assertEquals(980.0, health.freeBalance, 0.01)
        assertEquals(51, health.commitmentPercent)
        assertEquals(4, health.pendingBills.size)
        assertEquals("1", health.pendingBills[0].transaction.id)
        assertTrue(health.pendingBills[0].isOverdue)
        assertTrue(health.pendingBills[0].isBeforeNextPayday)
        assertTrue(health.pendingBills[2].isBeforeNextPayday)
        assertFalse(health.pendingBills[3].isBeforeNextPayday)
    }

    @Test
    fun `calculateMonthlyControlHealth computes essential runway and account shares safely`() {
        val today = LocalDate.of(2026, 12, 15)
        val txs = listOf(
            Transaction(id = "1", description = "Aluguel Dez", amount = 1500.0, type = "expense", category = "Moradia", date = "2026-12-05", paidStatus = "paid"),
            Transaction(id = "2", description = "Mercado Dez", amount = 500.0, type = "expense", category = "Alimentação", date = "2026-12-10", paidStatus = "paid"),
            Transaction(id = "3", description = "Cinema Dez", amount = 300.0, type = "expense", category = "Lazer", date = "2026-12-12", paidStatus = "paid"),
            Transaction(id = "4", description = "Aluguel Nov", amount = 1400.0, type = "expense", category = "Moradia", date = "2026-11-05", paidStatus = "paid"),
            Transaction(id = "5", description = "Gasolina Nov", amount = 200.0, type = "expense", category = "Transporte", date = "2026-11-10", paidStatus = "paid")
        )
        val accounts = listOf(
            BankAccount(id = "nu", name = "NUBANK", balance = 3600.0),
            BankAccount(id = "itau", name = "ITAU", balance = 1800.0),
            BankAccount(id = "carteira", name = "CARTEIRA", balance = -200.0)
        )

        val health = FinanceEngine.calculateMonthlyControlHealth(
            transactions = txs,
            accounts = accounts,
            year = 2026,
            monthZeroBased = 11,
            payday = 5,
            referenceDate = today
        )

        // Essenciais: Dez = 2000, Nov = 1600 -> média = 1800
        assertTrue(health.usedEssentialCategoriesOnly)
        assertEquals(1800.0, health.avgMonthlyEssentialExpense, 0.01)
        // totalBankBalance = 3600 + 1800 - 200 = 5200 -> 5200 / 1800 = 2.888...
        assertEquals(5200.0 / 1800.0, health.runwayMonths ?: 0.0, 0.01)
        // positiveTotal = 5400 -> Nu = 67%, Itau = 33%, Carteira = 0%
        assertEquals(67, health.accountShares[0].sharePercent)
        assertEquals(33, health.accountShares[1].sharePercent)
        assertEquals(0, health.accountShares[2].sharePercent)
    }

    @Test
    fun `calculateMonthlyControlHealth falls back to total expenses and handles zero balances safely`() {
        val today = LocalDate.of(2026, 12, 15)
        val nonEssentialOnly = listOf(
            Transaction(id = "1", description = "Show", amount = 400.0, type = "expense", category = "Lazer", date = "2026-12-03", dueDate = "2026-12-20", paidStatus = "pending")
        )
        val accounts = listOf(BankAccount(id = "nu", name = "NUBANK", balance = 0.0))

        val healthFallback = FinanceEngine.calculateMonthlyControlHealth(
            transactions = nonEssentialOnly,
            accounts = accounts,
            year = 2026,
            monthZeroBased = 11,
            payday = 5,
            referenceDate = today
        )
        assertFalse(healthFallback.usedEssentialCategoriesOnly)
        assertEquals(400.0, healthFallback.avgMonthlyEssentialExpense, 0.01)
        assertEquals(0.0, healthFallback.runwayMonths ?: -1.0, 0.01)
        assertEquals(100, healthFallback.commitmentPercent)
        assertEquals(0, healthFallback.accountShares.first().sharePercent)

        val emptyHealth = FinanceEngine.calculateMonthlyControlHealth(
            transactions = emptyList(),
            accounts = accounts,
            year = 2026,
            monthZeroBased = 11,
            payday = 5,
            referenceDate = today
        )
        assertNull(emptyHealth.runwayMonths)
        assertEquals(0, emptyHealth.commitmentPercent)
        assertTrue(emptyHealth.pendingBills.isEmpty())
    }

    @Test
    fun `generateInsights returns actionable Radar do Mes alerts without redundant metrics`() {
        val today = LocalDate.of(2026, 12, 15)
        val txs = listOf(
            Transaction(id = "inc", description = "Salário", amount = 5000.0, type = "income", category = "Salário", date = "2026-12-05", dueDate = "2026-12-05", paidStatus = "paid"),
            Transaction(id = "prev_luz", description = "Energia", amount = 200.0, type = "expense", category = "Moradia", date = "2026-11-10", dueDate = "2026-11-10", paidStatus = "paid"),
            Transaction(id = "cur_luz", description = "Energia", amount = 260.0, type = "expense", category = "Moradia", date = "2026-12-10", dueDate = "2026-12-10", paidStatus = "paid"),
            Transaction(id = "food1", description = "Mercado", amount = 850.0, type = "expense", category = "Alimentação", date = "2026-12-08", dueDate = "2026-12-08", paidStatus = "paid"),
            Transaction(id = "overdue1", description = "Internet", amount = 120.0, type = "expense", category = "Moradia", date = "2026-12-10", dueDate = "2026-12-10", paidStatus = "pending")
        )
        val budgets = listOf(
            Budget(id = "b1", category = "Alimentação", amount = 1000.0, month = "2026-12")
        )

        val insights = FinanceEngine.generateInsights(
            transactions = txs,
            year = 2026,
            monthZeroBased = 11,
            budgets = budgets,
            today = today
        )

        val titles = insights.map { it.title }
        assertFalse(titles.any { it.contains("Maior categoria") })
        assertFalse(titles.any { it.contains("Taxa de poupança") })
        assertFalse(titles.any { it.contains("Gastos aumentaram") })
        assertFalse(titles.any { it.contains("Gastos diminuíram") })

        assertTrue(titles.contains("Orçamento no limite"))
        assertTrue(titles.contains("Atenção ao prazo"))
        assertTrue(titles.contains("Alta na conta"))
        assertTrue(titles.contains("Maior despesa"))
        assertEquals(4, insights.size)
    }

    @Test
    fun `generateInsights caps output at 4 and reports dueSoon when no overdue bills exist`() {
        val today = LocalDate.of(2026, 12, 15)
        val txs = listOf(
            Transaction(id = "f1", description = "Restaurante", amount = 1100.0, type = "expense", category = "Alimentação", date = "2026-12-05", dueDate = "2026-12-05", paidStatus = "paid"),
            Transaction(id = "l1", description = "Cinema", amount = 500.0, type = "expense", category = "Lazer", date = "2026-12-06", dueDate = "2026-12-06", paidStatus = "paid"),
            Transaction(id = "t1", description = "Combustível", amount = 400.0, type = "expense", category = "Transporte", date = "2026-12-07", dueDate = "2026-12-07", paidStatus = "paid"),
            Transaction(id = "soon", description = "Água", amount = 90.0, type = "expense", category = "Moradia", date = "2026-12-17", dueDate = "2026-12-17", paidStatus = "pending"),
            Transaction(id = "prev_net", description = "Internet", amount = 100.0, type = "expense", category = "Moradia", date = "2026-11-10", dueDate = "2026-11-10", paidStatus = "paid"),
            Transaction(id = "cur_net", description = "Internet", amount = 140.0, type = "expense", category = "Moradia", date = "2026-12-10", dueDate = "2026-12-10", paidStatus = "paid")
        )
        val budgets = listOf(
            Budget(id = "b1", category = "Alimentação", amount = 1000.0, month = "2026-12"),
            Budget(id = "b2", category = "Lazer", amount = 500.0, month = "2026-12"),
            Budget(id = "b3", category = "Transporte", amount = 450.0, month = "2026-12")
        )

        val insights = FinanceEngine.generateInsights(
            transactions = txs,
            year = 2026,
            monthZeroBased = 11,
            budgets = budgets,
            today = today
        )

        assertEquals(4, insights.size)
        assertEquals(2, insights.count { it.title == "Orçamento estourado" })
        assertTrue(insights.any { it.title == "Vencendo em até 3 dias" })
        assertTrue(insights.any { it.title == "Alta na conta" })
    }

    @Test
    fun `computeWidgetSnapshot populates monthIncome monthExpense balances commitment and upcomingDueItems`() {
        val today = LocalDate.of(2026, 12, 15)
        val txs = listOf(
            Transaction(id = "i1", description = "Salário", amount = 5000.0, type = "income", category = "Salário", date = "2026-12-05", dueDate = "2026-12-05", paidStatus = "paid"),
            Transaction(id = "e1", description = "Mercado", amount = 800.0, type = "expense", category = "Alimentação", date = "2026-12-08", dueDate = "2026-12-08", paidStatus = "paid"),
            Transaction(id = "e2", description = "Aluguel", amount = 1500.0, type = "expense", category = "Moradia", date = "2026-12-10", dueDate = "2026-12-20", paidStatus = "pending"),
            Transaction(id = "e3", description = "Internet", amount = 150.0, type = "expense", category = "Moradia", date = "2026-12-10", dueDate = "2026-12-14", paidStatus = "pending")
        )
        val accounts = listOf(
            BankAccount(id = "a1", name = "Nubank", balance = 3300.0)
        )

        val snap = FinanceEngine.computeWidgetSnapshot(
            transactions = txs,
            accounts = accounts,
            paydayDay = 5,
            paydayMode = PaydayMode.AFTER_PENDING,
            privacyMode = false,
            today = today
        )

        assertEquals(5000.0, snap.monthIncome, 0.01)
        assertEquals(2450.0, snap.monthExpense, 0.01)
        assertEquals(2550.0, snap.monthBalance, 0.01)
        assertEquals(3300.0, snap.bankTotal, 0.01)
        assertEquals(1650.0, snap.pendingMonthTotal, 0.01)
        assertEquals(2, snap.pendingMonthCount)
        assertEquals(1650.0, snap.freeBalance, 0.01)
        assertEquals(50, snap.commitmentPercent)
        assertEquals(2, snap.upcomingDueItems.size)
        assertTrue(snap.upcomingDueItems[0].isOverdue)
        assertEquals("Internet", snap.upcomingDueItems[0].description)
        assertEquals("Aluguel", snap.upcomingDueItems[1].description)
    }
}



