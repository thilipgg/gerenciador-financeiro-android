package br.com.fsltda.financeiro.shopping.domain

import br.com.fsltda.financeiro.domain.FinanceEngine
import br.com.fsltda.financeiro.shopping.model.CategorySubtotal
import br.com.fsltda.financeiro.shopping.model.CompareDimension
import br.com.fsltda.financeiro.shopping.model.MemberContribution
import br.com.fsltda.financeiro.shopping.model.NormalizedUnitPrice
import br.com.fsltda.financeiro.shopping.model.ParsedQuickItem
import br.com.fsltda.financeiro.shopping.model.PriceMode
import br.com.fsltda.financeiro.shopping.model.ShelfCompareOption
import br.com.fsltda.financeiro.shopping.model.ShelfCompareOptionResult
import br.com.fsltda.financeiro.shopping.model.ShelfCompareResult
import br.com.fsltda.financeiro.shopping.model.ShoppingBudgetStatus
import br.com.fsltda.financeiro.shopping.model.ShoppingItem
import br.com.fsltda.financeiro.shopping.model.ShoppingSummary
import java.math.BigDecimal
import java.math.RoundingMode
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Motor de regras puras do F.S. Compras (zero imports android.*).
 * Cobre subtotais, calculadora/comparador por kg e litro, parser rápido,
 * contabilidade interna e reconciliação offline/tempo real.
 */
object ShoppingEngine {

    val AISLE_CATEGORIES = listOf(
        "Hortifruti",
        "Açougue",
        "Padaria",
        "Laticínios",
        "Mercearia",
        "Bebidas",
        "Limpeza",
        "Higiene",
        "Pet",
        "Geral"
    )

    private val SHARE_ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
    private val random = SecureRandom()

    fun aisleEmoji(category: String?): String = when (category?.trim()) {
        "Hortifruti" -> "🥬"
        "Açougue" -> "🥩"
        "Padaria" -> "🥖"
        "Laticínios" -> "🧀"
        "Mercearia" -> "🛒"
        "Bebidas" -> "🥤"
        "Limpeza" -> "🧼"
        "Higiene" -> "🪥"
        "Pet" -> "🐾"
        else -> "📦"
    }

    fun roundMoney(value: Double): Double {
        if (!value.isFinite()) return 0.0
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toDouble()
    }

    fun isContinuousMeasureUnit(unit: String): Boolean =
        unit.trim().lowercase(Locale.ROOT) in setOf(
            "kg", "g", "l", "lt", "litro", "litros", "ml", "m", "metro", "metros", "cm"
        )

    fun toBillingFactor(unit: String): Double = when (unit.trim().lowercase(Locale.ROOT)) {
        "g", "ml" -> 0.001
        "cm" -> 0.01
        else -> 1.0
    }

    fun pricingUnitLabel(unit: String): String = when (unit.trim().lowercase(Locale.ROOT)) {
        "kg", "g" -> "kg"
        "l", "lt", "litro", "litros", "ml" -> "L"
        "m", "metro", "metros", "cm" -> "m"
        else -> unit.trim().ifBlank { "un" }
    }

    fun effectiveBillingQuantity(quantity: Double, unit: String): Double {
        val safeQty = if (quantity.isFinite() && quantity > 0.0) quantity else 1.0
        return safeQty * toBillingFactor(unit)
    }

    fun smartConvertQuantity(quantity: Double, fromUnit: String, toUnit: String): Double {
        val safeQty = if (quantity.isFinite() && quantity > 0.0) quantity else 1.0
        val from = fromUnit.trim().lowercase(Locale.ROOT)
        val to = toUnit.trim().lowercase(Locale.ROOT)
        if (from == to) return safeQty

        val converted = when {
            (from == "kg" && to == "g") || (from in setOf("l", "lt") && to == "ml") ->
                if (safeQty < 20.0) safeQty * 1000.0 else safeQty
            (from == "g" && to == "kg") || (from == "ml" && to in setOf("l", "lt")) ->
                if (safeQty >= 20.0) safeQty / 1000.0 else safeQty
            from in setOf("m", "metro", "metros") && to == "cm" ->
                if (safeQty < 20.0) safeQty * 100.0 else safeQty
            from == "cm" && to in setOf("m", "metro", "metros") ->
                if (safeQty >= 20.0) safeQty / 100.0 else safeQty
            from in setOf("g", "ml", "cm") && to == "un" ->
                if (safeQty >= 20.0) 1.0 else safeQty
            else -> safeQty
        }
        return BigDecimal.valueOf(converted)
            .setScale(3, RoundingMode.HALF_UP)
            .toDouble()
            .coerceAtLeast(0.001)
    }

    fun computeItemSubtotal(item: ShoppingItem): Double {
        val price = if (item.unitPrice.isFinite() && item.unitPrice > 0.0) item.unitPrice else 0.0
        if (price <= 0.0) return 0.0
        return when (PriceMode.fromStorage(item.priceMode)) {
            PriceMode.TOTAL -> roundMoney(price)
            PriceMode.PER_UNIT -> roundMoney(effectiveBillingQuantity(item.quantity, item.unit) * price)
        }
    }

    fun computeNormalizedUnitPrice(
        price: Double,
        amount: Double,
        unit: String
    ): NormalizedUnitPrice? {
        if (!price.isFinite() || !amount.isFinite() || price <= 0.0 || amount <= 0.0) return null
        val normUnit = unit.trim().lowercase(Locale.ROOT)
        val amtBd = BigDecimal.valueOf(amount)
        val (baseAmount, baseLabel) = when (normUnit) {
            "kg" -> amtBd to "kg"
            "g" -> amtBd.divide(BigDecimal.valueOf(1000L)) to "kg"
            "l", "lt", "litro", "litros" -> amtBd to "L"
            "ml" -> amtBd.divide(BigDecimal.valueOf(1000L)) to "L"
            "m", "metro", "metros" -> amtBd to "m"
            "cm" -> amtBd.divide(BigDecimal.valueOf(100L)) to "m"
            else -> amtBd to "un"
        }
        if (baseAmount <= BigDecimal.ZERO) return null
        val perBase = BigDecimal.valueOf(price)
            .divide(baseAmount, 2, RoundingMode.HALF_UP)
            .toDouble()
        return NormalizedUnitPrice(
            pricePerBaseUnit = perBase,
            baseUnitLabel = baseLabel,
            formattedTag = "${FinanceEngine.formatCurrency(perBase)} / $baseLabel"
        )
    }

    fun computeItemNormalizedTag(item: ShoppingItem): NormalizedUnitPrice? {
        val subtotal = computeItemSubtotal(item)
        if (subtotal <= 0.0) return null
        val mode = PriceMode.fromStorage(item.priceMode)
        val safeQty = if (item.quantity.isFinite() && item.quantity > 0.0) item.quantity else 1.0

        if (isContinuousMeasureUnit(item.unit)) {
            return if (mode == PriceMode.PER_UNIT) {
                val basePrice = roundMoney(item.unitPrice)
                val baseLabel = pricingUnitLabel(item.unit)
                NormalizedUnitPrice(
                    pricePerBaseUnit = basePrice,
                    baseUnitLabel = baseLabel,
                    formattedTag = "${FinanceEngine.formatCurrency(basePrice)} / $baseLabel"
                )
            } else {
                computeNormalizedUnitPrice(subtotal, safeQty, item.unit)
            }
        }

        val pkgSize = item.packageSize
        val pkgUnit = item.packageUnit
        if (pkgSize != null && pkgSize > 0.0 && !pkgUnit.isNullOrBlank()) {
            return if (mode == PriceMode.PER_UNIT) {
                computeNormalizedUnitPrice(item.unitPrice, pkgSize, pkgUnit)
            } else {
                computeNormalizedUnitPrice(subtotal, pkgSize * safeQty, pkgUnit)
            }
        }
        return null
    }

    fun compareShelfOptions(
        dimension: CompareDimension,
        options: List<ShelfCompareOption>
    ): ShelfCompareResult? {
        data class IndexedNorm(
            val index: Int,
            val opt: ShelfCompareOption,
            val norm: NormalizedUnitPrice
        )

        val valid = options.mapIndexedNotNull { idx, opt ->
            val unit = opt.unit.trim().ifBlank {
                when (dimension) {
                    CompareDimension.WEIGHT -> "kg"
                    CompareDimension.VOLUME -> "L"
                    CompareDimension.UNIT_COUNT -> "un"
                }
            }
            val norm = computeNormalizedUnitPrice(opt.price, opt.amount, unit) ?: return@mapIndexedNotNull null
            IndexedNorm(idx, opt.copy(unit = unit), norm)
        }

        if (valid.size < 2 || valid.map { it.norm.baseUnitLabel }.distinct().size > 1) return null

        val minNorm = valid.minOf { it.norm.pricePerBaseUnit }
        val maxNorm = valid.maxOf { it.norm.pricePerBaseUnit }
        val isTie = abs(maxNorm - minNorm) < 0.005
        val winner = valid.minBy { it.norm.pricePerBaseUnit }
        val savings = if (isTie) 0.0 else roundMoney(maxNorm - minNorm)
        val savingsPct = if (!isTie && maxNorm > 0.0) {
            (((maxNorm - minNorm) / maxNorm) * 100.0).roundToInt().coerceAtLeast(0)
        } else {
            0
        }

        val results = valid.map { entry ->
            val pctVsWorst = if (maxNorm > 0.0 && entry.norm.pricePerBaseUnit < maxNorm) {
                (((maxNorm - entry.norm.pricePerBaseUnit) / maxNorm) * 100.0).roundToInt()
            } else {
                0
            }
            ShelfCompareOptionResult(
                index = entry.index,
                label = entry.opt.label,
                price = entry.opt.price,
                amount = entry.opt.amount,
                unit = entry.opt.unit,
                normalizedPrice = entry.norm.pricePerBaseUnit,
                baseUnitLabel = entry.norm.baseUnitLabel,
                isWinner = !isTie && entry.index == winner.index,
                savingsVsWorstPercent = pctVsWorst
            )
        }

        return ShelfCompareResult(
            dimension = dimension,
            baseUnitLabel = winner.norm.baseUnitLabel,
            options = results,
            winnerIndex = winner.index,
            isTie = isTie,
            savingsPerBaseUnit = savings,
            savingsPercent = savingsPct
        )
    }

    private fun canonicalizeSpokenUnit(rawUnit: String): String {
        val norm = stripAccents(rawUnit).trim().lowercase(Locale.ROOT)
        return when (norm) {
            "g", "gr", "grs", "grama", "gramas" -> "g"
            "kg", "kgs", "quilo", "quilos", "kilo", "kilos", "quilograma", "quilogramas" -> "kg"
            "ml", "mls", "mililitro", "mililitros" -> "ml"
            "l", "lt", "lts", "litro", "litros" -> "L"
            "m", "metro", "metros" -> "m"
            "cm", "centimetro", "centimetros" -> "cm"
            else -> "un"
        }
    }

    private fun parseQuickNumericToken(rawNum: String, canonicalUnit: String): Double? {
        val clean = rawNum.trim()
        if (canonicalUnit in setOf("g", "ml", "un") && Regex("""^[1-9]\d{0,2}\.\d{3}$""").matches(clean)) {
            return clean.replace(".", "").toDoubleOrNull()
        }
        return clean.replace(',', '.').toDoubleOrNull()
    }

    fun parseQuickItemInput(raw: String): ParsedQuickItem {
        var working = raw.trim().replace(Regex("\\s+"), " ")
        if (working.isBlank()) return ParsedQuickItem(name = "")

        val unitPattern =
            "kg|kgs|quilos?|kilos?|quilogramas?|" +
                "gramas?|grs?|g|" +
                "mililitros?|mls?|ml|" +
                "litros?|lts?|lt|l|" +
                "cent[ií]metros?|cm|metros?|m|" +
                "unidades?|unids?|und|un|x|" +
                "caixas?|cx|pacotes?|pcts?|pct|latas?|garrafas?|bandejas?|bdj|sacos?|potes?|fardos?|pe[cç]as?|frascos?|vidros?|rolos?|barras?|d[uú]zias?|dz"

        val measureUnitPattern =
            "kg|kgs|quilos?|kilos?|quilogramas?|" +
                "gramas?|grs?|g|" +
                "mililitros?|mls?|ml|" +
                "litros?|lts?|lt|l|" +
                "cent[ií]metros?|cm|metros?|m"

        val countUnitPattern =
            "unidades?|unids?|und|un|x|" +
                "caixas?|cx|pacotes?|pcts?|pct|latas?|garrafas?|bandejas?|bdj|sacos?|potes?|fardos?|pe[cç]as?|frascos?|vidros?|rolos?|barras?|d[uú]zias?|dz"

        // Normaliza frações e numerais falados apenas quando precedem unidade de medida/embalagem
        working = working
            .replace(Regex("""\bmeio\s+(?:quilo|kilo|kg)\b""", RegexOption.IGNORE_CASE), "500 g")
            .replace(Regex("""\bmeio\s+(?:litro|lt|l)\b""", RegexOption.IGNORE_CASE), "500 ml")
            .replace(Regex("""\bmeia\s+d[uú]zia\b""", RegexOption.IGNORE_CASE), "6 un")

        val spokenNumbers = mapOf(
            "um" to "1",
            "uma" to "1",
            "dois" to "2",
            "duas" to "2",
            "três" to "3",
            "tres" to "3",
            "quatro" to "4",
            "cinco" to "5",
            "seis" to "6",
            "sete" to "7",
            "oito" to "8",
            "nove" to "9",
            "dez" to "10",
            "doze" to "12"
        )
        val spokenAlternation = spokenNumbers.keys.joinToString("|")
        val spokenBeforeUnitRegex = Regex(
            """\b($spokenAlternation)\s+($unitPattern)\b""",
            RegexOption.IGNORE_CASE
        )
        working = spokenBeforeUnitRegex.replace(working) { m ->
            val word = m.groupValues[1].lowercase(Locale.ROOT)
            val digit = spokenNumbers[word] ?: word
            "$digit ${m.groupValues[2]}"
        }

        var qty = 1.0
        var unit = "un"
        var unitPrice = 0.0
        var priceMode = PriceMode.PER_UNIT
        var packageSize: Double? = null
        var packageUnit: String? = null

        val qualifierPattern =
            """(?:\s+(?:reais|real|cada|total|etiqueta)|(?:\s+(?:o|por|a|no|na)\s+|\s*/\s*)(?:kg|quilo|kilo|litro|lt|l|un|unidade|bandeja|pacote|pct|caixa))"""

        // 1a. Preço falado "X reais e Y" no final (ex.: "patinho 800g 4 reais e 99")
        val spokenReaisCentsRegex = Regex(
            """(?:^|\s)(?:(?:a|por|de|custa|custando)\s+)?(\d{1,5})\s+reais?\s+e\s+(\d{1,2})(?:\s+centavos?)?($qualifierPattern*)\s*$""",
            RegexOption.IGNORE_CASE
        )
        val spokenPriceMatch = spokenReaisCentsRegex.find(working)
        if (spokenPriceMatch != null) {
            val reais = spokenPriceMatch.groupValues[1].toDoubleOrNull() ?: 0.0
            val centsStr = spokenPriceMatch.groupValues[2]
            val cents = centsStr.toDoubleOrNull() ?: 0.0
            val totalVal = roundMoney(reais + cents / 100.0)
            if (totalVal > 0.0) {
                unitPrice = totalVal
                val qual = stripAccents(spokenPriceMatch.groupValues[3]).lowercase(Locale.ROOT)
                if (qual.contains("total") || qual.contains("etiqueta")) {
                    priceMode = PriceMode.TOTAL
                }
                working = working.removeRange(spokenPriceMatch.range).trim()
            }
        } else {
            // 1b. Preço explícito com R$ ou "reais" (aceita inteiro ou decimal)
            val explicitPriceRegex = Regex(
                """(?:^|\s)(?:(?:a|por|de|custa|custando)\s+)?(?:R\$\s*(\d{1,5}(?:[,.]\d{1,2})?)|(\d{1,5}(?:[,.]\d{1,2})?)\s+reais?)($qualifierPattern*)\s*$""",
                RegexOption.IGNORE_CASE
            )
            val explicitMatch = explicitPriceRegex.find(working)
            if (explicitMatch != null) {
                val token = explicitMatch.groupValues[1].ifBlank { explicitMatch.groupValues[2] }
                val parsed = FinanceEngine.parseAmount(token)
                if (parsed > 0.0) {
                    unitPrice = roundMoney(parsed)
                    val qual = stripAccents(explicitMatch.groupValues[3]).lowercase(Locale.ROOT)
                    if (qual.contains("total") || qual.contains("etiqueta")) {
                        priceMode = PriceMode.TOTAL
                    }
                    working = working.removeRange(explicitMatch.range).trim()
                }
            } else {
                // 1c. Preço decimal no final (opcionalmente com qualificador como "o quilo", "/kg", "etiqueta")
                // Não casa com unidade colada diretamente ("Patinho 0,8kg" ou "Patinho 0,8 kg")
                val trailingDecimalRegex = Regex(
                    """(?:^|\s)(?:(?:a|por|de)\s+)?(\d{1,5}[,.]\d{1,2})($qualifierPattern*)\s*$""",
                    RegexOption.IGNORE_CASE
                )
                val decMatch = trailingDecimalRegex.find(working)
                if (decMatch != null) {
                    val parsed = FinanceEngine.parseAmount(decMatch.groupValues[1])
                    if (parsed > 0.0) {
                        unitPrice = roundMoney(parsed)
                        val qual = stripAccents(decMatch.groupValues[2]).lowercase(Locale.ROOT)
                        if (qual.contains("total") || qual.contains("etiqueta")) {
                            priceMode = PriceMode.TOTAL
                        }
                        working = working.removeRange(decMatch.range).trim()
                    }
                }
            }
        }

        // Remove preposições soltas deixadas após extrair o preço
        working = working.replace(Regex("""\s+(?:a|por|de|custa|custando)\s*$""", RegexOption.IGNORE_CASE), "").trim()

        // 2a. Quantidade composta: contagem + embalagem (ex.: "Café 2 pacotes 500g", "Leite 6x 1L", "2 latas de 350ml de cerveja")
        val compoundTrailingRegex = Regex(
            """(?:^|\s)(\d+(?:[,.]\d+)?)\s*(?:$countUnitPattern)\b(?:\s+de)?\s+(\d+(?:[.,]\d+)?)\s*($measureUnitPattern)\b\s*$""",
            RegexOption.IGNORE_CASE
        )
        val compoundLeadingRegex = Regex(
            """^\s*(\d+(?:[,.]\d+)?)\s*(?:$countUnitPattern)\b(?:\s+de)?\s+(\d+(?:[.,]\d+)?)\s*($measureUnitPattern)\b(?:\s+de)?\s+(.+)$""",
            RegexOption.IGNORE_CASE
        )

        var qtyExtracted = false
        val compTrailMatch = compoundTrailingRegex.find(working)
        if (compTrailMatch != null) {
            val countNum = compTrailMatch.groupValues[1].replace(',', '.').toDoubleOrNull()
            val pUnit = canonicalizeSpokenUnit(compTrailMatch.groupValues[3])
            val pSize = parseQuickNumericToken(compTrailMatch.groupValues[2], pUnit)
            val candidateName = working.removeRange(compTrailMatch.range).trim()
            if (countNum != null && countNum > 0.0 && pSize != null && pSize > 0.0 && candidateName.isNotBlank()) {
                qty = countNum
                unit = "un"
                packageSize = pSize
                packageUnit = pUnit
                working = candidateName
                qtyExtracted = true
            }
        }

        if (!qtyExtracted) {
            val compLeadMatch = compoundLeadingRegex.find(working)
            if (compLeadMatch != null) {
                val countNum = compLeadMatch.groupValues[1].replace(',', '.').toDoubleOrNull()
                val pUnit = canonicalizeSpokenUnit(compLeadMatch.groupValues[3])
                val pSize = parseQuickNumericToken(compLeadMatch.groupValues[2], pUnit)
                val candidateName = compLeadMatch.groupValues[4].trim()
                if (countNum != null && countNum > 0.0 && pSize != null && pSize > 0.0 && candidateName.isNotBlank()) {
                    qty = countNum
                    unit = "un"
                    packageSize = pSize
                    packageUnit = pUnit
                    working = candidateName
                    qtyExtracted = true
                }
            }
        }

        // 2b. Quantidade + unidade simples no final (ex.: "Patinho 800 gramas", "Patinho 1.200g", "Leite 6 caixas")
        if (!qtyExtracted) {
            val qtyUnitTrailingRegex = Regex(
                """(?:^|\s)(\d+(?:[.,]\d+)?)\s*($unitPattern)\b\s*$""",
                RegexOption.IGNORE_CASE
            )
            val qtyMatch = qtyUnitTrailingRegex.find(working)
            if (qtyMatch != null) {
                val canonical = canonicalizeSpokenUnit(qtyMatch.groupValues[2])
                val num = parseQuickNumericToken(qtyMatch.groupValues[1], canonical)
                if (num != null && num > 0.0) {
                    qty = num
                    unit = canonical
                    val candidateName = working.removeRange(qtyMatch.range).trim()
                    if (candidateName.isNotBlank()) {
                        working = candidateName
                        qtyExtracted = true
                    }
                }
            }
        }

        // 2c. Quantidade + unidade no início (ex.: "800 gramas de patinho", "6 caixas de leite")
        if (!qtyExtracted) {
            val qtyUnitLeadingRegex = Regex(
                """^\s*(\d+(?:[.,]\d+)?)\s*($unitPattern)\b(?:\s+de)?\s+(.+)$""",
                RegexOption.IGNORE_CASE
            )
            val leadMatch = qtyUnitLeadingRegex.find(working)
            if (leadMatch != null) {
                val canonical = canonicalizeSpokenUnit(leadMatch.groupValues[2])
                val num = parseQuickNumericToken(leadMatch.groupValues[1], canonical)
                val candidateName = leadMatch.groupValues[3].trim()
                if (num != null && num > 0.0 && candidateName.isNotBlank()) {
                    qty = num
                    unit = canonical
                    working = candidateName
                }
            }
        }

        working = working
            .replace(Regex("""^(?:de|do|da)\s+""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+(?:de|do|da)$""", RegexOption.IGNORE_CASE), "")
            .trim()

        val cleanName = working.replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(FinanceEngine.LOCALE_PT_BR) else it.toString()
        }
        return ParsedQuickItem(
            name = cleanName,
            quantity = qty,
            unit = unit,
            unitPrice = unitPrice,
            priceMode = priceMode,
            packageSize = packageSize,
            packageUnit = packageUnit,
            category = inferCategory(cleanName)
        )
    }

    fun inferCategory(name: String): String {
        val norm = stripAccents(name).lowercase(Locale.ROOT)
        fun hasAny(vararg keywords: String): Boolean = keywords.any { norm.contains(it) }

        return when {
            hasAny("patinho", "alcatra", "picanha", "carne", "frango", "file", "bife", "linguica", "salsicha", "porco", "peixe", "tilapia", "bacon", "costela", "acem") -> "Açougue"
            hasAny("banana", "maca", "uva", "laranja", "limao", "tomate", "cebola", "alho", "batata", "alface", "cenoura", "abobrinha", "morango", "mamao", "abacate", "cheiro verde", "hortifruti") -> "Hortifruti"
            hasAny("leite", "queijo", "mussarela", "prato", "requeijao", "manteiga", "iogurte", "creme de leite", "presunto", "nata") -> "Laticínios"
            hasAny("pao", "bisnaguinha", "bolo", "torrada", "croissant", "tapioca", "pao de forma") -> "Padaria"
            hasAny("detergente", "sabao", "amaciante", "agua sanitaria", "desinfetante", "esponja", "limpa", "multiuso", "saco de lixo", "alcool", "veja", "omo") -> "Limpeza"
            hasAny("sabonete", "shampoo", "condicionador", "pasta de dente", "creme dental", "escova", "desodorante", "papel higienico", "absorvente", "fralda", "fio dental") -> "Higiene"
            hasAny("agua", "refrigerante", "coca", "guarana", "suco", "cerveja", "vinho", "energetico", "cha", "mate") -> "Bebidas"
            hasAny("racao", "petisco", "areia gato", "tapete higienico") -> "Pet"
            hasAny("arroz", "feijao", "cafe", "acucar", "sal", "oleo", "azeite", "macarrao", "molho", "farinha", "aveia", "biscoito", "bolacha", "chocolate", "achocolatado") -> "Mercearia"
            else -> "Geral"
        }
    }

    fun computeSummary(
        items: List<ShoppingItem>,
        budgetLimit: Double?
    ): ShoppingSummary {
        val checkedItems = items.filter { it.checked }
        val pendingItems = items.filter { !it.checked }

        val cartTotal = roundMoney(checkedItems.sumOf { computeItemSubtotal(it) })
        val remainingEstimate = roundMoney(pendingItems.sumOf { computeItemSubtotal(it) })
        val projectedTotal = roundMoney(cartTotal + remainingEstimate)
        val missingPriceInCartCount = checkedItems.count { it.unitPrice <= 0.0 }

        val safeBudget = budgetLimit?.takeIf { it.isFinite() && it > 0.0 }
        val budgetRemaining = safeBudget?.let { roundMoney(it - cartTotal) }
        val budgetUsagePct = if (safeBudget != null) {
            ((cartTotal / safeBudget) * 100.0).roundToInt().coerceAtLeast(0)
        } else {
            0
        }
        val budgetStatus = when {
            safeBudget == null -> ShoppingBudgetStatus.NONE
            cartTotal > safeBudget -> ShoppingBudgetStatus.OVER
            budgetUsagePct >= 80 -> ShoppingBudgetStatus.WARNING
            else -> ShoppingBudgetStatus.OK
        }

        val byCategory = items
            .groupBy { it.category.ifBlank { "Geral" } }
            .map { (cat, list) ->
                val catChecked = list.filter { it.checked }
                CategorySubtotal(
                    category = cat,
                    totalCount = list.size,
                    checkedCount = catChecked.size,
                    checkedAmount = roundMoney(catChecked.sumOf { computeItemSubtotal(it) }),
                    estimatedTotal = roundMoney(list.sumOf { computeItemSubtotal(it) })
                )
            }
            .sortedWith(compareByDescending<CategorySubtotal> { it.checkedAmount }.thenBy { it.category })

        val byMember = checkedItems
            .groupBy { it.checkedBy?.ifBlank { "local" } ?: "local" }
            .map { (memberId, list) ->
                val name = list.firstNotNullOfOrNull { it.checkedByName?.takeIf { n -> n.isNotBlank() } }
                    ?: "Você"
                MemberContribution(
                    memberId = memberId,
                    memberName = name,
                    checkedCount = list.size,
                    checkedAmount = roundMoney(list.sumOf { computeItemSubtotal(it) })
                )
            }
            .sortedByDescending { it.checkedAmount }

        return ShoppingSummary(
            totalItems = items.size,
            checkedCount = checkedItems.size,
            pendingCount = pendingItems.size,
            cartTotal = cartTotal,
            remainingEstimatedTotal = remainingEstimate,
            projectedTotal = projectedTotal,
            missingPriceInCartCount = missingPriceInCartCount,
            budgetLimit = safeBudget,
            budgetRemaining = budgetRemaining,
            budgetUsagePercent = budgetUsagePct,
            budgetStatus = budgetStatus,
            byCategory = byCategory,
            byMember = byMember
        )
    }

    fun mergeRemoteItems(
        localItems: List<ShoppingItem>,
        remoteItems: List<ShoppingItem>,
        pendingItemIds: Set<String>
    ): List<ShoppingItem> {
        val localById = localItems.associateBy { it.id }
        val merged = LinkedHashMap<String, ShoppingItem>(remoteItems.size + pendingItemIds.size)

        for (remote in remoteItems) {
            if (remote.id in pendingItemIds) {
                val localPending = localById[remote.id]
                merged[remote.id] = localPending ?: remote
            } else {
                val local = localById[remote.id]
                val keepLocal = local != null &&
                    !local.updatedAt.isNullOrBlank() &&
                    !remote.updatedAt.isNullOrBlank() &&
                    local.updatedAt > remote.updatedAt
                merged[remote.id] = if (keepLocal) local!! else remote
            }
        }

        // Itens inseridos localmente ainda na fila de envio (não existem no servidor ainda)
        for (local in localItems) {
            if (local.id in pendingItemIds && !merged.containsKey(local.id)) {
                merged[local.id] = local
            }
        }

        return merged.values.toList()
    }

    fun generateShareCode(): String {
        val suffix = buildString {
            repeat(4) {
                append(SHARE_ALPHABET[random.nextInt(SHARE_ALPHABET.length)])
            }
        }
        return "FS-$suffix"
    }

    fun formatQuantity(qty: Double, unit: String): String {
        val cleanUnit = unit.ifBlank { "un" }
        val isWhole = abs(qty - qty.roundToInt()) < 0.001
        val qtyStr = if (isWhole) {
            qty.roundToInt().toString()
        } else {
            String.format(FinanceEngine.LOCALE_PT_BR, "%.3f", qty)
                .trimEnd('0')
                .trimEnd(',')
        }
        return "$qtyStr $cleanUnit"
    }

    fun filterItemsByQuery(items: List<ShoppingItem>, rawQuery: String): List<ShoppingItem> {
        val tokens = stripAccents(rawQuery.trim())
            .lowercase(Locale.ROOT)
            .split(Regex("""\s+"""))
            .filter { it.isNotBlank() }
        if (tokens.isEmpty()) return items
        return items.filter { item ->
            val haystack = stripAccents(
                "${item.name} ${item.category} ${item.notes.orEmpty()}"
            ).lowercase(Locale.ROOT)
            tokens.all { token -> haystack.contains(token) }
        }
    }

    private fun stripAccents(input: String): String =
        Normalizer.normalize(input, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
}
