package br.com.fsltda.financeiro.shopping.model

import br.com.fsltda.financeiro.model.FlexibleDoubleSerializer
import br.com.fsltda.financeiro.model.FlexibleNullableStringSerializer
import br.com.fsltda.financeiro.model.FlexibleStringSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ShoppingReceipt(
    @Serializable(with = FlexibleStringSerializer::class)
    val id: String = "",
    @SerialName("list_id")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val listId: String? = null,
    @SerialName("user_id")
    @Serializable(with = FlexibleStringSerializer::class)
    val userId: String = "",
    @SerialName("access_key")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val accessKey: String? = null,
    val source: String = "sefaz_rj_qr", // "sefaz_rj_qr" | "ai_photo" | "pasted_text" | "manual"
    @SerialName("store_name")
    val storeName: String = "",
    @SerialName("store_cnpj")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val storeCnpj: String? = null,
    @SerialName("store_city")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val storeCity: String? = null,
    @SerialName("state_uf")
    val stateUf: String = "RJ",
    @SerialName("issued_at")
    val issuedAt: String = "",
    @SerialName("subtotal_amount")
    @Serializable(with = FlexibleDoubleSerializer::class)
    val subtotalAmount: Double = 0.0,
    @SerialName("discount_amount")
    @Serializable(with = FlexibleDoubleSerializer::class)
    val discountAmount: Double = 0.0,
    @SerialName("total_amount")
    @Serializable(with = FlexibleDoubleSerializer::class)
    val totalAmount: Double = 0.0,
    @SerialName("payment_method")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val paymentMethod: String? = null,
    @SerialName("raw_url")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val rawUrl: String? = null,
    @SerialName("exported_transaction_id")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val exportedTransactionId: String? = null,
    @SerialName("created_at")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val createdAt: String? = null,
    @SerialName("updated_at")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val updatedAt: String? = null
)

@Serializable
data class ShoppingReceiptItem(
    @Serializable(with = FlexibleStringSerializer::class)
    val id: String = "",
    @SerialName("receipt_id")
    @Serializable(with = FlexibleStringSerializer::class)
    val receiptId: String = "",
    @SerialName("user_id")
    @Serializable(with = FlexibleStringSerializer::class)
    val userId: String = "",
    @SerialName("matched_shopping_item_id")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val matchedShoppingItemId: String? = null,
    @SerialName("raw_name")
    val rawName: String = "",
    @SerialName("canonical_name")
    val canonicalName: String = "",
    val category: String = "Geral",
    @Serializable(with = FlexibleDoubleSerializer::class)
    val quantity: Double = 1.0,
    val unit: String = "un",
    @SerialName("unit_price")
    @Serializable(with = FlexibleDoubleSerializer::class)
    val unitPrice: Double = 0.0,
    @Serializable(with = FlexibleDoubleSerializer::class)
    val discount: Double = 0.0,
    @SerialName("total_price")
    @Serializable(with = FlexibleDoubleSerializer::class)
    val totalPrice: Double = 0.0,
    @SerialName("normalized_unit_price")
    val normalizedUnitPrice: Double? = null,
    @SerialName("normalized_base_unit")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val normalizedBaseUnit: String? = null,
    @SerialName("created_at")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val createdAt: String? = null
)

data class ParsedReceiptItemDraft(
    val rawName: String,
    val canonicalName: String,
    val category: String,
    val quantity: Double,
    val unit: String,
    val unitPrice: Double,
    val discount: Double = 0.0,
    val totalPrice: Double,
    val packageSize: Double? = null,
    val packageUnit: String? = null,
    val normalizedUnitPrice: Double? = null,
    val normalizedBaseUnit: String? = null
)

data class ParsedReceiptDraft(
    val source: String, // "sefaz_rj_qr" | "ai_photo" | "pasted_text"
    val storeName: String,
    val storeCnpj: String? = null,
    val storeCity: String? = null,
    val stateUf: String = "RJ",
    val accessKey: String? = null,
    val issuedAtIso: String = "",
    val subtotalAmount: Double = 0.0,
    val discountAmount: Double = 0.0,
    val totalAmount: Double = 0.0,
    val paymentMethod: String? = null,
    val rawUrl: String? = null,
    val items: List<ParsedReceiptItemDraft> = emptyList()
)

enum class ReceiptAuditStatus {
    OVERCHARGED,
    DISCOUNTED,
    MATCHED_OK,
    EXTRA_IN_RECEIPT,
    MISSING_IN_RECEIPT
}

data class ReceiptAuditRow(
    val id: String,
    val displayName: String,
    val category: String,
    val status: ReceiptAuditStatus,
    val cartItem: ShoppingItem? = null,
    val receiptItem: ParsedReceiptItemDraft? = null,
    val cartSubtotal: Double = 0.0,
    val receiptTotal: Double = 0.0,
    val deltaAmount: Double = 0.0,
    val badgeLabel: String = "",
    val detailText: String = "",
    val historyDeltaPercent: Int? = null,
    val historyBadgeLabel: String? = null,
    val historyDetailText: String? = null,
    val historyIsHigher: Boolean = false,
    val historyIsLower: Boolean = false
)

data class ReceiptAuditReport(
    val draft: ParsedReceiptDraft,
    val cartTotal: Double,
    val receiptTotal: Double,
    val discountTotal: Double,
    val netDelta: Double,
    val overchargedCount: Int,
    val discountedCount: Int,
    val matchedOkCount: Int,
    val extraCount: Int,
    val missingCount: Int,
    val rows: List<ReceiptAuditRow>,
    val historyMatchedCount: Int = 0,
    val historyCheaperCount: Int = 0,
    val historyMoreExpensiveCount: Int = 0
)

data class ProductPricePoint(
    val issuedAtIso: String,
    val epochMs: Long,
    val storeName: String,
    val unitPrice: Double,
    val baseUnitLabel: String
)

data class MarketPriceRank(
    val storeName: String,
    val bestPrice: Double,
    val baseUnitLabel: String,
    val lastSeenIso: String,
    val isCheapest: Boolean
)

data class ProductPriceInsight(
    val productKey: String,
    val displayName: String,
    val category: String,
    val baseUnitLabel: String,
    val averagePrice: Double,
    val minPrice: Double,
    val cheapestStore: String,
    val latestPrice: Double,
    val latestStore: String,
    val latestEpochMs: Long,
    val points: List<ProductPricePoint>,
    val marketRanking: List<MarketPriceRank>
)

data class ItemPriceHint(
    val itemId: String,
    val text: String,
    val isHigherThanHistory: Boolean,
    val isLowerThanHistory: Boolean
)

data class CorridorSpendRow(
    val category: String,
    val totalAmount: Double,
    val percent: Int
)

data class CorridorXRay(
    val daysWindow: Int,
    val receiptCount: Int,
    val totalSpent: Double,
    val rows: List<CorridorSpendRow>
)

data class ReplenishmentSuggestion(
    val productKey: String,
    val name: String,
    val category: String,
    val suggestedQuantity: Double,
    val suggestedUnit: String,
    val estimatedUnitPrice: Double,
    val avgCycleDays: Int,
    val daysSinceLast: Int,
    val isDue: Boolean
)
