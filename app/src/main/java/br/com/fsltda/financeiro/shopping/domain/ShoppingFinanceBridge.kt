package br.com.fsltda.financeiro.shopping.domain

/**
 * Ponte opcional (opt-in por usuário) entre o fechamento da compra/NFC-e e o
 * Gestor Financeiro pessoal. Mantém os dois fluxos independentes até o usuário
 * marcar expressamente a opção de lançamento no encerramento.
 */
data class ShoppingExpenseExportPayload(
    val listId: String,
    val title: String,
    val totalAmount: Double,
    val dateIso: String,
    val suggestedCategory: String = "Alimentação",
    val itemCount: Int,
    val storeName: String? = null,
    val accessKey: String? = null,
    val discountAmount: Double = 0.0,
    val receiptId: String? = null
)

fun interface ShoppingFinanceBridge {
    fun requestExportToFinance(payload: ShoppingExpenseExportPayload)

    companion object {
        const val ENABLE_FINANCE_EXPORT = true
    }
}
