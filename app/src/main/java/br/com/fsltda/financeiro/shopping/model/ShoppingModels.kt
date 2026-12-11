package br.com.fsltda.financeiro.shopping.model

import br.com.fsltda.financeiro.model.FlexibleDoubleSerializer
import br.com.fsltda.financeiro.model.FlexibleNullableStringSerializer
import br.com.fsltda.financeiro.model.FlexibleStringSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class ShoppingTab(val label: String) {
    LISTS("Listas"),
    CART("Carrinho"),
    SUMMARY("Resumo")
}

enum class ShoppingFilter(val label: String) {
    ALL("Todos"),
    PENDING("Faltam"),
    CHECKED("No Carrinho")
}

enum class PriceMode(val storageValue: String) {
    PER_UNIT("per_unit"),
    TOTAL("total");

    companion object {
        fun fromStorage(raw: String?): PriceMode =
            entries.firstOrNull { it.storageValue.equals(raw, ignoreCase = true) } ?: PER_UNIT
    }
}

enum class CompareDimension(val label: String, val baseUnitLabel: String) {
    WEIGHT("Peso (g/kg)", "kg"),
    VOLUME("Volume (ml/L)", "L"),
    UNIT_COUNT("Un / Metros", "un")
}

@Serializable
data class ShoppingList(
    @Serializable(with = FlexibleStringSerializer::class)
    val id: String = "",
    val title: String = "",
    @SerialName("created_by")
    @Serializable(with = FlexibleStringSerializer::class)
    val createdBy: String = "",
    @SerialName("share_code")
    @Serializable(with = FlexibleStringSerializer::class)
    val shareCode: String = "",
    @SerialName("budget_limit")
    val budgetLimit: Double? = null,
    val status: String = "active", // "active" | "completed" | "archived"
    @SerialName("completed_at")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val completedAt: String? = null,
    @SerialName("final_total")
    val finalTotal: Double? = null,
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
data class ShoppingMember(
    @SerialName("list_id")
    @Serializable(with = FlexibleStringSerializer::class)
    val listId: String = "",
    @SerialName("user_id")
    @Serializable(with = FlexibleStringSerializer::class)
    val userId: String = "",
    val role: String = "editor",
    @SerialName("display_name")
    val displayName: String = "",
    @SerialName("joined_at")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val joinedAt: String? = null
)

@Serializable
data class ShoppingItem(
    @Serializable(with = FlexibleStringSerializer::class)
    val id: String = "",
    @SerialName("list_id")
    @Serializable(with = FlexibleStringSerializer::class)
    val listId: String = "",
    val name: String = "",
    val category: String = "Geral",
    @Serializable(with = FlexibleDoubleSerializer::class)
    val quantity: Double = 1.0,
    val unit: String = "un",
    @SerialName("unit_price")
    @Serializable(with = FlexibleDoubleSerializer::class)
    val unitPrice: Double = 0.0,
    @SerialName("price_mode")
    val priceMode: String = "per_unit",
    @SerialName("package_size")
    val packageSize: Double? = null,
    @SerialName("package_unit")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val packageUnit: String? = null,
    @SerialName("last_unit_price")
    val lastUnitPrice: Double? = null,
    val checked: Boolean = false,
    @SerialName("checked_by")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val checkedBy: String? = null,
    @SerialName("checked_by_name")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val checkedByName: String? = null,
    @SerialName("checked_at")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val checkedAt: String? = null,
    @SerialName("claiming_by")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val claimingBy: String? = null,
    @SerialName("claiming_by_name")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val claimingByName: String? = null,
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val notes: String? = null,
    @SerialName("created_by")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val createdBy: String? = null,
    @SerialName("updated_by")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val updatedBy: String? = null,
    @SerialName("created_at")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val createdAt: String? = null,
    @SerialName("updated_at")
    @Serializable(with = FlexibleNullableStringSerializer::class)
    val updatedAt: String? = null
)

data class NormalizedUnitPrice(
    val pricePerBaseUnit: Double,
    val baseUnitLabel: String, // "kg" | "L" | "un" | "m"
    val formattedTag: String   // ex.: "R$ 14,31 / kg"
)

data class ShelfCompareOption(
    val label: String,
    val price: Double,
    val amount: Double,
    val unit: String
)

data class ShelfCompareOptionResult(
    val index: Int,
    val label: String,
    val price: Double,
    val amount: Double,
    val unit: String,
    val normalizedPrice: Double,
    val baseUnitLabel: String,
    val isWinner: Boolean,
    val savingsVsWorstPercent: Int
)

data class ShelfCompareResult(
    val dimension: CompareDimension,
    val baseUnitLabel: String,
    val options: List<ShelfCompareOptionResult>,
    val winnerIndex: Int,
    val isTie: Boolean,
    val savingsPerBaseUnit: Double,
    val savingsPercent: Int
)

data class ParsedQuickItem(
    val name: String,
    val quantity: Double = 1.0,
    val unit: String = "un",
    val unitPrice: Double = 0.0,
    val priceMode: PriceMode = PriceMode.PER_UNIT,
    val packageSize: Double? = null,
    val packageUnit: String? = null,
    val category: String = "Geral"
)

data class CategorySubtotal(
    val category: String,
    val totalCount: Int,
    val checkedCount: Int,
    val checkedAmount: Double,
    val estimatedTotal: Double
)

data class MemberContribution(
    val memberId: String,
    val memberName: String,
    val checkedCount: Int,
    val checkedAmount: Double
)

enum class ShoppingBudgetStatus {
    NONE,
    OK,
    WARNING,
    OVER
}

data class ShoppingSummary(
    val totalItems: Int = 0,
    val checkedCount: Int = 0,
    val pendingCount: Int = 0,
    val cartTotal: Double = 0.0,
    val remainingEstimatedTotal: Double = 0.0,
    val projectedTotal: Double = 0.0,
    val missingPriceInCartCount: Int = 0,
    val budgetLimit: Double? = null,
    val budgetRemaining: Double? = null,
    val budgetUsagePercent: Int = 0,
    val budgetStatus: ShoppingBudgetStatus = ShoppingBudgetStatus.NONE,
    val byCategory: List<CategorySubtotal> = emptyList(),
    val byMember: List<MemberContribution> = emptyList()
)

enum class ShoppingMutationKind {
    INSERT_ITEM,
    PATCH_CHECK,
    PATCH_CLAIM,
    PATCH_PRICE,
    PATCH_DETAILS,
    DELETE_ITEM
}

@Serializable
data class PendingShoppingMutation(
    val mutationId: String,
    val kind: ShoppingMutationKind,
    val listId: String,
    val itemId: String,
    val payloadJson: String,
    val createdAtMs: Long
)

@Serializable
data class ShoppingCacheSnapshot(
    val lists: List<ShoppingList> = emptyList(),
    val itemsByList: Map<String, List<ShoppingItem>> = emptyMap(),
    val membersByList: Map<String, List<ShoppingMember>> = emptyMap(),
    val receipts: List<ShoppingReceipt> = emptyList(),
    val receiptItems: List<ShoppingReceiptItem> = emptyList()
)

@Serializable
data class ShoppingDemoStore(
    val lists: List<ShoppingList> = emptyList(),
    val items: List<ShoppingItem> = emptyList(),
    val members: List<ShoppingMember> = emptyList(),
    val receipts: List<ShoppingReceipt> = emptyList(),
    val receiptItems: List<ShoppingReceiptItem> = emptyList()
)
