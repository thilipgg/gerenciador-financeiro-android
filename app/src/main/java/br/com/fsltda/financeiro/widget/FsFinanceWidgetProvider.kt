package br.com.fsltda.financeiro.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import br.com.fsltda.financeiro.MainActivity
import br.com.fsltda.financeiro.R
import br.com.fsltda.financeiro.data.FinanceRepository
import br.com.fsltda.financeiro.domain.FinanceEngine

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

    companion object {
        const val ACTION_SHORTCUT_EXPENSE = "br.com.fsltda.financeiro.ACTION_SHORTCUT_EXPENSE"

        fun updateAllWidgets(context: Context) {
            val appCtx = context.applicationContext
            val manager = AppWidgetManager.getInstance(appCtx)
            val ids = manager.getAppWidgetIds(ComponentName(appCtx, FsFinanceWidgetProvider::class.java))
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

            val views = RemoteViews(context.packageName, R.layout.fs_finance_widget)

            val balanceText = FinanceEngine.formatMaskedCurrency(
                value = snap.freeBalance,
                hideValues = snap.privacyMode,
                signed = true
            )
            val dailyText = if (snap.privacyMode) {
                FinanceEngine.MASKED_MONEY
            } else {
                "${FinanceEngine.formatCurrency(snap.dailyAllowance)}/dia"
            }

            views.setTextViewText(R.id.widget_val_balance, balanceText)
            views.setTextColor(
                R.id.widget_val_balance,
                if (snap.freeBalance >= 0.0) Color.parseColor("#4EE58E") else Color.parseColor("#FF7894")
            )

            views.setTextViewText(R.id.widget_val_daily, dailyText)
            views.setTextViewText(R.id.widget_next_due, snap.nextDueText)
            views.setTextColor(
                R.id.widget_next_due,
                if (snap.hasAlert) Color.parseColor("#FFC45D") else Color.parseColor("#A7BDDB")
            )

            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPending = PendingIntent.getActivity(
                context,
                2001,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openAppPending)

            val quickAddIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_SHORTCUT_EXPENSE
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val quickAddPending = PendingIntent.getActivity(
                context,
                2002,
                quickAddIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_add, quickAddPending)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
