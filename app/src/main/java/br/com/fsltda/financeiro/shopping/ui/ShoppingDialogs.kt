package br.com.fsltda.financeiro.shopping.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import br.com.fsltda.financeiro.domain.FinanceEngine
import br.com.fsltda.financeiro.shopping.domain.ShoppingEngine
import br.com.fsltda.financeiro.shopping.model.CompareDimension
import br.com.fsltda.financeiro.shopping.model.PriceMode
import br.com.fsltda.financeiro.shopping.model.ShelfCompareOption
import br.com.fsltda.financeiro.shopping.model.ShoppingItem
import br.com.fsltda.financeiro.shopping.model.ShoppingList
import java.util.Locale

private enum class CalcTargetField { QTY, PRICE, PACKAGE }

private fun formatRawDecimalForKeypad(value: Double): String {
    if (value <= 0.0) return ""
    return String.format(FinanceEngine.LOCALE_PT_BR, "%.2f", value)
        .let { if (it.endsWith(",00")) it.removeSuffix(",00") else it }
}

private fun formatRawQty(value: Double): String {
    val isWhole = kotlin.math.abs(value - kotlin.math.round(value)) < 0.001
    return if (isWhole) kotlin.math.round(value).toInt().toString()
    else String.format(FinanceEngine.LOCALE_PT_BR, "%.3f", value).trimEnd('0').trimEnd(',')
}

private fun appendKeypadChar(current: String, char: String, maxDecimals: Int = 2): String {
    if (char == "BACK") {
        return if (current.isNotEmpty()) current.dropLast(1) else ""
    }
    if (char == ",") {
        if (current.contains(',')) return current
        return if (current.isEmpty()) "0," else "$current,"
    }
    val commaIdx = current.indexOf(',')
    if (commaIdx >= 0 && current.length - commaIdx - 1 >= maxDecimals) return current
    if (current == "0") return char
    if (current.length >= 9) return current
    return current + char
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemPriceCalculatorSheet(
    item: ShoppingItem,
    onDismiss: () -> Unit,
    onSavePriceAndQty: (
        quantity: Double,
        unit: String,
        unitPrice: Double,
        priceMode: PriceMode,
        packageSize: Double?,
        packageUnit: String?,
        alsoCheck: Boolean?
    ) -> Unit,
    onOpenDetailsEditor: () -> Unit,
    onOpenCompareWithOption: (ShelfCompareOption) -> Unit,
    pendingCompareApply: ShelfCompareOption? = null,
    onConsumeCompareApply: () -> Unit = {}
) {
    val c = ShopTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var priceMode by remember(item.id) { mutableStateOf(PriceMode.fromStorage(item.priceMode)) }
    var unit by remember(item.id) { mutableStateOf(item.unit.ifBlank { "un" }) }
    var qtyText by remember(item.id) { mutableStateOf(formatRawQty(item.quantity.coerceAtLeast(0.001))) }
    var priceText by remember(item.id) { mutableStateOf(formatRawDecimalForKeypad(item.unitPrice)) }
    var pkgSizeText by remember(item.id) {
        mutableStateOf(
            if (!ShoppingEngine.isContinuousMeasureUnit(item.unit)) {
                item.packageSize?.let { formatRawQty(it) }.orEmpty()
            } else ""
        )
    }
    var pkgUnit by remember(item.id) { mutableStateOf(item.packageUnit ?: "g") }
    var showPackageRow by remember(item.id) {
        mutableStateOf(
            !ShoppingEngine.isContinuousMeasureUnit(item.unit) &&
                item.packageSize != null &&
                item.packageSize > 0.0
        )
    }
    var activeTarget by remember(item.id) { mutableStateOf(CalcTargetField.PRICE) }

    fun switchUnit(nextUnit: String) {
        val currentQty = FinanceEngine.parseAmount(qtyText).takeIf { it > 0.0 } ?: 1.0
        val converted = ShoppingEngine.smartConvertQuantity(currentQty, unit, nextUnit)
        unit = nextUnit
        qtyText = formatRawQty(converted)
        if (ShoppingEngine.isContinuousMeasureUnit(nextUnit)) {
            showPackageRow = false
            pkgSizeText = ""
            if (activeTarget == CalcTargetField.PACKAGE) activeTarget = CalcTargetField.PRICE
        }
    }

    // Aplica vencedor retornado do Comparador Kg/L
    LaunchedEffect(pendingCompareApply) {
        val applied = pendingCompareApply ?: return@LaunchedEffect
        priceMode = PriceMode.PER_UNIT
        unit = "un"
        qtyText = "1"
        priceText = formatRawDecimalForKeypad(applied.price)
        showPackageRow = true
        pkgSizeText = formatRawQty(applied.amount)
        pkgUnit = applied.unit.ifBlank { "un" }
        activeTarget = CalcTargetField.QTY
        onConsumeCompareApply()
    }

    val parsedQtyRaw = FinanceEngine.parseAmount(qtyText)
    val effectiveQty = parsedQtyRaw.coerceAtLeast(0.001)
    val parsedPrice = FinanceEngine.parseAmount(priceText)
    val parsedPkgSize = FinanceEngine.parseAmount(pkgSizeText)
    val isContinuous = ShoppingEngine.isContinuousMeasureUnit(unit)
    val previewItem = item.copy(
        quantity = effectiveQty,
        unit = unit,
        unitPrice = parsedPrice,
        priceMode = priceMode.storageValue,
        packageSize = if (!isContinuous && showPackageRow && parsedPkgSize > 0.0) parsedPkgSize else null,
        packageUnit = if (!isContinuous && showPackageRow && parsedPkgSize > 0.0) pkgUnit else null
    )
    val subtotal = if (parsedQtyRaw <= 0.0 && priceMode == PriceMode.PER_UNIT) {
        0.0
    } else {
        ShoppingEngine.computeItemSubtotal(previewItem)
    }
    val normalizedTag = if (subtotal > 0.0) ShoppingEngine.computeItemNormalizedTag(previewItem) else null
    val showHighWeightHint = priceMode == PriceMode.PER_UNIT &&
        unit.lowercase(Locale.ROOT) in setOf("kg", "l", "lt") &&
        parsedQtyRaw >= 50.0

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = c.bgCard,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(c.border)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Cabeçalho do item + botão editar nome/corredor
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        color = c.textMain,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 18.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${ShoppingEngine.aisleEmoji(item.category)} ${item.category}",
                        color = c.textMuted,
                        fontSize = 12.sp
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(onClick = onOpenDetailsEditor) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Editar item", tint = c.textMuted)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Fechar", tint = c.textMuted)
                    }
                }
            }

            // Atalho 1-toque do último preço pago
            val lastPrice = item.lastUnitPrice
            if (lastPrice != null && lastPrice > 0.0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.accentSoft)
                        .border(1.dp, c.accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .clickable { priceText = formatRawDecimalForKeypad(lastPrice) }
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "⚡ Confirmar último preço: ${FinanceEngine.formatCurrency(lastPrice)}",
                            color = c.accent,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp
                        )
                        Icon(Icons.Rounded.Check, contentDescription = null, tint = c.accent, modifier = Modifier.size(16.dp))
                    }
                }
            }

            // Seletor de 3 modos: Unidade | Peso / Vol. | Etiqueta Balança
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.bgApp)
                    .border(1.dp, c.border, RoundedCornerShape(12.dp))
                    .padding(3.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val isMeasureMode = priceMode == PriceMode.PER_UNIT && isContinuous
                    val isUnitMode = priceMode == PriceMode.PER_UNIT && !isMeasureMode
                    val isTotalMode = priceMode == PriceMode.TOTAL

                    listOf(
                        Triple(isUnitMode, "Unidade") {
                            priceMode = PriceMode.PER_UNIT
                            if (isContinuous) switchUnit("un")
                        },
                        Triple(isMeasureMode, "Peso / Vol.") {
                            priceMode = PriceMode.PER_UNIT
                            if (!isContinuous) switchUnit("kg")
                        },
                        Triple(isTotalMode, "Etiqueta Balança") {
                            priceMode = PriceMode.TOTAL
                        }
                    ).forEach { (selected, label, onSelect) ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (selected) c.accentSoft else Color.Transparent)
                                .then(
                                    if (selected) Modifier.border(1.dp, c.accent, RoundedCornerShape(9.dp))
                                    else Modifier
                                )
                                .clickable(onClick = onSelect),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (selected) c.accent else c.textMuted,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                        }
                    }
                }
            }

            // Chips explícitos de unidade (sem ciclo oculto)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf("un", "kg", "g", "L", "ml").forEach { u ->
                    val selected = unit.equals(u, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(32.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) c.accentSoft else c.bgElevated)
                            .border(1.dp, if (selected) c.accent else c.border, RoundedCornerShape(9.dp))
                            .clickable { switchUnit(u) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = u,
                            color = if (selected) c.accent else c.textMuted,
                            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                            fontSize = 12.sp,
                            maxLines = 1
                        )
                    }
                }
            }

            // Linha principal: Stepper + Qtd Editável + Preço + Subtotal ao vivo
            Surface(
                color = c.bgApp,
                border = BorderStroke(1.dp, c.border),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Grupo Quantidade (tocar no valor foca o teclado numérico em QTD)
                    val qtyFocused = activeTarget == CalcTargetField.QTY
                    Row(
                        modifier = Modifier
                            .weight(1.05f)
                            .height(50.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(c.bgElevated)
                            .border(
                                width = if (qtyFocused) 1.6.dp else 1.dp,
                                color = if (qtyFocused) c.accent else c.border,
                                shape = RoundedCornerShape(11.dp)
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val unitLow = unit.lowercase(Locale.ROOT)
                        val step = when (unitLow) {
                            "kg", "l", "lt" -> 0.1
                            "g", "ml" -> 50.0
                            else -> 1.0
                        }
                        val minQty = when (unitLow) {
                            "kg", "l", "lt" -> 0.05
                            else -> 1.0
                        }
                        Box(
                            modifier = Modifier
                                .width(28.dp)
                                .fillMaxHeight()
                                .clickable {
                                    val base = parsedQtyRaw.takeIf { it > 0.0 } ?: minQty
                                    val next = (base - step).coerceAtLeast(minQty)
                                    qtyText = formatRawQty(next)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Remove, contentDescription = "Diminuir", tint = c.textMuted, modifier = Modifier.size(15.dp))
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable { activeTarget = CalcTargetField.QTY }
                                .padding(horizontal = 2.dp, vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "QTD (${unit})",
                                color = if (qtyFocused) c.accent else c.textMuted,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            Text(
                                text = if (qtyText.isBlank()) "0" else qtyText,
                                color = if (qtyText.isBlank()) c.textMuted else c.textMain,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Box(
                            modifier = Modifier
                                .width(28.dp)
                                .fillMaxHeight()
                                .clickable {
                                    val base = parsedQtyRaw.takeIf { it > 0.0 } ?: 0.0
                                    val next = (base + step).coerceAtLeast(minQty)
                                    qtyText = formatRawQty(next)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Aumentar", tint = c.accent, modifier = Modifier.size(15.dp))
                        }
                    }

                    // Campo de preço focado pelo teclado numérico
                    val priceFocused = activeTarget == CalcTargetField.PRICE
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(c.bgElevated)
                            .border(
                                width = if (priceFocused) 1.6.dp else 1.dp,
                                color = if (priceFocused) c.accent else c.border,
                                shape = RoundedCornerShape(11.dp)
                            )
                            .clickable { activeTarget = CalcTargetField.PRICE }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        val priceLabel = if (priceMode == PriceMode.TOTAL) {
                            "TOTAL ETIQUETA"
                        } else {
                            "PREÇO / ${ShoppingEngine.pricingUnitLabel(unit).uppercase()}"
                        }
                        Text(
                            text = priceLabel,
                            color = if (priceFocused) c.accent else c.textMuted,
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (priceText.isBlank()) "R$ 0,00" else "R$ $priceText",
                            color = if (priceText.isBlank()) c.textMuted else c.textMain,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Column(
                        horizontalAlignment = Alignment.End,
                        modifier = Modifier.widthIn(min = 72.dp)
                    ) {
                        Text("SUBTOTAL", color = c.textMuted, fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = FinanceEngine.formatCurrency(subtotal),
                            color = c.accent,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.5.sp,
                            maxLines = 1
                        )
                    }
                }
            }

            // Alerta de sanidade para peso/volume alto digitado ou reconhecido por voz em kg/L (ex.: 800 kg -> 800 g)
            if (showHighWeightHint) {
                val targetSmallUnit = if (unit.equals("kg", ignoreCase = true)) "g" else "ml"
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(11.dp))
                        .background(c.accentSoft)
                        .border(1.dp, c.accent.copy(alpha = 0.6f), RoundedCornerShape(11.dp))
                        .clickable { switchUnit(targetSmallUnit) }
                        .padding(horizontal = 11.dp, vertical = 8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = c.accent, modifier = Modifier.size(16.dp))
                        Text(
                            text = "${ShoppingEngine.formatQuantity(parsedQtyRaw, unit)} parece alto — toque para trocar para ${formatRawQty(parsedQtyRaw)} $targetSmallUnit",
                            color = c.accent,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.5.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Pílula ao vivo ≈ R$/kg ou /L + botão embalagem (quando un) + Comparar marca
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (normalizedTag != null) {
                    Box(
                        modifier = Modifier
                            .height(32.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(c.financeGreenSoft)
                            .border(1.dp, c.financeGreen.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "≈ ${normalizedTag.formattedTag}",
                            color = c.financeGreen,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 11.5.sp,
                            maxLines = 1
                        )
                    }
                }

                if (!isContinuous) {
                    Box(
                        modifier = Modifier
                            .height(32.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (showPackageRow) c.accentSoft else c.bgElevated)
                            .border(1.dp, if (showPackageRow) c.accent else c.border, RoundedCornerShape(999.dp))
                            .clickable {
                                showPackageRow = !showPackageRow
                                if (showPackageRow) activeTarget = CalcTargetField.PACKAGE
                                else if (activeTarget == CalcTargetField.PACKAGE) activeTarget = CalcTargetField.PRICE
                            }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (showPackageRow) "Ocultar emb." else if (normalizedTag != null) "Editar emb." else "+ Emb. kg/L",
                            color = if (showPackageRow) c.accent else c.textMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                Box(
                    modifier = Modifier
                        .height(32.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(c.accentSoft)
                        .border(1.dp, c.accent.copy(alpha = 0.5f), RoundedCornerShape(999.dp))
                        .clickable {
                            val optPrice: Double
                            val optAmount: Double
                            val optUnit: String
                            when {
                                !isContinuous && showPackageRow && parsedPkgSize > 0.0 -> {
                                    optPrice = if (priceMode == PriceMode.TOTAL) subtotal else parsedPrice
                                    optAmount = if (priceMode == PriceMode.TOTAL) parsedPkgSize * effectiveQty else parsedPkgSize
                                    optUnit = pkgUnit
                                }
                                isContinuous -> {
                                    optPrice = subtotal
                                    optAmount = effectiveQty
                                    optUnit = unit
                                }
                                else -> {
                                    optPrice = parsedPrice
                                    optAmount = 1.0
                                    optUnit = "kg"
                                }
                            }
                            onOpenCompareWithOption(
                                ShelfCompareOption(
                                    label = item.name,
                                    price = optPrice,
                                    amount = optAmount,
                                    unit = optUnit
                                )
                            )
                        }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "⚖ Comparar marca",
                        color = c.accent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.5.sp,
                        maxLines = 1
                    )
                }
            }

            if (showPackageRow && !isContinuous) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    val pkgFocused = activeTarget == CalcTargetField.PACKAGE
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.bgElevated)
                            .border(
                                width = if (pkgFocused) 1.5.dp else 1.dp,
                                color = if (pkgFocused) c.accent else c.border,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { activeTarget = CalcTargetField.PACKAGE }
                            .padding(horizontal = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Embalagem:", color = if (pkgFocused) c.accent else c.textMuted, fontSize = 11.sp, maxLines = 1)
                        Text(
                            text = if (pkgSizeText.isBlank()) "Ex: 500" else pkgSizeText,
                            color = if (pkgSizeText.isBlank()) c.textMuted else c.textMain,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            maxLines = 1
                        )
                    }
                    listOf("g", "kg", "ml", "L", "un").forEach { u ->
                        val sel = pkgUnit == u
                        Box(
                            modifier = Modifier
                                .size(width = 32.dp, height = 34.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (sel) c.accentSoft else c.bgElevated)
                                .border(1.dp, if (sel) c.accent else c.border, RoundedCornerShape(9.dp))
                                .clickable { pkgUnit = u },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = u,
                                color = if (sel) c.accent else c.textMuted,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Teclado numérico próprio de polegar (não sobe teclado QWERTY)
            val rows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf(",", "0", "BACK")
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                rows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        row.forEach { key ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(c.bgElevated)
                                    .border(1.dp, c.border, RoundedCornerShape(11.dp))
                                    .clickable {
                                        when (activeTarget) {
                                            CalcTargetField.QTY -> {
                                                qtyText = appendKeypadChar(qtyText, key, maxDecimals = 3)
                                            }
                                            CalcTargetField.PRICE -> {
                                                priceText = appendKeypadChar(priceText, key, maxDecimals = 2)
                                            }
                                            CalcTargetField.PACKAGE -> {
                                                pkgSizeText = appendKeypadChar(pkgSizeText, key, maxDecimals = 3)
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (key == "BACK") {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.Backspace,
                                        contentDescription = "Apagar",
                                        tint = c.textMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                } else {
                                    Text(
                                        text = key,
                                        color = c.textMain,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 17.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // CTA principal + opção de só salvar
            Button(
                onClick = {
                    onSavePriceAndQty(
                        effectiveQty,
                        unit,
                        parsedPrice,
                        priceMode,
                        if (!isContinuous && showPackageRow && parsedPkgSize > 0.0) parsedPkgSize else null,
                        if (!isContinuous && showPackageRow && parsedPkgSize > 0.0) pkgUnit else null,
                        true
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(
                    text = "Salvar e Colocar no Carrinho ✓",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp
                )
            }

            TextButton(
                onClick = {
                    onSavePriceAndQty(
                        effectiveQty,
                        unit,
                        parsedPrice,
                        priceMode,
                        if (!isContinuous && showPackageRow && parsedPkgSize > 0.0) parsedPkgSize else null,
                        if (!isContinuous && showPackageRow && parsedPkgSize > 0.0) pkgUnit else null,
                        null
                    )
                },
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                Text("Apenas salvar valor sem marcar pego", color = c.textMuted, fontSize = 12.sp)
            }
        }
    }
}

private data class EditableCompareSlot(
    val label: String,
    val priceText: String,
    val amountText: String,
    val unit: String
)

/**
 * Comparador de Preço por Kg / Litro / Unidade (Opção 1 + Gatilho Rápido Opção 2).
 */
@Composable
fun ShelfUnitComparatorDialog(
    initialOptionA: ShelfCompareOption? = null,
    isFromItemCalculator: Boolean = false,
    onDismiss: () -> Unit,
    onApplyWinnerToItem: ((ShelfCompareOption) -> Unit)? = null,
    onAddWinnerToList: ((name: String, option: ShelfCompareOption) -> Unit)? = null
) {
    val c = ShopTheme.colors

    val startDimension = when (initialOptionA?.unit?.lowercase(Locale.ROOT)) {
        "ml", "l", "lt" -> CompareDimension.VOLUME
        "un", "m", "cm" -> CompareDimension.UNIT_COUNT
        else -> CompareDimension.WEIGHT
    }
    var dimension by remember { mutableStateOf(startDimension) }
    var productName by remember { mutableStateOf(initialOptionA?.label.orEmpty()) }
    var focusedSlotIndex by remember { mutableIntStateOf(if (initialOptionA != null && initialOptionA.price > 0.0) 1 else 0) }
    var showThirdSlot by remember { mutableStateOf(false) }

    var slots by remember {
        mutableStateOf(
            listOf(
                EditableCompareSlot(
                    label = "Opção A",
                    priceText = initialOptionA?.price?.takeIf { it > 0 }?.let { formatRawDecimalForKeypad(it) }.orEmpty(),
                    amountText = initialOptionA?.amount?.takeIf { it > 0 }?.let { formatRawQty(it) } ?: "500",
                    unit = initialOptionA?.unit?.ifBlank { "g" } ?: when (startDimension) {
                        CompareDimension.WEIGHT -> "g"
                        CompareDimension.VOLUME -> "ml"
                        CompareDimension.UNIT_COUNT -> "un"
                    }
                ),
                EditableCompareSlot(
                    label = "Opção B",
                    priceText = "",
                    amountText = when (startDimension) {
                        CompareDimension.WEIGHT -> "1"
                        CompareDimension.VOLUME -> "1"
                        CompareDimension.UNIT_COUNT -> "12"
                    },
                    unit = when (startDimension) {
                        CompareDimension.WEIGHT -> "kg"
                        CompareDimension.VOLUME -> "L"
                        CompareDimension.UNIT_COUNT -> "un"
                    }
                ),
                EditableCompareSlot(
                    label = "Opção C",
                    priceText = "",
                    amountText = when (startDimension) {
                        CompareDimension.WEIGHT -> "2"
                        CompareDimension.VOLUME -> "2"
                        CompareDimension.UNIT_COUNT -> "24"
                    },
                    unit = when (startDimension) {
                        CompareDimension.WEIGHT -> "kg"
                        CompareDimension.VOLUME -> "L"
                        CompareDimension.UNIT_COUNT -> "un"
                    }
                )
            )
        )
    }

    val activeSlots = if (showThirdSlot) slots else slots.take(2)
    val compareResult = remember(dimension, activeSlots) {
        ShoppingEngine.compareShelfOptions(
            dimension = dimension,
            options = activeSlots.map {
                ShelfCompareOption(
                    label = it.label,
                    price = FinanceEngine.parseAmount(it.priceText),
                    amount = FinanceEngine.parseAmount(it.amountText),
                    unit = it.unit
                )
            }
        )
    }

    val unitChoices = when (dimension) {
        CompareDimension.WEIGHT -> listOf("g", "kg")
        CompareDimension.VOLUME -> listOf("ml", "L")
        CompareDimension.UNIT_COUNT -> listOf("un", "m")
    }
    val presetChips = when (dimension) {
        CompareDimension.WEIGHT -> listOf("250" to "g", "500" to "g", "1" to "kg", "2" to "kg", "5" to "kg")
        CompareDimension.VOLUME -> listOf("350" to "ml", "500" to "ml", "1" to "L", "1,5" to "L", "2" to "L")
        CompareDimension.UNIT_COUNT -> listOf("6" to "un", "12" to "un", "24" to "un", "30" to "m", "60" to "m")
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = c.bgCard,
            border = BorderStroke(1.dp, c.accent.copy(alpha = 0.45f)),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 20.dp)
                .widthIn(max = 540.dp)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "⚖ Comparador Kg / Litro",
                            color = c.textMain,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp
                        )
                        Text(
                            text = "Descubra qual embalagem sai mais barata de verdade",
                            color = c.textMuted,
                            fontSize = 11.5.sp
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Fechar", tint = c.textMuted)
                    }
                }

                // Seletor de Grandeza
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(c.bgApp)
                        .border(1.dp, c.border, RoundedCornerShape(11.dp))
                        .padding(3.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        CompareDimension.entries.forEach { dim ->
                            val sel = dimension == dim
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) c.accentSoft else Color.Transparent)
                                    .then(
                                        if (sel) Modifier.border(1.dp, c.accent, RoundedCornerShape(8.dp))
                                        else Modifier
                                    )
                                    .clickable {
                                        dimension = dim
                                        val defUnit = when (dim) {
                                            CompareDimension.WEIGHT -> "g"
                                            CompareDimension.VOLUME -> "ml"
                                            CompareDimension.UNIT_COUNT -> "un"
                                        }
                                        slots = slots.map { it.copy(unit = defUnit) }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = dim.label,
                                    color = if (sel) c.accent else c.textMuted,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                            }
                        }
                    }
                }

                // Chips rápidos aplicados na opção selecionada
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${activeSlots.getOrNull(focusedSlotIndex)?.label ?: "Opção"}:",
                        color = c.textMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    presetChips.forEach { (amt, u) ->
                        Box(
                            modifier = Modifier
                                .height(28.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(c.bgElevated)
                                .border(1.dp, c.border, RoundedCornerShape(999.dp))
                                .clickable {
                                    slots = slots.mapIndexed { idx, s ->
                                        if (idx == focusedSlotIndex) s.copy(amountText = amt, unit = u) else s
                                    }
                                }
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "$amt$u",
                                color = c.textMain,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }

                // Cards das opções A, B (e C opcional)
                activeSlots.forEachIndexed { idx, slot ->
                    val optResult = compareResult?.options?.firstOrNull { it.index == idx }
                    val isWinner = optResult?.isWinner == true
                    val isFocused = focusedSlotIndex == idx
                    val normSingle = ShoppingEngine.computeNormalizedUnitPrice(
                        price = FinanceEngine.parseAmount(slot.priceText),
                        amount = FinanceEngine.parseAmount(slot.amountText),
                        unit = slot.unit
                    )

                    Surface(
                        onClick = { focusedSlotIndex = idx },
                        color = if (isWinner) c.successSoft else c.bgElevated,
                        border = BorderStroke(
                            width = if (isWinner || isFocused) 1.5.dp else 1.dp,
                            color = when {
                                isWinner -> c.success
                                isFocused -> c.accent
                                else -> c.border
                            }
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (isWinner) "🏆 ${slot.label} (Mais barata)" else slot.label,
                                    color = if (isWinner) c.success else c.textMain,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    text = normSingle?.formattedTag ?: "Informe preço e qtd",
                                    color = if (isWinner) c.success else c.accent,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = slot.priceText,
                                    onValueChange = { v ->
                                        focusedSlotIndex = idx
                                        slots = slots.mapIndexed { i, s -> if (i == idx) s.copy(priceText = v) else s }
                                    },
                                    label = { Text("Preço R$", fontSize = 11.sp) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    shape = RoundedCornerShape(11.dp),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = slot.amountText,
                                    onValueChange = { v ->
                                        focusedSlotIndex = idx
                                        slots = slots.mapIndexed { i, s -> if (i == idx) s.copy(amountText = v) else s }
                                    },
                                    label = { Text("Conteúdo", fontSize = 11.sp) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    shape = RoundedCornerShape(11.dp),
                                    modifier = Modifier.weight(1f)
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    unitChoices.forEach { u ->
                                        val sel = slot.unit == u
                                        Box(
                                            modifier = Modifier
                                                .size(width = 42.dp, height = 26.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (sel) c.accentSoft else c.bgCard)
                                                .border(1.dp, if (sel) c.accent else c.border, RoundedCornerShape(8.dp))
                                                .clickable {
                                                    focusedSlotIndex = idx
                                                    slots = slots.mapIndexed { i, s -> if (i == idx) s.copy(unit = u) else s }
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = u,
                                                color = if (sel) c.accent else c.textMuted,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.sp,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Alternar Opção C
                TextButton(
                    onClick = {
                        showThirdSlot = !showThirdSlot
                        if (!showThirdSlot && focusedSlotIndex == 2) focusedSlotIndex = 0
                    },
                    modifier = Modifier.align(Alignment.Start)
                ) {
                    Text(
                        text = if (showThirdSlot) "− Remover Opção C" else "+ Comparar 3ª opção (Opção C)",
                        color = c.accent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }

                // Placar vencedor ao vivo
                val hasMixedUnits = dimension == CompareDimension.UNIT_COUNT &&
                    activeSlots.map { it.unit.lowercase(Locale.ROOT) }.distinct().size > 1
                if (hasMixedUnits) {
                    Text(
                        text = "Use a mesma unidade (só un ou só m) nas opções para comparar.",
                        color = c.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                } else if (compareResult != null) {
                    val winnerOpt = compareResult.options.firstOrNull { it.index == compareResult.winnerIndex }
                    Surface(
                        color = c.successSoft,
                        border = BorderStroke(1.dp, c.success.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = if (compareResult.isTie) {
                                    "Empate exato no preço por ${compareResult.baseUnitLabel}!"
                                } else {
                                    "🏆 ${winnerOpt?.label ?: "Vencedor"} compensa mais! Economize ${FinanceEngine.formatCurrency(compareResult.savingsPerBaseUnit)}/${compareResult.baseUnitLabel} (${compareResult.savingsPercent}%)"
                                },
                                color = c.success,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.sp
                            )
                        }
                    }

                    if (!isFromItemCalculator && onAddWinnerToList != null) {
                        OutlinedTextField(
                            value = productName,
                            onValueChange = { productName = it },
                            label = { Text("Nome do produto (para adicionar à lista)") },
                            placeholder = { Text("Ex.: Azeite Extra Virgem") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    val winningSlot = activeSlots.getOrNull(compareResult.winnerIndex)
                    if (winningSlot != null) {
                        val winningOption = ShelfCompareOption(
                            label = winningSlot.label,
                            price = FinanceEngine.parseAmount(winningSlot.priceText),
                            amount = FinanceEngine.parseAmount(winningSlot.amountText),
                            unit = winningSlot.unit
                        )
                        Button(
                            onClick = {
                                if (isFromItemCalculator && onApplyWinnerToItem != null) {
                                    onApplyWinnerToItem(winningOption)
                                } else if (onAddWinnerToList != null) {
                                    val clean = productName.trim().ifBlank { "Produto (${winningSlot.amountText}${winningSlot.unit})" }
                                    onAddWinnerToList(clean, winningOption)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                        ) {
                            Text(
                                text = if (isFromItemCalculator) {
                                    "Usar ${winningSlot.label} neste item ✓"
                                } else {
                                    "+ Adicionar vencedor à lista"
                                },
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.5.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ShoppingListFormDialog(
    editingList: ShoppingList? = null,
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onSave: (title: String, budgetLimit: Double?) -> Unit
) {
    val c = ShopTheme.colors
    var title by remember(editingList) { mutableStateOf(editingList?.title ?: "") }
    var budgetText by remember(editingList) {
        mutableStateOf(editingList?.budgetLimit?.let { formatRawDecimalForKeypad(it) }.orEmpty())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.bgCard,
        title = {
            Text(
                text = if (editingList == null) "Nova Lista Compartilhada" else "Editar Lista",
                color = c.textMain,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Nome da lista") },
                    placeholder = { Text("Ex.: Compra do Mês — Atacadão") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = budgetText,
                    onValueChange = { budgetText = it },
                    label = { Text("Meta de gasto (opcional)") },
                    placeholder = { Text("Ex.: 400,00") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val b = FinanceEngine.parseAmount(budgetText).takeIf { it > 0.0 }
                    onSave(title.ifBlank { "Compra do Mês" }, b)
                },
                enabled = !isSubmitting,
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent)
            ) {
                Text("Salvar", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar", color = c.textMuted) }
        }
    )
}

@Composable
fun ShareAndJoinDialog(
    activeList: ShoppingList?,
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onJoinByCode: (String) -> Unit
) {
    val c = ShopTheme.colors
    val context = LocalContext.current
    var codeInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.bgCard,
        title = { Text("Casal Sincronizado", color = c.textMain, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (activeList != null && activeList.shareCode.isNotBlank()) {
                    Surface(
                        color = c.bgElevated,
                        border = BorderStroke(1.dp, c.accent.copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("CÓDIGO DESTA LISTA", color = c.textMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = activeList.shareCode,
                                color = c.accent,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 2.sp
                            )
                            Text(
                                text = "Envie este código para seu parceiro(a) entrar com a conta dele(a) no iPhone / Web ou Android.",
                                color = c.textMuted,
                                fontSize = 11.5.sp,
                                textAlign = TextAlign.Center
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("Código F.S. Compras", activeList.shareCode))
                                    },
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Copiar", color = c.textMain, fontSize = 12.sp)
                                }
                                Button(
                                    onClick = {
                                        val msg = "Entre na nossa lista \"${activeList.title}\" no F.S. Compras com o código: ${activeList.shareCode}\n\nNo iPhone / Web, abra: https://thilipgg.github.io/gerenciador-financeiro-android/"
                                        val send = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, msg)
                                        }
                                        context.startActivity(Intent.createChooser(send, "Convidar no WhatsApp"))
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = c.financeGreen, contentColor = Color(0xFF041C15)),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Enviar Convite", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = c.border)

                Text("Entrar na lista do parceiro(a)", color = c.textMain, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                OutlinedTextField(
                    value = codeInput,
                    onValueChange = { codeInput = it.uppercase() },
                    label = { Text("Código (ex.: FS-7K9M)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onJoinByCode(codeInput) },
                enabled = !isSubmitting && codeInput.trim().length >= 4,
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent)
            ) {
                Text("Conectar", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Fechar", color = c.textMuted) }
        }
    )
}

@Composable
fun ItemDetailsEditorDialog(
    item: ShoppingItem,
    onDismiss: () -> Unit,
    onSave: (name: String, category: String, notes: String?) -> Unit,
    onDelete: () -> Unit
) {
    val c = ShopTheme.colors
    var name by remember(item.id) { mutableStateOf(item.name) }
    var category by remember(item.id) { mutableStateOf(item.category.ifBlank { "Geral" }) }
    var notes by remember(item.id) { mutableStateOf(item.notes.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.bgCard,
        title = { Text("Editar Produto", color = c.textMain, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nome") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Corredor / Categoria", color = c.textMuted, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ShoppingEngine.AISLE_CATEGORIES.forEach { cat ->
                        val sel = category == cat
                        Box(
                            modifier = Modifier
                                .height(32.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (sel) c.accentSoft else c.bgElevated)
                                .border(1.dp, if (sel) c.accent else c.border, RoundedCornerShape(999.dp))
                                .clickable { category = cat }
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${ShoppingEngine.aisleEmoji(cat)} $cat",
                                color = if (sel) c.accent else c.textMuted,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Observação (marca, corte, etc.)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, category, notes) },
                enabled = name.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent)
            ) {
                Text("Salvar", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete) { Text("Excluir", color = c.danger) }
                TextButton(onClick = onDismiss) { Text("Cancelar", color = c.textMuted) }
            }
        }
    )
}

@Composable
fun FinishTripDialog(
    listTitle: String,
    cartTotal: Double,
    pendingCount: Int,
    isSubmitting: Boolean,
    alreadyExportedToFinance: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (carryUncheckedToNewList: Boolean, exportToFinance: Boolean) -> Unit
) {
    val c = ShopTheme.colors
    var carryOver by remember { mutableStateOf(pendingCount > 0) }
    var exportToFinance by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.bgCard,
        title = { Text("Encerrar Compra", color = c.textMain, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Salvar \"$listTitle\" no histórico interno do F.S. Compras com total de ${FinanceEngine.formatCurrency(cartTotal)}.",
                    color = c.textMain,
                    fontSize = 13.sp
                )
                if (br.com.fsltda.financeiro.shopping.domain.ShoppingFinanceBridge.ENABLE_FINANCE_EXPORT && cartTotal > 0.0) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (exportToFinance) c.financeGreenSoft else c.bgElevated)
                            .border(
                                1.dp,
                                if (exportToFinance) c.financeGreen else c.border,
                                RoundedCornerShape(12.dp)
                            )
                            .clickable(enabled = !alreadyExportedToFinance) {
                                exportToFinance = !exportToFinance
                            }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = exportToFinance,
                            enabled = !alreadyExportedToFinance,
                            onCheckedChange = { exportToFinance = it }
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column {
                            Text(
                                text = if (alreadyExportedToFinance) "Já lançado no seu Finanças ✓" else "Lançar no meu Finanças (Alimentação)",
                                color = if (alreadyExportedToFinance) c.textMuted else c.financeGreen,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Opcional • apenas na sua conta pessoal (casal isolado)",
                                color = c.textMuted,
                                fontSize = 10.5.sp
                            )
                        }
                    }
                } else {
                    Text(
                        text = "Este total fica separado do Gestor Financeiro.",
                        color = c.textMuted,
                        fontSize = 11.5.sp
                    )
                }
                if (pendingCount > 0) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.bgElevated)
                            .clickable { carryOver = !carryOver }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = carryOver, onCheckedChange = { carryOver = it })
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Levar $pendingCount itens que faltaram para uma nova lista ativa",
                            color = c.textMain,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(carryOver, exportToFinance) },
                enabled = !isSubmitting,
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent)
            ) {
                Text("Encerrar ✓", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar", color = c.textMuted) }
        }
    )
}

@Composable
fun SqlSetupRequiredCard(
    sqlScript: String,
    onRetry: () -> Unit
) {
    val c = ShopTheme.colors
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }

    Surface(
        color = c.bgCard,
        border = BorderStroke(1.dp, c.accent.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Ativar Lista Compartilhada no Supabase (1 vez)",
                color = c.accent,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 16.sp
            )
            Text(
                text = "As tabelas de Compras ainda não existem no seu projeto Supabase. Copie o script SQL pronto abaixo, cole no Supabase → SQL Editor e clique em Run.",
                color = c.textMain,
                fontSize = 12.5.sp
            )
            Surface(
                color = c.bgApp,
                border = BorderStroke(1.dp, c.border),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 180.dp)
            ) {
                Text(
                    text = sqlScript.take(1200) + "\n...",
                    color = c.textMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("F.S. Compras SQL", sqlScript))
                        copied = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (copied) "SQL Copiado ✓" else "Copiar SQL Completo", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = onRetry,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Já rodei, tentar", color = c.textMain, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
fun AiShoppingBatchDialog(
    batchState: br.com.fsltda.financeiro.model.AiShoppingBatchState,
    onToggleItem: (String) -> Unit,
    onCycleCategory: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val c = ShopTheme.colors
    val selectedCount = batchState.items.count { it.selected }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = c.bgCard,
            border = BorderStroke(1.dp, c.accent.copy(alpha = 0.45f)),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 20.dp)
                .heightIn(max = 620.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Itens identificados (${batchState.items.size})",
                            color = c.textMain,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 16.sp
                        )
                        Text(
                            text = if (batchState.usedLocalFallback) "Organizado localmente • toque no corredor para ajustar"
                            else "Organizado com Gemini • toque no corredor para ajustar",
                            color = c.textMuted,
                            fontSize = 11.sp
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Fechar", tint = c.textMuted)
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    batchState.items.forEach { item ->
                        Surface(
                            onClick = { onToggleItem(item.id) },
                            color = if (item.selected) c.bgElevated else c.bgApp,
                            border = BorderStroke(1.dp, if (item.selected) c.accent.copy(alpha = 0.5f) else c.border),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Checkbox(
                                    checked = item.selected,
                                    onCheckedChange = { onToggleItem(item.id) },
                                    colors = CheckboxDefaults.colors(checkedColor = c.accent, checkmarkColor = c.onAccent),
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = item.name,
                                        color = if (item.selected) c.textMain else c.textMuted,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val qtyLabel = ShoppingEngine.formatQuantity(item.quantity, item.unit)
                                    val pkgLabel = if (item.packageSize != null && !item.packageUnit.isNullOrBlank()) {
                                        " • emb. ${ShoppingEngine.formatQuantity(item.packageSize, item.packageUnit)}"
                                    } else ""
                                    val priceLabel = if (item.unitPrice > 0.0) {
                                        " • ${FinanceEngine.formatCurrency(item.unitPrice)}"
                                    } else ""
                                    Text(
                                        text = "$qtyLabel$pkgLabel$priceLabel",
                                        color = c.textMuted,
                                        fontSize = 11.5.sp
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(c.bgCard)
                                        .border(1.dp, c.border, RoundedCornerShape(10.dp))
                                        .clickable { onCycleCategory(item.id) }
                                        .padding(horizontal = 8.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = "${ShoppingEngine.aisleEmoji(item.category)} ${item.category}",
                                        color = c.accent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cancelar", color = c.textMuted)
                    }
                    Button(
                        onClick = onConfirm,
                        enabled = selectedCount > 0,
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1.6f)
                    ) {
                        Text("Adicionar $selectedCount ✓", fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }
    }
}
