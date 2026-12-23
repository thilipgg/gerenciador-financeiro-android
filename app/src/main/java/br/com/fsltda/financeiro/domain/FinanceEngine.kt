package br.com.fsltda.financeiro.domain

import br.com.fsltda.financeiro.model.*
import java.text.Normalizer
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class OccurrenceDate(
    val date: String,
    val dueDate: String
)

object FinanceEngine {

    val LOCALE_PT_BR: Locale = Locale("pt", "BR")

    val SHORT_MONTHS_PT = listOf(
        "Jan", "Fev", "Mar", "Abr", "Mai", "Jun",
        "Jul", "Ago", "Set", "Out", "Nov", "Dez"
    )

    val FULL_MONTHS_PT = listOf(
        "Janeiro", "Fevereiro", "Março", "Abril", "Maio", "Junho",
        "Julho", "Agosto", "Setembro", "Outubro", "Novembro", "Dezembro"
    )

    val DEFAULT_ACCOUNTS = listOf(
        BankAccount(id = "carteira", name = "CARTEIRA", icon = "ri-wallet-3-line", balance = 0.0),
        BankAccount(id = "itau", name = "ITAU", icon = "ri-bank-line", balance = 0.0),
        BankAccount(id = "nubank", name = "NUBANK", icon = "ri-bank-line", balance = 0.0),
        BankAccount(id = "merc-pg", name = "MERC. PG", icon = "ri-smartphone-line", balance = 0.0),
        BankAccount(id = "inter", name = "INTER", icon = "ri-bank-line", balance = 0.0),
        BankAccount(id = "bradesco", name = "BRADESCO", icon = "ri-bank-line", balance = 0.0)
    )

    val INCOME_CATEGORIES = listOf("Salário", "Outros")
    val EXPENSE_CATEGORIES = listOf("Alimentação", "Moradia", "Transporte", "Lazer", "Outros")

    val RECURRENCE_OPTIONS = listOf(
        "" to "Não repetir",
        "daily" to "Diariamente",
        "weekly" to "Semanalmente",
        "monthly" to "Mensalmente",
        "yearly" to "Anualmente"
    )

    fun categoryEmoji(category: String?): String = when (category?.trim()) {
        "Alimentação" -> "🍔"
        "Moradia" -> "🏠"
        "Transporte" -> "🚗"
        "Lazer" -> "🎉"
        "Salário" -> "💼"
        else -> "🏷️"
    }

    fun normalizeTransactionType(type: String?): String {
        val norm = type?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return if (norm == "income" || norm == "receita") "income" else "expense"
    }

    fun normalizeStatus(status: String?): String {
        val norm = status?.trim()?.lowercase(Locale.ROOT) ?: "paid"
        return if (norm == "pending") "pending" else "paid"
    }

    fun parseAmount(raw: String?): Double {
        val str = raw?.trim().orEmpty()
        if (str.isEmpty()) return 0.0

        var cleaned = str.replace(Regex("[^\\d,.-]"), "")
        cleaned = if (cleaned.contains(',') && cleaned.contains('.')) {
            cleaned.replace(".", "").replace(',', '.')
        } else if (cleaned.contains(',')) {
            cleaned.replace(',', '.')
        } else {
            cleaned
        }

        val parsed = cleaned.toDoubleOrNull() ?: return 0.0
        return if (parsed.isFinite()) parsed else 0.0
    }

    fun formatCurrency(value: Double): String {
        val safe = if (value.isFinite()) abs(value) else 0.0
        return NumberFormat.getCurrencyInstance(LOCALE_PT_BR).format(safe)
    }

    fun formatSignedCurrency(value: Double): String {
        val safe = if (value.isFinite()) value else 0.0
        return NumberFormat.getCurrencyInstance(LOCALE_PT_BR).format(safe)
    }

    fun formatDateISO(date: LocalDate = LocalDate.now()): String =
        date.format(DateTimeFormatter.ISO_LOCAL_DATE)

    fun parseIsoDate(isoDate: String?): LocalDate? {
        if (isoDate.isNullOrBlank()) return null
        val slice = isoDate.trim().take(10)
        return runCatching { LocalDate.parse(slice, DateTimeFormatter.ISO_LOCAL_DATE) }.getOrNull()
    }

    fun formatDateBR(isoDate: String?): String {
        val parsed = parseIsoDate(isoDate) ?: return isoDate.orEmpty()
        return "%02d/%02d/%04d".format(parsed.dayOfMonth, parsed.monthValue, parsed.year)
    }

    fun formatTimestampBR(isoTimestamp: String?): String {
        if (isoTimestamp.isNullOrBlank()) return ""
        return runCatching {
            val instant = Instant.parse(isoTimestamp)
            val zdt = instant.atZone(ZoneId.systemDefault())
            "%02d/%02d/%04d %02d:%02d".format(
                zdt.dayOfMonth,
                zdt.monthValue,
                zdt.year,
                zdt.hour,
                zdt.minute
            )
        }.getOrElse {
            formatDateBR(isoTimestamp)
        }
    }

    fun getDaysInMonth(year: Int, monthZeroBased: Int): Int {
        val ym = YearMonth.of(year, monthZeroBased + 1)
        return ym.lengthOfMonth()
    }

    fun clampDayToMonth(year: Int, monthZeroBased: Int, day: Int): Int {
        val maxDay = getDaysInMonth(year, monthZeroBased)
        return day.coerceAtLeast(1).coerceAtMost(maxDay)
    }

    fun getMonthKey(year: Int, monthZeroBased: Int): String =
        "%04d-%02d".format(year, monthZeroBased + 1)

    fun formatMonthYearTitle(year: Int, monthZeroBased: Int): String =
        "${FULL_MONTHS_PT[monthZeroBased.coerceIn(0, 11)]} de $year"

    fun getNextMonthDateString(isoDate: String?, targetYear: Int, targetMonthZeroBased: Int): String {
        val originalDay = parseIsoDate(isoDate)?.dayOfMonth ?: 1
        val clamped = clampDayToMonth(targetYear, targetMonthZeroBased, originalDay)
        return "%04d-%02d-%02d".format(targetYear, targetMonthZeroBased + 1, clamped)
    }

    fun isTransactionInMonth(tx: Transaction, year: Int, monthZeroBased: Int): Boolean {
        val d = parseIsoDate(tx.date) ?: return false
        return d.year == year && (d.monthValue - 1) == monthZeroBased
    }

    fun isOverdueTransaction(tx: Transaction, today: LocalDate = LocalDate.now()): Boolean {
        if (normalizeStatus(tx.paidStatus) == "paid") return false
        val cmp = parseIsoDate(tx.dueDate) ?: parseIsoDate(tx.date) ?: return false
        return cmp.isBefore(today)
    }

    fun describeRecurrence(recurrence: String?, endDate: String?): String {
        val freq = recurrence?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (freq.isEmpty()) return ""
        val label = when (freq) {
            "daily" -> "Diária"
            "weekly" -> "Semanal"
            "monthly" -> "Mensal"
            "yearly" -> "Anual"
            else -> freq
        }
        if (endDate.isNullOrBlank()) return label
        return "$label até ${formatDateBR(endDate)}"
    }

    // =========================================================
    // RECORRÊNCIAS (Idêntico a recurrence.js)
    // =========================================================

    fun generateOccurrencesForMonth(
        template: Transaction,
        targetYear: Int,
        targetMonthZeroBased: Int
    ): List<OccurrenceDate> {
        val freq = template.recurrence?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (freq.isEmpty()) return emptyList()

        val startDate = parseIsoDate(template.date) ?: return emptyList()
        val startStr = formatDateISO(startDate)
        val endDate = parseIsoDate(template.recurrenceEnd)

        val ym = YearMonth.of(targetYear, targetMonthZeroBased + 1)
        val firstDay = ym.atDay(1)
        val lastDay = ym.atEndOfMonth()

        if (endDate != null && endDate.isBefore(firstDay)) return emptyList()
        if (startDate.isAfter(lastDay)) return emptyList()

        val effectiveEnd = if (endDate != null && endDate.isBefore(lastDay)) endDate else lastDay
        val dueOffsetDays = parseIsoDate(template.dueDate)?.let { due ->
            ChronoUnit.DAYS.between(startDate, due)
        } ?: 0L

        val dates = mutableListOf<LocalDate>()

        when (freq) {
            "daily" -> {
                var cursor = if (startDate.isAfter(firstDay)) startDate else firstDay
                while (!cursor.isAfter(effectiveEnd)) {
                    if (cursor != startDate) dates.add(cursor)
                    cursor = cursor.plusDays(1)
                }
            }
            "weekly" -> {
                var cursor = startDate
                if (cursor.isBefore(firstDay)) {
                    val diffDays = ChronoUnit.DAYS.between(cursor, firstDay)
                    val weeksToSkip = ceil(diffDays.toDouble() / 7.0).toLong()
                    cursor = cursor.plusDays(weeksToSkip * 7L)
                }
                while (!cursor.isAfter(effectiveEnd)) {
                    if (!cursor.isBefore(firstDay) && cursor != startDate) {
                        dates.add(cursor)
                    }
                    cursor = cursor.plusDays(7)
                }
            }
            "monthly" -> {
                val startYm = YearMonth.from(startDate)
                if (ym.isAfter(startYm)) {
                    val day = clampDayToMonth(targetYear, targetMonthZeroBased, startDate.dayOfMonth)
                    val candidate = LocalDate.of(targetYear, targetMonthZeroBased + 1, day)
                    if (!candidate.isAfter(effectiveEnd) && candidate != startDate) {
                        dates.add(candidate)
                    }
                }
            }
            "yearly" -> {
                if (targetYear > startDate.year && (targetMonthZeroBased + 1) == startDate.monthValue) {
                    val day = clampDayToMonth(targetYear, targetMonthZeroBased, startDate.dayOfMonth)
                    val candidate = LocalDate.of(targetYear, targetMonthZeroBased + 1, day)
                    if (!candidate.isAfter(effectiveEnd) && candidate != startDate) {
                        dates.add(candidate)
                    }
                }
            }
        }

        return dates.map { d ->
            val occIso = formatDateISO(d)
            val dueIso = formatDateISO(d.plusDays(dueOffsetDays))
            OccurrenceDate(
                date = if (occIso == startStr) occIso else occIso,
                dueDate = dueIso
            )
        }
    }

    // =========================================================
    // INSIGHTS E ESTATÍSTICAS (Idêntico a insights.js)
    // =========================================================

    fun generateInsights(
        transactions: List<Transaction>,
        year: Int,
        monthZeroBased: Int,
        budgets: List<Budget> = emptyList(),
        today: LocalDate = LocalDate.now()
    ): List<InsightItem> {
        val insights = mutableListOf<InsightItem>()

        val curExp = transactions.filter {
            normalizeTransactionType(it.type) == "expense" && isTransactionInMonth(it, year, monthZeroBased)
        }

        // 1. Orçamentos em alerta (>= 80% do limite) — até 2 alertas prioritários
        val budgetAlerts = generateBudgetStatus(budgets, transactions, year, monthZeroBased)
            .filter { it.percentage >= 80.0 }
            .sortedByDescending { it.percentage }
            .take(2)

        for (bs in budgetAlerts) {
            val pct = bs.percentage.roundToInt()
            val isOver = bs.percentage >= 100.0
            insights.add(
                InsightItem(
                    severity = InsightSeverity.WARNING,
                    title = if (isOver) "Orçamento estourado" else "Orçamento no limite",
                    message = "${bs.budget.category}: $pct% usado (${formatCurrency(bs.spent)} de ${formatCurrency(bs.budget.amount)})."
                )
            )
        }

        // 2. Contas vencidas ou vencendo nos próximos 3 dias
        val soonLimit = today.plusDays(3)
        val pendingExp = curExp.filter { normalizeStatus(it.paidStatus) == "pending" }
        val overdue = pendingExp.filter {
            val d = parseIsoDate(it.dueDate ?: it.date) ?: return@filter false
            d.isBefore(today)
        }
        val dueSoon = pendingExp.filter {
            val d = parseIsoDate(it.dueDate ?: it.date) ?: return@filter false
            !d.isBefore(today) && !d.isAfter(soonLimit)
        }
        if (overdue.isNotEmpty()) {
            val total = overdue.sumOf { it.amount }
            val noun = if (overdue.size == 1) "conta vencida" else "contas vencidas"
            insights.add(
                InsightItem(
                    severity = InsightSeverity.WARNING,
                    title = "Atenção ao prazo",
                    message = "${overdue.size} $noun — ${formatCurrency(total)}"
                )
            )
        } else if (dueSoon.isNotEmpty()) {
            val total = dueSoon.sumOf { it.amount }
            val noun = if (dueSoon.size == 1) "conta vence" else "contas vencem"
            insights.add(
                InsightItem(
                    severity = InsightSeverity.INFO,
                    title = "Vencendo em até 3 dias",
                    message = "${dueSoon.size} $noun em breve — ${formatCurrency(total)}"
                )
            )
        }

        // 3. Conta recorrente que mais subiu vs mês anterior (>= R$ 15 ou >= 10%)
        val variation = compareTransactionsMonthOverMonth(transactions, year, monthZeroBased)
        val topIncrease = variation.items
            .filter { it.direction == VariationDirection.UP && (it.diff >= 15.0 || it.pct >= 10.0) }
            .maxByOrNull { it.diff }
        if (topIncrease != null && insights.size < 4) {
            insights.add(
                InsightItem(
                    severity = InsightSeverity.WARNING,
                    title = "Alta na conta",
                    message = "${topIncrease.description} subiu +${formatCurrency(topIncrease.diff)} vs ${variation.prevLabel}."
                )
            )
        }

        // 4. Maior despesa individual (dado exclusivo que não aparece nos gráficos)
        val biggest = curExp.maxByOrNull { it.amount }
        if (biggest != null && biggest.amount > 0.0 && insights.size < 4) {
            insights.add(
                InsightItem(
                    severity = InsightSeverity.INFO,
                    title = "Maior despesa",
                    message = "${biggest.description} — ${formatCurrency(biggest.amount)}"
                )
            )
        }

        return insights.take(4)
    }

    private fun normalizeBillKey(description: String?): String {
        val raw = description?.trim()?.lowercase(LOCALE_PT_BR).orEmpty()
        val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("[\\u0300-\\u036f]"), "")
            .replace(Regex("\\s+"), " ")
    }

    fun compareTransactionsMonthOverMonth(
        transactions: List<Transaction>,
        year: Int,
        monthZeroBased: Int
    ): VariationReport {
        val curYm = YearMonth.of(year, monthZeroBased + 1)
        val prevYm = curYm.minusMonths(1)
        val prevYear = prevYm.year
        val prevMonth = prevYm.monthValue - 1

        data class Bucket(val description: String, val category: String, var amount: Double)

        val curMap = linkedMapOf<String, Bucket>()
        val prevMap = linkedMapOf<String, Bucket>()

        for (t in transactions) {
            if (normalizeTransactionType(t.type) != "expense") continue
            if (t.amount <= 0.0) continue
            val key = normalizeBillKey(t.description)
            if (key.isEmpty()) continue

            if (isTransactionInMonth(t, year, monthZeroBased)) {
                val b = curMap.getOrPut(key) {
                    Bucket(t.description.trim(), t.category.ifBlank { "Outros" }, 0.0)
                }
                b.amount += t.amount
            } else if (isTransactionInMonth(t, prevYear, prevMonth)) {
                val b = prevMap.getOrPut(key) {
                    Bucket(t.description.trim(), t.category.ifBlank { "Outros" }, 0.0)
                }
                b.amount += t.amount
            }
        }

        val items = mutableListOf<VariationItem>()
        var incCount = 0
        var decCount = 0
        var sameCount = 0
        var prevTotalComparable = 0.0
        var curTotalComparable = 0.0

        for ((key, cur) in curMap) {
            val prev = prevMap[key] ?: continue
            if (prev.amount <= 0.0) continue

            val diff = cur.amount - prev.amount
            val pct = (diff / prev.amount) * 100.0
            val dir = when {
                diff > 0.005 -> VariationDirection.UP
                diff < -0.005 -> VariationDirection.DOWN
                else -> VariationDirection.SAME
            }

            when (dir) {
                VariationDirection.UP -> incCount++
                VariationDirection.DOWN -> decCount++
                VariationDirection.SAME -> sameCount++
            }

            prevTotalComparable += prev.amount
            curTotalComparable += cur.amount

            items.add(
                VariationItem(
                    key = key,
                    description = cur.description.ifBlank { prev.description },
                    category = cur.category.ifBlank { prev.category.ifBlank { "Outros" } },
                    prevAmount = prev.amount,
                    curAmount = cur.amount,
                    diff = diff,
                    pct = pct,
                    direction = dir
                )
            )
        }

        items.sortWith { a, b ->
            val orderA = a.direction.ordinal
            val orderB = b.direction.ordinal
            if (orderA != orderB) {
                orderA.compareTo(orderB)
            } else {
                when (a.direction) {
                    VariationDirection.UP -> b.pct.compareTo(a.pct).takeIf { it != 0 } ?: b.diff.compareTo(a.diff)
                    VariationDirection.DOWN -> a.pct.compareTo(b.pct).takeIf { it != 0 } ?: a.diff.compareTo(b.diff)
                    VariationDirection.SAME -> b.curAmount.compareTo(a.curAmount)
                }
            }
        }

        val netDiff = curTotalComparable - prevTotalComparable
        val netPct = if (prevTotalComparable > 0) (netDiff / prevTotalComparable) * 100.0 else 0.0

        return VariationReport(
            prevLabel = "${SHORT_MONTHS_PT[prevMonth]}/${prevYear.toString().takeLast(2)}",
            curLabel = "${SHORT_MONTHS_PT[monthZeroBased]}/${year.toString().takeLast(2)}",
            items = items,
            increasesCount = incCount,
            decreasesCount = decCount,
            sameCount = sameCount,
            prevTotalComparable = prevTotalComparable,
            curTotalComparable = curTotalComparable,
            netDiff = netDiff,
            netPct = netPct
        )
    }

    fun generateBudgetStatus(
        budgets: List<Budget>,
        transactions: List<Transaction>,
        year: Int,
        monthZeroBased: Int
    ): List<BudgetStatus> {
        val spending = mutableMapOf<String, Double>()
        for (t in transactions) {
            if (normalizeTransactionType(t.type) != "expense") continue
            if (!isTransactionInMonth(t, year, monthZeroBased)) continue
            val cat = t.category.ifBlank { "Outros" }
            spending[cat] = (spending[cat] ?: 0.0) + t.amount
        }

        return budgets.map { b ->
            val spent = spending[b.category] ?: 0.0
            val pct = when {
                b.amount > 0.0 -> (spent / b.amount) * 100.0
                spent > 0.0 -> 100.0
                else -> 0.0
            }
            val health = when {
                pct >= 100.0 -> BudgetHealth.DANGER
                pct >= 80.0 -> BudgetHealth.WARNING
                else -> BudgetHealth.OK
            }
            BudgetStatus(
                budget = b,
                spent = spent,
                percentage = pct,
                health = health
            )
        }.sortedByDescending { it.percentage }
    }

    fun buildMonthlyCashFlowHistory(
        transactions: List<Transaction>,
        refYear: Int,
        refMonthZeroBased: Int,
        monthsCount: Int = 6
    ): List<MonthlyBarPoint> {
        val refYm = YearMonth.of(refYear, refMonthZeroBased + 1)
        return ((monthsCount - 1) downTo 0).map { offset ->
            val ym = refYm.minusMonths(offset.toLong())
            val y = ym.year
            val m = ym.monthValue - 1
            val inMonth = transactions.filter { isTransactionInMonth(it, y, m) }
            val inc = inMonth.filter { normalizeTransactionType(it.type) == "income" }.sumOf { it.amount }
            val exp = inMonth.filter { normalizeTransactionType(it.type) == "expense" }.sumOf { it.amount }
            MonthlyBarPoint(
                label = "${SHORT_MONTHS_PT[m]}/${y.toString().takeLast(2)}",
                income = inc,
                expense = exp
            )
        }
    }

    fun buildCategoryBreakdown(
        transactions: List<Transaction>,
        year: Int,
        monthZeroBased: Int
    ): List<CategorySlice> {
        val expenses = transactions.filter {
            normalizeTransactionType(it.type) == "expense" && isTransactionInMonth(it, year, monthZeroBased)
        }
        val total = expenses.sumOf { it.amount }
        if (total <= 0.0) return emptyList()

        return expenses
            .groupBy { it.category.ifBlank { "Outros" } }
            .map { (cat, list) ->
                val sum = list.sumOf { it.amount }
                CategorySlice(
                    category = cat,
                    amount = sum,
                    percentage = (sum / total) * 100.0
                )
            }
            .sortedByDescending { it.amount }
    }

    fun projectCashFlow(
        transactions: List<Transaction>,
        year: Int,
        monthZeroBased: Int,
        monthsAhead: Int = 3,
        currentBankBalance: Double = 0.0
    ): CashFlowProjection {
        val refYm = YearMonth.of(year, monthZeroBased + 1)

        val activeMonthTotals = mutableListOf<Pair<Double, Double>>()
        for (i in 1..3) {
            val ym = refYm.minusMonths(i.toLong())
            val inM = transactions.filter { isTransactionInMonth(it, ym.year, ym.monthValue - 1) }
            if (inM.isNotEmpty()) {
                val inc = inM.filter { normalizeTransactionType(it.type) == "income" }.sumOf { it.amount }
                val exp = inM.filter { normalizeTransactionType(it.type) == "expense" }.sumOf { it.amount }
                activeMonthTotals.add(inc to exp)
            }
        }

        if (activeMonthTotals.isEmpty()) {
            val curTx = transactions.filter { isTransactionInMonth(it, year, monthZeroBased) }
            if (curTx.isNotEmpty()) {
                val inc = curTx.filter { normalizeTransactionType(it.type) == "income" }.sumOf { it.amount }
                val exp = curTx.filter { normalizeTransactionType(it.type) == "expense" }.sumOf { it.amount }
                activeMonthTotals.add(inc to exp)
            }
        }

        val avgInc = if (activeMonthTotals.isNotEmpty()) {
            activeMonthTotals.sumOf { it.first } / activeMonthTotals.size
        } else 0.0
        val avgExp = if (activeMonthTotals.isNotEmpty()) {
            activeMonthTotals.sumOf { it.second } / activeMonthTotals.size
        } else 0.0

        val refEndKey = "%04d-%02d-31".format(year, monthZeroBased + 1)
        val txUpToRef = transactions.filter { it.date.isNotBlank() && it.date.take(10) <= refEndKey }
        val historicalBalance =
            txUpToRef.filter { normalizeTransactionType(it.type) == "income" }.sumOf { it.amount } -
                txUpToRef.filter { normalizeTransactionType(it.type) == "expense" }.sumOf { it.amount }

        val hasRealBank = currentBankBalance.isFinite() && currentBankBalance > 0.0
        var balance = if (hasRealBank) currentBankBalance else historicalBalance

        val recurringTemplates = transactions.filter { !it.recurrence.isNullOrBlank() && it.parentId.isNullOrBlank() }

        val labels = mutableListOf<String>()
        val values = mutableListOf<Double>()

        for (i in 1..monthsAhead) {
            val futureYm = refYm.plusMonths(i.toLong())
            val fy = futureYm.year
            val fm = futureYm.monthValue - 1
            labels.add("${SHORT_MONTHS_PT[fm]}/${fy.toString().takeLast(2)}")

            val existingFuture = transactions.filter { isTransactionInMonth(it, fy, fm) }
            val existingKeys = existingFuture
                .filter { !it.parentId.isNullOrBlank() }
                .map { "${it.parentId}:${it.date.take(10)}" }
                .toSet()

            var scheduledInc = existingFuture.filter { normalizeTransactionType(it.type) == "income" }.sumOf { it.amount }
            var scheduledExp = existingFuture.filter { normalizeTransactionType(it.type) == "expense" }.sumOf { it.amount }

            for (tpl in recurringTemplates) {
                val occs = generateOccurrencesForMonth(tpl, fy, fm)
                for (occ in occs) {
                    if (existingKeys.contains("${tpl.id}:${occ.date}")) continue
                    if (normalizeTransactionType(tpl.type) == "income") {
                        scheduledInc += tpl.amount
                    } else {
                        scheduledExp += tpl.amount
                    }
                }
            }

            val projectedInc = max(scheduledInc, avgInc)
            val projectedExp = max(scheduledExp, avgExp)
            balance += projectedInc - projectedExp
            values.add((balance * 100.0).roundToInt() / 100.0)
        }

        return CashFlowProjection(
            labels = labels,
            values = values,
            avgIncome = avgInc,
            avgExpense = avgExp,
            usedRealAccounts = hasRealBank
        )
    }

    // =========================================================
    // LIMITE ATÉ O PAGAMENTO (Idêntico a calculatePaydayAllowance)
    // =========================================================

    private fun formatShortDayMonth(date: LocalDate): String =
        "%02d/%02d".format(date.dayOfMonth, date.monthValue)

    fun calculatePaydayAllowance(
        totalBankBalance: Double,
        pendingExpenses: Double,
        payday: Int = 5,
        useAfterPending: Boolean = false,
        referenceDate: LocalDate = LocalDate.now()
    ): PaydayAllowanceInfo {
        val safePayday = payday.coerceIn(1, 28)
        val today = referenceDate

        val nextPayday: LocalDate
        val prevPayday: LocalDate
        if (today.dayOfMonth < safePayday) {
            nextPayday = LocalDate.of(today.year, today.monthValue, safePayday)
            val prevMonth = today.minusMonths(1)
            prevPayday = LocalDate.of(prevMonth.year, prevMonth.monthValue, safePayday)
        } else {
            val nextMonth = today.plusMonths(1)
            nextPayday = LocalDate.of(nextMonth.year, nextMonth.monthValue, safePayday)
            prevPayday = LocalDate.of(today.year, today.monthValue, safePayday)
        }

        val daysUntilPayday = max(1, ChronoUnit.DAYS.between(today, nextPayday).toInt())
        val cycleTotalDays = max(1, ChronoUnit.DAYS.between(prevPayday, nextPayday).toInt())
        val cycleElapsedDays = (cycleTotalDays - daysUntilPayday).coerceIn(0, cycleTotalDays)
        val cycleElapsedPct = ((cycleElapsedDays.toDouble() / cycleTotalDays.toDouble()) * 100.0).roundToInt()

        val pending = max(0.0, pendingExpenses)
        val baseAmount = if (useAfterPending) totalBankBalance - pending else totalBankBalance
        val safeBase = max(0.0, baseAmount)
        val isDeficit = baseAmount < 0.0

        val dailyAllowance = safeBase / daysUntilPayday
        val weeklyAllowance = if (daysUntilPayday <= 7) safeBase else dailyAllowance * 7.0
        val weeksRemaining = daysUntilPayday.toDouble() / 7.0

        val slices = mutableListOf<WeeklySlice>()
        var offset = 0
        var sliceIdx = 1
        while (offset < daysUntilPayday) {
            val chunkDays = min(7, daysUntilPayday - offset)
            val start = today.plusDays(offset.toLong())
            val end = today.plusDays((offset + chunkDays - 1).toLong())
            val amount = (safeBase / daysUntilPayday) * chunkDays

            val label = when {
                chunkDays == 7 -> "Semana $sliceIdx"
                sliceIdx == 1 -> "Período atual"
                else -> "Reta final"
            }
            val rangeLabel = if (chunkDays == 1) {
                formatShortDayMonth(start)
            } else {
                "${formatShortDayMonth(start)} a ${formatShortDayMonth(end)}"
            }

            slices.add(
                WeeklySlice(
                    index = sliceIdx,
                    label = label,
                    rangeLabel = rangeLabel,
                    days = chunkDays,
                    amount = amount
                )
            )
            offset += chunkDays
            sliceIdx++
        }

        return PaydayAllowanceInfo(
            payday = safePayday,
            nextPaydayShort = formatShortDayMonth(nextPayday),
            nextPaydayFull = formatDateBR(formatDateISO(nextPayday)),
            prevPaydayShort = formatShortDayMonth(prevPayday),
            daysUntilPayday = daysUntilPayday,
            cycleTotalDays = cycleTotalDays,
            cycleElapsedPct = cycleElapsedPct,
            baseAmount = baseAmount,
            safeBase = safeBase,
            isDeficit = isDeficit,
            dailyAllowance = dailyAllowance,
            weeklyAllowance = weeklyAllowance,
            weeksRemaining = weeksRemaining,
            weeklySlices = slices
        )
    }

    val ESSENTIAL_EXPENSE_CATEGORIES = setOf("Moradia", "Alimentação", "Transporte")

    fun calculateMonthlyControlHealth(
        transactions: List<Transaction>,
        accounts: List<BankAccount>,
        year: Int,
        monthZeroBased: Int,
        payday: Int = 5,
        referenceDate: LocalDate = LocalDate.now()
    ): MonthlyControlHealth {
        val totalBankBalance = accounts.sumOf { it.balance }
        val safePayday = payday.coerceIn(1, 28)
        val nextPayday = if (referenceDate.dayOfMonth < safePayday) {
            LocalDate.of(referenceDate.year, referenceDate.monthValue, safePayday)
        } else {
            val nextMonth = referenceDate.plusMonths(1)
            LocalDate.of(nextMonth.year, nextMonth.monthValue, safePayday)
        }

        val pendingBills = transactions.asSequence()
            .filter {
                isTransactionInMonth(it, year, monthZeroBased) &&
                    normalizeTransactionType(it.type) == "expense" &&
                    normalizeStatus(it.paidStatus) == "pending"
            }
            .map { tx ->
                val due = parseIsoDate(tx.dueDate) ?: parseIsoDate(tx.date) ?: referenceDate
                due to ControlPendingBill(
                    transaction = tx,
                    dueDateIso = formatDateISO(due),
                    dueDateShort = formatShortDayMonth(due),
                    isOverdue = due.isBefore(referenceDate),
                    isBeforeNextPayday = !due.isAfter(nextPayday)
                )
            }
            .sortedWith(
                compareBy<Pair<LocalDate, ControlPendingBill>> { it.first }
                    .thenByDescending { it.second.transaction.amount }
            )
            .map { it.second }
            .toList()

        val pendingExpensesTotal = pendingBills.sumOf { it.transaction.amount }
        val pendingBeforePaydayTotal = pendingBills
            .filter { it.isBeforeNextPayday }
            .sumOf { it.transaction.amount }
        val freeBalance = totalBankBalance - pendingExpensesTotal
        val commitmentPercent = when {
            pendingExpensesTotal <= 0.0 -> 0
            totalBankBalance <= 0.0 -> 100
            else -> ((pendingExpensesTotal / totalBankBalance) * 100.0).roundToInt().coerceAtLeast(0)
        }

        val refYm = YearMonth.of(year, monthZeroBased + 1)
        val totalMonthlyExpenses = mutableListOf<Double>()
        val essentialMonthlyTotals = mutableListOf<Double>()
        for (offset in 0..2) {
            val ym = refYm.minusMonths(offset.toLong())
            val monthExpenses = transactions.filter {
                normalizeTransactionType(it.type) == "expense" &&
                    isTransactionInMonth(it, ym.year, ym.monthValue - 1)
            }
            val totalExp = monthExpenses.sumOf { it.amount }
            if (totalExp > 0.0) {
                totalMonthlyExpenses.add(totalExp)
                val essExp = monthExpenses
                    .filter { it.category.trim() in ESSENTIAL_EXPENSE_CATEGORIES }
                    .sumOf { it.amount }
                essentialMonthlyTotals.add(essExp)
            }
        }

        val hasEssential = essentialMonthlyTotals.any { it > 0.0 }
        val (avgMonthlyEssentialExpense, usedEssentialCategoriesOnly) = when {
            hasEssential -> essentialMonthlyTotals.average() to true
            totalMonthlyExpenses.isNotEmpty() -> totalMonthlyExpenses.average() to false
            else -> 0.0 to true
        }
        val runwayMonths = if (avgMonthlyEssentialExpense > 0.0) {
            max(0.0, totalBankBalance) / avgMonthlyEssentialExpense
        } else {
            null
        }

        val positiveTotal = accounts.sumOf { max(0.0, it.balance) }
        val accountShares = accounts.map { acc ->
            val pct = if (positiveTotal > 0.0) {
                ((max(0.0, acc.balance) / positiveTotal) * 100.0).roundToInt()
            } else {
                0
            }
            AccountLiquidityShare(account = acc, sharePercent = pct)
        }

        return MonthlyControlHealth(
            totalBankBalance = totalBankBalance,
            pendingExpensesTotal = pendingExpensesTotal,
            pendingBeforePaydayTotal = pendingBeforePaydayTotal,
            freeBalance = freeBalance,
            commitmentPercent = commitmentPercent,
            avgMonthlyEssentialExpense = avgMonthlyEssentialExpense,
            runwayMonths = runwayMonths,
            usedEssentialCategoriesOnly = usedEssentialCategoriesOnly,
            accountShares = accountShares,
            pendingBills = pendingBills
        )
    }

    // =========================================================
    // EXPORTAÇÃO CSV (Idêntico a export.js com proteção anti-formula)
    // =========================================================

    fun escapeCSV(value: String?): String {
        var s = value.orEmpty()
        val startsFormula = Regex("^[=+@\\t\\r]").containsMatchIn(s)
        val unsafeMinus = s.startsWith("-") && !Regex("^-\\d+([.,]\\d+)?$").matches(s)
        if (startsFormula || unsafeMinus) {
            s = "'$s"
        }
        return if (Regex("[\",\\n\\r;]").containsMatchIn(s)) {
            "\"${s.replace("\"", "\"\"")}\""
        } else {
            s
        }
    }

    fun buildTransactionsCSV(transactions: List<Transaction>): String {
        val header = listOf("Data", "Vencimento", "Descrição", "Categoria", "Tipo", "Status", "Valor")
        val rows = transactions.map { t ->
            val isIncome = normalizeTransactionType(t.type) == "income"
            val status = if (normalizeStatus(t.paidStatus) == "paid") "Pago" else "Pendente"
            val valStr = String.format(Locale.US, "%.2f", t.amount).replace('.', ',')
            listOf(
                t.date,
                t.dueDate.orEmpty(),
                t.description,
                t.category,
                if (isIncome) "Receita" else "Despesa",
                status,
                valStr
            )
        }
        return (listOf(header) + rows)
            .joinToString("\r\n") { row -> row.joinToString(";") { escapeCSV(it) } }
    }

    fun buildNotesCSV(notes: List<Note>): String {
        val header = listOf("Criada em", "Conteúdo")
        val rows = notes.map { n ->
            listOf(
                formatTimestampBR(n.createdAt),
                n.content
            )
        }
        return (listOf(header) + rows)
            .joinToString("\r\n") { row -> row.joinToString(";") { escapeCSV(it) } }
    }

    // =========================================================
    // MODO PRIVACIDADE, PARCELAMENTO E PARSER DE COMPROVANTE PIX
    // =========================================================

    const val MASKED_MONEY = "R$ •••••"

    fun formatMaskedCurrency(value: Double, hideValues: Boolean, signed: Boolean = false): String {
        if (hideValues) return MASKED_MONEY
        return if (signed) formatSignedCurrency(value) else formatCurrency(value)
    }

    /**
     * Gera parcelas mensais (2x até 24x) preservando o dia com segurança nos meses seguintes
     * e ajustando eventual diferença de centavos na primeira parcela quando [amountIsTotal] = true.
     */
    fun buildInstallmentTransactions(
        base: TransactionInput,
        installmentsCount: Int,
        amountIsTotal: Boolean
    ): List<TransactionInput> {
        val count = installmentsCount.coerceIn(1, 24)
        if (count <= 1) return listOf(base)

        val baseDate = parseIsoDate(base.date) ?: LocalDate.now()
        val baseDue = parseIsoDate(base.dueDate) ?: baseDate

        val totalCents = (base.amount * 100.0).roundToInt()
        val eachCents = if (amountIsTotal) totalCents / count else totalCents
        val firstCents = if (amountIsTotal) totalCents - (eachCents * (count - 1)) else totalCents

        val cleanBaseDesc = base.description.trim()

        return (0 until count).map { idx ->
            val targetDateYm = YearMonth.from(baseDate).plusMonths(idx.toLong())
            val dDay = clampDayToMonth(targetDateYm.year, targetDateYm.monthValue - 1, baseDate.dayOfMonth)
            val occDate = "%04d-%02d-%02d".format(targetDateYm.year, targetDateYm.monthValue, dDay)

            val targetDueYm = YearMonth.from(baseDue).plusMonths(idx.toLong())
            val dueDay = clampDayToMonth(targetDueYm.year, targetDueYm.monthValue - 1, baseDue.dayOfMonth)
            val occDue = "%04d-%02d-%02d".format(targetDueYm.year, targetDueYm.monthValue, dueDay)

            val parcelAmount = (if (idx == 0) firstCents else eachCents) / 100.0
            val status = if (idx == 0) base.paidStatus else "pending"

            base.copy(
                description = "$cleanBaseDesc (${idx + 1}/$count)",
                amount = parcelAmount,
                date = occDate,
                dueDate = occDue,
                paidStatus = status,
                recurrence = null,
                recurrenceEnd = null
            )
        }
    }

    /**
     * Extrai valor, tipo, data e descrição de textos de comprovantes Pix / TED / Cartão compartilhados.
     */
    fun parseSharedReceiptText(rawText: String, today: LocalDate = LocalDate.now()): SharedTransactionDraft {
        val text = rawText.trim()
        if (text.isEmpty()) {
            return SharedTransactionDraft(date = formatDateISO(today))
        }

        val lower = text.lowercase(LOCALE_PT_BR)
        val isIncome = lower.contains("você recebeu") ||
            lower.contains("pix recebido") ||
            lower.contains("transferência recebida") ||
            lower.contains("valor recebido")

        val currencyMatch = Regex("""R\$\s*([\d.]+,\d{2}|\d+(?:[.,]\d{1,2})?)""", RegexOption.IGNORE_CASE)
            .find(text)
            ?: Regex("""(?:valor|total|quantia)[:\s]*R?\$?\s*([\d.]+,\d{2}|\d+(?:[.,]\d{1,2})?)""", RegexOption.IGNORE_CASE)
                .find(text)
        val parsedAmount = currencyMatch?.groupValues?.getOrNull(1)
            ?.let { parseAmount(it) }
            ?.takeIf { it > 0.0 }

        val dateMatch = Regex("""(\d{2})/(\d{2})/(\d{4})""").find(text)
        val parsedDate = if (dateMatch != null) {
            val (dd, mm, yyyy) = dateMatch.destructured
            val candidate = "$yyyy-$mm-$dd"
            if (parseIsoDate(candidate) != null) candidate else formatDateISO(today)
        } else {
            formatDateISO(today)
        }

        val recipientRegexes = listOf(
            Regex("""(?:para|destinat[áa]rio|favorecido|recebedor|estabelecimento|pagador)[:\s]+([^\n\r]{3,48})""", RegexOption.IGNORE_CASE),
            Regex("""(?:enviado para|pagamento para|transferência para)\s+([^\n\r]{3,48})""", RegexOption.IGNORE_CASE)
        )
        var description = ""
        for (rx in recipientRegexes) {
            val m = rx.find(text)
            if (m != null) {
                val candidate = m.groupValues[1].trim().trim('-', '.', ':')
                if (candidate.isNotBlank()) {
                    description = "Pix — $candidate"
                    break
                }
            }
        }
        if (description.isBlank()) {
            val firstCleanLine = text.lineSequence()
                .map { it.trim() }
                .firstOrNull { line ->
                    line.length in 3..46 &&
                        !line.contains("comprovante", ignoreCase = true) &&
                        !line.startsWith("R$", ignoreCase = true)
                }
            description = firstCleanLine ?: if (isIncome) "Pix Recebido" else "Pagamento Pix"
        }

        return SharedTransactionDraft(
            description = description.take(60),
            amount = parsedAmount,
            type = if (isIncome) "income" else "expense",
            date = parsedDate
        )
    }

    fun computeWidgetSnapshot(
        transactions: List<Transaction>,
        accounts: List<BankAccount>,
        paydayDay: Int,
        paydayMode: PaydayMode,
        privacyMode: Boolean,
        today: LocalDate = LocalDate.now()
    ): WidgetSnapshot {
        val curY = today.year
        val curM0 = today.monthValue - 1

        val monthTxs = transactions.filter { isTransactionInMonth(it, curY, curM0) }
        val monthIncome = monthTxs
            .filter { normalizeTransactionType(it.type) == "income" }
            .sumOf { it.amount }
        val monthExpense = monthTxs
            .filter { normalizeTransactionType(it.type) == "expense" }
            .sumOf { it.amount }
        val monthBalance = monthIncome - monthExpense

        val pendingMonthTxs = monthTxs.filter {
            normalizeTransactionType(it.type) == "expense" &&
                normalizeStatus(it.paidStatus) == "pending"
        }
        val pendingMonth = pendingMonthTxs.sumOf { it.amount }
        val pendingMonthCount = pendingMonthTxs.size

        val bankTotal = accounts.sumOf { it.balance }
        val freeBalance = bankTotal - pendingMonth
        val commitmentPercent = when {
            pendingMonth <= 0.0 -> 0
            bankTotal <= 0.0 -> 100
            else -> ((pendingMonth / bankTotal) * 100.0).roundToInt().coerceAtLeast(0)
        }

        val allowance = calculatePaydayAllowance(
            totalBankBalance = bankTotal,
            pendingExpenses = pendingMonth,
            payday = paydayDay,
            useAfterPending = paydayMode == PaydayMode.AFTER_PENDING,
            referenceDate = today
        )

        val sparklinePoints = buildMonthlyCashFlowHistory(transactions, curY, curM0, 6)
            .map { it.income - it.expense }

        val unpaidExpenses = transactions.filter {
            normalizeTransactionType(it.type) == "expense" &&
                normalizeStatus(it.paidStatus) != "paid"
        }

        val withDates = unpaidExpenses.mapNotNull { tx ->
            val due = parseIsoDate(tx.dueDate) ?: parseIsoDate(tx.date) ?: return@mapNotNull null
            tx to due
        }.sortedBy { it.second }

        val overdue = withDates.firstOrNull { it.second.isBefore(today) }
        val dueToday = withDates.firstOrNull { it.second == today }
        val dueTomorrow = withDates.firstOrNull { it.second == today.plusDays(1) }
        val upcoming = withDates.firstOrNull { it.second.isAfter(today.plusDays(1)) }

        var nextDuePrefix = ""
        var nextDueAmount: Double? = null
        val (nextDueText, hasAlert) = when {
            overdue != null -> {
                nextDuePrefix = "Em atraso: ${overdue.first.description}"
                nextDueAmount = overdue.first.amount
                "$nextDuePrefix • ${formatMaskedCurrency(overdue.first.amount, privacyMode)}" to true
            }
            dueToday != null -> {
                nextDuePrefix = "Vence hoje: ${dueToday.first.description}"
                nextDueAmount = dueToday.first.amount
                "$nextDuePrefix • ${formatMaskedCurrency(dueToday.first.amount, privacyMode)}" to true
            }
            dueTomorrow != null -> {
                val dm = "%02d/%02d".format(dueTomorrow.second.dayOfMonth, dueTomorrow.second.monthValue)
                nextDuePrefix = "Amanhã ($dm): ${dueTomorrow.first.description}"
                nextDueAmount = dueTomorrow.first.amount
                "$nextDuePrefix • ${formatMaskedCurrency(dueTomorrow.first.amount, privacyMode)}" to true
            }
            upcoming != null -> {
                val dm = "%02d/%02d".format(upcoming.second.dayOfMonth, upcoming.second.monthValue)
                nextDuePrefix = "Próx. ($dm): ${upcoming.first.description}"
                nextDueAmount = upcoming.first.amount
                "$nextDuePrefix • ${formatMaskedCurrency(upcoming.first.amount, privacyMode)}" to false
            }
            else -> "✓ Nenhuma conta pendente próxima" to false
        }

        val upcomingDueItems = withDates.take(3).map { (tx, due) ->
            WidgetDueItem(
                dateLabel = "%02d/%02d".format(due.dayOfMonth, due.monthValue),
                description = tx.description.ifBlank { tx.category },
                amount = tx.amount,
                isOverdue = due.isBefore(today),
                isUrgent = !due.isAfter(today.plusDays(1))
            )
        }

        return WidgetSnapshot(
            monthBalance = monthBalance,
            monthIncome = monthIncome,
            monthExpense = monthExpense,
            bankTotal = bankTotal,
            freeBalance = freeBalance,
            pendingMonthTotal = pendingMonth,
            pendingMonthCount = pendingMonthCount,
            commitmentPercent = commitmentPercent,
            daysUntilPayday = allowance.daysUntilPayday,
            dailyAllowance = allowance.dailyAllowance,
            nextDueText = nextDueText,
            nextDuePrefix = nextDuePrefix,
            nextDueAmount = nextDueAmount,
            hasAlert = hasAlert,
            privacyMode = privacyMode,
            sparklinePoints = sparklinePoints,
            upcomingDueItems = upcomingDueItems
        )
    }

    /**
     * Coleta despesas pendentes vencidas, vencendo hoje, amanhã ou nos próximos [upcomingWindowDays] dias
     * para exibição na Central de Notificações.
     */
    fun collectDueAlerts(
        transactions: List<Transaction>,
        today: LocalDate = LocalDate.now(),
        upcomingWindowDays: Long = 7L
    ): List<DueAlertItem> {
        val horizon = today.plusDays(upcomingWindowDays.coerceAtLeast(1L))
        return transactions
            .asSequence()
            .filter {
                normalizeTransactionType(it.type) == "expense" &&
                    normalizeStatus(it.paidStatus) != "paid"
            }
            .mapNotNull { tx ->
                val due = parseIsoDate(tx.dueDate) ?: parseIsoDate(tx.date) ?: return@mapNotNull null
                if (due.isAfter(horizon)) return@mapNotNull null
                val diff = ChronoUnit.DAYS.between(today, due)
                val (urgency, label) = when {
                    diff < 0L -> {
                        val daysLate = -diff
                        DueAlertUrgency.OVERDUE to if (daysLate == 1L) "Venceu ontem" else "Vencida há ${daysLate}d"
                    }
                    diff == 0L -> DueAlertUrgency.TODAY to "Vence hoje"
                    diff == 1L -> DueAlertUrgency.TOMORROW to "Vence amanhã"
                    else -> {
                        val dm = "%02d/%02d".format(due.dayOfMonth, due.monthValue)
                        DueAlertUrgency.UPCOMING to "Em ${diff}d ($dm)"
                    }
                }
                Triple(due, tx.amount, DueAlertItem(
                    transaction = tx,
                    dueDateIso = formatDateISO(due),
                    urgency = urgency,
                    badgeLabel = label
                ))
            }
            .sortedWith(compareBy<Triple<LocalDate, Double, DueAlertItem>> { it.first }.thenByDescending { it.second })
            .map { it.third }
            .toList()
    }
}


