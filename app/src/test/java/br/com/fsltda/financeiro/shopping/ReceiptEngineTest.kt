package br.com.fsltda.financeiro.shopping

import br.com.fsltda.financeiro.shopping.domain.ReceiptEngine
import br.com.fsltda.financeiro.shopping.model.ReceiptAuditStatus
import br.com.fsltda.financeiro.shopping.model.ShoppingItem
import br.com.fsltda.financeiro.shopping.model.ShoppingReceipt
import br.com.fsltda.financeiro.shopping.model.ShoppingReceiptItem
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class ReceiptEngineTest {

    @Test
    fun `extractAccessKey and UF handle SEFAZ-RJ QR URL and formatted 44-digit keys`() {
        val rjUrl = "https://consultadfe.fazenda.rj.gov.br/consultaNFCe/QRCode?p=33261209123456000178650010004829131234567890|2|1|1|ABC123"
        val key = ReceiptEngine.extractAccessKey(rjUrl)
        assertEquals("33261209123456000178650010004829131234567890", key)
        assertEquals("RJ", ReceiptEngine.extractStateUfFromAccessKey(key))

        val formatted = "3326 1209 1234 5600 0178 6500 1000 4829 1312 3456 7890"
        assertEquals("33261209123456000178650010004829131234567890", ReceiptEngine.extractAccessKey(formatted))
        assertTrue(ReceiptEngine.resolveSefazUrl(formatted)!!.contains("consultadfe.fazenda.rj.gov.br"))
    }

    @Test
    fun `cleanReceiptProductName expands supermarket abbreviations cleanly`() {
        assertEquals(
            "Patinho Bovino",
            ReceiptEngine.cleanReceiptProductName("CARNE BOV PATIN RESF (Código: 1234)")
        )
        assertEquals(
            "Leite Integral Pirac 1L",
            ReceiptEngine.cleanReceiptProductName("LEITE UHT INT PIRAC 1L")
        )
        assertEquals(
            "Sabão em Pó",
            ReceiptEngine.cleanReceiptProductName("SAB PO")
        )
    }

    @Test
    fun `parseSefazPlainText parses Guanabara RJ receipt with wrapped totals and normalized prices`() {
        val sample = """
            SUPERMERCADOS GUANABARA LTDA
            CNPJ: 09.123.456/0001-78
            RUA URUGUAI, 415 - TIJUCA - RIO DE JANEIRO - RJ
            CARNE BOV PATIN RESF (Código: 1234)
            Qtde.: 0,800   UN: KG   Vl. Unit.: 42,90   Vl. Total 34,32
            LEITE UHT INT PIRAC 1L (Código: 5678)
            Qtde.: 6   UN: UN   Vl. Unit.: 4,29   Vl. Total
            25,74
            CHOCOLATE LACTA 90G (Código: 9999)
            Qtde.: 1   UN: UN   Vl. Unit.: 7,90   Vl. Total 7,90
            Valor total R$: 71,56
            Descontos R$: 3,60
            Valor a pagar R$: 67,96
            Forma de pagamento: Cartão de Crédito
            Chave de acesso:
            3326 1209 1234 5600 0178 6500 1000 4829 1312 3456 7890
            Emissão: 10/12/2026 16:42:10
        """.trimIndent()

        val draft = ReceiptEngine.parseSefazPlainText(sample)
        assertNotNull(draft)
        assertEquals("SUPERMERCADOS GUANABARA LTDA", draft!!.storeName)
        assertEquals("RJ", draft.stateUf)
        assertEquals("RIO DE JANEIRO", draft.storeCity)
        assertEquals("33261209123456000178650010004829131234567890", draft.accessKey)
        assertEquals(67.96, draft.totalAmount, 0.01)
        assertEquals(3.60, draft.discountAmount, 0.01)
        assertEquals(3, draft.items.size)

        val patinho = draft.items[0]
        assertEquals("Patinho Bovino", patinho.canonicalName)
        assertEquals("Açougue", patinho.category)
        assertEquals(0.8, patinho.quantity, 0.001)
        assertEquals("kg", patinho.unit)
        assertEquals(34.32, patinho.totalPrice, 0.01)
        assertEquals(42.90, patinho.normalizedUnitPrice!!, 0.01)
        assertEquals("kg", patinho.normalizedBaseUnit)

        val leite = draft.items[1]
        assertEquals(25.74, leite.totalPrice, 0.01)
        assertEquals("Laticínios", leite.category)
    }

    @Test
    fun `parseSefazDomPayload extracts structured DOM items from SEFAZ-RJ`() {
        val domJson = """
            {
              "status": "ready",
              "storeName": "Supermercados Mundial Ltda",
              "infoBlock": "CNPJ: 28.111.222/0001-99\nRIO DE JANEIRO - RJ",
              "accessKeyRaw": "33261228111222000199650020001122331987654321",
              "totalsBlock": "Valor total R$: 50,00\nValor a pagar R$: 45,00\nDescontos R$: 5,00",
              "items": [
                {
                  "rawName": "AZEITE EV GALLO 500ML",
                  "qtyRaw": "Qtde.: 1",
                  "unitRaw": "UN: UN",
                  "unitPriceRaw": "Vl. Unit.: 36,90",
                  "totalRaw": "36,90"
                }
              ],
              "bodyText": "Forma de pagamento: PIX"
            }
        """.trimIndent()

        val draft = ReceiptEngine.parseSefazDomPayload(domJson, sourceUrl = "https://consultadfe.fazenda.rj.gov.br/consultaNFCe/QRCode?p=33261228111222000199650020001122331987654321|2|1")
        assertNotNull(draft)
        assertEquals("sefaz_rj_qr", draft!!.source)
        assertEquals("RJ", draft.stateUf)
        assertEquals(45.0, draft.totalAmount, 0.01)
        assertEquals(5.0, draft.discountAmount, 0.01)
        assertEquals("PIX", draft.paymentMethod)
        assertEquals(1, draft.items.size)
        assertEquals("Mercearia", draft.items[0].category)
    }

    @Test
    fun `auditCartAgainstReceipt detects overcharges, discounts, matches, extras, and missing items`() {
        val cart = listOf(
            ShoppingItem(id = "c1", name = "Patinho", category = "Açougue", quantity = 800.0, unit = "g", unitPrice = 39.90, priceMode = "per_unit", checked = true),
            ShoppingItem(id = "c2", name = "Leite Integral", category = "Laticínios", quantity = 6.0, unit = "un", unitPrice = 4.89, priceMode = "per_unit", checked = true),
            ShoppingItem(id = "c3", name = "Arroz 5kg", category = "Mercearia", quantity = 1.0, unit = "un", unitPrice = 27.90, priceMode = "per_unit", checked = true),
            ShoppingItem(id = "c4", name = "Detergente Líquido", category = "Limpeza", quantity = 2.0, unit = "un", unitPrice = 2.50, priceMode = "per_unit", checked = true)
        )
        val draft = ReceiptEngine.parseReceiptFromEdgeJson(
            """
            {
              "receipt": {
                "store_name": "Guanabara Tijuca",
                "subtotal_amount": 99.46,
                "discount_amount": 3.60,
                "total_amount": 95.86,
                "items": [
                  {"raw_name": "CARNE BOV PATIN", "canonical_name": "Patinho Bovino", "category": "Açougue", "quantity": 0.8, "unit": "kg", "unit_price": 42.90, "discount": 0, "total_price": 34.32},
                  {"raw_name": "LEITE INT 1L", "canonical_name": "Leite Integral", "category": "Laticínios", "quantity": 6, "unit": "un", "unit_price": 4.29, "discount": 3.60, "total_price": 25.74},
                  {"raw_name": "ARROZ TP 1 5KG", "canonical_name": "Arroz Tipo 1", "category": "Mercearia", "quantity": 1, "unit": "un", "unit_price": 27.90, "discount": 0, "total_price": 27.90},
                  {"raw_name": "CHOCOLATE 90G", "canonical_name": "Chocolate 90g", "category": "Mercearia", "quantity": 1, "unit": "un", "unit_price": 7.90, "discount": 0, "total_price": 7.90}
                ]
              }
            }
            """.trimIndent()
        )!!

        val report = ReceiptEngine.auditCartAgainstReceipt(cart, draft)
        assertEquals(1, report.overchargedCount)
        assertEquals(1, report.discountedCount)
        assertEquals(1, report.matchedOkCount)
        assertEquals(1, report.extraCount)
        assertEquals(1, report.missingCount)

        val patinhoRow = report.rows.first { it.status == ReceiptAuditStatus.OVERCHARGED }
        assertEquals(2.40, patinhoRow.deltaAmount, 0.01)

        val leiteRow = report.rows.first { it.status == ReceiptAuditStatus.DISCOUNTED }
        assertEquals(-3.60, leiteRow.deltaAmount, 0.01)

        val extraRow = report.rows.first { it.status == ReceiptAuditStatus.EXTRA_IN_RECEIPT }
        assertEquals(7.90, extraRow.receiptTotal, 0.01)
    }

    @Test
    fun `price insights, item hints, corridor XRay, and replenishment compute accurately`() {
        val nowMs = Instant.parse("2026-12-10T18:00:00Z").toEpochMilli()
        val d50 = Instant.ofEpochMilli(nowMs - 50L * 86_400_000L).toString()
        val d20 = Instant.ofEpochMilli(nowMs - 20L * 86_400_000L).toString()

        val receipts = listOf(
            ShoppingReceipt(id = "r1", storeName = "Assaí", issuedAt = d50, totalAmount = 60.0),
            ShoppingReceipt(id = "r2", storeName = "Guanabara", issuedAt = d20, totalAmount = 48.0)
        )
        val receiptItems = listOf(
            ShoppingReceiptItem(id = "i1", receiptId = "r1", rawName = "PATINHO", canonicalName = "Patinho Bovino", category = "Açougue", quantity = 1.0, unit = "kg", unitPrice = 38.0, totalPrice = 38.0, normalizedUnitPrice = 38.0, normalizedBaseUnit = "kg"),
            ShoppingReceiptItem(id = "i2", receiptId = "r1", rawName = "CAFE 500G", canonicalName = "Café Torrado", category = "Mercearia", quantity = 1.0, unit = "kg", unitPrice = 22.0, totalPrice = 22.0, normalizedUnitPrice = 22.0, normalizedBaseUnit = "kg"),
            ShoppingReceiptItem(id = "i3", receiptId = "r2", rawName = "PATINHO", canonicalName = "Patinho Bovino", category = "Açougue", quantity = 1.0, unit = "kg", unitPrice = 40.0, totalPrice = 40.0, normalizedUnitPrice = 40.0, normalizedBaseUnit = "kg"),
            ShoppingReceiptItem(id = "i4", receiptId = "r2", rawName = "SABONETE", canonicalName = "Sabonete", category = "Higiene", quantity = 4.0, unit = "un", unitPrice = 2.0, totalPrice = 8.0, normalizedUnitPrice = 2.0, normalizedBaseUnit = "un")
        )

        val insights = ReceiptEngine.computeProductPriceInsights(receipts, receiptItems)
        val patinhoInsight = insights.first { it.displayName == "Patinho Bovino" }
        assertEquals(38.0, patinhoInsight.minPrice, 0.01)
        assertEquals("Assaí", patinhoInsight.cheapestStore)
        assertEquals(39.0, patinhoInsight.averagePrice, 0.01)

        val hints = ReceiptEngine.computeItemPriceHints(
            items = listOf(ShoppingItem(id = "c1", name = "Patinho", quantity = 800.0, unit = "g", unitPrice = 44.0, priceMode = "per_unit")),
            insights = insights,
            nowEpochMs = nowMs
        )
        assertTrue(hints["c1"]!!.isHigherThanHistory)
        assertTrue(hints["c1"]!!.text.contains("Assaí"))

        val xray30 = ReceiptEngine.computeCorridorXRay(receipts, receiptItems, daysWindow = 30, nowEpochMs = nowMs)
        assertEquals(1, xray30.receiptCount)
        assertEquals(48.0, xray30.totalSpent, 0.01)

        val xray90 = ReceiptEngine.computeCorridorXRay(receipts, receiptItems, daysWindow = 90, nowEpochMs = nowMs)
        assertEquals(2, xray90.receiptCount)
        assertEquals(108.0, xray90.totalSpent, 0.01)

        val suggestions = ReceiptEngine.computeReplenishmentSuggestions(
            receipts = receipts,
            receiptItems = receiptItems,
            activeItems = emptyList(),
            nowEpochMs = nowMs
        )
        // Patinho apareceu 2x (há 50d e há 20d -> ciclo 30d, última há 20d -> 20 >= 22.5 false; ainda lista sugestão)
        assertEquals(1, suggestions.size)
        assertEquals("Patinho Bovino", suggestions[0].name)
        assertEquals(30, suggestions[0].avgCycleDays)
    }

    @Test
    fun `resolveSefazUrl canonicalizes legacy www4 and nfce RJ hosts to consultadfe HTTPS`() {
        val tail = "/consultaNFCe/QRCode?p=33261209123456000178650010004829131234567890|2|1|1|ABC123"
        val expected = "https://consultadfe.fazenda.rj.gov.br$tail"

        assertEquals(expected, ReceiptEngine.resolveSefazUrl("http://www4.fazenda.rj.gov.br$tail"))
        assertEquals(expected, ReceiptEngine.resolveSefazUrl("https://www4.fazenda.rj.gov.br$tail"))
        assertEquals(expected, ReceiptEngine.resolveSefazUrl("http://nfce.fazenda.rj.gov.br$tail"))
        assertEquals(expected, ReceiptEngine.resolveSefazUrl("www4.fazenda.rj.gov.br$tail"))

        val withNewline = "http://www4.fazenda.rj.gov.br/consultaNFCe/QRCode?p=33261209123456000178650010004829131234567890\n|2|1|1|ABC123"
        assertEquals(expected, ReceiptEngine.resolveSefazUrl(withNewline))

        // URLs de outras UFs permanecem intactas (apenas upgrade para HTTPS)
        val spUrl = "http://www.nfce.fazenda.sp.gov.br/qrcode?p=35261200000000000000650010000000011000000010|2|1|1|ZZZ"
        assertEquals(spUrl.replace("http://", "https://"), ReceiptEngine.resolveSefazUrl(spUrl))
    }

    @Test
    fun `parseSefazDomPayload rejects blocked WAF status cleanly`() {
        val blockedJson = """
            {
              "status": "blocked",
              "message": "SEFAZ-RJ bloqueou o IP desta rede.",
              "items": [],
              "bodyText": "Nosso serviço de segurança da informação bloqueia acessos provenientes desses endereços IP."
            }
        """.trimIndent()
        assertNull(ReceiptEngine.parseSefazDomPayload(blockedJson, "https://consultadfe.fazenda.rj.gov.br/consultaNFCe/QRCode?p=123"))
    }

    @Test
    fun `auditCartAgainstReceipt matches generic cart names like Queijo with specific receipt names like Queijo Prato Fatiado`() {
        val cart = listOf(
            ShoppingItem(id = "q1", name = "Queijo", category = "Laticínios", quantity = 1.0, unit = "un", unitPrice = 18.00, priceMode = "per_unit", checked = true),
            ShoppingItem(id = "a1", name = "Arroz", category = "Mercearia", quantity = 1.0, unit = "un", unitPrice = 28.00, priceMode = "per_unit", checked = false)
        )
        val draft = ReceiptEngine.parseReceiptFromEdgeJson(
            """
            {
              "receipt": {
                "store_name": "Mundial Tijuca",
                "total_amount": 47.40,
                "items": [
                  {"raw_name": "QJO PRATO FATIADO POLENGHI 200G", "canonical_name": "Queijo Prato Fatiado Polenghi 200g", "category": "Laticínios", "quantity": 1, "unit": "un", "unit_price": 21.50, "discount": 0, "total_price": 21.50},
                  {"raw_name": "ARROZ BRANCO TIO JOAO TP1 5KG", "canonical_name": "Arroz Branco Tio Joao 5kg", "category": "Mercearia", "quantity": 1, "unit": "un", "unit_price": 25.90, "discount": 0, "total_price": 25.90}
                ]
              }
            }
            """.trimIndent()
        )!!

        val report = ReceiptEngine.auditCartAgainstReceipt(cart, draft)
        assertEquals(0, report.extraCount)
        assertEquals(1, report.overchargedCount)
        assertEquals(1, report.discountedCount)

        val queijoRow = report.rows.first { it.cartItem?.id == "q1" }
        assertEquals(ReceiptAuditStatus.OVERCHARGED, queijoRow.status)
        assertEquals(3.50, queijoRow.deltaAmount, 0.01)
        assertTrue(queijoRow.detailText.contains("Queijo"))

        val arrozRow = report.rows.first { it.cartItem?.id == "a1" }
        assertEquals(ReceiptAuditStatus.DISCOUNTED, arrozRow.status)
        assertEquals(-2.10, arrozRow.deltaAmount, 0.01)
    }

    @Test
    fun `smart matching separates different varieties and pairs optimally when cart has both generic and specific items`() {
        val cart = listOf(
            ShoppingItem(id = "q_gen", name = "Queijo", category = "Laticínios", quantity = 1.0, unit = "un", unitPrice = 15.00, priceMode = "per_unit", checked = true),
            ShoppingItem(id = "q_prato", name = "Queijo Prato", category = "Laticínios", quantity = 1.0, unit = "un", unitPrice = 20.00, priceMode = "per_unit", checked = true)
        )
        val draft = ReceiptEngine.parseReceiptFromEdgeJson(
            """
            {
              "receipt": {
                "store_name": "Zona Sul",
                "total_amount": 38.00,
                "items": [
                  {"raw_name": "QUEIJO PRATO FATIADO 200G", "canonical_name": "Queijo Prato Fatiado 200g", "category": "Laticínios", "quantity": 1, "unit": "un", "unit_price": 22.00, "discount": 0, "total_price": 22.00},
                  {"raw_name": "QUEIJO MINAS FRESCAL", "canonical_name": "Queijo Minas Frescal", "category": "Laticínios", "quantity": 1, "unit": "un", "unit_price": 16.00, "discount": 0, "total_price": 16.00}
                ]
              }
            }
            """.trimIndent()
        )!!

        val report = ReceiptEngine.auditCartAgainstReceipt(cart, draft)
        assertEquals(2, report.overchargedCount)
        val pratoRow = report.rows.first { it.displayName.contains("Prato") }
        val minasRow = report.rows.first { it.displayName.contains("Minas") }
        assertEquals("q_prato", pratoRow.cartItem?.id)
        assertEquals("q_gen", minasRow.cartItem?.id)

        // Variedades específicas distintas NÃO devem cruzar entre si
        val pratoVsMussarela = ReceiptEngine.productMatchScore(
            listOf("queijo", "prato"),
            listOf("queijo", "mussarela")
        )
        assertTrue("Queijo Prato não deve casar com Queijo Mussarela (score=$pratoVsMussarela)", pratoVsMussarela < 0.50)
    }

    @Test
    fun `fuzzy price insights group similar market names and auditCartAgainstReceipt surfaces historical deltas`() {
        val t1 = "2026-12-01T12:00:00Z"
        val t2 = "2026-12-10T12:00:00Z"
        val receipts = listOf(
            ShoppingReceipt(id = "r1", storeName = "Guanabara", issuedAt = t1, totalAmount = 44.0),
            ShoppingReceipt(id = "r2", storeName = "Mundial", issuedAt = t2, totalAmount = 49.0)
        )
        val receiptItems = listOf(
            ShoppingReceiptItem(id = "i1", receiptId = "r1", rawName = "QUEIJO PRATO FATIADO", canonicalName = "Queijo Prato Fatiado", category = "Laticínios", quantity = 1.0, unit = "kg", unitPrice = 44.0, totalPrice = 44.0, normalizedUnitPrice = 44.0, normalizedBaseUnit = "kg"),
            ShoppingReceiptItem(id = "i2", receiptId = "r2", rawName = "QUEIJO", canonicalName = "Queijo", category = "Laticínios", quantity = 1.0, unit = "kg", unitPrice = 49.0, totalPrice = 49.0, normalizedUnitPrice = 49.0, normalizedBaseUnit = "kg"),
            ShoppingReceiptItem(id = "i3", receiptId = "r1", rawName = "QUEIJO MUSSARELA", canonicalName = "Queijo Mussarela", category = "Laticínios", quantity = 1.0, unit = "kg", unitPrice = 39.0, totalPrice = 39.0, normalizedUnitPrice = 39.0, normalizedBaseUnit = "kg")
        )

        val insights = ReceiptEngine.computeProductPriceInsights(receipts, receiptItems)
        // Queijo Prato + Queijo genérico agrupados em 1 grupo (2 pontos), Mussarela separado (1 ponto)
        assertEquals(2, insights.size)
        val pratoInsight = insights.first { it.displayName.contains("Prato") }
        assertEquals(2, pratoInsight.points.size)
        assertEquals(44.0, pratoInsight.minPrice, 0.01)
        assertEquals("Guanabara", pratoInsight.cheapestStore)
        assertEquals(2, pratoInsight.marketRanking.size)

        // Ao ler uma nova nota mesmo com carrinho VAZIO, o comparativo histórico aparece direto na auditoria
        val newDraft = ReceiptEngine.parseReceiptFromEdgeJson(
            """
            {
              "receipt": {
                "store_name": "Assaí",
                "total_amount": 84.00,
                "items": [
                  {"raw_name": "QJO PRATO LANCHE", "canonical_name": "Queijo Prato", "category": "Laticínios", "quantity": 1.0, "unit": "kg", "unit_price": 40.00, "discount": 0, "total_price": 40.00},
                  {"raw_name": "QUEIJO MUSSARELA", "canonical_name": "Queijo Mussarela", "category": "Laticínios", "quantity": 1.0, "unit": "kg", "unit_price": 44.00, "discount": 0, "total_price": 44.00}
                ]
              }
            }
            """.trimIndent()
        )!!

        val audit = ReceiptEngine.auditCartAgainstReceipt(emptyList(), newDraft, insights)
        assertEquals(2, audit.historyMatchedCount)
        assertEquals(1, audit.historyCheaperCount)
        assertEquals(1, audit.historyMoreExpensiveCount)

        val pratoAuditRow = audit.rows.first { it.displayName.contains("Prato") }
        assertTrue(pratoAuditRow.historyIsLower)
        assertTrue(pratoAuditRow.historyBadgeLabel!!.contains("Menor preço"))

        val mussAuditRow = audit.rows.first { it.displayName.contains("Mussarela") }
        assertTrue(mussAuditRow.historyIsHigher)
        assertTrue(mussAuditRow.historyBadgeLabel!!.contains("↑"))
    }
}
