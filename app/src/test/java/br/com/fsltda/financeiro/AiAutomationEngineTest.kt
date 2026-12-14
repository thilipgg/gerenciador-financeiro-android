package br.com.fsltda.financeiro

import br.com.fsltda.financeiro.domain.AiAutomationEngine
import br.com.fsltda.financeiro.model.AiFinanceDraftItem
import br.com.fsltda.financeiro.model.Transaction
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class AiAutomationEngineTest {

    @Test
    fun `shouldRouteShoppingInputToAi keeps simple 1-item local and sends multi-item to AI`() {
        assertFalse(AiAutomationEngine.shouldRouteShoppingInputToAi("Patinho 800g 34,90"))
        assertFalse(AiAutomationEngine.shouldRouteShoppingInputToAi("Patinho 800 gramas 4 reais e 99"))
        assertFalse(AiAutomationEngine.shouldRouteShoppingInputToAi("Leite 6x 4,89"))

        assertTrue(AiAutomationEngine.shouldRouteShoppingInputToAi("800g de patinho, 2 leites e pão de forma"))
        assertTrue(AiAutomationEngine.shouldRouteShoppingInputToAi("Patinho 800g\n2 caixas de leite\nPão"))
        assertTrue(AiAutomationEngine.shouldRouteShoppingInputToAi("traz arroz 5kg e feijão"))
    }

    @Test
    fun `fallbackSplitShoppingText splits WhatsApp message cleanly with units and prices`() {
        val items = AiAutomationEngine.fallbackSplitShoppingText(
            "traz 800g de patinho 4,99, 2 caixas de leite e sabão líquido"
        )
        assertEquals(3, items.size)
        assertEquals("g", items[0].unit)
        assertEquals(800.0, items[0].quantity, 0.001)
        assertEquals(4.99, items[0].unitPrice, 0.001)
        assertTrue(items[1].name.contains("Leite", ignoreCase = true))
        assertTrue(items[2].name.contains("Sabão", ignoreCase = true))
    }

    @Test
    fun `detectDuplicateTransaction flags near-date matching amount and description`() {
        val existing = listOf(
            Transaction(
                id = "tx-1",
                description = "Uber Viagem (Nubank)",
                amount = 42.50,
                type = "expense",
                category = "Transporte",
                date = "2026-12-12",
                dueDate = null,
                paidStatus = "paid"
            )
        )

        val dupCandidate = AiFinanceDraftItem(
            description = "Uber",
            rawDescription = "UBER *TRIP",
            amount = 42.50,
            type = "expense",
            category = "Transporte",
            date = "2026-12-13"
        )
        assertNotNull(AiAutomationEngine.detectDuplicateTransaction(dupCandidate, existing))

        val differentAmount = dupCandidate.copy(amount = 55.00)
        assertNull(AiAutomationEngine.detectDuplicateTransaction(differentAmount, existing))

        val farDate = dupCandidate.copy(date = "2026-12-25")
        assertNull(AiAutomationEngine.detectDuplicateTransaction(farDate, existing))
    }

    @Test
    fun `parseFinanceAiResponse handles finance_text installments and statement_import duplicates`() {
        val existing = listOf(
            Transaction(
                id = "tx-dup",
                description = "Supermercado Guanabara",
                amount = 126.30,
                type = "expense",
                category = "Alimentação",
                date = "2026-12-10",
                paidStatus = "paid"
            )
        )

        val stmtJson = """
            {
              "mode": "statement_import",
              "issuer_bank": "Nubank",
              "statement_due_date": "2026-12-20",
              "statement_total": 216.20,
              "transactions": [
                {
                  "description": "Guanabara Tijuca",
                  "raw_description": "SUPERMERCADOS GUANABARA",
                  "amount": 126.30,
                  "type": "expense",
                  "category": "Alimentação",
                  "date": "2026-12-10",
                  "due_date": "2026-12-20",
                  "paid_status": "pending"
                },
                {
                  "description": "Amazon Prime (03/10)",
                  "raw_description": "AMZ*PRIME",
                  "amount": 89.90,
                  "type": "expense",
                  "category": "Outros",
                  "date": "2026-12-09",
                  "due_date": "2026-12-20",
                  "paid_status": "pending",
                  "installment_label": "03/10"
                }
              ]
            }
        """.trimIndent()

        val stmtRes = AiAutomationEngine.parseFinanceAiResponse(
            stmtJson,
            mode = "statement_import",
            existingTransactions = existing,
            today = LocalDate.of(2026, 12, 14)
        )
        assertEquals(2, stmtRes.items.size)
        assertTrue(stmtRes.items[0].possibleDuplicate)
        assertFalse(stmtRes.items[0].selected)
        assertFalse(stmtRes.items[1].possibleDuplicate)
        assertTrue(stmtRes.items[1].selected)
        assertEquals(1, stmtRes.items[1].installmentsCount)

        val textJson = """
            {
              "mode": "finance_text",
              "transactions": [
                {
                  "description": "Tênis Corrida",
                  "amount": 600.0,
                  "type": "expense",
                  "category": "Lazer",
                  "date": "2026-12-14",
                  "due_date": "2027-01-10",
                  "paid_status": "pending",
                  "installments_count": 3,
                  "amount_is_total": true
                }
              ]
            }
        """.trimIndent()
        val textRes = AiAutomationEngine.parseFinanceAiResponse(
            textJson,
            mode = "finance_text",
            existingTransactions = existing,
            today = LocalDate.of(2026, 12, 14)
        )
        assertEquals(1, textRes.items.size)
        assertEquals(3, textRes.items[0].installmentsCount)
    }

    @Test
    fun `expandSelectedToTransactionInputs expands new 3x installment and keeps statement 1-row`() {
        val items = listOf(
            AiFinanceDraftItem(
                description = "Tênis Corrida",
                amount = 600.0,
                type = "expense",
                category = "Lazer",
                date = "2026-12-14",
                dueDate = "2027-01-10",
                paidStatus = "pending",
                installmentsCount = 3,
                amountIsTotal = true,
                selected = true
            ),
            AiFinanceDraftItem(
                description = "Amazon Prime (03/10)",
                amount = 89.90,
                type = "expense",
                category = "Outros",
                date = "2026-12-09",
                dueDate = "2026-12-20",
                paidStatus = "pending",
                installmentsCount = 1,
                selected = true
            ),
            AiFinanceDraftItem(
                description = "Duplicata Ignorada",
                amount = 50.0,
                type = "expense",
                category = "Outros",
                date = "2026-12-14",
                selected = false
            )
        )

        val expanded = AiAutomationEngine.expandSelectedToTransactionInputs(items)
        assertEquals(4, expanded.size)
        assertEquals("Tênis Corrida (1/3)", expanded[0].description)
        assertEquals(200.0, expanded[0].amount, 0.001)
        assertEquals("2027-02-14", expanded[2].date)
        assertEquals("Amazon Prime (03/10)", expanded[3].description)
        assertEquals(89.90, expanded[3].amount, 0.001)
    }
}
