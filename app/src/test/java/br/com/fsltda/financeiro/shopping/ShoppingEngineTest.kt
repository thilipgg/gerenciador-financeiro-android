package br.com.fsltda.financeiro.shopping

import br.com.fsltda.financeiro.shopping.domain.ShoppingEngine
import br.com.fsltda.financeiro.shopping.model.CompareDimension
import br.com.fsltda.financeiro.shopping.model.PriceMode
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

    @Test
    fun `computeItemSubtotal and normalizedTag scale continuous g ml cm units without 1000x inflation`() {
        // Caso exato relatado: Patinho 800g a R$ 4,99/kg -> R$ 3,99 (antes dava R$ 3.992,00)
        val patinhoBarato = ShoppingItem(
            id = "p1", name = "Patinho", quantity = 800.0, unit = "g",
            unitPrice = 4.99, priceMode = "per_unit"
        )
        assertEquals(3.99, ShoppingEngine.computeItemSubtotal(patinhoBarato), 0.001)
        val tagBarato = ShoppingEngine.computeItemNormalizedTag(patinhoBarato)
        assertNotNull(tagBarato)
        assertEquals(4.99, tagBarato!!.pricePerBaseUnit, 0.001)
        assertEquals("kg", tagBarato.baseUnitLabel)
        assertEquals("R$ 4,99 / kg", tagBarato.formattedTag.replace('\u00a0', ' '))

        val patinhoGramas = ShoppingItem(
            id = "p2", name = "Patinho", quantity = 800.0, unit = "g",
            unitPrice = 49.90, priceMode = "per_unit"
        )
        val patinhoKg = patinhoGramas.copy(quantity = 0.8, unit = "kg")
        assertEquals(39.92, ShoppingEngine.computeItemSubtotal(patinhoGramas), 0.001)
        assertEquals(39.92, ShoppingEngine.computeItemSubtotal(patinhoKg), 0.001)
        assertEquals(49.90, ShoppingEngine.computeItemNormalizedTag(patinhoGramas)!!.pricePerBaseUnit, 0.001)
        assertEquals(49.90, ShoppingEngine.computeItemNormalizedTag(patinhoKg)!!.pricePerBaseUnit, 0.001)

        val patinhoEtiqueta = ShoppingItem(
            id = "p3", name = "Patinho", quantity = 800.0, unit = "g",
            unitPrice = 34.90, priceMode = "total"
        )
        assertEquals(34.90, ShoppingEngine.computeItemSubtotal(patinhoEtiqueta), 0.001)
        val tagEtiqueta = ShoppingEngine.computeItemNormalizedTag(patinhoEtiqueta)!!
        assertEquals(43.63, tagEtiqueta.pricePerBaseUnit, 0.01)
        assertEquals("R$ 43,63 / kg", tagEtiqueta.formattedTag.replace('\u00a0', ' '))

        val lata350ml = ShoppingItem(
            id = "v1", name = "Suco", quantity = 350.0, unit = "ml",
            unitPrice = 12.00, priceMode = "per_unit"
        )
        assertEquals(4.20, ShoppingEngine.computeItemSubtotal(lata350ml), 0.001)
        val tagMl = ShoppingEngine.computeItemNormalizedTag(lata350ml)!!
        assertEquals(12.00, tagMl.pricePerBaseUnit, 0.001)
        assertEquals("R$ 12,00 / L", tagMl.formattedTag.replace('\u00a0', ' '))

        val papel50cm = ShoppingItem(
            id = "m1", name = "Papel Alumínio", quantity = 50.0, unit = "cm",
            unitPrice = 10.00, priceMode = "per_unit"
        )
        assertEquals(5.00, ShoppingEngine.computeItemSubtotal(papel50cm), 0.001)
        val tagCm = ShoppingEngine.computeItemNormalizedTag(papel50cm)!!
        assertEquals(10.00, tagCm.pricePerBaseUnit, 0.001)
        assertEquals("R$ 10,00 / m", tagCm.formattedTag.replace('\u00a0', ' '))
    }

    @Test
    fun `computeItemNormalizedTag ignores stale packageSize for continuous units and keeps package math for un`() {
        val stalePkgOnGrams = ShoppingItem(
            id = "s1", name = "Patinho", quantity = 800.0, unit = "g",
            unitPrice = 4.99, priceMode = "per_unit",
            packageSize = 500.0, packageUnit = "g"
        )
        assertEquals(3.99, ShoppingEngine.computeItemSubtotal(stalePkgOnGrams), 0.001)
        val staleTag = ShoppingEngine.computeItemNormalizedTag(stalePkgOnGrams)!!
        assertEquals(4.99, staleTag.pricePerBaseUnit, 0.001)
        assertEquals("R$ 4,99 / kg", staleTag.formattedTag.replace('\u00a0', ' '))

        val cafe1Pct = ShoppingItem(
            id = "c1", name = "Café", quantity = 1.0, unit = "un",
            unitPrice = 6.50, priceMode = "per_unit",
            packageSize = 500.0, packageUnit = "g"
        )
        assertEquals(6.50, ShoppingEngine.computeItemSubtotal(cafe1Pct), 0.001)
        assertEquals("R$ 13,00 / kg", ShoppingEngine.computeItemNormalizedTag(cafe1Pct)!!.formattedTag.replace('\u00a0', ' '))

        val cafe2Pct = cafe1Pct.copy(quantity = 2.0)
        assertEquals(13.00, ShoppingEngine.computeItemSubtotal(cafe2Pct), 0.001)
        assertEquals("R$ 13,00 / kg", ShoppingEngine.computeItemNormalizedTag(cafe2Pct)!!.formattedTag.replace('\u00a0', ' '))

        val cafe2PctPromo = cafe2Pct.copy(unitPrice = 11.00, priceMode = "total")
        assertEquals(11.00, ShoppingEngine.computeItemSubtotal(cafe2PctPromo), 0.001)
        assertEquals("R$ 11,00 / kg", ShoppingEngine.computeItemNormalizedTag(cafe2PctPromo)!!.formattedTag.replace('\u00a0', ' '))

        val caps12 = ShoppingItem(
            id = "u1", name = "Cápsulas", quantity = 1.0, unit = "un",
            unitPrice = 18.00, priceMode = "per_unit",
            packageSize = 12.0, packageUnit = "un"
        )
        assertEquals(18.00, ShoppingEngine.computeItemSubtotal(caps12), 0.001)
        assertEquals("R$ 1,50 / un", ShoppingEngine.computeItemNormalizedTag(caps12)!!.formattedTag.replace('\u00a0', ' '))
    }

    @Test
    fun `smartConvertQuantity handles intuitive kg g L ml m cm and un transitions`() {
        assertEquals(800.0, ShoppingEngine.smartConvertQuantity(0.8, "kg", "g"), 0.001)
        assertEquals(800.0, ShoppingEngine.smartConvertQuantity(800.0, "kg", "g"), 0.001)
        assertEquals(0.8, ShoppingEngine.smartConvertQuantity(800.0, "g", "kg"), 0.001)
        assertEquals(1.0, ShoppingEngine.smartConvertQuantity(800.0, "g", "un"), 0.001)
        assertEquals(1500.0, ShoppingEngine.smartConvertQuantity(1.5, "L", "ml"), 0.001)
        assertEquals(0.35, ShoppingEngine.smartConvertQuantity(350.0, "ml", "L"), 0.001)
        assertEquals(200.0, ShoppingEngine.smartConvertQuantity(2.0, "m", "cm"), 0.001)
        assertEquals(1.5, ShoppingEngine.smartConvertQuantity(150.0, "cm", "m"), 0.001)
    }

    @Test
    fun `parseQuickItemInput parses spoken pt-BR voice phrases fractions prepositions and packs`() {
        ShoppingEngine.parseQuickItemInput("patinho 800g 4,99").let {
            assertEquals("Patinho", it.name)
            assertEquals(800.0, it.quantity, 0.001)
            assertEquals("g", it.unit)
            assertEquals(4.99, it.unitPrice, 0.001)
            assertEquals(PriceMode.PER_UNIT, it.priceMode)
        }

        ShoppingEngine.parseQuickItemInput("patinho 800 gramas 4,99").let {
            assertEquals("Patinho", it.name)
            assertEquals(800.0, it.quantity, 0.001)
            assertEquals("g", it.unit)
            assertEquals(4.99, it.unitPrice, 0.001)
            assertEquals(PriceMode.PER_UNIT, it.priceMode)
        }

        ShoppingEngine.parseQuickItemInput("800 gramas de patinho 4,99").let {
            assertEquals("Patinho", it.name)
            assertEquals(800.0, it.quantity, 0.001)
            assertEquals("g", it.unit)
            assertEquals(4.99, it.unitPrice, 0.001)
        }

        ShoppingEngine.parseQuickItemInput("patinho 800 gramas 4,99 o quilo").let {
            assertEquals("Patinho", it.name)
            assertEquals(800.0, it.quantity, 0.001)
            assertEquals("g", it.unit)
            assertEquals(4.99, it.unitPrice, 0.001)
            assertEquals(PriceMode.PER_UNIT, it.priceMode)
        }

        ShoppingEngine.parseQuickItemInput("patinho 800g por 34,90 etiqueta").let {
            assertEquals("Patinho", it.name)
            assertEquals(800.0, it.quantity, 0.001)
            assertEquals("g", it.unit)
            assertEquals(34.90, it.unitPrice, 0.001)
            assertEquals(PriceMode.TOTAL, it.priceMode)
        }

        ShoppingEngine.parseQuickItemInput("patinho 800g 4 reais e 99").let {
            assertEquals("Patinho", it.name)
            assertEquals(800.0, it.quantity, 0.001)
            assertEquals("g", it.unit)
            assertEquals(4.99, it.unitPrice, 0.001)
            assertEquals(PriceMode.PER_UNIT, it.priceMode)
        }

        ShoppingEngine.parseQuickItemInput("patinho 800g 4 reais e 5 centavos").let {
            assertEquals("Patinho", it.name)
            assertEquals(800.0, it.quantity, 0.001)
            assertEquals("g", it.unit)
            assertEquals(4.05, it.unitPrice, 0.001)
            assertEquals(PriceMode.PER_UNIT, it.priceMode)
        }

        ShoppingEngine.parseQuickItemInput("meio quilo de patinho 44,90").let {
            assertEquals("Patinho", it.name)
            assertEquals(500.0, it.quantity, 0.001)
            assertEquals("g", it.unit)
            assertEquals(44.90, it.unitPrice, 0.001)
            assertEquals(PriceMode.PER_UNIT, it.priceMode)
        }

        ShoppingEngine.parseQuickItemInput("leite 6 caixas 4,89").let {
            assertEquals("Leite", it.name)
            assertEquals(6.0, it.quantity, 0.001)
            assertEquals("un", it.unit)
            assertEquals(4.89, it.unitPrice, 0.001)
        }

        ShoppingEngine.parseQuickItemInput("6 caixas de leite 4,89").let {
            assertEquals("Leite", it.name)
            assertEquals(6.0, it.quantity, 0.001)
            assertEquals("un", it.unit)
            assertEquals(4.89, it.unitPrice, 0.001)
        }

        ShoppingEngine.parseQuickItemInput("café 2 pacotes 500g 18,50").let {
            assertEquals("Café", it.name)
            assertEquals(2.0, it.quantity, 0.001)
            assertEquals("un", it.unit)
            assertEquals(18.50, it.unitPrice, 0.001)
            assertEquals(500.0, it.packageSize!!, 0.001)
            assertEquals("g", it.packageUnit)
        }

        ShoppingEngine.parseQuickItemInput("patinho 1.200g 40,00").let {
            assertEquals("Patinho", it.name)
            assertEquals(1200.0, it.quantity, 0.001)
            assertEquals("g", it.unit)
            assertEquals(40.00, it.unitPrice, 0.001)
        }

        ShoppingEngine.parseQuickItemInput("Patinho 0,8 kg").let {
            assertEquals("Patinho", it.name)
            assertEquals(0.8, it.quantity, 0.001)
            assertEquals("kg", it.unit)
            assertEquals(0.0, it.unitPrice, 0.001)
        }

        ShoppingEngine.parseQuickItemInput("Patinho 800g R$ 5").let {
            assertEquals("Patinho", it.name)
            assertEquals(800.0, it.quantity, 0.001)
            assertEquals("g", it.unit)
            assertEquals(5.0, it.unitPrice, 0.001)
        }
    }

    @Test
    fun `compareShelfOptions returns null when mixing un and m base units`() {
        val mixed = ShoppingEngine.compareShelfOptions(
            dimension = CompareDimension.UNIT_COUNT,
            options = listOf(
                ShelfCompareOption("Pacote 12un", price = 18.0, amount = 12.0, unit = "un"),
                ShelfCompareOption("Rolo 30m", price = 15.0, amount = 30.0, unit = "m")
            )
        )
        assertNull(mixed)
    }

    @Test
    fun `filterItemsByQuery supports accent-insensitive multi-word search across name category and notes`() {
        val items = listOf(
            ShoppingItem(id = "1", name = "Açúcar Refinado", category = "Mercearia", notes = "União 1kg"),
            ShoppingItem(id = "2", name = "Queijo Prato Fatiado", category = "Laticínios", notes = "Polenghi"),
            ShoppingItem(id = "3", name = "Feijão Preto", category = "Mercearia", notes = null),
            ShoppingItem(id = "4", name = "Detergente Neutro", category = "Limpeza", notes = "Ypê")
        )

        assertEquals(4, ShoppingEngine.filterItemsByQuery(items, "   ").size)

        val acucar = ShoppingEngine.filterItemsByQuery(items, "acucar")
        assertEquals(listOf("1"), acucar.map { it.id })

        val multi = ShoppingEngine.filterItemsByQuery(items, "queijo polenghi")
        assertEquals(listOf("2"), multi.map { it.id })

        val byCat = ShoppingEngine.filterItemsByQuery(items, "laticinios")
        assertEquals(listOf("2"), byCat.map { it.id })

        val none = ShoppingEngine.filterItemsByQuery(items, "manteiga")
        assertTrue(none.isEmpty())
    }
}
