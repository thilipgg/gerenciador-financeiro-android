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
 * Widget Gemini Obsidian Pure — Resumo do Mês (4×2).
 * Foco: Competência do Mês (Saldo do Mês + sparkline + Receitas vs Despesas + próximo vencimento),
 * sem duplicar Em Contas nem Limite/Dia (exclusivos dos widgets Saldo Livre e Pocket).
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
            WidgetStyle.togglePrivacyAndRefreshAll(context)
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

            // 1. Hero: Saldo do Mês
            val monthBalanceText = FinanceEngine.formatMaskedCurrency(
                value = snap.monthBalance,
                hideValues = hide,
                signed = true
            )
            views.setTextViewText(R.id.widget_val_month_balance, monthBalanceText)
            views.setTextColor(
                R.id.widget_val_month_balance,
                when {
                    hide -> WidgetStyle.TEXT_MUTED
                    snap.monthBalance >= 0.0 -> WidgetStyle.SUCCESS
                    else -> WidgetStyle.DANGER
                }
            )

            // 2. Sparkline Gemini ao vivo (oculta no modo privacidade)
            if (hide) {
                views.setViewVisibility(R.id.widget_sparkline, View.INVISIBLE)
            } else {
                views.setViewVisibility(R.id.widget_sparkline, View.VISIBLE)
                views.setImageViewBitmap(
                    R.id.widget_sparkline,
                    WidgetStyle.renderSparklineBitmap(
                        points = snap.sparklinePoints,
                        positive = snap.monthBalance >= 0.0
                    )
                )
            }

            // 3. Pílulas da direita: Receitas & Despesas (compatível com snapshots legados)
            val legacyZero = snap.monthIncome == 0.0 && snap.monthExpense == 0.0 && snap.monthBalance != 0.0
            val incomeText = if (legacyZero && !hide) {
                "—"
            } else {
                FinanceEngine.formatMaskedCurrency(value = snap.monthIncome, hideValues = hide, signed = false)
            }
            val expenseText = if (legacyZero && !hide) {
                "—"
            } else {
                FinanceEngine.formatMaskedCurrency(value = snap.monthExpense, hideValues = hide, signed = false)
            }
            views.setTextViewText(R.id.widget_val_income, incomeText)
            views.setTextColor(R.id.widget_val_income, if (hide) WidgetStyle.TEXT_MUTED else WidgetStyle.SUCCESS)
            views.setTextViewText(R.id.widget_val_expense, expenseText)
            views.setTextColor(R.id.widget_val_expense, if (hide) WidgetStyle.TEXT_MUTED else WidgetStyle.DANGER)

            // 4. Faixa inferior: Próximo vencimento
            val dueLine = if (snap.nextDuePrefix.isNotBlank() && snap.nextDueAmount != null) {
                "${snap.nextDuePrefix} • ${FinanceEngine.formatMaskedCurrency(snap.nextDueAmount, hide)}"
            } else {
                snap.nextDueText
            }
            views.setTextViewText(R.id.widget_next_due, dueLine)
            views.setTextColor(
                R.id.widget_next_due,
                if (snap.hasAlert) WidgetStyle.WARNING else WidgetStyle.TEXT_MUTED
            )
            views.setImageViewResource(
                R.id.widget_alert_dot,
                if (snap.hasAlert) R.drawable.widget_alert_dot_amber else R.drawable.widget_alert_dot_blue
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
    }
}
