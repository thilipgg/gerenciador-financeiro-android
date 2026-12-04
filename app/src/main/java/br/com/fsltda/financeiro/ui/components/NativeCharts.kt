package br.com.fsltda.financeiro.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.fsltda.financeiro.domain.FinanceEngine
import br.com.fsltda.financeiro.model.CashFlowProjection
import br.com.fsltda.financeiro.model.CategorySlice
import br.com.fsltda.financeiro.model.MonthlyBarPoint
import br.com.fsltda.financeiro.ui.theme.FsTheme
import kotlin.math.max

private val CATEGORY_PALETTE_DARK = listOf(
    Color(0xFF2EE6A6),
    Color(0xFF22D3EE),
    Color(0xFF38BDF8),
    Color(0xFFFF5C7C),
    Color(0xFFFBBF24),
    Color(0xFFA78BFA),
    Color(0xFFFB923C)
)

private val CATEGORY_PALETTE_LIGHT = listOf(
    Color(0xFF059669),
    Color(0xFF0891B2),
    Color(0xFF2563EB),
    Color(0xFFE11D48),
    Color(0xFFD97706),
    Color(0xFF7C3AED),
    Color(0xFFEA580C)
)

/** Mini curva suave (sparkline) com brilho vertical para o card principal de Saldo do Mês. */
@Composable
fun BalanceSparkline(
    values: List<Double>,
    positive: Boolean,
    modifier: Modifier = Modifier
) {
    val c = FsTheme.colors
    val lineColor = if (positive) c.success else c.danger
    val series = if (values.size >= 2) values else listOf(0.0, 0.4, 0.25, 0.7, 0.55, 1.0)

    Canvas(modifier = modifier.fillMaxWidth().height(54.dp)) {
        val w = size.width
        val h = size.height
        val padTop = 6.dp.toPx()
        val padBottom = 4.dp.toPx()
        val minV = series.minOrNull() ?: 0.0
        val maxV = series.maxOrNull() ?: 1.0
        val span = max(1e-6, maxV - minV)

        val pts = series.mapIndexed { idx, v ->
            val x = w * (idx.toFloat() / (series.size - 1).coerceAtLeast(1))
            val norm = if (maxV == minV) 0.5f else ((v - minV) / span).toFloat()
            val y = (h - padBottom) - norm * (h - padTop - padBottom)
            Offset(x, y)
        }

        val curve = Path().apply {
            moveTo(pts.first().x, pts.first().y)
            for (i in 1 until pts.size) {
                val p0 = pts[i - 1]
                val p1 = pts[i]
                val midX = (p0.x + p1.x) / 2f
                cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
            }
        }

        val fill = Path().apply {
            addPath(curve)
            lineTo(pts.last().x, h)
            lineTo(pts.first().x, h)
            close()
        }

        drawPath(
            path = fill,
            brush = Brush.verticalGradient(
                colors = listOf(lineColor.copy(alpha = 0.28f), Color.Transparent),
                startY = 0f,
                endY = h
            )
        )
        // Halo neon suave
        if (c.isDark) {
            drawPath(
                path = curve,
                color = lineColor.copy(alpha = 0.25f),
                style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
        drawPath(
            path = curve,
            brush = Brush.horizontalGradient(
                colors = listOf(c.info.copy(alpha = 0.85f), lineColor)
            ),
            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        // Ponto final iluminado
        val last = pts.last()
        drawCircle(color = lineColor.copy(alpha = 0.28f), radius = 6.5.dp.toPx(), center = last)
        drawCircle(color = lineColor, radius = 3.2.dp.toPx(), center = last)
    }
}

@Composable
fun MonthlyCashFlowBarChart(
    points: List<MonthlyBarPoint>,
    hideValues: Boolean = false,
    modifier: Modifier = Modifier
) {
    val c = FsTheme.colors
    var selectedIdx by remember(points) { mutableIntStateOf(points.lastIndex.coerceAtLeast(0)) }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Receitas vs. Despesas",
                color = c.textMain,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LegendDot(label = "Receitas", color = c.success)
                LegendDot(label = "Despesas", color = c.info)
            }
        }

        if (points.isNotEmpty() && selectedIdx in points.indices) {
            val pt = points[selectedIdx]
            Spacer(modifier = Modifier.height(6.dp))
            Surface(
                color = c.bgInput,
                shape = RoundedCornerShape(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = pt.label,
                        color = c.textMain,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (hideValues) {
                            "${FinanceEngine.MASKED_MONEY}  •  ${FinanceEngine.MASKED_MONEY}"
                        } else {
                            "+${FinanceEngine.formatCurrency(pt.income)}  •  -${FinanceEngine.formatCurrency(pt.expense)}"
                        },
                        color = c.textMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        val maxVal = max(1.0, points.maxOfOrNull { max(it.income, it.expense) } ?: 1.0)

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(175.dp)
                .pointerInput(points) {
                    detectTapGestures { tap ->
                        if (points.isNotEmpty()) {
                            val slotWidth = size.width.toFloat() / points.size
                            val idx = (tap.x / slotWidth).toInt().coerceIn(0, points.lastIndex)
                            selectedIdx = idx
                        }
                    }
                }
        ) {
            val chartH = size.height - 8.dp.toPx()
            val slotW = if (points.isNotEmpty()) size.width / points.size else size.width

            for (step in 0..3) {
                val y = chartH * (step / 3f)
                drawLine(
                    color = c.border.copy(alpha = 0.65f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 0.7.dp.toPx()
                )
            }

            points.forEachIndexed { idx, pt ->
                val centerX = slotW * idx + slotW / 2f
                val barW = (slotW * 0.22f).coerceAtMost(10.dp.toPx())
                val gap = 4.dp.toPx()

                if (idx == selectedIdx) {
                    val boxW = (barW * 2f + gap + 18.dp.toPx()).coerceAtMost(slotW - 6.dp.toPx())
                    val boxLeft = centerX - boxW / 2f
                    drawRoundRect(
                        color = c.primary.copy(alpha = 0.09f),
                        topLeft = Offset(boxLeft, 0f),
                        size = Size(boxW, chartH),
                        cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                    )
                    drawRoundRect(
                        color = c.primary.copy(alpha = 0.30f),
                        topLeft = Offset(boxLeft, 0f),
                        size = Size(boxW, chartH),
                        cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
                        style = Stroke(width = 1.dp.toPx())
                    )
                }

                val incH = ((pt.income / maxVal).toFloat() * (chartH - 8.dp.toPx())).coerceAtLeast(3.dp.toPx())
                val expH = ((pt.expense / maxVal).toFloat() * (chartH - 8.dp.toPx())).coerceAtLeast(3.dp.toPx())

                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(c.success, c.success.copy(alpha = 0.22f)),
                        startY = chartH - incH,
                        endY = chartH
                    ),
                    topLeft = Offset(centerX - barW - gap / 2f, chartH - incH),
                    size = Size(barW, incH),
                    cornerRadius = CornerRadius(99.dp.toPx(), 99.dp.toPx())
                )

                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(c.info, c.info.copy(alpha = 0.22f)),
                        startY = chartH - expH,
                        endY = chartH
                    ),
                    topLeft = Offset(centerX + gap / 2f, chartH - expH),
                    size = Size(barW, expH),
                    cornerRadius = CornerRadius(99.dp.toPx(), 99.dp.toPx())
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            points.forEachIndexed { idx, pt ->
                Text(
                    text = pt.label,
                    color = if (idx == selectedIdx) c.primary else c.textMuted,
                    fontSize = 11.sp,
                    fontWeight = if (idx == selectedIdx) FontWeight.Bold else FontWeight.Normal,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
fun CategoryDonutChart(
    slices: List<CategorySlice>,
    hideValues: Boolean = false,
    modifier: Modifier = Modifier
) {
    val c = FsTheme.colors
    val palette = if (c.isDark) CATEGORY_PALETTE_DARK else CATEGORY_PALETTE_LIGHT
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "Despesas por Categoria",
            color = c.textMain,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp
        )
        Spacer(modifier = Modifier.height(12.dp))

        if (slices.isEmpty()) {
            Text(
                text = "Nenhuma despesa registrada neste mês.",
                color = c.textMuted,
                fontSize = 13.sp,
                modifier = Modifier.padding(vertical = 20.dp)
            )
            return@Column
        }

        val total = slices.sumOf { it.amount }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(140.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                    val strokeW = 20.dp.toPx()
                    var startAngle = -90f
                    slices.forEachIndexed { idx, s ->
                        val sweep = ((s.percentage / 100.0) * 360.0).toFloat()
                        val color = palette[idx % palette.size]
                        drawArc(
                            color = color,
                            startAngle = startAngle,
                            sweepAngle = (sweep - 2f).coerceAtLeast(1.5f),
                            useCenter = false,
                            style = Stroke(width = strokeW, cap = StrokeCap.Butt)
                        )
                        startAngle += sweep
                    }
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.widthIn(max = 78.dp)
                ) {
                    Text(
                        text = "Total",
                        color = c.textMuted,
                        fontSize = 10.sp,
                        maxLines = 1
                    )
                    Text(
                        text = FinanceEngine.formatMaskedCurrency(total, hideValues),
                        color = c.textMain,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                slices.take(5).forEachIndexed { idx, s ->
                    val color = palette[idx % palette.size]
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(color)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "${FinanceEngine.categoryEmoji(s.category)} ${s.category}",
                                color = c.textMain,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "${s.percentage.toInt()}%",
                            color = c.textMuted,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ProjectionLineChart(
    projection: CashFlowProjection,
    hideValues: Boolean = false,
    modifier: Modifier = Modifier
) {
    val c = FsTheme.colors
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Projeção de Fluxo de Caixa (3 meses)",
                    color = c.textMain,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                Text(
                    text = if (projection.usedRealAccounts) {
                        "Baseada no saldo real das suas contas + recorrências"
                    } else {
                        "Baseada no histórico e recorrências agendadas"
                    },
                    color = c.textMuted,
                    fontSize = 11.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (projection.values.isEmpty()) return@Column

        val minV = projection.values.minOrNull() ?: 0.0
        val maxV = projection.values.maxOrNull() ?: 1.0
        val span = max(1.0, maxV - minV)

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(130.dp)
        ) {
            val w = size.width
            val h = size.height - 16.dp.toPx()
            val slotW = w / projection.values.size
            val pts = projection.values.mapIndexed { idx, v ->
                val x = slotW * idx + slotW / 2f
                val normY = ((v - minV) / span).toFloat()
                val y = h - (normY * (h - 24.dp.toPx())) - 12.dp.toPx()
                Offset(x, y)
            }

            if (pts.size >= 2) {
                val fillPath = Path().apply {
                    moveTo(pts.first().x, h)
                    pts.forEach { lineTo(it.x, it.y) }
                    lineTo(pts.last().x, h)
                    close()
                }
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(c.primary.copy(alpha = 0.28f), Color.Transparent),
                        startY = 0f,
                        endY = h
                    )
                )

                val linePath = Path().apply {
                    moveTo(pts.first().x, pts.first().y)
                    for (i in 1 until pts.size) {
                        lineTo(pts[i].x, pts[i].y)
                    }
                }
                drawPath(
                    path = linePath,
                    color = c.primary,
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }

            pts.forEachIndexed { idx, pt ->
                val isPositive = projection.values[idx] >= 0.0
                val dotColor = if (isPositive) c.success else c.danger
                drawCircle(color = c.bgCard, radius = 6.dp.toPx(), center = pt)
                drawCircle(color = dotColor, radius = 4.dp.toPx(), center = pt)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            projection.labels.forEachIndexed { idx, label ->
                val v = projection.values.getOrElse(idx) { 0.0 }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(text = label, color = c.textMuted, fontSize = 11.sp, maxLines = 1)
                    Text(
                        text = FinanceEngine.formatMaskedCurrency(v, hideValues, signed = true),
                        color = if (v >= 0) c.success else c.danger,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    val c = FsTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(text = label, color = c.textMuted, fontSize = 11.sp)
    }
}
