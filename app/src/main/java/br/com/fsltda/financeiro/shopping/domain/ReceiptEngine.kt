package br.com.fsltda.financeiro.shopping.domain

import br.com.fsltda.financeiro.domain.FinanceEngine
import br.com.fsltda.financeiro.shopping.model.CorridorSpendRow
import br.com.fsltda.financeiro.shopping.model.CorridorXRay
import br.com.fsltda.financeiro.shopping.model.ItemPriceHint
import br.com.fsltda.financeiro.shopping.model.MarketPriceRank
import br.com.fsltda.financeiro.shopping.model.ParsedReceiptDraft
import br.com.fsltda.financeiro.shopping.model.ParsedReceiptItemDraft
import br.com.fsltda.financeiro.shopping.model.ProductPriceInsight
import br.com.fsltda.financeiro.shopping.model.ProductPricePoint
import br.com.fsltda.financeiro.shopping.model.ReceiptAuditReport
import br.com.fsltda.financeiro.shopping.model.ReceiptAuditRow
import br.com.fsltda.financeiro.shopping.model.ReceiptAuditStatus
import br.com.fsltda.financeiro.shopping.model.ReplenishmentSuggestion
import br.com.fsltda.financeiro.shopping.model.ShoppingItem
import br.com.fsltda.financeiro.shopping.model.ShoppingReceipt
import br.com.fsltda.financeiro.shopping.model.ShoppingReceiptItem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Motor puro de regras de Cupom Fiscal (NFC-e RJ / Foto IA / Auditoria / Histórico / Raio-X).
 * Zero dependências android.* para ser 100% testável em JVM.
 */
object ReceiptEngine {

    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val UF_CODES = mapOf(
        "11" to "RO", "12" to "AC", "13" to "AM", "14" to "RR", "15" to "PA", "16" to "AP",
        "17" to "TO", "21" to "MA", "22" to "PI", "23" to "CE", "24" to "RN", "25" to "PB",
        "26" to "PE", "27" to "AL", "28" to "SE", "29" to "BA", "31" to "MG", "32" to "ES",
        "33" to "RJ", "35" to "SP", "41" to "PR", "42" to "SC", "43" to "RS", "50" to "MS",
        "51" to "MT", "52" to "GO", "53" to "DF"
    )

    val SEFAZ_RJ_DOM_EXTRACTOR_JS: String = """
        (function() {
          try {
            var docs = [document];
            try {
              var iframes = document.querySelectorAll('iframe');
              for (var i = 0; i < iframes.length; i++) {
                try {
                  if (iframes[i].contentDocument && iframes[i].contentDocument.body) {
                    docs.push(iframes[i].contentDocument);
                  }
                } catch (_err) {}
              }
            } catch (_err) {}

            var bodyParts = [];
            var rows = [];
            var storeEl = null;
            var infoTexts = [];
            var keyEl = null;
            var lineTotals = [];

            for (var dIdx = 0; dIdx < docs.length; dIdx++) {
              var d = docs[dIdx];
              if (d.body && d.body.innerText) {
                bodyParts.push(d.body.innerText);
              }
              var foundRows = Array.prototype.slice.call(d.querySelectorAll('#tabResult tr, table#tabResult tr, tr[id^="Item"]'));
              for (var r = 0; r < foundRows.length; r++) {
                rows.push(foundRows[r]);
              }
              if (!storeEl) storeEl = d.querySelector('#u20, .txtTopo');
              var infos = Array.prototype.slice.call(d.querySelectorAll('.text, .txtCenter')).map(function(el) {
                return el.innerText.trim();
              }).filter(Boolean);
              for (var j = 0; j < infos.length; j++) infoTexts.push(infos[j]);
              if (!keyEl) keyEl = d.querySelector('.chave');
              var totals = Array.prototype.slice.call(d.querySelectorAll('#linhaTotal')).map(function(el) {
                return el.innerText.replace(/\s+/g, ' ').trim();
              });
              for (var t = 0; t < totals.length; t++) lineTotals.push(totals[t]);
            }

            var bodyText = bodyParts.join('\n');
            var hasBlocked = /(?:bloqueia\s+acessos|endere[çc]o\s+IP\s+atual\s+esteja\s+listado|cat[aá]logos\s+internacionais|OuvERJ)/i.test(bodyText);
            if (hasBlocked && rows.length === 0) {
              return JSON.stringify({ status: 'blocked', message: 'SEFAZ-RJ bloqueou o IP desta rede.', items: [], bodyText: bodyText.slice(0, 1500) });
            }

            var hasCaptcha = false;
            for (var cIdx = 0; cIdx < docs.length; cIdx++) {
              if (docs[cIdx].querySelector('iframe[src*="recaptcha"], iframe[src*="hcaptcha"], iframe[src*="turnstile"], .g-recaptcha, .h-captcha, #captcha, [id*="captcha" i], [name*="captcha" i]')) {
                hasCaptcha = true;
                break;
              }
            }
            if (!hasCaptcha) {
              hasCaptcha = /não\s+sou\s+um\s+rob[oô]|digite\s+os\s+caracteres|texto\s+da\s+imagem/i.test(bodyText);
            }

            if (hasCaptcha && rows.length === 0) {
              return JSON.stringify({ status: 'captcha', items: [], bodyText: bodyText.slice(0, 2000) });
            }

            var items = rows.map(function(tr) {
              var nameEl = tr.querySelector('.txtTit, .txtTit2');
              var qtyEl = tr.querySelector('.Rqtd');
              var unitEl = tr.querySelector('.RUN');
              var unitPriceEl = tr.querySelector('.RvlUnit');
              var totalEl = tr.querySelector('.valor');
              if (!nameEl && !totalEl) return null;
              return {
                rawName: nameEl ? nameEl.innerText.trim() : '',
                qtyRaw: qtyEl ? qtyEl.innerText.trim() : '1',
                unitRaw: unitEl ? unitEl.innerText.trim() : 'un',
                unitPriceRaw: unitPriceEl ? unitPriceEl.innerText.trim() : '0',
                totalRaw: totalEl ? totalEl.innerText.trim() : '0'
              };
            }).filter(Boolean);

            if (items.length === 0 && !/Qtde\.?\s*:|Vl\.?\s*Unit\.?|CNPJ|Chave de acesso|Valor total|Valor a pagar/i.test(bodyText)) {
              return JSON.stringify({ status: 'loading', items: [], bodyText: '' });
            }

            return JSON.stringify({
              status: 'ready',
              storeName: storeEl ? storeEl.innerText.trim() : '',
              infoBlock: infoTexts.join('\n'),
              accessKeyRaw: keyEl ? keyEl.innerText.trim() : '',
              totalsBlock: lineTotals.join('\n'),
              items: items,
              bodyText: bodyText.slice(0, 24000)
            });
          } catch (e) {
            return JSON.stringify({ status: 'error', message: String(e), items: [] });
          }
        })();
    """.trimIndent()

    fun extractAccessKey(input: String?): String? {
        if (input.isNullOrBlank()) return null
        val urlParamMatch = Regex("""[?&]p=(\d{44})""").find(input)
        if (urlParamMatch != null) return urlParamMatch.groupValues[1]

        val contiguous = Regex("""\b(\d{44})\b""").find(input)
        if (contiguous != null) return contiguous.groupValues[1]

        val grouped = Regex("""(?:\d[\s.\-]*){44}""").findAll(input)
        for (match in grouped) {
            val digits = match.value.filter { it.isDigit() }
            if (digits.length == 44) return digits
        }

        val allDigits = input.filter { it.isDigit() }
        return if (allDigits.length == 44) allDigits else null
    }

    fun extractStateUfFromAccessKey(accessKey: String?): String? {
        val clean = accessKey?.filter { it.isDigit() } ?: return null
        if (clean.length < 2) return null
        return UF_CODES[clean.substring(0, 2)]
    }

    fun resolveSefazUrl(rawInput: String): String? {
        val cleaned = rawInput.trim().replace(Regex("""[\r\n]+"""), "")
        if (cleaned.isBlank()) return null

        val withScheme = when {
            cleaned.startsWith("http://", ignoreCase = true) -> "https://" + cleaned.substring(7)
            cleaned.startsWith("https://", ignoreCase = true) -> cleaned
            Regex("""^(?:www4|nfce|consultadfe)\.fazenda\.rj\.gov\.br""", RegexOption.IGNORE_CASE).containsMatchIn(cleaned) ->
                "https://$cleaned"
            else -> null
        }
        if (withScheme != null) {
            return withScheme.replace(
                Regex("""^https://(?:www4|nfce)\.fazenda\.rj\.gov\.br""", RegexOption.IGNORE_CASE),
                "https://consultadfe.fazenda.rj.gov.br"
            )
        }

        val key = extractAccessKey(cleaned) ?: return null
        val uf = extractStateUfFromAccessKey(key)
        return when (uf) {
            "RJ" -> "https://consultadfe.fazenda.rj.gov.br/consultaDFe/paginas/consultaChaveAcesso.faces"
            else -> "https://consultadfe.fazenda.rj.gov.br/consultaDFe/paginas/consultaChaveAcesso.faces"
        }
    }

    fun normalizeReceiptUnit(raw: String?): String {
        val clean = stripAccents(raw.orEmpty())
            .lowercase(Locale.ROOT)
            .replace("un:", "")
            .replace("unid", "")
            .replace(".", "")
            .trim()
        return when (clean) {
            "kg", "kilo", "quilo", "kgs" -> "kg"
            "g", "gr", "grama", "gramas" -> "g"
            "l", "lt", "lts", "litro", "litros" -> "L"
            "ml", "mls" -> "ml"
            "m", "mt", "metro", "metros" -> "m"
            "cm" -> "cm"
            else -> "un"
        }
    }

    fun cleanReceiptProductName(rawName: String): String {
        var working = rawName.trim()
            .replace(Regex("""\(?\s*C[oó]digo:\s*[^)]+\)?""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+"""), " ")
            .trim()

        if (working.isBlank()) return ""

        val replacements = listOf(
            Regex("""\bCARNE\s+BOV(?:INA)?\s+PATIN(?:HO)?\b""", RegexOption.IGNORE_CASE) to "Patinho Bovino",
            Regex("""\bPATIN\b""", RegexOption.IGNORE_CASE) to "Patinho",
            Regex("""\bFILE\s+FRANG(?:O)?\b""", RegexOption.IGNORE_CASE) to "Filé de Frango",
            Regex("""\bLEITE\s+UHT\s+INT(?:EGRAL)?\b""", RegexOption.IGNORE_CASE) to "Leite Integral",
            Regex("""\bLEITE\s+UHT\s+DESN(?:ATADO)?\b""", RegexOption.IGNORE_CASE) to "Leite Desnatado",
            Regex("""\bAZ(?:EITE)?\s+E\.?V\.?\b""", RegexOption.IGNORE_CASE) to "Azeite Extra Virgem",
            Regex("""\bDET(?:ERGENTE)?\s+LIQ(?:UIDO)?\b""", RegexOption.IGNORE_CASE) to "Detergente Líquido",
            Regex("""\bSAB(?:AO)?\s+PO\b""", RegexOption.IGNORE_CASE) to "Sabão em Pó",
            Regex("""\bPAP(?:EL)?\s+HIG(?:IENICO)?\b""", RegexOption.IGNORE_CASE) to "Papel Higiênico",
            Regex("""\bCAFE\s+TORR?(?:ADO)?(?:\s+MOI(?:DO)?)?\b""", RegexOption.IGNORE_CASE) to "Café Torrado",
            Regex("""\bARR(?:OZ)?\s+TP\s*1\b""", RegexOption.IGNORE_CASE) to "Arroz Tipo 1",
            Regex("""\bMUSSAR(?:ELA)?\b""", RegexOption.IGNORE_CASE) to "Queijo Mussarela",
            Regex("""\b(?:QJO|QUEIJ)\b""", RegexOption.IGNORE_CASE) to "Queijo",
            Regex("""\bREFRIG\b""", RegexOption.IGNORE_CASE) to "Refrigerante",
            Regex("""\bACUC\b""", RegexOption.IGNORE_CASE) to "Açúcar",
            Regex("""\bFEIJ\b""", RegexOption.IGNORE_CASE) to "Feijão",
            Regex("""\bMACARR\b""", RegexOption.IGNORE_CASE) to "Macarrão",
            Regex("""\bMANTEIG\b""", RegexOption.IGNORE_CASE) to "Manteiga",
            Regex("""\bMARG\b""", RegexOption.IGNORE_CASE) to "Margarina",
            Regex("""\bIOG\b""", RegexOption.IGNORE_CASE) to "Iogurte",
            Regex("""\bLING\b""", RegexOption.IGNORE_CASE) to "Linguiça",
            Regex("""\bBISC\b""", RegexOption.IGNORE_CASE) to "Biscoito",
            Regex("""\bCHOC\b""", RegexOption.IGNORE_CASE) to "Chocolate",
            Regex("""\bCERV\b""", RegexOption.IGNORE_CASE) to "Cerveja",
            Regex("""\bRESF(?:RIADA|RIADO)?\b""", RegexOption.IGNORE_CASE) to "",
            Regex("""\bCONG(?:ELADA|ELADO)?\b""", RegexOption.IGNORE_CASE) to "",
            Regex("""\bBOV\b""", RegexOption.IGNORE_CASE) to "Bovino",
            Regex("""\bINT\b""", RegexOption.IGNORE_CASE) to "Integral",
            Regex("""\bPCT\b""", RegexOption.IGNORE_CASE) to "",
            Regex("""\bVD\b""", RegexOption.IGNORE_CASE) to "",
            Regex("""\bKG\s*$""", RegexOption.IGNORE_CASE) to "",
            Regex("""\bUN\s*$""", RegexOption.IGNORE_CASE) to ""
        )
        for ((regex, rep) in replacements) {
            working = regex.replace(working, rep)
        }
        working = working.replace(Regex("""\s+"""), " ").trim(' ', '-', '/', '.')
        if (working.isBlank()) working = rawName.trim()

        val lowercaseWords = setOf("de", "do", "da", "dos", "das", "e", "em", "com", "para", "por")
        return working.lowercase(FinanceEngine.LOCALE_PT_BR)
            .split(" ")
            .filter { it.isNotBlank() }
            .mapIndexed { idx, word ->
                when {
                    Regex("""^\d+(?:[,.]\d+)?l$""").matches(word) -> word.dropLast(1) + "L"
                    Regex("""^\d+(?:[,.]\d+)?(?:g|kg|ml|m|cm|un)$""").matches(word) -> word
                    idx > 0 && word in lowercaseWords -> word
                    else -> word.replaceFirstChar {
                        if (it.isLowerCase()) it.titlecase(FinanceEngine.LOCALE_PT_BR) else it.toString()
                    }
                }
            }
            .joinToString(" ")
    }

    fun normalizeProductKey(name: String): String {
        val cleaned = cleanReceiptProductName(name)
        val ascii = stripAccents(cleaned.ifBlank { name }).lowercase(Locale.ROOT)
        val stopWords = setOf(
            "de", "do", "da", "dos", "das", "e", "com", "para", "sem",
            "tipo", "tp", "bovino", "bov", "resf", "cong", "uht", "pirac",
            "gallo", "italac", "parmalat", "eleg", "liquido", "liq", "po",
            "vidro", "lata", "fardo", "saco", "pct", "cx", "pote", "frasco",
            "fatiado", "fatiada", "fat", "bandeja", "bdj", "peca", "pedaco",
            "lanche", "tradicional", "trad", "unid", "emb", "pack",
            "kg", "g", "gr", "ml", "l", "lt", "un"
        )
        val tokens = ascii
            .replace(Regex("""\b\d+(?:[.,]\d+)?\s*(?:kg|g|gr|ml|l|lt|m|cm|un)?\b"""), " ")
            .replace(Regex("""[^a-z0-9\s]"""), " ")
            .split(Regex("""\s+"""))
            .filter { it.length >= 2 && it !in stopWords }
            .distinct()
        return if (tokens.isEmpty()) ascii.replace(Regex("""[^a-z0-9]"""), "") else tokens.joinToString(" ")
    }

    fun parseSefazDomPayload(payloadJson: String, sourceUrl: String? = null): ParsedReceiptDraft? {
        val root = runCatching { jsonParser.parseToJsonElement(payloadJson) as? JsonObject }.getOrNull()
            ?: return null
        val status = root["status"]?.jsonPrimitive?.contentOrNull ?: ""
        if (status == "captcha" || status == "loading" || status == "error" || status == "blocked") return null

        val storeNameRaw = root["storeName"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val infoBlock = root["infoBlock"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val totalsBlock = root["totalsBlock"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val bodyText = root["bodyText"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val accessKey = extractAccessKey(root["accessKeyRaw"]?.jsonPrimitive?.contentOrNull)
            ?: extractAccessKey(sourceUrl)
            ?: extractAccessKey(bodyText)
        val stateUf = extractStateUfFromAccessKey(accessKey) ?: "RJ"

        val itemsArray = root["items"] as? JsonArray
        val domItems = itemsArray?.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val rawName = obj["rawName"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
            if (rawName.isBlank()) return@mapNotNull null
            val qty = parseFirstNumber(obj["qtyRaw"]?.jsonPrimitive?.contentOrNull).takeIf { it > 0.0 } ?: 1.0
            val unit = normalizeReceiptUnit(obj["unitRaw"]?.jsonPrimitive?.contentOrNull)
            val totalPrice = parseFirstNumber(obj["totalRaw"]?.jsonPrimitive?.contentOrNull)
            var unitPrice = parseFirstNumber(obj["unitPriceRaw"]?.jsonPrimitive?.contentOrNull)
            if (unitPrice <= 0.0 && totalPrice > 0.0) {
                val billing = if (ShoppingEngine.isContinuousMeasureUnit(unit)) {
                    ShoppingEngine.effectiveBillingQuantity(qty, unit)
                } else {
                    qty
                }
                unitPrice = ShoppingEngine.roundMoney(totalPrice / billing.coerceAtLeast(0.001))
            }
            buildReceiptItemDraft(
                rawName = rawName,
                canonicalOverride = null,
                categoryOverride = null,
                quantity = qty,
                unit = unit,
                unitPrice = unitPrice,
                discount = 0.0,
                totalPrice = totalPrice
            )
        }.orEmpty()

        if (domItems.isEmpty() && bodyText.isNotBlank()) {
            return parseSefazPlainText(bodyText, sourceUrl = sourceUrl, source = "sefaz_rj_qr")
        }
        if (domItems.isEmpty()) return null

        val combinedMeta = "$infoBlock\n$totalsBlock\n$bodyText"
        val parsedMeta = extractReceiptMetaFromText(combinedMeta)
        val itemsSum = ShoppingEngine.roundMoney(domItems.sumOf { it.totalPrice })
        val total = parsedMeta.totalAmount.takeIf { it > 0.0 } ?: itemsSum
        val discount = parsedMeta.discountAmount
        val subtotal = parsedMeta.subtotalAmount.takeIf { it > 0.0 }
            ?: ShoppingEngine.roundMoney(total + discount)

        return ParsedReceiptDraft(
            source = "sefaz_rj_qr",
            storeName = storeNameRaw.ifBlank { parsedMeta.storeName.ifBlank { "Supermercado (NFC-e RJ)" } },
            storeCnpj = parsedMeta.storeCnpj,
            storeCity = parsedMeta.storeCity,
            stateUf = stateUf,
            accessKey = accessKey,
            issuedAtIso = parsedMeta.issuedAtIso.ifBlank { Instant.now().toString() },
            subtotalAmount = subtotal,
            discountAmount = discount,
            totalAmount = total,
            paymentMethod = parsedMeta.paymentMethod,
            rawUrl = sourceUrl,
            items = domItems
        )
    }

    fun parseSefazPlainText(
        rawText: String,
        sourceUrl: String? = null,
        source: String = "pasted_text"
    ): ParsedReceiptDraft? {
        val text = rawText.trim()
        if (text.length < 12) return null

        val lines = text.lines().map { it.replace(Regex("""\s+"""), " ").trim() }
        val accessKey = extractAccessKey(text) ?: extractAccessKey(sourceUrl)
        val stateUf = extractStateUfFromAccessKey(accessKey) ?: "RJ"
        val meta = extractReceiptMetaFromText(text)

        val itemMetaLineRegex = Regex(
            """Qtde\.?\s*:?\s*([\d.,]+)\s*(?:UN\s*:?\s*([A-Za-zÀ-ÿ]{1,8}))?(?:.*?(?:Vl\.?\s*Unit\.?|V\.?\s*Unit)\s*:?\s*(?:R\$\s*)?([\d.,]+))?(?:.*?(?:Vl\.?\s*Total|Valor\s+Total|Total)\s*:?\s*(?:R\$\s*)?([\d.,]+)?)?""",
            RegexOption.IGNORE_CASE
        )

        val items = mutableListOf<ParsedReceiptItemDraft>()
        var lastCandidateName = ""

        var idx = 0
        while (idx < lines.size) {
            val line = lines[idx]
            if (line.isBlank()) {
                idx++
                continue
            }

            val metaMatch = itemMetaLineRegex.find(line)
            if (metaMatch != null && lastCandidateName.isNotBlank()) {
                val qty = FinanceEngine.parseAmount(metaMatch.groupValues[1]).takeIf { it > 0.0 } ?: 1.0
                val unit = normalizeReceiptUnit(metaMatch.groupValues[2].ifBlank { "un" })
                var unitPrice = FinanceEngine.parseAmount(metaMatch.groupValues[3])
                var totalPrice = FinanceEngine.parseAmount(metaMatch.groupValues[4])
                if (totalPrice <= 0.0 && idx + 1 < lines.size) {
                    val nextNum = parsePureMoneyLine(lines[idx + 1])
                    if (nextNum > 0.0) {
                        totalPrice = nextNum
                        idx++
                    }
                }
                if (totalPrice <= 0.0) {
                    val trailingMoney = Regex("""(\d+[,.]\d{2})\s*$""").find(line)
                    if (trailingMoney != null) {
                        totalPrice = FinanceEngine.parseAmount(trailingMoney.groupValues[1])
                    }
                }
                if (unitPrice <= 0.0 && totalPrice > 0.0) {
                    val factorQty = if (ShoppingEngine.isContinuousMeasureUnit(unit)) {
                        ShoppingEngine.effectiveBillingQuantity(qty, unit)
                    } else qty
                    unitPrice = ShoppingEngine.roundMoney(totalPrice / factorQty.coerceAtLeast(0.001))
                }
                if (totalPrice <= 0.0 && unitPrice > 0.0) {
                    totalPrice = ShoppingEngine.roundMoney(
                        (if (ShoppingEngine.isContinuousMeasureUnit(unit)) {
                            ShoppingEngine.effectiveBillingQuantity(qty, unit)
                        } else qty) * unitPrice
                    )
                }

                items.add(
                    buildReceiptItemDraft(
                        rawName = lastCandidateName,
                        canonicalOverride = null,
                        categoryOverride = null,
                        quantity = qty,
                        unit = unit,
                        unitPrice = unitPrice,
                        discount = 0.0,
                        totalPrice = totalPrice
                    )
                )
                lastCandidateName = ""
                idx++
                continue
            }

            val looksLikeHeaderOrFooter = Regex(
                """^(?:DOCUMENTO\s+AUXILIAR|DANFE|CNPJ|IE:|Qtd\.?\s+total|Valor\s+total|Valor\s+a\s+pagar|Desconto|Forma\s+de\s+pagamento|Troco|Consulte\s+pela|Chave\s+de\s+acesso|Protocolo|Consumidor|Emiss[aã]o|\d{44}$|(?:\d{4}\s+){5,})""",
                RegexOption.IGNORE_CASE
            ).containsMatchIn(line)

            if (!looksLikeHeaderOrFooter && line.any { it.isLetter() } && parsePureMoneyLine(line) == 0.0) {
                lastCandidateName = line
            }
            idx++
        }

        if (items.isEmpty() && meta.totalAmount <= 0.0) return null

        val itemsSum = ShoppingEngine.roundMoney(items.sumOf { it.totalPrice })
        val total = meta.totalAmount.takeIf { it > 0.0 } ?: itemsSum
        val discount = meta.discountAmount
        val subtotal = meta.subtotalAmount.takeIf { it > 0.0 } ?: ShoppingEngine.roundMoney(total + discount)

        return ParsedReceiptDraft(
            source = source,
            storeName = meta.storeName.ifBlank { "Supermercado (NFC-e RJ)" },
            storeCnpj = meta.storeCnpj,
            storeCity = meta.storeCity,
            stateUf = stateUf,
            accessKey = accessKey,
            issuedAtIso = meta.issuedAtIso.ifBlank { Instant.now().toString() },
            subtotalAmount = subtotal,
            discountAmount = discount,
            totalAmount = total,
            paymentMethod = meta.paymentMethod,
            rawUrl = sourceUrl,
            items = items
        )
    }

    fun parseReceiptFromEdgeJson(responseJson: String): ParsedReceiptDraft? {
        val root = runCatching { jsonParser.parseToJsonElement(responseJson) as? JsonObject }.getOrNull()
            ?: return null
        val recObj = (root["receipt"] as? JsonObject) ?: root
        val rawItems = recObj["items"] as? JsonArray ?: return null

        val items = rawItems.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val rawName = obj["raw_name"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
            val canonicalName = obj["canonical_name"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
            if (rawName.isBlank() && canonicalName.isBlank()) return@mapNotNull null
            val qty = obj["quantity"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0.0 } ?: 1.0
            val unit = normalizeReceiptUnit(obj["unit"]?.jsonPrimitive?.contentOrNull)
            val discount = obj["discount"]?.jsonPrimitive?.doubleOrNull?.coerceAtLeast(0.0) ?: 0.0
            val unitPrice = obj["unit_price"]?.jsonPrimitive?.doubleOrNull?.coerceAtLeast(0.0) ?: 0.0
            val totalPrice = obj["total_price"]?.jsonPrimitive?.doubleOrNull?.coerceAtLeast(0.0) ?: 0.0
            val pkgSize = obj["package_size"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0.0 }
            val pkgUnit = obj["package_unit"]?.jsonPrimitive?.contentOrNull?.let(::normalizeReceiptUnit)
            val cat = obj["category"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it in ShoppingEngine.AISLE_CATEGORIES }

            buildReceiptItemDraft(
                rawName = rawName.ifBlank { canonicalName },
                canonicalOverride = canonicalName.ifBlank { null },
                categoryOverride = cat,
                quantity = qty,
                unit = unit,
                unitPrice = unitPrice,
                discount = discount,
                totalPrice = totalPrice,
                packageSize = pkgSize,
                packageUnit = pkgUnit
            )
        }

        val total = ShoppingEngine.roundMoney(
            recObj["total_amount"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0.0 }
                ?: items.sumOf { it.totalPrice }
        )
        val discount = ShoppingEngine.roundMoney(
            recObj["discount_amount"]?.jsonPrimitive?.doubleOrNull?.coerceAtLeast(0.0) ?: 0.0
        )
        val subtotal = ShoppingEngine.roundMoney(
            recObj["subtotal_amount"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0.0 }
                ?: (total + discount)
        )
        val accessKey = extractAccessKey(recObj["access_key"]?.jsonPrimitive?.contentOrNull)
        val rawIssued = recObj["issued_at"]?.jsonPrimitive?.contentOrNull
        val issuedIso = normalizeIssuedAtIso(rawIssued)

        return ParsedReceiptDraft(
            source = recObj["source"]?.jsonPrimitive?.contentOrNull ?: "ai_photo",
            storeName = recObj["store_name"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
                .ifBlank { "Supermercado" },
            storeCnpj = recObj["store_cnpj"]?.jsonPrimitive?.contentOrNull?.trim()?.ifBlank { null },
            storeCity = recObj["store_city"]?.jsonPrimitive?.contentOrNull?.trim()?.ifBlank { null },
            stateUf = recObj["state_uf"]?.jsonPrimitive?.contentOrNull?.trim()?.uppercase(Locale.ROOT)
                ?.ifBlank { null } ?: extractStateUfFromAccessKey(accessKey) ?: "RJ",
            accessKey = accessKey,
            issuedAtIso = issuedIso,
            subtotalAmount = subtotal,
            discountAmount = discount,
            totalAmount = total,
            paymentMethod = recObj["payment_method"]?.jsonPrimitive?.contentOrNull?.trim()?.ifBlank { null },
            items = items
        )
    }

    private data class HistoricalComparison(
        val deltaPercent: Int?,
        val badgeLabel: String,
        val detailText: String,
        val isHigher: Boolean,
        val isLower: Boolean
    )

    private fun buildHistoricalComparison(
        recItem: ParsedReceiptItemDraft,
        historicalInsights: List<ProductPriceInsight>
    ): HistoricalComparison? {
        if (historicalInsights.isEmpty() || recItem.totalPrice <= 0.0) return null
        val recTokens = tokenizeProductKey(recItem.canonicalName.ifBlank { recItem.rawName })
        if (recTokens.isEmpty()) return null

        val normCalc = if (recItem.normalizedUnitPrice != null && recItem.normalizedUnitPrice > 0.0 && !recItem.normalizedBaseUnit.isNullOrBlank()) {
            recItem.normalizedUnitPrice to recItem.normalizedBaseUnit
        } else {
            val calc = ShoppingEngine.computeNormalizedUnitPrice(recItem.totalPrice, recItem.quantity, recItem.unit)
            if (calc != null && calc.pricePerBaseUnit > 0.0) {
                calc.pricePerBaseUnit to calc.baseUnitLabel
            } else {
                null
            }
        } ?: return null

        val (recNormPrice, recBaseUnit) = normCalc
        val compatible = historicalInsights.filter { it.baseUnitLabel == recBaseUnit }
        val pool = compatible.ifEmpty { historicalInsights }

        var bestScore = 0.0
        var matched: ProductPriceInsight? = null
        for (ins in pool) {
            val insTokens = ins.productKey.split(" ").filter { it.isNotBlank() }
            val score = productMatchScore(recTokens, insTokens)
            if (score > bestScore) {
                bestScore = score
                matched = ins
            }
        }
        val best = matched?.takeIf { bestScore >= 0.55 } ?: return null

        if (best.baseUnitLabel != recBaseUnit) {
            return HistoricalComparison(
                deltaPercent = null,
                badgeLabel = "Histórico (${best.cheapestStore})",
                detailText = "Menor registrado: ${FinanceEngine.formatCurrency(best.minPrice)}/${best.baseUnitLabel} em ${best.cheapestStore}.",
                isHigher = false,
                isLower = false
            )
        }

        val baseRef = best.latestPrice.takeIf { it > 0.0 } ?: best.averagePrice
        val pctDiff = if (baseRef > 0.0) {
            (((recNormPrice - baseRef) / baseRef) * 100.0).roundToInt()
        } else 0

        val isNewRecordLow = best.minPrice > 0.0 && recNormPrice < best.minPrice * 0.985
        return when {
            isNewRecordLow -> {
                val pctTag = if (pctDiff < 0) "↓ ${abs(pctDiff)}%" else "recorde"
                HistoricalComparison(
                    deltaPercent = pctDiff,
                    badgeLabel = "Menor preço ($pctTag)",
                    detailText = "Novo menor preço! Antes: ${FinanceEngine.formatCurrency(best.minPrice)}/${best.baseUnitLabel} (${best.cheapestStore}).",
                    isHigher = false,
                    isLower = true
                )
            }
            pctDiff <= -4 -> HistoricalComparison(
                deltaPercent = pctDiff,
                badgeLabel = "↓ ${abs(pctDiff)}% vs última nota",
                detailText = "Última: ${FinanceEngine.formatCurrency(best.latestPrice)}/${best.baseUnitLabel} (${best.latestStore}) • Menor: ${FinanceEngine.formatCurrency(best.minPrice)} (${best.cheapestStore}).",
                isHigher = false,
                isLower = true
            )
            pctDiff >= 4 -> HistoricalComparison(
                deltaPercent = pctDiff,
                badgeLabel = "↑ $pctDiff% vs última nota",
                detailText = "Última: ${FinanceEngine.formatCurrency(best.latestPrice)}/${best.baseUnitLabel} (${best.latestStore}) • Menor: ${FinanceEngine.formatCurrency(best.minPrice)} (${best.cheapestStore}).",
                isHigher = true,
                isLower = false
            )
            else -> HistoricalComparison(
                deltaPercent = pctDiff,
                badgeLabel = "Na média histórica",
                detailText = "Menor registrado: ${FinanceEngine.formatCurrency(best.minPrice)}/${best.baseUnitLabel} (${best.cheapestStore}).",
                isHigher = false,
                isLower = false
            )
        }
    }

    fun auditCartAgainstReceipt(
        cartItems: List<ShoppingItem>,
        draft: ParsedReceiptDraft,
        historicalInsights: List<ProductPriceInsight> = emptyList()
    ): ReceiptAuditReport {
        val rows = mutableListOf<ReceiptAuditRow>()

        // Emparelhamento global ótimo (maior pontuação primeiro, priorizando itens com preço/marcados)
        data class MatchPair(
            val recIndex: Int,
            val cartItem: ShoppingItem,
            val score: Double,
            val hasPrice: Boolean,
            val checked: Boolean
        )

        val allPairs = mutableListOf<MatchPair>()
        draft.items.forEachIndexed { idx, recItem ->
            val recTokens = tokenizeProductKey(recItem.canonicalName.ifBlank { recItem.rawName })
            if (recTokens.isEmpty()) return@forEachIndexed
            for (c in cartItems) {
                val cTokens = tokenizeProductKey(c.name)
                val score = productMatchScore(recTokens, cTokens)
                if (score >= 0.50) {
                    allPairs.add(
                        MatchPair(
                            recIndex = idx,
                            cartItem = c,
                            score = score,
                            hasPrice = c.unitPrice > 0.0,
                            checked = c.checked
                        )
                    )
                }
            }
        }

        allPairs.sortWith(
            compareByDescending<MatchPair> { it.score }
                .thenByDescending { it.hasPrice }
                .thenByDescending { it.checked }
        )

        val matchedByRecIndex = HashMap<Int, ShoppingItem>()
        val usedCartIds = HashSet<String>()
        for (pair in allPairs) {
            if (pair.recIndex !in matchedByRecIndex && pair.cartItem.id !in usedCartIds) {
                matchedByRecIndex[pair.recIndex] = pair.cartItem
                usedCartIds.add(pair.cartItem.id)
            }
        }

        for ((idx, recItem) in draft.items.withIndex()) {
            val matchedCart = matchedByRecIndex[idx]
            val hist = buildHistoricalComparison(recItem, historicalInsights)
            if (matchedCart != null) {
                val cartSub = ShoppingEngine.computeItemSubtotal(matchedCart)
                val receiptTot = ShoppingEngine.roundMoney(recItem.totalPrice)
                val delta = ShoppingEngine.roundMoney(receiptTot - cartSub)
                val hasCartPrice = matchedCart.unitPrice > 0.0
                val status = when {
                    !hasCartPrice -> ReceiptAuditStatus.MATCHED_OK
                    delta > 0.05 -> ReceiptAuditStatus.OVERCHARGED
                    delta < -0.05 -> ReceiptAuditStatus.DISCOUNTED
                    else -> ReceiptAuditStatus.MATCHED_OK
                }
                val badge = when {
                    !hasCartPrice -> "Preço importado"
                    status == ReceiptAuditStatus.OVERCHARGED -> "+${FinanceEngine.formatCurrency(delta)} acima"
                    status == ReceiptAuditStatus.DISCOUNTED -> "Desconto ${FinanceEngine.formatCurrency(abs(delta))}"
                    else -> "Conferido ✓"
                }
                val cartRefSuffix = if (!matchedCart.name.equals(recItem.canonicalName, ignoreCase = true)) {
                    " (lista: \"${matchedCart.name}\")"
                } else ""
                val detail = when {
                    !hasCartPrice -> "Item da lista$cartRefSuffix sem preço; atualizado para ${FinanceEngine.formatCurrency(receiptTot)} da nota."
                    status == ReceiptAuditStatus.OVERCHARGED -> "No caixa passou ${FinanceEngine.formatCurrency(receiptTot)} vs ${FinanceEngine.formatCurrency(cartSub)} anotado$cartRefSuffix."
                    status == ReceiptAuditStatus.DISCOUNTED -> "Economia na nota em relação a ${FinanceEngine.formatCurrency(cartSub)} anotado$cartRefSuffix."
                    else -> "Valor conferido 100% com o carrinho$cartRefSuffix."
                }
                rows.add(
                    ReceiptAuditRow(
                        id = "row_${idx}_${matchedCart.id}",
                        displayName = "${recItem.canonicalName} (${ShoppingEngine.formatQuantity(recItem.quantity, recItem.unit)})",
                        category = recItem.category,
                        status = status,
                        cartItem = matchedCart,
                        receiptItem = recItem,
                        cartSubtotal = cartSub,
                        receiptTotal = receiptTot,
                        deltaAmount = delta,
                        badgeLabel = badge,
                        detailText = detail,
                        historyDeltaPercent = hist?.deltaPercent,
                        historyBadgeLabel = hist?.badgeLabel,
                        historyDetailText = hist?.detailText,
                        historyIsHigher = hist?.isHigher == true,
                        historyIsLower = hist?.isLower == true
                    )
                )
            } else {
                rows.add(
                    ReceiptAuditRow(
                        id = "extra_${idx}",
                        displayName = "${recItem.canonicalName} (${ShoppingEngine.formatQuantity(recItem.quantity, recItem.unit)})",
                        category = recItem.category,
                        status = ReceiptAuditStatus.EXTRA_IN_RECEIPT,
                        receiptItem = recItem,
                        cartSubtotal = 0.0,
                        receiptTotal = ShoppingEngine.roundMoney(recItem.totalPrice),
                        deltaAmount = ShoppingEngine.roundMoney(recItem.totalPrice),
                        badgeLabel = "Extra +${FinanceEngine.formatCurrency(recItem.totalPrice)}",
                        detailText = "Item no cupom que não estava na lista.",
                        historyDeltaPercent = hist?.deltaPercent,
                        historyBadgeLabel = hist?.badgeLabel,
                        historyDetailText = hist?.detailText,
                        historyIsHigher = hist?.isHigher == true,
                        historyIsLower = hist?.isLower == true
                    )
                )
            }
        }

        // Itens marcados no carrinho que não apareceram na nota
        for (missing in cartItems.filter { it.checked && it.id !in usedCartIds }) {
            val cartSub = ShoppingEngine.computeItemSubtotal(missing)
            rows.add(
                ReceiptAuditRow(
                    id = "miss_${missing.id}",
                    displayName = "${missing.name} (${ShoppingEngine.formatQuantity(missing.quantity, missing.unit)})",
                    category = missing.category,
                    status = ReceiptAuditStatus.MISSING_IN_RECEIPT,
                    cartItem = missing,
                    cartSubtotal = cartSub,
                    receiptTotal = 0.0,
                    deltaAmount = ShoppingEngine.roundMoney(-cartSub),
                    badgeLabel = "Fora da nota",
                    detailText = "Estava no carrinho, mas não apareceu no cupom."
                )
            )
        }

        val cartSum = ShoppingEngine.roundMoney(
            cartItems.filter { it.checked }.sumOf { ShoppingEngine.computeItemSubtotal(it) }
                .takeIf { it > 0.0 } ?: cartItems.sumOf { ShoppingEngine.computeItemSubtotal(it) }
        )
        val receiptTotal = ShoppingEngine.roundMoney(draft.totalAmount)
        val sortedRows = rows.sortedWith(
            compareBy<ReceiptAuditRow> {
                when (it.status) {
                    ReceiptAuditStatus.OVERCHARGED -> 0
                    ReceiptAuditStatus.DISCOUNTED -> 1
                    ReceiptAuditStatus.EXTRA_IN_RECEIPT -> 2
                    ReceiptAuditStatus.MISSING_IN_RECEIPT -> 3
                    ReceiptAuditStatus.MATCHED_OK -> 4
                }
            }.thenBy { it.displayName }
        )

        return ReceiptAuditReport(
            draft = draft,
            cartTotal = cartSum,
            receiptTotal = receiptTotal,
            discountTotal = ShoppingEngine.roundMoney(draft.discountAmount),
            netDelta = ShoppingEngine.roundMoney(receiptTotal - cartSum),
            overchargedCount = sortedRows.count { it.status == ReceiptAuditStatus.OVERCHARGED },
            discountedCount = sortedRows.count { it.status == ReceiptAuditStatus.DISCOUNTED },
            matchedOkCount = sortedRows.count { it.status == ReceiptAuditStatus.MATCHED_OK },
            extraCount = sortedRows.count { it.status == ReceiptAuditStatus.EXTRA_IN_RECEIPT },
            missingCount = sortedRows.count { it.status == ReceiptAuditStatus.MISSING_IN_RECEIPT },
            rows = sortedRows,
            historyMatchedCount = sortedRows.count { it.historyBadgeLabel != null },
            historyCheaperCount = sortedRows.count { it.historyIsLower },
            historyMoreExpensiveCount = sortedRows.count { it.historyIsHigher }
        )
    }

    fun computeProductPriceInsights(
        receipts: List<ShoppingReceipt>,
        receiptItems: List<ShoppingReceiptItem>
    ): List<ProductPriceInsight> {
        if (receipts.isEmpty() || receiptItems.isEmpty()) return emptyList()
        val receiptMap = receipts.associateBy { it.id }

        data class Entry(
            val item: ShoppingReceiptItem,
            val receipt: ShoppingReceipt,
            val epochMs: Long,
            val normPrice: Double,
            val baseUnit: String,
            val productKey: String,
            val tokens: List<String>
        )

        val entries = receiptItems.mapNotNull { it ->
            val rec = receiptMap[it.receiptId] ?: return@mapNotNull null
            val normPrice = it.normalizedUnitPrice?.takeIf { p -> p > 0.0 }
                ?: ShoppingEngine.computeNormalizedUnitPrice(it.totalPrice, it.quantity, it.unit)?.pricePerBaseUnit
                ?: return@mapNotNull null
            val baseUnit = it.normalizedBaseUnit?.ifBlank { null }
                ?: ShoppingEngine.computeNormalizedUnitPrice(it.totalPrice, it.quantity, it.unit)?.baseUnitLabel
                ?: "un"
            val key = normalizeProductKey(it.canonicalName.ifBlank { it.rawName })
            val tokens = key.split(" ").filter { t -> t.isNotBlank() }
            if (key.isBlank() || tokens.isEmpty()) return@mapNotNull null
            Entry(it, rec, parseEpochMs(rec.issuedAt), normPrice, baseUnit, key, tokens)
        }

        // Agrupamento inteligente por similaridade de nome + mesma unidade base
        // Processa nomes mais específicos primeiro para que "Queijo Prato" e "Queijo Mussarela" fiquem separados,
        // mas "Queijo" genérico ou abreviações se unam ao grupo correspondente.
        class ProductCluster(
            val representativeKey: String,
            val representativeTokens: List<String>,
            val baseUnit: String,
            val items: MutableList<Entry> = mutableListOf()
        )

        val clusters = mutableListOf<ProductCluster>()
        val orderedEntries = entries.sortedWith(
            compareByDescending<Entry> { it.tokens.size }.thenByDescending { it.epochMs }
        )

        for (entry in orderedEntries) {
            var bestCluster: ProductCluster? = null
            var bestScore = 0.0
            for (cluster in clusters) {
                if (cluster.baseUnit != entry.baseUnit) continue
                val score = productMatchScore(entry.tokens, cluster.representativeTokens)
                if (score > bestScore) {
                    bestScore = score
                    bestCluster = cluster
                }
            }
            if (bestCluster != null && bestScore >= 0.65) {
                bestCluster.items.add(entry)
            } else {
                clusters.add(
                    ProductCluster(
                        representativeKey = entry.productKey,
                        representativeTokens = entry.tokens,
                        baseUnit = entry.baseUnit,
                        items = mutableListOf(entry)
                    )
                )
            }
        }

        return clusters.map { cluster ->
            val sorted = cluster.items.sortedBy { it.epochMs }
            val latest = sorted.last()
            val displayEntry = sorted.maxWithOrNull(
                compareBy<Entry> { it.tokens.size }.thenBy { it.epochMs }
            ) ?: latest
            val avg = ShoppingEngine.roundMoney(sorted.map { it.normPrice }.average())
            val minEntry = sorted.minBy { it.normPrice }
            val byStore = sorted.groupBy { it.receipt.storeName.ifBlank { "Mercado" } }
            val minAcrossStores = byStore.minOf { (_, sList) -> sList.minOf { it.normPrice } }
            val rankings = byStore.map { (store, sList) ->
                val best = sList.minBy { it.normPrice }
                MarketPriceRank(
                    storeName = store,
                    bestPrice = ShoppingEngine.roundMoney(best.normPrice),
                    baseUnitLabel = latest.baseUnit,
                    lastSeenIso = best.receipt.issuedAt,
                    isCheapest = abs(best.normPrice - minAcrossStores) < 0.01
                )
            }.sortedBy { it.bestPrice }

            ProductPriceInsight(
                productKey = cluster.representativeKey,
                displayName = displayEntry.item.canonicalName.ifBlank { displayEntry.item.rawName },
                category = displayEntry.item.category.ifBlank { "Geral" },
                baseUnitLabel = cluster.baseUnit,
                averagePrice = avg,
                minPrice = ShoppingEngine.roundMoney(minEntry.normPrice),
                cheapestStore = minEntry.receipt.storeName.ifBlank { "Mercado" },
                latestPrice = ShoppingEngine.roundMoney(latest.normPrice),
                latestStore = latest.receipt.storeName.ifBlank { "Mercado" },
                latestEpochMs = latest.epochMs,
                points = sorted.takeLast(8).map {
                    ProductPricePoint(
                        issuedAtIso = it.receipt.issuedAt,
                        epochMs = it.epochMs,
                        storeName = it.receipt.storeName.ifBlank { "Mercado" },
                        unitPrice = ShoppingEngine.roundMoney(it.normPrice),
                        baseUnitLabel = it.baseUnit
                    )
                },
                marketRanking = rankings
            )
        }.sortedByDescending { it.latestEpochMs }
    }

    fun computeItemPriceHints(
        items: List<ShoppingItem>,
        insights: List<ProductPriceInsight>,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Map<String, ItemPriceHint> {
        if (items.isEmpty() || insights.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, ItemPriceHint>()

        for (item in items) {
            val itemTokens = tokenizeProductKey(item.name)
            if (itemTokens.isEmpty()) continue
            val matched = insights.maxByOrNull { ins ->
                productMatchScore(itemTokens, ins.productKey.split(" ").filter { it.isNotBlank() })
            }?.takeIf { ins ->
                productMatchScore(itemTokens, ins.productKey.split(" ").filter { it.isNotBlank() }) >= 0.50
            } ?: continue

            val currentNorm = ShoppingEngine.computeItemNormalizedTag(item)
            val daysAgo = ((nowEpochMs - matched.latestEpochMs).coerceAtLeast(0L) / 86_400_000L).toInt()
            val whenText = when {
                daysAgo <= 0 -> "hoje"
                daysAgo == 1 -> "ontem"
                else -> "há $daysAgo dias"
            }

            if (currentNorm == null || currentNorm.baseUnitLabel != matched.baseUnitLabel) {
                result[item.id] = ItemPriceHint(
                    itemId = item.id,
                    text = "Menor: ${FinanceEngine.formatCurrency(matched.minPrice)}/${matched.baseUnitLabel} (${matched.cheapestStore})",
                    isHigherThanHistory = false,
                    isLowerThanHistory = false
                )
            } else {
                val baseRef = matched.latestPrice.takeIf { it > 0.0 } ?: matched.averagePrice
                val pctDiff = if (baseRef > 0.0) {
                    (((currentNorm.pricePerBaseUnit - baseRef) / baseRef) * 100.0).roundToInt()
                } else 0
                val hintText = when {
                    pctDiff >= 4 -> "↑ $pctDiff% vs $whenText • Menor: ${FinanceEngine.formatCurrency(matched.minPrice)}/${matched.baseUnitLabel} (${matched.cheapestStore})"
                    pctDiff <= -4 -> "↓ ${abs(pctDiff)}% abaixo de $whenText"
                    else -> "Na média • Menor: ${FinanceEngine.formatCurrency(matched.minPrice)}/${matched.baseUnitLabel}"
                }
                result[item.id] = ItemPriceHint(
                    itemId = item.id,
                    text = hintText,
                    isHigherThanHistory = pctDiff >= 4,
                    isLowerThanHistory = pctDiff <= -4
                )
            }
        }
        return result
    }

    fun computeCorridorXRay(
        receipts: List<ShoppingReceipt>,
        receiptItems: List<ShoppingReceiptItem>,
        daysWindow: Int = 30,
        nowEpochMs: Long = System.currentTimeMillis()
    ): CorridorXRay {
        val cutoffMs = nowEpochMs - daysWindow.toLong() * 86_400_000L
        val windowReceipts = receipts.filter { parseEpochMs(it.issuedAt) >= cutoffMs }
        val receiptIds = windowReceipts.map { it.id }.toSet()
        val windowItems = receiptItems.filter { it.receiptId in receiptIds }
        val itemsSum = ShoppingEngine.roundMoney(windowItems.sumOf { it.totalPrice })
        val total = itemsSum.takeIf { it > 0.0 } ?: ShoppingEngine.roundMoney(windowReceipts.sumOf { it.totalAmount })

        val rows = windowItems
            .groupBy { it.category.ifBlank { "Geral" } }
            .map { (cat, list) ->
                val catTotal = ShoppingEngine.roundMoney(list.sumOf { it.totalPrice })
                val pct = if (total > 0.0) ((catTotal / total) * 100.0).roundToInt().coerceIn(0, 100) else 0
                CorridorSpendRow(
                    category = cat,
                    totalAmount = catTotal,
                    percent = pct
                )
            }
            .sortedByDescending { it.totalAmount }

        return CorridorXRay(
            daysWindow = daysWindow,
            receiptCount = windowReceipts.size,
            totalSpent = total,
            rows = rows
        )
    }

    fun computeReplenishmentSuggestions(
        receipts: List<ShoppingReceipt>,
        receiptItems: List<ShoppingReceiptItem>,
        activeItems: List<ShoppingItem>,
        nowEpochMs: Long = System.currentTimeMillis()
    ): List<ReplenishmentSuggestion> {
        if (receipts.isEmpty() || receiptItems.isEmpty()) return emptyList()
        val receiptMap = receipts.associateBy { it.id }
        val activeKeys = activeItems.map { normalizeProductKey(it.name) }.toSet()

        data class HistEntry(
            val item: ShoppingReceiptItem,
            val epochMs: Long,
            val key: String
        )

        val grouped = receiptItems.mapNotNull { it ->
            val rec = receiptMap[it.receiptId] ?: return@mapNotNull null
            val key = normalizeProductKey(it.canonicalName.ifBlank { it.rawName })
            if (key.isBlank()) return@mapNotNull null
            HistEntry(it, parseEpochMs(rec.issuedAt), key)
        }.groupBy { it.key }

        val suggestions = mutableListOf<ReplenishmentSuggestion>()
        for ((key, list) in grouped) {
            if (activeKeys.any { ak ->
                    ak == key || productMatchScore(ak.split(" ").filter { it.isNotBlank() }, key.split(" ").filter { it.isNotBlank() }) >= 0.70
                }
            ) {
                continue
            }
            val distinctVisits = list.sortedBy { it.epochMs }
            if (distinctVisits.size < 2) continue

            val firstMs = distinctVisits.first().epochMs
            val last = distinctVisits.last()
            val spanDays = ((last.epochMs - firstMs) / 86_400_000L).toInt().coerceAtLeast(1)
            val avgCycle = (spanDays.toDouble() / (distinctVisits.size - 1)).roundToInt().coerceIn(3, 90)
            val daysSince = ((nowEpochMs - last.epochMs).coerceAtLeast(0L) / 86_400_000L).toInt()
            val isDue = daysSince >= (avgCycle * 0.75).roundToInt()

            suggestions.add(
                ReplenishmentSuggestion(
                    productKey = key,
                    name = last.item.canonicalName.ifBlank { last.item.rawName },
                    category = last.item.category.ifBlank { ShoppingEngine.inferCategory(last.item.canonicalName) },
                    suggestedQuantity = last.item.quantity.coerceAtLeast(0.001),
                    suggestedUnit = last.item.unit.ifBlank { "un" },
                    estimatedUnitPrice = ShoppingEngine.roundMoney(last.item.unitPrice),
                    avgCycleDays = avgCycle,
                    daysSinceLast = daysSince,
                    isDue = isDue
                )
            )
        }

        return suggestions
            .sortedWith(compareByDescending<ReplenishmentSuggestion> { it.isDue }.thenByDescending { it.daysSinceLast - it.avgCycleDays })
            .take(12)
    }

    private fun buildReceiptItemDraft(
        rawName: String,
        canonicalOverride: String?,
        categoryOverride: String?,
        quantity: Double,
        unit: String,
        unitPrice: Double,
        discount: Double,
        totalPrice: Double,
        packageSize: Double? = null,
        packageUnit: String? = null
    ): ParsedReceiptItemDraft {
        val canonical = canonicalOverride?.takeIf { it.isNotBlank() } ?: cleanReceiptProductName(rawName)
        val cat = categoryOverride?.takeIf { it in ShoppingEngine.AISLE_CATEGORIES }
            ?: ShoppingEngine.inferCategory(canonical)
        val cleanQty = quantity.coerceAtLeast(0.001)
        val cleanTotal = ShoppingEngine.roundMoney(totalPrice.coerceAtLeast(0.0))
        val norm = if (cleanTotal > 0.0) {
            if (!ShoppingEngine.isContinuousMeasureUnit(unit) && packageSize != null && packageSize > 0.0 && !packageUnit.isNullOrBlank()) {
                ShoppingEngine.computeNormalizedUnitPrice(cleanTotal, packageSize * cleanQty, packageUnit)
            } else {
                ShoppingEngine.computeNormalizedUnitPrice(cleanTotal, cleanQty, unit)
            }
        } else null

        return ParsedReceiptItemDraft(
            rawName = rawName.trim(),
            canonicalName = canonical.ifBlank { rawName.trim() },
            category = cat,
            quantity = cleanQty,
            unit = unit,
            unitPrice = ShoppingEngine.roundMoney(unitPrice.coerceAtLeast(0.0)),
            discount = ShoppingEngine.roundMoney(discount.coerceAtLeast(0.0)),
            totalPrice = cleanTotal,
            packageSize = packageSize,
            packageUnit = packageUnit,
            normalizedUnitPrice = norm?.pricePerBaseUnit,
            normalizedBaseUnit = norm?.baseUnitLabel
        )
    }

    private data class ExtractedMeta(
        val storeName: String = "",
        val storeCnpj: String? = null,
        val storeCity: String? = null,
        val issuedAtIso: String = "",
        val subtotalAmount: Double = 0.0,
        val discountAmount: Double = 0.0,
        val totalAmount: Double = 0.0,
        val paymentMethod: String? = null
    )

    private fun extractReceiptMetaFromText(text: String): ExtractedMeta {
        val lines = text.lines().map { it.replace(Regex("""\s+"""), " ").trim() }.filter { it.isNotBlank() }
        val storeName = lines.firstOrNull { line ->
            line.any { it.isLetter() } &&
                !Regex("""^(?:DOCUMENTO\s+AUXILIAR|DANFE|NFC-?E|CNPJ|Chave|Protocolo)""", RegexOption.IGNORE_CASE)
                    .containsMatchIn(line)
        }.orEmpty()

        val cnpj = Regex("""\d{2}\.\d{3}\.\d{3}/\d{4}-\d{2}""").find(text)?.value
        val city = Regex("""-\s*([A-Za-zÀ-ÿ\s]{3,30})\s*-\s*RJ\b""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.getOrNull(1)?.trim()

        val dateMatch = Regex("""(\d{2}/\d{2}/\d{4})(?:\s+(\d{2}:\d{2}(?::\d{2})?))?""").find(text)
        val issuedIso = if (dateMatch != null) {
            val dStr = dateMatch.groupValues[1]
            val tStr = dateMatch.groupValues[2].ifBlank { "12:00:00" }
            val fullTime = if (tStr.length == 5) "$tStr:00" else tStr
            runCatching {
                val ldt = LocalDateTime.parse("$dStr $fullTime", DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"))
                ldt.atZone(ZoneId.of("America/Sao_Paulo")).toInstant().toString()
            }.getOrDefault("")
        } else ""

        val subtotal = Regex("""(?:Valor\s+total|Subtotal)\s*(?:dos\s+itens)?\s*(?:R\$)?\s*:?\s*([\d.,]+)""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.getOrNull(1)?.let { FinanceEngine.parseAmount(it) } ?: 0.0
        val discount = Regex("""Descontos?\s*(?:R\$)?\s*:?\s*([\d.,]+)""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.getOrNull(1)?.let { FinanceEngine.parseAmount(it) } ?: 0.0
        val total = Regex("""(?:Valor\s+a\s+pagar|Total\s+a\s+pagar|Valor\s+pago)\s*(?:R\$)?\s*:?\s*([\d.,]+)""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.getOrNull(1)?.let { FinanceEngine.parseAmount(it) }
            ?: subtotal
        val payment = Regex("""(?:Forma\s+de\s+pagamento\s*:?\s*\n?\s*|Pagamento\s*:?\s*)(Cart[aã]o[^\n\r]*|PIX[^\n\r]*|Dinheiro[^\n\r]*|D[eé]bito[^\n\r]*|Cr[eé]dito[^\n\r]*)""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.getOrNull(1)?.trim()

        return ExtractedMeta(
            storeName = storeName,
            storeCnpj = cnpj,
            storeCity = city,
            issuedAtIso = issuedIso,
            subtotalAmount = ShoppingEngine.roundMoney(subtotal),
            discountAmount = ShoppingEngine.roundMoney(discount),
            totalAmount = ShoppingEngine.roundMoney(total),
            paymentMethod = payment
        )
    }

    private fun parseFirstNumber(raw: String?): Double {
        if (raw.isNullOrBlank()) return 0.0
        val match = Regex("""\d[\d.,]*""").find(raw) ?: return 0.0
        return FinanceEngine.parseAmount(match.value)
    }

    private fun parsePureMoneyLine(line: String): Double {
        val clean = line.replace("R$", "").trim()
        return if (Regex("""^\d{1,5}[,.]\d{2}$""").matches(clean)) {
            FinanceEngine.parseAmount(clean)
        } else 0.0
    }

    private fun tokenizeProductKey(name: String): List<String> =
        normalizeProductKey(name).split(" ").filter { it.isNotBlank() }

    internal fun productMatchScore(tokensA: List<String>, tokensB: List<String>): Double {
        if (tokensA.isEmpty() || tokensB.isEmpty()) return 0.0
        val shorter = if (tokensA.size <= tokensB.size) tokensA else tokensB
        val longer = if (tokensA.size <= tokensB.size) tokensB else tokensA

        var hits = 0
        var maxMatchedLen = 0
        for (a in shorter) {
            val matched = longer.any { b ->
                a == b || (a.length >= 3 && b.length >= 3 && (a.startsWith(b) || b.startsWith(a)))
            }
            if (matched) {
                hits += 1
                if (a.length > maxMatchedLen) maxMatchedLen = a.length
            }
        }
        if (hits == 0) return 0.0

        val containment = hits.toDouble() / shorter.size.toDouble()
        val overlap = hits.toDouble() / longer.size.toDouble()

        // Todos os termos do nome mais curto estão contidos no nome mais completo
        // Ex.: "Queijo" vs "Queijo Prato Fatiado" -> 0.80; "Queijo Prato" vs "Queijo Prato Polenghi" -> 0.87
        if (hits == shorter.size && (shorter.size >= 2 || maxMatchedLen >= 3)) {
            return 0.60 + 0.40 * overlap
        }

        // Variações com múltiplos termos em comum (ex.: marcas ou adjetivos distintos)
        if (hits >= 2 && containment >= 0.65) {
            return 0.50 * containment + 0.50 * overlap
        }

        // Evita falsos positivos entre variedades diferentes (ex.: "Queijo Prato" vs "Queijo Mussarela" -> 0.25)
        return overlap * containment
    }

    private fun parseEpochMs(iso: String?): Long {
        if (iso.isNullOrBlank()) return 0L
        return runCatching { Instant.parse(iso).toEpochMilli() }
            .recoverCatching { OffsetDateTime.parse(iso).toInstant().toEpochMilli() }
            .recoverCatching {
                LocalDate.parse(iso.take(10)).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }
            .getOrDefault(0L)
    }

    private fun normalizeIssuedAtIso(raw: String?): String {
        val s = raw?.trim().orEmpty()
        if (s.isBlank()) return Instant.now().toString()
        if (runCatching { Instant.parse(s) }.isSuccess) return s
        if (runCatching { OffsetDateTime.parse(s) }.isSuccess) return OffsetDateTime.parse(s).toInstant().toString()
        if (s.length >= 10 && Regex("""^\d{4}-\d{2}-\d{2}""").containsMatchIn(s)) {
            return "${s.take(10)}T12:00:00Z"
        }
        return Instant.now().toString()
    }

    private fun stripAccents(input: String): String =
        Normalizer.normalize(input, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
}
