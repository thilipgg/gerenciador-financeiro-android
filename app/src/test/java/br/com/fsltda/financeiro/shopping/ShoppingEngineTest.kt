package br.com.fsltda.financeiro.shopping

import br.com.fsltda.financeiro.shopping.domain.ShoppingEngine
import br.com.fsltda.financeiro.shopping.model.CompareDimension
import br.com.fsltda.financeiro.shopping.model.ShelfCompareOption
import br.com.fsltda.financeiro.shopping.model.ShoppingBudgetStatus
import br.com.fsltda.financeiro.shopping.model.ShoppingItem
import org.junit.Assert.*
import org.junit.Test

class ShoppingEngineTest {

    @Test
    fun `computeItemSubtotal handles per_unit rounding and total label mode`() {
        val milk = ShoppingItem(
            id = "1",
            name = "Leite Integral",
            quantity = 6.0,
            unit = "un",
            unitPrice = 6.49,
            priceMode = "per_unit"
        )
        assertEquals(38.94, ShoppingEngine.computeItemSubtotal(milk), 0.001)

        val beef = ShoppingItem(
            id = "2",
            name = "Patinho",
            quantity = 0.650,
            unit = "kg",
            unitPrice = 39.90,
            priceMode = "per_unit"
        )
        // 0.650 * 39.90 = 25.935 -> HALF_UP = 25.94
        assertEquals(25.94, ShoppingEngine.computeItemSubtotal(beef), 0.001)

        val closedTray = ShoppingItem(
            id = "3",
            name = "Bandeja Frango",
            quantity = 0.720,
            unit = "kg",
            unitPrice = 24.80,
            priceMode = "total"
        )
        assertEquals(24.80, ShoppingEngine.computeItemSubtotal(closedTray), 0.001)
    }

    @Test
    fun `computeNormalizedUnitPrice converts g to kg and ml to L accurately`() {
        val oliveOil = ShoppingEngine.computeNormalizedUnitPrice(
            price = 34.90,
            amount = 500.0,
            unit = "ml"
        )
        assertNotNull(oliveOil)
        assertEquals("L", oliveOil!!.baseUnitLabel)
        assertEquals(69.80, oliveOil.pricePerBaseUnit, 0.01)
        assertTrue(oliveOil.formattedTag.contains("/ L"))

        val coffee = ShoppingEngine.computeNormalizedUnitPrice(
            price = 15.96,
            amount = 400.0,
            unit = "g"
        )
        assertNotNull(coffee)
        assertEquals("kg", coffee!!.baseUnitLabel)
        assertEquals(39.90, coffee.pricePerBaseUnit, 0.01)

        val soap = ShoppingEngine.computeNormalizedUnitPrice(
            price = 22.90,
            amount = 1.6,
            unit = "kg"
        )
        assertNotNull(soap)
        assertEquals("kg", soap!!.baseUnitLabel)
        assertEquals(14.31, soap.pricePerBaseUnit, 0.01)

        val pods = ShoppingEngine.computeNormalizedUnitPrice(
            price = 18.00,
            amount = 12.0,
            unit = "un"
        )
        assertNotNull(pods)
        assertEquals("un", pods!!.baseUnitLabel)
        assertEquals(1.50, pods.pricePerBaseUnit, 0.01)
    }

    @Test
    fun `compareShelfOptions picks winner across mixed units, handles 3 options, ties, and invalid input`() {
        val mixedVolume = ShoppingEngine.compareShelfOptions(
            dimension = CompareDimension.VOLUME,
            options = listOf(
                ShelfCompareOption("Marca A 500ml", price = 34.90, amount = 500.0, unit = "ml"),
                ShelfCompareOption("Marca B 1L", price = 66.00, amount = 1.0, unit = "L")
            )
        )
        assertNotNull(mixedVolume)
        assertEquals(1, mixedVolume!!.winnerIndex)
        assertFalse(mixedVolume.isTie)
        assertEquals(3.80, mixedVolume.savingsPerBaseUnit, 0.01)
        assertEquals(5, mixedVolume.savingsPercent)
        assertTrue(mixedVolume.options[1].isWinner)

        val threeWeights = ShoppingEngine.compareShelfOptions(
            dimension = CompareDimension.WEIGHT,
            options = listOf(
                ShelfCompareOption("A", price = 10.0, amount = 400.0, unit = "g"), // 25/kg
                ShelfCompareOption("B", price = 22.0, amount = 1.0, unit = "kg"),  // 22/kg (winner)
                ShelfCompareOption("C", price = 14.0, amount = 500.0, unit = "g")  // 28/kg
            )
        )
        assertNotNull(threeWeights)
        assertEquals(1, threeWeights!!.winnerIndex)
        assertEquals(6.0, threeWeights.savingsPerBaseUnit, 0.01)

        val tie = ShoppingEngine.compareShelfOptions(
            dimension = CompareDimension.WEIGHT,
            options = listOf(
                ShelfCompareOption("A", price = 10.0, amount = 500.0, unit = "g"),
                ShelfCompareOption("B", price = 20.0, amount = 1.0, unit = "kg")
            )
        )
        assertNotNull(tie)
        assertTrue(tie!!.isTie)
        assertEquals(0.0, tie.savingsPerBaseUnit, 0.01)

        val invalid = ShoppingEngine.compareShelfOptions(
            dimension = CompareDimension.WEIGHT,
            options = listOf(
                ShelfCompareOption("A", price = 10.0, amount = 0.0, unit = "g")
            )
        )
        assertNull(invalid)
    }

    @Test
    fun `parseQuickItemInput extracts quantity, unit, price, and aisle category`() {
        val milk = ShoppingEngine.parseQuickItemInput("Leite 6x")
        assertEquals("Leite", milk.name)
        assertEquals(6.0, milk.quantity, 0.001)
        assertEquals("un", milk.unit)
        assertEquals("Laticínios", milk.category)

        val beef = ShoppingEngine.parseQuickItemInput("Patinho 0,8kg")
        assertEquals("Patinho", beef.name)
        assertEquals(0.8, beef.quantity, 0.001)
        assertEquals("kg", beef.unit)
        assertEquals("Açougue", beef.category)

        val soap = ShoppingEngine.parseQuickItemInput("Detergente 2,49")
        assertEquals("Detergente", soap.name)
        assertEquals(2.49, soap.unitPrice, 0.001)
        assertEquals("Limpeza", soap.category)
    }

    @Test
    fun `computeSummary calculates cart, remaining estimate, missing prices, budget status, and splits`() {
        val items = listOf(
            ShoppingItem(
                id = "1", name = "Arroz 5kg", category = "Mercearia",
                quantity = 1.0, unitPrice = 27.90, checked = true,
                checkedBy = "u1", checkedByName = "Filipe"
            ),
            ShoppingItem(
                id = "2", name = "Café 500g", category = "Mercearia",
                quantity = 2.0, unitPrice = 18.50, checked = true,
                checkedBy = "u2", checkedByName = "Ana"
            ),
            ShoppingItem(
                id = "3", name = "Pão", category = "Padaria",
                quantity = 1.0, unitPrice = 0.0, checked = true,
                checkedBy = "u2", checkedByName = "Ana"
            ),
            ShoppingItem(
                id = "4", name = "Leite", category = "Laticínios",
                quantity = 6.0, unitPrice = 6.00, checked = false
            )
        )

        val summaryOk = ShoppingEngine.computeSummary(items, budgetLimit = 100.0)
        assertEquals(4, summaryOk.totalItems)
        assertEquals(3, summaryOk.checkedCount)
        assertEquals(1, summaryOk.pendingCount)
        assertEquals(64.90, summaryOk.cartTotal, 0.01) // 27.90 + 37.00
        assertEquals(36.00, summaryOk.remainingEstimatedTotal, 0.01)
        assertEquals(100.90, summaryOk.projectedTotal, 0.01)
        assertEquals(1, summaryOk.missingPriceInCartCount)
        assertEquals(ShoppingBudgetStatus.OK, summaryOk.budgetStatus)
        assertEquals(2, summaryOk.byMember.size)
        assertEquals("Ana", summaryOk.byMember.first { it.memberId == "u2" }.memberName)
        assertEquals(37.00, summaryOk.byMember.first { it.memberId == "u2" }.checkedAmount, 0.01)

        val summaryWarn = ShoppingEngine.computeSummary(items, budgetLimit = 75.0)
        assertEquals(ShoppingBudgetStatus.WARNING, summaryWarn.budgetStatus)

        val summaryOver = ShoppingEngine.computeSummary(items, budgetLimit = 50.0)
        assertEquals(ShoppingBudgetStatus.OVER, summaryOver.budgetStatus)
    }

    @Test
    fun `mergeRemoteItems preserves pending local mutations and takes newer remote changes`() {
        val local = listOf(
            ShoppingItem(id = "1", name = "Arroz", unitPrice = 30.0, checked = true, updatedAt = "2026-12-10T10:00:00Z"),
            ShoppingItem(id = "2", name = "Feijão", unitPrice = 8.0, checked = false, updatedAt = "2026-12-10T10:00:00Z")
        )
        val remote = listOf(
            ShoppingItem(id = "1", name = "Arroz", unitPrice = 25.0, checked = false, updatedAt = "2026-12-10T10:01:00Z"),
            ShoppingItem(id = "2", name = "Feijão", unitPrice = 9.50, checked = true, updatedAt = "2026-12-10T10:02:00Z"),
            ShoppingItem(id = "3", name = "Açúcar", unitPrice = 4.90, checked = false, updatedAt = "2026-12-10T10:03:00Z")
        )

        val merged = ShoppingEngine.mergeRemoteItems(
            localItems = local,
            remoteItems = remote,
            pendingItemIds = setOf("1")
        )
        assertEquals(3, merged.size)
        val item1 = merged.first { it.id == "1" }
        assertTrue(item1.checked) // preserved pending local mutation
        assertEquals(30.0, item1.unitPrice, 0.01)

        val item2 = merged.first { it.id == "2" }
        assertTrue(item2.checked) // accepted remote update
        assertEquals(9.50, item2.unitPrice, 0.01)
    }

    @Test
    fun `generateShareCode uses FS- prefix and safe unambiguous characters`() {
        val codes = (1..20).map { ShoppingEngine.generateShareCode() }
        codes.forEach { code ->
            assertTrue("Código inválido: $code", code.matches(Regex("^FS-[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{4}$")))
        }
    }
}
