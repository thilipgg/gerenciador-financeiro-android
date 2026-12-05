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
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.widget.RemoteViews
import br.com.fsltda.financeiro.MainActivity
import br.com.fsltda.financeiro.R
import br.com.fsltda.financeiro.data.FinanceRepository
import br.com.fsltda.financeiro.domain.FinanceEngine
import kotlin.math.roundToInt

/**
 * Widget Obsidian Neon Tech — Fechamento & Saldo Livre.
 * Mostra quanto sobra após pagar as pendências do mês com o saldo das contas
 * bancárias, barra neon de comprometimento, Total em Contas, Total A Pagar (qtd)
 * e Limite/dia até o pagamento.
 */
class FsFreeBalanceWidgetProvider : AppWidgetProvider() {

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
            FsFinanceWidgetProvider.updateAllWidgets(context)
        }
    }

    companion object {
        const val ACTION_TOGGLE_PRIVACY = "br.com.fsltda.financeiro.ACTION_FREE_WIDGET_TOGGLE_PRIVACY"

        fun updateAllWidgets(context: Context) {
            val appCtx = context.applicationContext
            val manager = AppWidgetManager.getInstance(appCtx)
            val ids = manager.getAppWidgetIds(ComponentName(appCtx, FsFreeBalanceWidgetProvider::class.java))
            if (ids.isEmpty()) return
            for (id in ids) {
                renderWidget(appCtx, manager, id)
            }
        }

        private fun renderWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val repo = FinanceRepository(context)
            val snap = repo.getWidgetSnapshot()
            val hide = snap.privacyMode
            val isDeficit = snap.freeBalance < 0.0

            // Fallback compatível com snapshots salvos antes desta versão
            val legacyPendingDiff = snap.bankTotal - snap.freeBalance
            val effectivePending = if (snap.pendingMonthTotal == 0.0 && snap.pendingMonthCount == 0 && legacyPendingDiff > 0.005) {
                legacyPendingDiff
            } else {
                snap.pendingMonthTotal
            }
            val effectiveCommitment = if (snap.commitmentPercent == 0 && effectivePending > 0.005) {
                if (snap.bankTotal <= 0.0) 100 else ((effectivePending / snap.bankTotal) * 100.0).roundToInt().coerceAtLeast(0)
            } else {
                snap.commitmentPercent
            }

            val views = RemoteViews(context.packageName, R.layout.fs_free_balance_widget)

            // 1. Hero: Saldo Livre após Pendências
            val freeBalanceText = FinanceEngine.formatMaskedCurrency(
                value = snap.freeBalance,
                hideValues = hide,
                signed = true
            )
            views.setTextViewText(R.id.widget_free_val_balance, freeBalanceText)
            views.setTextColor(
                R.id.widget_free_val_balance,
                when {
                    hide -> Color.parseColor("#7F97AC")
                    !isDeficit -> Color.parseColor("#34F5A8")
                    else -> Color.parseColor("#FF5C7C")
                }
            )

            // 2. Barra neon de comprometimento + legenda
            if (hide) {
                views.setViewVisibility(R.id.widget_free_bar, View.INVISIBLE)
                views.setTextViewText(R.id.widget_free_commitment_label, "Valores ocultos")
                views.setTextColor(R.id.widget_free_commitment_label, Color.parseColor("#7F97AC"))
            } else {
                views.setViewVisibility(R.id.widget_free_bar, View.VISIBLE)
                views.setImageViewBitmap(
                    R.id.widget_free_bar,
                    renderCommitmentBarBitmap(
                        percent = effectiveCommitment,
                        isDeficit = isDeficit
                    )
                )
                val commitmentLabel = when {
                    snap.pendingMonthCount == 0 && effectivePending <= 0.0 -> "Sem pendências no mês"
                    isDeficit -> "$effectiveCommitment% • Déficit nas contas"
                    else -> "$effectiveCommitment% do saldo comprometido"
                }
                val commitmentColor = when {
                    isDeficit || effectiveCommitment > 95 -> Color.parseColor("#FF5C7C")
                    effectiveCommitment > 70 -> Color.parseColor("#FBBF24")
                    else -> Color.parseColor("#7F97AC")
                }
                views.setTextViewText(R.id.widget_free_commitment_label, commitmentLabel)
                views.setTextColor(R.id.widget_free_commitment_label, commitmentColor)
            }

            // 3. Pílulas da direita: Total em Contas + Pendências do Mês
            val bankText = FinanceEngine.formatMaskedCurrency(
                value = snap.bankTotal,
                hideValues = hide,
                signed = false
            )
            val pendingText = FinanceEngine.formatMaskedCurrency(
                value = effectivePending,
                hideValues = hide,
                signed = false
            )
            val pendingLabel = when {
                hide || snap.pendingMonthCount <= 0 -> "A pagar"
                snap.pendingMonthCount >= 10 -> "Pagar (${snap.pendingMonthCount})"
                else -> "A pagar (${snap.pendingMonthCount})"
            }
            views.setTextViewText(R.id.widget_free_val_bank_total, bankText)
            views.setTextViewText(R.id.widget_free_lbl_pending, pendingLabel)
            views.setTextViewText(R.id.widget_free_val_pending, pendingText)
            views.setTextColor(
                R.id.widget_free_val_pending,
                when {
                    hide -> Color.parseColor("#7F97AC")
                    effectivePending > 0.0 -> Color.parseColor("#FF5C7C")
                    else -> Color.parseColor("#34F5A8")
                }
            )

            // 4. Rodapé: Limite/dia até o pagamento
            val dailyText = FinanceEngine.formatMaskedCurrency(
                value = snap.dailyAllowance,
                hideValues = hide,
                signed = false
            )
            val daysLabel = if (snap.daysUntilPayday == 1) {
                "falta 1 dia"
            } else {
                "faltam ${snap.daysUntilPayday} dias"
            }
            views.setTextViewText(R.id.widget_free_footer, "Limite/dia: $dailyText • $daysLabel")
            val (dotDrawable, footerColor) = when {
                hide -> R.drawable.widget_alert_dot_emerald to Color.parseColor("#7F97AC")
                isDeficit -> R.drawable.widget_alert_dot_danger to Color.parseColor("#FF5C7C")
                effectiveCommitment > 80 || snap.hasAlert ->
                    R.drawable.widget_alert_dot_amber to Color.parseColor("#FBBF24")
                else -> R.drawable.widget_alert_dot_emerald to Color.parseColor("#22D3EE")
            }
            views.setImageViewResource(R.id.widget_free_status_dot, dotDrawable)
            views.setTextColor(R.id.widget_free_footer, footerColor)

            // 5. Ícone do botão de privacidade
            views.setImageViewResource(
                R.id.widget_free_btn_privacy,
                if (hide) R.drawable.ic_widget_eye_off else R.drawable.ic_widget_eye_on
            )

            // 6. Ações de toque (raiz abre Controle Mensal; "+ Lançar" abre nova despesa; olho alterna privacidade)
            val openMonthlyIntent = Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_SHORTCUT_MONTHLY
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            views.setOnClickPendingIntent(
                android.R.id.background,
                PendingIntent.getActivity(
                    context,
                    2101,
                    openMonthlyIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            val quickAddIntent = Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_SHORTCUT_EXPENSE
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            views.setOnClickPendingIntent(
                R.id.widget_free_btn_add,
                PendingIntent.getActivity(
                    context,
                    2102,
                    quickAddIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            val togglePrivacyIntent = Intent(context, FsFreeBalanceWidgetProvider::class.java).apply {
                action = ACTION_TOGGLE_PRIVACY
            }
            views.setOnClickPendingIntent(
                R.id.widget_free_btn_privacy,
                PendingIntent.getBroadcast(
                    context,
                    2103,
                    togglePrivacyIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        private fun renderCommitmentBarBitmap(percent: Int, isDeficit: Boolean): Bitmap {
            val width = 300
            val height = 28
            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)

            val padX = 2f
            val padY = 4f
            val trackRect = RectF(padX, padY, width - padX, height - padY)
            val radius = (height - padY * 2f) / 2f

            val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = Color.parseColor("#11202D")
            }
            canvas.drawRoundRect(trackRect, radius, radius, trackPaint)

            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f
                color = Color.parseColor("#1E3345")
            }
            canvas.drawRoundRect(trackRect, radius, radius, borderPaint)

            val clampedRatio = if (isDeficit) 1f else (percent.coerceIn(0, 100) / 100f)
            if (clampedRatio > 0f) {
                val minVisibleWidth = radius * 2f
                val fillRight = padX + (trackRect.width() * clampedRatio).coerceAtLeast(minVisibleWidth)
                    .coerceAtMost(trackRect.width())
                val fillRect = RectF(padX, padY, fillRight, height - padY)

                val (startColor, endColor) = when {
                    isDeficit || percent > 95 -> Color.parseColor("#FF8FA3") to Color.parseColor("#FF5C7C")
                    percent > 70 -> Color.parseColor("#FDE047") to Color.parseColor("#FBBF24")
                    else -> Color.parseColor("#22D3EE") to Color.parseColor("#34F5A8")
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
}
