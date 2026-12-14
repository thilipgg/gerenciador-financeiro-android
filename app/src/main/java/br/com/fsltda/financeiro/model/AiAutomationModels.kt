package br.com.fsltda.financeiro.model

import java.util.UUID

data class AiFinanceDraftItem(
    val id: String = UUID.randomUUID().toString(),
    val description: String,
    val rawDescription: String? = null,
    val amount: Double,
    val type: String = "expense", // "expense" | "income"
    val category: String = "Outros",
    val date: String, // YYYY-MM-DD
    val dueDate: String? = null, // YYYY-MM-DD
    val paidStatus: String = "pending", // "paid" | "pending"
    val installmentsCount: Int = 1,
    val amountIsTotal: Boolean = true,
    val recurrence: String? = null,
    val installmentLabel: String? = null,
    val possibleDuplicate: Boolean = false,
    val duplicateReason: String? = null,
    val selected: Boolean = !possibleDuplicate
)

data class AiFinanceParseResult(
    val mode: String, // "finance_text" | "statement_import"
    val issuerBank: String? = null,
    val statementDueDate: String? = null,
    val statementTotal: Double? = null,
    val items: List<AiFinanceDraftItem> = emptyList(),
    val usedLocalFallback: Boolean = false,
    val infoBanner: String? = null
)

data class AiUploadedAttachment(
    val id: String = UUID.randomUUID().toString(),
    val fileName: String,
    val mimeType: String,
    val bytes: ByteArray
)

data class AiShoppingDraftItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val category: String = "Geral",
    val quantity: Double = 1.0,
    val unit: String = "un",
    val unitPrice: Double = 0.0,
    val priceMode: String = "per_unit",
    val packageSize: Double? = null,
    val packageUnit: String? = null,
    val selected: Boolean = true
)

data class AiShoppingBatchState(
    val isLoading: Boolean = false,
    val loadingLabel: String = "",
    val sourceLabel: String = "",
    val usedLocalFallback: Boolean = false,
    val rawText: String = "",
    val items: List<AiShoppingDraftItem> = emptyList()
)
