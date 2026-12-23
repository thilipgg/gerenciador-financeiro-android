package br.com.fsltda.financeiro.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import br.com.fsltda.financeiro.MainActivity
import br.com.fsltda.financeiro.R
import br.com.fsltda.financeiro.data.FinanceRepository
import br.com.fsltda.financeiro.domain.FinanceEngine

/**
 * Widget Gemini Obsidian Pure — Radar de Vencimentos (4×2).
 * Exibe as próximas 3 contas pendentes com bolinha de urgência
 * (coral = atrasada, âmbar = hoje/amanhã, azul = próxima), total a pagar e saldo livre compacto.
 */
class FsRadarWidgetProvider : AppWidgetProvider() {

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
            WidgetStyle.togglePrivacyAndRefreshAll(context)
        }
    }

    companion object {
        const val ACTION_TOGGLE_PRIVACY = "br.com.fsltda.financeiro.ACTION_RADAR_WIDGET_TOGGLE_PRIVACY"

        private data class RowIds(
            val container: Int,
            val dot: Int,
            val date: Int,
            val desc: Int,
            val value: Int
        )

        private val ROWS = listOf(
            RowIds(R.id.widget_radar_row_1, R.id.widget_radar_dot_1, R.id.widget_radar_date_1, R.id.widget_radar_desc_1, R.id.widget_radar_val_1),
            RowIds(R.id.widget_radar_row_2, R.id.widget_radar_dot_2, R.id.widget_radar_date_2, R.id.widget_radar_desc_2, R.id.widget_radar_val_2),
            RowIds(R.id.widget_radar_row_3, R.id.widget_radar_dot_3, R.id.widget_radar_date_3, R.id.widget_radar_desc_3, R.id.widget_radar_val_3)
        )

        fun updateAllWidgets(context: Context) {
            val appCtx = context.applicationContext
            val manager = AppWidgetManager.getInstance(appCtx)
            val ids = manager.getAppWidgetIds(ComponentName(appCtx, FsRadarWidgetProvider::class.java))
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
            val items = snap.upcomingDueItems

            val views = RemoteViews(context.packageName, R.layout.fs_radar_widget)

            if (items.isEmpty()) {
                views.setViewVisibility(R.id.widget_radar_empty, View.VISIBLE)
                views.setTextColor(R.id.widget_radar_empty, WidgetStyle.SUCCESS)
                for (row in ROWS) {
                    views.setViewVisibility(row.container, View.GONE)
                }
            } else {
                views.setViewVisibility(R.id.widget_radar_empty, View.GONE)
                ROWS.forEachIndexed { idx, row ->
                    val item = items.getOrNull(idx)
                    if (item == null) {
                        views.setViewVisibility(row.container, View.GONE)
                    } else {
                        views.setViewVisibility(row.container, View.VISIBLE)
                        val dotRes = when {
                            item.isOverdue -> R.drawable.widget_alert_dot_danger
                            item.isUrgent -> R.drawable.widget_alert_dot_amber
                            else -> R.drawable.widget_alert_dot_blue
                        }
                        views.setImageViewResource(row.dot, dotRes)
                        views.setTextViewText(row.date, item.dateLabel)
                        views.setTextViewText(row.desc, item.description)
                        views.setTextViewText(
                            row.value,
                            FinanceEngine.formatMaskedCurrency(item.amount, hideValues = hide, signed = false)
                        )
                        views.setTextColor(
                            row.value,
                            if (hide) WidgetStyle.TEXT_MUTED else WidgetStyle.DANGER
                        )
                    }
                }
            }

            // Rodapé enxuto sem redundância: total a pagar à esquerda + saldo livre à direita
            val pendingText = FinanceEngine.formatMaskedCurrency(
                value = snap.pendingMonthTotal,
                hideValues = hide,
                signed = false
            )
            val pendingLabel = if (hide || snap.pendingMonthCount <= 0) {
                "A pagar: $pendingText"
            } else {
                "A pagar (${snap.pendingMonthCount}): $pendingText"
            }
            views.setTextViewText(R.id.widget_radar_pending_total, pendingLabel)

            val freeText = FinanceEngine.formatMaskedCurrency(
                value = snap.freeBalance,
                hideValues = hide,
                signed = true
            )
            views.setTextViewText(R.id.widget_radar_free_balance, "Livre: $freeText")
            views.setTextColor(
                R.id.widget_radar_free_balance,
                when {
                    hide -> WidgetStyle.TEXT_MUTED
                    snap.freeBalance >= 0.0 -> WidgetStyle.SUCCESS
                    else -> WidgetStyle.DANGER
                }
            )

            // Privacidade
            views.setImageViewResource(
                R.id.widget_radar_btn_privacy,
                if (hide) R.drawable.ic_widget_eye_off else R.drawable.ic_widget_eye_on
            )

            // Ações de toque
            val openTransactionsIntent = Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_OPEN_TRANSACTIONS
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            views.setOnClickPendingIntent(
                android.R.id.background,
                PendingIntent.getActivity(
                    context,
                    2201,
                    openTransactionsIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            val quickAddIntent = Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_SHORTCUT_EXPENSE
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            views.setOnClickPendingIntent(
                R.id.widget_radar_btn_add,
                PendingIntent.getActivity(
                    context,
                    2202,
                    quickAddIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            val togglePrivacyIntent = Intent(context, FsRadarWidgetProvider::class.java).apply {
                action = ACTION_TOGGLE_PRIVACY
            }
            views.setOnClickPendingIntent(
                R.id.widget_radar_btn_privacy,
                PendingIntent.getBroadcast(
                    context,
                    2203,
                    togglePrivacyIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
