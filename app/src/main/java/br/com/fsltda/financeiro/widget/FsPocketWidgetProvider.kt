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

/**
 * Widget Obsidian Neon Tech — Barra Compacta Pocket (4×1).
 * Ocupa apenas 1 linha na tela inicial exibindo Saldo Livre após Pendências,
 * Limite/dia, atalho rápido "+" e botão de privacidade.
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
            val repo = FinanceRepository(context)
            val nextPrivacy = !repo.isPrivacyMode()
            repo.setPrivacyMode(nextPrivacy)
            val snap = repo.getWidgetSnapshot()
            repo.saveWidgetSnapshot(snap.copy(privacyMode = nextPrivacy))
            FsFinanceWidgetProvider.updateAllWidgets(context)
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
                    hide -> Color.parseColor("#7F97AC")
                    snap.freeBalance >= 0.0 -> Color.parseColor("#34F5A8")
                    else -> Color.parseColor("#FF5C7C")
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
                if (hide) Color.parseColor("#7F97AC") else Color.parseColor("#22D3EE")
            )

            views.setImageViewResource(
                R.id.widget_pocket_btn_privacy,
                if (hide) R.drawable.ic_widget_eye_off else R.drawable.ic_widget_eye_on
            )

            // Ações de toque (raiz abre Controle Mensal; "+" abre nova despesa; olho alterna privacidade)
            val openMonthlyIntent = Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_SHORTCUT_MONTHLY
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            views.setOnClickPendingIntent(
                R.id.widget_pocket_root,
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
