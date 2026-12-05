package br.com.fsltda.financeiro.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.view.View
import android.widget.RemoteViews
import br.com.fsltda.financeiro.MainActivity
import br.com.fsltda.financeiro.R
import br.com.fsltda.financeiro.data.FinanceRepository
import br.com.fsltda.financeiro.domain.FinanceEngine
import kotlin.math.max

/**
 * Widget Obsidian Neon Tech — Opção 1 (Cockpit Completo).
 * Mostra Saldo do Mês (igual à tela principal) + curva sparkline ao vivo,
 * Total em Contas, Limite/Dia, alerta de próximo vencimento, botão "+ Lançar"
 * e botão "Olhinho" para alternar privacidade direto da tela inicial.
 */
class FsFinanceWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (widgetId in appWidgetIds) {
            renderWidget(context, appWidgetManager, widgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_TOGGLE_PRIVACY) {
            val repo = FinanceRepository(context)
            val nextPrivacy = !repo.isPrivacyMode()
            repo.setPrivacyMode(nextPrivacy)
            val snap = repo.getWidgetSnapshot()
            repo.saveWidgetSnapshot(snap.copy(privacyMode = nextPrivacy))
            updateAllWidgets(context)
        }
    }

    companion object {
        const val ACTION_SHORTCUT_EXPENSE = "br.com.fsltda.financeiro.ACTION_SHORTCUT_EXPENSE"
        const val ACTION_TOGGLE_PRIVACY = "br.com.fsltda.financeiro.ACTION_WIDGET_TOGGLE_PRIVACY"

        fun updateAllWidgets(context: Context) {
            val appCtx = context.applicationContext
            val manager = AppWidgetManager.getInstance(appCtx)
            val ids = manager.getAppWidgetIds(ComponentName(appCtx, FsFinanceWidgetProvider::class.java))
            for (id in ids) {
                renderWidget(appCtx, manager, id)
            }
            FsFreeBalanceWidgetProvider.updateAllWidgets(appCtx)
            FsRadarWidgetProvider.updateAllWidgets(appCtx)
            FsPocketWidgetProvider.updateAllWidgets(appCtx)
        }

        private fun renderWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val repo = FinanceRepository(context)
            val snap = repo.getWidgetSnapshot()
            val hide = snap.privacyMode

            val views = RemoteViews(context.packageName, R.layout.fs_finance_widget)

            // 1. Saldo do Mês (idêntico à Visão Geral)
            val monthBalanceText = FinanceEngine.formatMaskedCurrency(
                value = snap.monthBalance,
                hideValues = hide,
                signed = true
            )
            views.setTextViewText(R.id.widget_val_month_balance, monthBalanceText)
            views.setTextColor(
                R.id.widget_val_month_balance,
                when {
                    hide -> Color.parseColor("#7F97AC")
                    snap.monthBalance >= 0.0 -> Color.parseColor("#34F5A8")
                    else -> Color.parseColor("#FF5C7C")
                }
            )

            // 2. Sparkline neon ao vivo (oculta no modo privacidade)
            if (hide) {
                views.setViewVisibility(R.id.widget_sparkline, View.INVISIBLE)
            } else {
                views.setViewVisibility(R.id.widget_sparkline, View.VISIBLE)
                views.setImageViewBitmap(
                    R.id.widget_sparkline,
                    renderSparklineBitmap(
                        points = snap.sparklinePoints,
                        positive = snap.monthBalance >= 0.0
                    )
                )
            }

            // 3. Pílulas da direita: Total em Contas + Limite/Dia
            val bankText = FinanceEngine.formatMaskedCurrency(
                value = snap.bankTotal,
                hideValues = hide,
                signed = false
            )
            val dailyText = FinanceEngine.formatMaskedCurrency(
                value = snap.dailyAllowance,
                hideValues = hide,
                signed = false
            )
            views.setTextViewText(R.id.widget_val_bank_total, bankText)
            views.setTextViewText(R.id.widget_val_daily, dailyText)

            // 4. Faixa inferior: Próximo vencimento (mascarando valor dinamicamente quando privacidade muda no widget)
            val dueLine = if (snap.nextDuePrefix.isNotBlank() && snap.nextDueAmount != null) {
                "${snap.nextDuePrefix} • ${FinanceEngine.formatMaskedCurrency(snap.nextDueAmount, hide)}"
            } else {
                snap.nextDueText
            }
            views.setTextViewText(R.id.widget_next_due, dueLine)
            views.setTextColor(
                R.id.widget_next_due,
                if (snap.hasAlert) Color.parseColor("#FBBF24") else Color.parseColor("#7F97AC")
            )
            views.setImageViewResource(
                R.id.widget_alert_dot,
                if (snap.hasAlert) R.drawable.widget_alert_dot_amber else R.drawable.widget_alert_dot_emerald
            )

            // 5. Ícone do botão de privacidade
            views.setImageViewResource(
                R.id.widget_btn_privacy,
                if (hide) R.drawable.ic_widget_eye_off else R.drawable.ic_widget_eye_on
            )

            // Ações de toque
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            views.setOnClickPendingIntent(
                android.R.id.background,
                PendingIntent.getActivity(
                    context,
                    2001,
                    openAppIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            val quickAddIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_SHORTCUT_EXPENSE
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            views.setOnClickPendingIntent(
                R.id.widget_btn_add,
                PendingIntent.getActivity(
                    context,
                    2002,
                    quickAddIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            val togglePrivacyIntent = Intent(context, FsFinanceWidgetProvider::class.java).apply {
                action = ACTION_TOGGLE_PRIVACY
            }
            views.setOnClickPendingIntent(
                R.id.widget_btn_privacy,
                PendingIntent.getBroadcast(
                    context,
                    2003,
                    togglePrivacyIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        private fun renderSparklineBitmap(points: List<Double>, positive: Boolean): Bitmap {
            val width = 300
            val height = 72
            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)

            val series = if (points.size >= 2) points else listOf(0.0, 0.35, 0.25, 0.65, 0.55, 0.9)
            val minV = series.minOrNull() ?: 0.0
            val maxV = series.maxOrNull() ?: 1.0
            val span = max(1e-6, maxV - minV)

            val padLeft = 4f
            val padRight = 13f
            val padTop = 12f
            val padBottom = 11f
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

            val mainColor = if (positive) Color.parseColor("#34F5A8") else Color.parseColor("#FF5C7C")
            val startColor = if (positive) Color.parseColor("#22D3EE") else Color.parseColor("#FF8FA3")

            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                shader = LinearGradient(
                    0f, 0f, 0f, height.toFloat(),
                    Color.argb(80, Color.red(mainColor), Color.green(mainColor), Color.blue(mainColor)),
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawPath(fillPath, fillPaint)

            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 10f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = Color.argb(55, Color.red(mainColor), Color.green(mainColor), Color.blue(mainColor))
            }
            canvas.drawPath(curve, glowPaint)

            val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 4.5f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                shader = LinearGradient(0f, 0f, width.toFloat(), 0f, startColor, mainColor, Shader.TileMode.CLAMP)
            }
            canvas.drawPath(curve, linePaint)

            val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = Color.argb(75, Color.red(mainColor), Color.green(mainColor), Color.blue(mainColor))
            }
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = mainColor
            }
            canvas.drawCircle(xs.last(), ys.last(), 9f, haloPaint)
            canvas.drawCircle(xs.last(), ys.last(), 4.8f, dotPaint)

            return bmp
        }
    }
}
