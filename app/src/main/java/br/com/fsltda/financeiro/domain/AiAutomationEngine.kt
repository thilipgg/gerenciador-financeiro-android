package br.com.fsltda.financeiro.domain

import br.com.fsltda.financeiro.model.AiFinanceDraftItem
import br.com.fsltda.financeiro.model.AiFinanceParseResult
import br.com.fsltda.financeiro.model.AiShoppingDraftItem
import br.com.fsltda.financeiro.model.Transaction
import br.com.fsltda.financeiro.model.TransactionInput
import br.com.fsltda.financeiro.shopping.domain.ShoppingEngine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.text.Normalizer
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

/**
 * Regras puras (sem android.*) para automações inteligentes #2 (Fatura/Extrato) e
 * #6 (Fala / Texto Livre) tanto em Compras quanto em Finanças.
 */
object AiAutomationEngine {

    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val VALID_SHOPPING_UNITS = setOf("kg", "g", "L", "ml", "m", "cm", "un")

    private val FINANCE_NOISE_TOKENS = setOf(
        "de", "da", "do", "das", "dos", "no", "na", "nos", "nas", "em",
        "para", "por", "com", "pag", "ifd", "amz", "mp", "pix", "ted",
        "compra", "cartao", "trip", "loja", "ltda", "sa"
    )

    fun stripAccents(value: String): String {
        val norm = Normalizer.normalize(value, Normalizer.Form.NFD)
        return Regex("\\p{InCombiningDiacriticalMarks}+").replace(norm, "")
    }

    /**
     * Decide no Compras se a entrada única (voz ou barra rápida) deve ir para
     * o parser rápido local (R$ 0, instantâneo) ou para interpretação em lote com IA.
     */
    fun shouldRouteShoppingInputToAi(raw: String): Boolean {
        val text = raw.trim()
        if (text.isBlank()) return false
        if (text.contains('\n') || text.contains('\r') || text.contains(';')) return true

        val withoutDecimalComma = text.replace(Regex("""\d,\d"""), " ")
        if (withoutDecimalComma.contains(',')) return true

        if (Regex("""(^|\s)(?:[-•*]|\d+\))\s+\S""").containsMatchIn(text)) return true

        val strippedSpokenMoney = text
            .replace(Regex("""\b\d+\s+rea(?:l|is)\s+e\s+\d{1,2}\b""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\b\d+\s+e\s+\d{1,2}\b"""), " ")
            .replace(
                Regex(
                    """\b(?:um|uma|\d+)\s+(?:quilo|quilos|kilo|kilos|kg|litro|litros|l|metro|metros|m)?\s*e\s+mei[oa]\b""",
                    RegexOption.IGNORE_CASE
                ),
                " "
            )

        if (Regex("""\s+(?:e|mais)\s+""", RegexOption.IGNORE_CASE).containsMatchIn(strippedSpokenMoney)) {
            return true
        }

        val words = text.split(Regex("""\s+""")).filter { it.isNotBlank() }
        val normalizedStart = stripAccents(text).lowercase(Locale.ROOT)
        val hasIntentPrefix = Regex(
            """^(?:traz|trazer|compra|comprar|pega|pegar|preciso\s+de|precisamos\s+de|adiciona|adicionar|coloca|colocar|bota|lista)\b"""
        ).containsMatchIn(normalizedStart)
        if (hasIntentPrefix && words.size >= 4) return true

        return words.size >= 9
    }

    /**
     * Fallback offline / Demo para quebrar texto livre ou lista do WhatsApp em múltiplos itens
     * usando o parser rápido local.
     */
    fun fallbackSplitShoppingText(raw: String): List<AiShoppingDraftItem> {
        val cleaned = raw.trim()
            .replace(Regex("""(?im)^(?:traz|trazer|compra|comprar|pega|pegar|precis(?:o|amos)\s+de|adicion(?:a|ar)|coloc(?:a|ar)|lista(?:\s+de\s+compras)?)\s*:?\s+"""), "")

        val protectedDecimals = cleaned.replace(Regex("""(\d),(\d)"""), "$1__DEC__$2")
        val protectedCurrencyE = protectedDecimals
            .replace(Regex("""(\d+\s+rea(?:l|is))\s+e\s+(\d{1,2}\b)""", RegexOption.IGNORE_CASE), "$1__EUR__$2")
            .replace(Regex("""\b(\d+)\s+e\s+(\d{1,2})\b"""), "$1__EUR__$2")
            .replace(Regex("""\b(um|uma|\d+)(\s+(?:quilo|kilo|kg|litro|l|metro|m))?\s+e\s+(mei[oa])\b""", RegexOption.IGNORE_CASE), "$1$2__EUR__$3")

        val segments = protectedCurrencyE
            .split(Regex("""[\n\r;]+|\s*,\s*|\s+(?:e|mais)\s+""", RegexOption.IGNORE_CASE))
            .map { seg ->
                seg.replace("__DEC__", ",")
                    .replace("__EUR__", " e ")
                    .replace(Regex("""^\s*(?:[-•*]|\d+[.)])\s*"""), "")
                    .trim()
            }
            .filter { it.length >= 2 }

        return segments.mapNotNull { seg ->
            val parsed = ShoppingEngine.parseQuickItemInput(seg)
            if (parsed.name.isBlank()) return@mapNotNull null
            AiShoppingDraftItem(
                name = parsed.name,
                category = parsed.category,
                quantity = parsed.quantity,
                unit = normalizeShoppingUnit(parsed.unit),
                unitPrice = parsed.unitPrice,
                priceMode = parsed.priceMode.storageValue,
                packageSize = parsed.packageSize,
                packageUnit = parsed.packageUnit?.let(::normalizeShoppingUnit),
                selected = true
            )
        }
    }

    fun parseShoppingAiResponse(responseJson: String): List<AiShoppingDraftItem> {
        val root = runCatching { jsonParser.parseToJsonElement(responseJson) as? JsonObject }.getOrNull()
            ?: return emptyList()
        val arr = root["items"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (name.isBlank()) return@mapNotNull null
            val rawCat = obj["category"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val cat = if (rawCat in ShoppingEngine.AISLE_CATEGORIES) rawCat else ShoppingEngine.inferCategory(name)
            val unit = normalizeShoppingUnit(obj["unit"]?.jsonPrimitive?.contentOrNull)
            val qty = obj["quantity"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0.0 } ?: 1.0
            val unitPrice = ShoppingEngine.roundMoney(
                obj["unit_price"]?.jsonPrimitive?.doubleOrNull?.coerceAtLeast(0.0) ?: 0.0
            )
            val priceMode = if (obj["price_mode"]?.jsonPrimitive?.contentOrNull == "total") "total" else "per_unit"
            val pkgSize = obj["package_size"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0.0 }
            val pkgUnit = if (pkgSize != null) {
                obj["package_unit"]?.jsonPrimitive?.contentOrNull?.let(::normalizeShoppingUnit) ?: unit
            } else null

            AiShoppingDraftItem(
                name = name,
                category = cat,
                quantity = Math.round(qty * 1000.0) / 1000.0,
                unit = unit,
                unitPrice = unitPrice,
                priceMode = priceMode,
                packageSize = pkgSize,
                packageUnit = pkgUnit,
                selected = true
            )
        }
    }

    fun normalizeShoppingUnit(raw: String?): String {
        val low = stripAccents(raw.orEmpty()).trim().lowercase(Locale.ROOT)
        return when {
            low == "kg" || low.startsWith("quilo") || low.startsWith("kilo") -> "kg"
            low == "g" || low == "gr" || low.startsWith("grama") -> "g"
            low == "l" || low == "lt" || low.startsWith("litro") -> "L"
            low == "ml" || low.startsWith("mililitro") -> "ml"
            low == "m" || low.startsWith("metro") -> "m"
            low == "cm" || low.startsWith("centimetro") -> "cm"
            low in VALID_SHOPPING_UNITS -> low
            else -> "un"
        }
    }

    fun parseFinanceAiResponse(
        responseJson: String,
        mode: String,
        existingTransactions: List<Transaction>,
        today: LocalDate = LocalDate.now()
    ): AiFinanceParseResult {
        val root = runCatching { jsonParser.parseToJsonElement(responseJson) as? JsonObject }.getOrNull()
            ?: return AiFinanceParseResult(mode = mode)
        val todayIso = FinanceEngine.formatDateISO(today)
        val statementDue = normalizeNullableIsoDate(root["statement_due_date"]?.jsonPrimitive?.contentOrNull)
        val issuerBank = root["issuer_bank"]?.jsonPrimitive?.contentOrNull?.trim()?.ifBlank { null }
        val statementTotal = root["statement_total"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0.0 }

        val rawArray = root["transactions"] as? JsonArray ?: JsonArray(emptyList())
        val items = rawArray.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val desc = obj["description"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val amount = roundMoney(obj["amount"]?.jsonPrimitive?.doubleOrNull ?: 0.0)
            if (desc.isBlank() || amount <= 0.0) return@mapNotNull null

            val type = FinanceEngine.normalizeTransactionType(obj["type"]?.jsonPrimitive?.contentOrNull)
            val cat = normalizeFinanceCategory(obj["category"]?.jsonPrimitive?.contentOrNull, type)
            val dateIso = normalizeIsoDate(obj["date"]?.jsonPrimitive?.contentOrNull, todayIso)
            val dueIso = normalizeNullableIsoDate(obj["due_date"]?.jsonPrimitive?.contentOrNull) ?: statementDue
            val paidStatus = FinanceEngine.normalizeStatus(
                obj["paid_status"]?.jsonPrimitive?.contentOrNull ?: if (mode == "statement_import") "pending" else "paid"
            )
            val instCount = if (mode == "statement_import") {
                1
            } else {
                (obj["installments_count"]?.jsonPrimitive?.intOrNull ?: 1).coerceIn(1, 24)
            }
            val amountIsTotal = obj["amount_is_total"]?.jsonPrimitive?.booleanOrNull ?: true
            val recurrence = if (mode == "statement_import") {
                null
            } else {
                obj["recurrence"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf {
                    it in setOf("daily", "weekly", "monthly", "yearly")
                }
            }
            val rawDesc = obj["raw_description"]?.jsonPrimitive?.contentOrNull?.trim()?.ifBlank { null }
            val instLabel = obj["installment_label"]?.jsonPrimitive?.contentOrNull?.trim()?.ifBlank { null }

            val base = AiFinanceDraftItem(
                description = desc,
                rawDescription = rawDesc,
                amount = amount,
                type = type,
                category = cat,
                date = dateIso,
                dueDate = dueIso,
                paidStatus = paidStatus,
                installmentsCount = instCount,
                amountIsTotal = amountIsTotal,
                recurrence = recurrence,
                installmentLabel = instLabel
            )
            val dup = detectDuplicateTransaction(base, existingTransactions)
            if (dup != null) {
                base.copy(
                    possibleDuplicate = true,
                    duplicateReason = "Já existe: ${dup.description} (${FinanceEngine.formatDateBR(dup.date)})",
                    selected = false
                )
            } else {
                base
            }
        }

        return AiFinanceParseResult(
            mode = mode,
            issuerBank = issuerBank,
            statementDueDate = statementDue,
            statementTotal = statementTotal,
            items = items,
            usedLocalFallback = false
        )
    }

    /**
     * Fallback offline / Demo para texto/fala livre de Finanças.
     */
    fun fallbackParseFinanceText(
        raw: String,
        existingTransactions: List<Transaction>,
        today: LocalDate = LocalDate.now()
    ): AiFinanceParseResult {
        val protectedCurrency = raw.trim()
            .replace(Regex("""(\d+\s+rea(?:l|is))\s+e\s+(\d{1,2}\b)""", RegexOption.IGNORE_CASE), "$1__EUR__$2")
            .replace(Regex("""\b(\d+)\s+e\s+(\d{1,2})\b"""), "$1__EUR__$2")

        val clauses = protectedCurrency
            .split(Regex("""[\n\r;]+|\s+(?:e(?=\s+(?:gastei|paguei|recebi|transferi|comprei|r\$|\d)))\s*""", RegexOption.IGNORE_CASE))
            .map { it.replace("__EUR__", " e ").trim() }
            .filter { it.length >= 3 }

        val items = clauses.mapNotNull { clause ->
            val low = stripAccents(clause).lowercase(Locale.ROOT)
            val isIncome = Regex("""\b(recebi|recebimento|salario|pagamento recebido|freela|venda|pix recebido|entrada)\b""").containsMatchIn(low)
            val type = if (isIncome) "income" else "expense"

            var installmentsCount = 1
            var amountIsTotal = true
            val instPerMatch = Regex("""(\d{1,2})\s*x\s*(?:de\s*)?(?:r\$\s*)?(\d+(?:[.,]\d{1,2})?)""", RegexOption.IGNORE_CASE).find(low)
            val instEmMatch = Regex("""(?:em\s+)?(\d{1,2})\s*x\b""", RegexOption.IGNORE_CASE).find(low)
            if (instPerMatch != null) {
                installmentsCount = (instPerMatch.groupValues[1].toIntOrNull() ?: 1).coerceIn(1, 24)
                amountIsTotal = false
            } else if (instEmMatch != null) {
                installmentsCount = (instEmMatch.groupValues[1].toIntOrNull() ?: 1).coerceIn(1, 24)
                amountIsTotal = true
            }

            // Remove dia / parcelas antes de procurar valor monetário
            val cleanForMoney = clause
                .replace(Regex("""\b(?:dia|venc(?:e|imento)?(?:\s+dia)?)\s+\d{1,2}(?:/\d{1,2}(?:/\d{2,4})?)?""", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("""\b(?:em\s+)?\d{1,2}\s*x(?:\s+de)?\b""", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("""(\d+)\s+rea(?:l|is)\s+e\s+(\d{1,2})\b""", RegexOption.IGNORE_CASE), "$1.$2")

            val moneyMatch = Regex("""(?:r\$\s*)?(\d{1,3}(?:\.\d{3})*(?:,\d{1,2})|\d+(?:[.,]\d{1,2})?)""", RegexOption.IGNORE_CASE)
                .find(cleanForMoney)
            val amount = roundMoney(moneyMatch?.groupValues?.get(1)?.let { FinanceEngine.parseAmount(it) } ?: 0.0)
            if (amount <= 0.0) return@mapNotNull null

            val baseDate = when {
                low.contains("ontem") -> today.minusDays(1)
                low.contains("amanha") -> today.plusDays(1)
                else -> today
            }
            var dueDate: String? = null
            val fullBrDate = Regex("""(\d{1,2})/(\d{1,2})(?:/(\d{2,4}))?""").find(low)
            val dueDayMatch = Regex("""(?:venc(?:e|endo|imento)?(?:\s+dia)?|para(?:\s+o)?\s+dia)\s+(\d{1,2})\b""").find(low)
            if (fullBrDate != null) {
                val d = fullBrDate.groupValues[1].toIntOrNull() ?: today.dayOfMonth
                val m = fullBrDate.groupValues[2].toIntOrNull() ?: today.monthValue
                val yRaw = fullBrDate.groupValues[3].toIntOrNull()
                val y = when {
                    yRaw == null -> today.year
                    yRaw < 100 -> 2000 + yRaw
                    else -> yRaw
                }
                val ym = YearMonth.of(y, m.coerceIn(1, 12))
                dueDate = "%04d-%02d-%02d".format(y, ym.monthValue, d.coerceIn(1, ym.lengthOfMonth()))
            } else if (dueDayMatch != null) {
                val dayNum = (dueDayMatch.groupValues[1].toIntOrNull() ?: today.dayOfMonth).coerceIn(1, 31)
                val targetYm = if (dayNum < today.dayOfMonth) YearMonth.from(today).plusMonths(1) else YearMonth.from(today)
                val clamped = dayNum.coerceIn(1, targetYm.lengthOfMonth())
                dueDate = "%04d-%02d-%02d".format(targetYm.year, targetYm.monthValue, clamped)
            }

            val isPending = dueDate != null ||
                low.contains("venc") || low.contains("pendente") || low.contains("boleto") ||
                low.contains("fatura") || low.contains("a pagar") || installmentsCount > 1

            val category = when {
                isIncome && low.contains("salario") -> "Salário"
                isIncome -> "Outros"
                Regex("""uber|99|gasolina|combustivel|onibus|metro|passagem|estacionamento|pedagio""").containsMatchIn(low) -> "Transporte"
                Regex("""aluguel|condominio|luz|energia|agua|internet|gas|iptu|reforma""").containsMatchIn(low) -> "Moradia"
                Regex("""mercado|supermercado|acougue|padaria|lanche|ifood|restaurante|cafe|almoco|jantar|pizza""").containsMatchIn(low) -> "Alimentação"
                Regex("""cinema|netflix|spotify|show|bar|viagem|lazer|jogo|academia""").containsMatchIn(low) -> "Lazer"
                else -> "Outros"
            }

            val bankTag = listOf("nubank" to "Nubank", "itau" to "Itaú", "inter" to "Inter", "bradesco" to "Bradesco", "mercado pago" to "Merc. Pago", "carteira" to "Carteira")
                .firstOrNull { low.contains(it.first) }?.second

            val descCandidate = clause
                .replace(Regex("""\b(?:gastei|paguei|recebi|comprei|lance|lancar)\b""", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("""r\$\s*\d+(?:[.,]\d{1,2})?""", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("""\b\d+\s*rea(?:l|is)(?:\s+e\s+\d{1,2})?\b""", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("""\b(?:venc(?:e|endo|imento)?|para(?:\s+o)?)\s+(?:dia\s+)?\d{1,2}(?:/\d{1,2})?\b""", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("""\b(?:em\s+)?\d{1,2}\s*x(?:\s+de\s*\d+(?:[.,]\d{1,2})?)?\b""", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("""\b\d+(?:[.,]\d{1,2})?\b"""), " ")
                .replace(Regex("""\b(?:no|na|do|da|de|em)\s*$""", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .replaceFirstChar { it.uppercase(Locale.getDefault()) }
                .ifBlank { category }

            val finalDesc = if (bankTag != null && !descCandidate.contains(bankTag, ignoreCase = true)) {
                "$descCandidate ($bankTag)"
            } else {
                descCandidate
            }

            val draft = AiFinanceDraftItem(
                description = finalDesc,
                amount = amount,
                type = type,
                category = category,
                date = FinanceEngine.formatDateISO(baseDate),
                dueDate = dueDate,
                paidStatus = if (isPending) "pending" else "paid",
                installmentsCount = installmentsCount,
                amountIsTotal = amountIsTotal
            )
            val dup = detectDuplicateTransaction(draft, existingTransactions)
            if (dup != null) {
                draft.copy(
                    possibleDuplicate = true,
                    duplicateReason = "Já existe: ${dup.description} (${FinanceEngine.formatDateBR(dup.date)})",
                    selected = false
                )
            } else {
                draft
            }
        }

        return AiFinanceParseResult(
            mode = "finance_text",
            items = items,
            usedLocalFallback = true,
            infoBanner = if (items.isEmpty()) null else "Interpretado localmente (modo offline/demo)."
        )
    }

    fun detectDuplicateTransaction(
        candidate: AiFinanceDraftItem,
        existingTransactions: List<Transaction>
    ): Transaction? {
        val candType = FinanceEngine.normalizeTransactionType(candidate.type)
        val candTokens = tokenizeFinanceDescription(candidate.description)
        val candRawTokens = candidate.rawDescription?.let(::tokenizeFinanceDescription).orEmpty()
        val allCandTokens = (candTokens + candRawTokens).distinct()

        val candDate = FinanceEngine.parseIsoDate(candidate.date)
        val candDue = FinanceEngine.parseIsoDate(candidate.dueDate)

        for (tx in existingTransactions) {
            if (FinanceEngine.normalizeTransactionType(tx.type) != candType) continue
            val amountDiff = abs(candidate.amount - tx.amount)
            if (amountDiff > 0.05) continue

            val txDate = FinanceEngine.parseIsoDate(tx.date)
            val txDue = FinanceEngine.parseIsoDate(tx.dueDate)
            val dayDiff = minDayDistance(listOfNotNull(candDate, candDue), listOfNotNull(txDate, txDue))
            if (dayDiff > 3L) continue

            val txTokens = tokenizeFinanceDescription(tx.description)
            val sim = tokenOverlapSimilarity(allCandTokens, txTokens)
            val exactAmtSameDay = amountDiff <= 0.01 && dayDiff == 0L
            if (sim >= 0.45 || exactAmtSameDay) {
                return tx
            }
        }
        return null
    }

    fun expandSelectedToTransactionInputs(items: List<AiFinanceDraftItem>): List<TransactionInput> {
        val selected = items.filter { it.selected && it.description.isNotBlank() && it.amount > 0.0 }
        val result = mutableListOf<TransactionInput>()
        for (item in selected) {
            val base = TransactionInput(
                description = item.description.trim(),
                amount = roundMoney(item.amount),
                type = FinanceEngine.normalizeTransactionType(item.type),
                category = normalizeFinanceCategory(item.category, item.type),
                date = item.date,
                dueDate = item.dueDate?.takeIf { it.isNotBlank() },
                paidStatus = FinanceEngine.normalizeStatus(item.paidStatus),
                recurrence = item.recurrence?.takeIf { it.isNotBlank() },
                recurrenceEnd = null
            )
            if (item.installmentsCount > 1) {
                result += FinanceEngine.buildInstallmentTransactions(
                    base = base,
                    installmentsCount = item.installmentsCount,
                    amountIsTotal = item.amountIsTotal
                )
            } else {
                result += base
            }
        }
        return result
    }

    private fun tokenizeFinanceDescription(raw: String): List<String> =
        stripAccents(raw)
            .lowercase(Locale.ROOT)
            .replace(Regex("""\(\d{1,2}/\d{1,2}\)"""), " ")
            .replace(Regex("""[^a-z0-9\s]"""), " ")
            .split(Regex("""\s+"""))
            .filter { it.length >= 2 && it !in FINANCE_NOISE_TOKENS }

    private fun tokenOverlapSimilarity(a: List<String>, b: List<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        var hits = 0
        for (ta in a) {
            if (b.any { tb -> ta == tb || (ta.length >= 4 && tb.length >= 4 && (ta.startsWith(tb) || tb.startsWith(ta))) }) {
                hits++
            }
        }
        return hits.toDouble() / minOf(a.size, b.size).toDouble()
    }

    private fun minDayDistance(datesA: List<LocalDate>, datesB: List<LocalDate>): Long {
        if (datesA.isEmpty() || datesB.isEmpty()) return Long.MAX_VALUE
        var best = Long.MAX_VALUE
        for (da in datesA) {
            for (db in datesB) {
                val diff = abs(ChronoUnit.DAYS.between(da, db))
                if (diff < best) best = diff
            }
        }
        return best
    }

    private fun normalizeFinanceCategory(raw: String?, type: String): String {
        val trimmed = raw?.trim().orEmpty()
        val normType = FinanceEngine.normalizeTransactionType(type)
        val allowed = if (normType == "income") FinanceEngine.INCOME_CATEGORIES else FinanceEngine.EXPENSE_CATEGORIES
        return allowed.firstOrNull { it.equals(trimmed, ignoreCase = true) } ?: "Outros"
    }

    private fun normalizeIsoDate(raw: String?, fallbackIso: String): String =
        normalizeNullableIsoDate(raw) ?: fallbackIso

    private fun normalizeNullableIsoDate(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.length >= 10 && Regex("""^\d{4}-\d{2}-\d{2}""").containsMatchIn(text)) {
            val candidate = text.take(10)
            if (FinanceEngine.parseIsoDate(candidate) != null) return candidate
        }
        val br = Regex("""^(\d{2})/(\d{2})/(\d{4})$""").find(text)
        if (br != null) {
            val iso = "${br.groupValues[3]}-${br.groupValues[2]}-${br.groupValues[1]}"
            if (FinanceEngine.parseIsoDate(iso) != null) return iso
        }
        return null
    }

    private fun roundMoney(value: Double): Double {
        if (!value.isFinite() || value <= 0.0) return 0.0
        return Math.round(value * 100.0 + 1e-9) / 100.0
    }
}
