package br.com.fsltda.financeiro.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import br.com.fsltda.financeiro.data.FinanceRepository
import kotlin.math.max

/**
 * Design system compartilhado para todos os widgets F.S. LTDA
 * (Opção 1 — Gemini Obsidian Pure, uniforme com Theme.kt / ShoppingTheme.kt).
 */
internal object WidgetStyle {
    val TEXT_MAIN = Color.parseColor("#E3E3E3")
    val TEXT_MUTED = Color.parseColor("#A8ABB0")
    val PRIMARY = Color.parseColor("#8AB4F8")
    val PRIMARY_SOFT_TEXT = Color.parseColor("#A8C7FA")
    val LAVENDER = Color.parseColor("#B3A7FF")
    val SUCCESS = Color.parseColor("#6DD58C")
    val WARNING = Color.parseColor("#FCD06B")
    val WARNING_LIGHT = Color.parseColor("#FDE293")
    val DANGER = Color.parseColor("#F28B82")
    val DANGER_LIGHT = Color.parseColor("#F6B0A9")
    val TRACK_BG = Color.parseColor("#282A2C")
    val TRACK_BORDER = Color.parseColor("#333537")

    /** Alterna privacidade no repositório e sincroniza todos os 4 widgets. */
    fun togglePrivacyAndRefreshAll(context: Context) {
        val repo = FinanceRepository(context)
        val nextPrivacy = !repo.isPrivacyMode()
        repo.setPrivacyMode(nextPrivacy)
        val snap = repo.getWidgetSnapshot()
        repo.saveWidgetSnapshot(snap.copy(privacyMode = nextPrivacy))
        FsFinanceWidgetProvider.updateAllWidgets(context)
    }

    /** Sparkline anti-aliased Gemini (Azul → Verde Sálvia quando positivo; Coral quando negativo). */
    fun renderSparklineBitmap(points: List<Double>, positive: Boolean): Bitmap {
        val width = 360
        val height = 84
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val series = if (points.size >= 2) points else listOf(0.0, 0.35, 0.25, 0.65, 0.55, 0.9)
        val minV = series.minOrNull() ?: 0.0
        val maxV = series.maxOrNull() ?: 1.0
        val span = max(1e-6, maxV - minV)

        val padLeft = 6f
        val padRight = 16f
        val padTop = 14f
        val padBottom = 12f
        val drawW = width - padLeft - padRight
        val drawH = height - padTop - padBottom

        val xs = FloatArray(series.size)
        val ys = FloatArray(series.size)
        series.forEachIndexed { idx, v ->
            xs[idx] = padLeft + drawW * (idx.toFloat() / (series.size - 1).coerceAtLeast(1))
            val norm = if (maxV == minV) 0.5f else ((v - minV) / span).toFloat()
            ys[idx] = (height - padBottom) - norm * drawH
        }

        val curve = Path().apply {
            moveTo(xs[0], ys[0])
            for (i in 1 until series.size) {
                val midX = (xs[i - 1] + xs[i]) / 2f
                cubicTo(midX, ys[i - 1], midX, ys[i], xs[i], ys[i])
            }
        }

        val fillPath = Path(curve).apply {
            lineTo(xs.last(), height.toFloat())
            lineTo(xs.first(), height.toFloat())
            close()
        }

        val mainColor = if (positive) SUCCESS else DANGER
        val startColor = if (positive) PRIMARY else DANGER_LIGHT

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                0f, 0f, 0f, height.toFloat(),
                Color.argb(54, Color.red(mainColor), Color.green(mainColor), Color.blue(mainColor)),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(fillPath, fillPaint)

        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 9f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = Color.argb(40, Color.red(mainColor), Color.green(mainColor), Color.blue(mainColor))
        }
        canvas.drawPath(curve, glowPaint)

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4.6f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            shader = LinearGradient(0f, 0f, width.toFloat(), 0f, startColor, mainColor, Shader.TileMode.CLAMP)
        }
        canvas.drawPath(curve, linePaint)

        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.argb(64, Color.red(mainColor), Color.green(mainColor), Color.blue(mainColor))
        }
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = mainColor
        }
        canvas.drawCircle(xs.last(), ys.last(), 9.5f, haloPaint)
        canvas.drawCircle(xs.last(), ys.last(), 4.8f, dotPaint)

        return bmp
    }

    /** Barra de comprometimento Gemini (Azul → Lavanda ≤ 70%, Âmbar 71–95%, Coral > 95% ou déficit). */
    fun renderCommitmentBarBitmap(percent: Int, isDeficit: Boolean): Bitmap {
        val width = 360
        val height = 24
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val padX = 2f
        val padY = 4f
        val trackRect = RectF(padX, padY, width - padX, height - padY)
        val radius = (height - padY * 2f) / 2f

        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = TRACK_BG
        }
        canvas.drawRoundRect(trackRect, radius, radius, trackPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.6f
            color = TRACK_BORDER
        }
        canvas.drawRoundRect(trackRect, radius, radius, borderPaint)

        val clampedRatio = if (isDeficit) 1f else (percent.coerceIn(0, 100) / 100f)
        if (clampedRatio > 0f) {
            val minVisibleWidth = radius * 2f
            val fillRight = padX + (trackRect.width() * clampedRatio).coerceAtLeast(minVisibleWidth)
                .coerceAtMost(trackRect.width())
            val fillRect = RectF(padX, padY, fillRight, height - padY)

            val (startColor, endColor) = when {
                isDeficit || percent > 95 -> DANGER_LIGHT to DANGER
                percent > 70 -> WARNING_LIGHT to WARNING
                else -> PRIMARY to LAVENDER
            }

            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                shader = LinearGradient(
                    fillRect.left, 0f, fillRect.right, 0f,
                    startColor, endColor,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRoundRect(fillRect, radius, radius, fillPaint)
        }

        return bmp
    }
}
