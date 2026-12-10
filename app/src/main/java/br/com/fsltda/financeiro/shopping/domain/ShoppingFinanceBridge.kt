package br.com.fsltda.financeiro.shopping.domain

/**
 * Gancho limpo para futura integração opcional com o Gestor Financeiro.
 * Na V1 permanece desativado ([ENABLE_FINANCE_EXPORT] = false), mantendo os dois
 * aplicativos 100% separados conforme solicitado pelo usuário.
 */
data class ShoppingExpenseExportPayload(
    val listId: String,
    val title: String,
    val totalAmount: Double,
    val dateIso: String,
    val suggestedCategory: String = "Alimentação",
    val itemCount: Int
)

fun interface ShoppingFinanceBridge {
    fun requestExportToFinance(payload: ShoppingExpenseExportPayload)

    companion object {
        const val ENABLE_FINANCE_EXPORT = false
    }
}
