package br.com.fsltda.financeiro.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews
import br.com.fsltda.financeiro.MainActivity
import br.com.fsltda.financeiro.R
import br.com.fsltda.financeiro.data.FinanceRepository
import br.com.fsltda.financeiro.domain.FinanceEngine

/**
 * Widget Obsidian Neon Tech — Radar de Vencimentos (4×2).
 * Exibe as próximas 3 contas pendentes ordenadas por vencimento com bolinha de urgência
 * (vermelha = atrasada, âmbar = hoje/amanhã, verde = próxima) e o saldo livre após pagar.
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
            val repo = FinanceRepository(context)
            val nextPrivacy = !repo.isPrivacyMode()
            repo.setPrivacyMode(nextPrivacy)
            val snap = repo.getWidgetSnapshot()
            repo.saveWidgetSnapshot(snap.copy(privacyMode = nextPrivacy))
            FsFinanceWidgetProvider.updateAllWidgets(context)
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
                            else -> R.drawable.widget_alert_dot_emerald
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
                            if (hide) Color.parseColor("#7F97AC") else Color.parseColor("#FF5C7C")
                        )
                    }
                }
            }

            // Rodapé: Saldo livre após pagar
            val freeText = FinanceEngine.formatMaskedCurrency(
                value = snap.freeBalance,
                hideValues = hide,
                signed = true
            )
            views.setTextViewText(R.id.widget_radar_free_balance, freeText)
            views.setTextColor(
                R.id.widget_radar_free_balance,
                when {
                    hide -> Color.parseColor("#7F97AC")
                    snap.freeBalance >= 0.0 -> Color.parseColor("#34F5A8")
                    else -> Color.parseColor("#FF5C7C")
                }
            )

            // Privacidade
            views.setImageViewResource(
                R.id.widget_radar_btn_privacy,
                if (hide) R.drawable.ic_widget_eye_off else R.drawable.ic_widget_eye_on
            )

            // Ações de toque (raiz abre Lançamentos; "+ Lançar" abre nova despesa; olho alterna privacidade)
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
