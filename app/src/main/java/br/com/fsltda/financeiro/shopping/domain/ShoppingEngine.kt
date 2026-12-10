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

    fun computeItemSubtotal(item: ShoppingItem): Double {
        val price = if (item.unitPrice.isFinite() && item.unitPrice > 0.0) item.unitPrice else 0.0
        if (price <= 0.0) return 0.0
        return when (PriceMode.fromStorage(item.priceMode)) {
            PriceMode.TOTAL -> roundMoney(price)
            PriceMode.PER_UNIT -> {
                val qty = if (item.quantity.isFinite() && item.quantity > 0.0) item.quantity else 1.0
                roundMoney(qty * price)
            }
        }
    }

    fun computeNormalizedUnitPrice(
        price: Double,
        amount: Double,
        unit: String
    ): NormalizedUnitPrice? {
        if (!price.isFinite() || !amount.isFinite() || price <= 0.0 || amount <= 0.0) return null
        val normUnit = unit.trim().lowercase(Locale.ROOT)
        val (baseAmount, baseLabel) = when (normUnit) {
            "kg" -> amount to "kg"
            "g" -> (amount / 1000.0) to "kg"
            "l", "lt", "litro", "litros" -> amount to "L"
            "ml" -> (amount / 1000.0) to "L"
            "m", "metro", "metros" -> amount to "m"
            "cm" -> (amount / 100.0) to "m"
            else -> amount to "un"
        }
        if (baseAmount <= 0.0) return null
        val perBase = roundMoney(price / baseAmount)
        return NormalizedUnitPrice(
            pricePerBaseUnit = perBase,
            baseUnitLabel = baseLabel,
            formattedTag = "${FinanceEngine.formatCurrency(perBase)} / $baseLabel"
        )
    }

    fun computeItemNormalizedTag(item: ShoppingItem): NormalizedUnitPrice? {
        val subtotal = computeItemSubtotal(item)
        if (subtotal <= 0.0) return null
        val pkgSize = item.packageSize
        val pkgUnit = item.packageUnit
        if (pkgSize != null && pkgSize > 0.0 && !pkgUnit.isNullOrBlank()) {
            val totalContent = if (PriceMode.fromStorage(item.priceMode) == PriceMode.PER_UNIT) {
                pkgSize * item.quantity.coerceAtLeast(1.0)
            } else {
                pkgSize
            }
            return computeNormalizedUnitPrice(subtotal, totalContent, pkgUnit)
        }
        val itemUnit = item.unit.trim().lowercase(Locale.ROOT)
        if (itemUnit in setOf("kg", "g", "l", "lt", "ml", "m", "cm")) {
            return computeNormalizedUnitPrice(subtotal, item.quantity, itemUnit)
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

        if (valid.size < 2) return null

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

    fun parseQuickItemInput(raw: String): ParsedQuickItem {
        var working = raw.trim().replace(Regex("\\s+"), " ")
        if (working.isBlank()) return ParsedQuickItem(name = "")

        var qty = 1.0
        var unit = "un"
        var unitPrice = 0.0

        // 1. Preço explícito no final (ex.: "Detergente 2,49" ou "Detergente R$ 2,49")
        val priceRegex = Regex("""(?:^|\s)(?:R\$\s*)?(\d{1,5}[,.]\d{1,2})\s*$""", RegexOption.IGNORE_CASE)
        val priceMatch = priceRegex.find(working)
        if (priceMatch != null) {
            val parsed = FinanceEngine.parseAmount(priceMatch.groupValues[1])
            if (parsed > 0.0) {
                unitPrice = roundMoney(parsed)
                working = working.removeRange(priceMatch.range).trim()
            }
        }

        // 2. Quantidade + unidade (ex.: "Leite 6x", "Patinho 0,8kg", "Queijo 400g", "Suco 2L")
        val qtyUnitRegex = Regex(
            """(?:^|\s)(\d+(?:[,.]\d+)?)\s*(kg|g|ml|lt|l|un|x|m|cm)\b\s*$""",
            RegexOption.IGNORE_CASE
        )
        val qtyMatch = qtyUnitRegex.find(working)
        if (qtyMatch != null) {
            val num = qtyMatch.groupValues[1].replace(',', '.').toDoubleOrNull()
            val rawUnit = qtyMatch.groupValues[2].lowercase(Locale.ROOT)
            if (num != null && num > 0.0) {
                qty = num
                unit = when (rawUnit) {
                    "x", "un" -> "un"
                    "l", "lt" -> "L"
                    else -> rawUnit
                }
                val candidateName = working.removeRange(qtyMatch.range).trim()
                if (candidateName.isNotBlank()) {
                    working = candidateName
                }
            }
        }

        val cleanName = working.replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(FinanceEngine.LOCALE_PT_BR) else it.toString()
        }
        return ParsedQuickItem(
            name = cleanName,
            quantity = qty,
            unit = unit,
            unitPrice = unitPrice,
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

    private fun stripAccents(input: String): String =
        Normalizer.normalize(input, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
}
