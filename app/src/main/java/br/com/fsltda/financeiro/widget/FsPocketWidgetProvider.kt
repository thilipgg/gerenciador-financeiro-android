package br.com.fsltda.financeiro.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import br.com.fsltda.financeiro.MainActivity
import br.com.fsltda.financeiro.R
import br.com.fsltda.financeiro.data.FinanceRepository
import br.com.fsltda.financeiro.domain.FinanceEngine

/**
 * Widget Gemini Obsidian Pure — Barra Compacta Pocket (4×1).
 * Atalho minimalista de 1 linha com Saldo Livre, Limite/dia, botão rápido "+" e privacidade.
 */
class FsPocketWidgetProvider : AppWidgetProvider() {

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
        const val ACTION_TOGGLE_PRIVACY = "br.com.fsltda.financeiro.ACTION_POCKET_WIDGET_TOGGLE_PRIVACY"

        fun updateAllWidgets(context: Context) {
            val appCtx = context.applicationContext
            val manager = AppWidgetManager.getInstance(appCtx)
            val ids = manager.getAppWidgetIds(ComponentName(appCtx, FsPocketWidgetProvider::class.java))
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

            val views = RemoteViews(context.packageName, R.layout.fs_pocket_widget)

            val freeText = FinanceEngine.formatMaskedCurrency(
                value = snap.freeBalance,
                hideValues = hide,
                signed = true
            )
            views.setTextViewText(R.id.widget_pocket_val_free, freeText)
            views.setTextColor(
                R.id.widget_pocket_val_free,
                when {
                    hide -> WidgetStyle.TEXT_MUTED
                    snap.freeBalance >= 0.0 -> WidgetStyle.SUCCESS
                    else -> WidgetStyle.DANGER
                }
            )

            val dailyText = FinanceEngine.formatMaskedCurrency(
                value = snap.dailyAllowance,
                hideValues = hide,
                signed = false
            )
            views.setTextViewText(R.id.widget_pocket_val_daily, dailyText)
            views.setTextColor(
                R.id.widget_pocket_val_daily,
                if (hide) WidgetStyle.TEXT_MUTED else WidgetStyle.PRIMARY
            )

            views.setImageViewResource(
                R.id.widget_pocket_btn_privacy,
                if (hide) R.drawable.ic_widget_eye_off else R.drawable.ic_widget_eye_on
            )

            val openMonthlyIntent = Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_SHORTCUT_MONTHLY
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            views.setOnClickPendingIntent(
                android.R.id.background,
                PendingIntent.getActivity(
                    context,
                    2301,
                    openMonthlyIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            val quickAddIntent = Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_SHORTCUT_EXPENSE
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            views.setOnClickPendingIntent(
                R.id.widget_pocket_btn_add,
                PendingIntent.getActivity(
                    context,
                    2302,
                    quickAddIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            val togglePrivacyIntent = Intent(context, FsPocketWidgetProvider::class.java).apply {
                action = ACTION_TOGGLE_PRIVACY
            }
            views.setOnClickPendingIntent(
                R.id.widget_pocket_btn_privacy,
                PendingIntent.getBroadcast(
                    context,
                    2303,
                    togglePrivacyIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
