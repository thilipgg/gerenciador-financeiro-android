package br.com.fsltda.financeiro.util

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import br.com.fsltda.financeiro.MainActivity
import br.com.fsltda.financeiro.R
import br.com.fsltda.financeiro.data.FinanceRepository
import br.com.fsltda.financeiro.domain.FinanceEngine
import br.com.fsltda.financeiro.model.Transaction
import br.com.fsltda.financeiro.widget.FsFinanceWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

object DueDateNotificationHelper {

    private const val CHANNEL_ID = "fs_ltda_due_dates"
    const val NOTIFICATION_ID = 1042
    private const val WORK_NAME = "fs_ltda_daily_due_check"
    private const val ALARM_REQUEST_CODE = 3042

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    fun ensureChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Alertas de Contas a Vencer",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Avisos na véspera, no dia do vencimento e para contas em atraso."
        }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(channel)
    }

    // A permissão POST_NOTIFICATIONS é verificada na primeira linha (hasNotificationPermission).
    @SuppressLint("MissingPermission")
    fun checkAndNotifyDueDates(
        context: Context,
        repository: FinanceRepository,
        transactions: List<Transaction>,
        force: Boolean = false,
        sendTestIfNone: Boolean = false
    ): Boolean {
        if (!hasNotificationPermission(context)) return false

        val settings = repository.getNotificationPrefs()
        val hideValues = repository.isPrivacyMode()

        val today = LocalDate.now()
        val tomorrow = today.plusDays(1)
        val todayIso = FinanceEngine.formatDateISO(today)

        if (!force && repository.getLastNotificationDate() == todayIso) return false

        val unpaidExpenses = transactions.filter {
            FinanceEngine.normalizeTransactionType(it.type) == "expense" &&
                FinanceEngine.normalizeStatus(it.paidStatus) != "paid"
        }

        val overdue = if (settings.notifyOverdue) {
            unpaidExpenses.filter { tx ->
                val d = FinanceEngine.parseIsoDate(tx.dueDate) ?: FinanceEngine.parseIsoDate(tx.date)
                d != null && d.isBefore(today)
            }
        } else emptyList()

        val dueToday = if (settings.notifyOnDueDate) {
            unpaidExpenses.filter { tx ->
                val d = FinanceEngine.parseIsoDate(tx.dueDate) ?: FinanceEngine.parseIsoDate(tx.date)
                d == today
            }
        } else emptyList()

        val dueTomorrow = if (settings.notifyDayBefore) {
            unpaidExpenses.filter { tx ->
                val d = FinanceEngine.parseIsoDate(tx.dueDate) ?: FinanceEngine.parseIsoDate(tx.date)
                d == tomorrow
            }
        } else emptyList()

        val actionableTxs = overdue + dueToday + dueTomorrow

        if (actionableTxs.isEmpty() && !sendTestIfNone) return false

        ensureChannel(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            action = MainActivity.ACTION_OPEN_TRANSACTIONS
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            100,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (actionableTxs.isEmpty() && sendTestIfNone) {
            val testNotification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("F.S. LTDA — Alertas Ativos!")
                .setContentText("Tudo em dia hoje! Você será avisado na véspera e no dia de cada vencimento.")
                .setStyle(
                    NotificationCompat.BigTextStyle().bigText(
                        "Tudo em dia no momento! Sempre que uma conta vencer amanhã (véspera), hoje ou estiver atrasada, você receberá um alerta neste formato."
                    )
                )
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(openPendingIntent)
                .setAutoCancel(true)
                .build()

            return runCatching {
                NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, testNotification)
                true
            }.getOrDefault(false)
        }

        val lines = mutableListOf<String>()
        val tomorrowShort = "%02d/%02d".format(tomorrow.dayOfMonth, tomorrow.monthValue)

        overdue.forEach { tx ->
            val amt = FinanceEngine.formatMaskedCurrency(tx.amount, hideValues)
            lines.add("🚨 Atrasada: ${tx.description} — $amt")
        }
        dueToday.forEach { tx ->
            val amt = FinanceEngine.formatMaskedCurrency(tx.amount, hideValues)
            lines.add("⚠️ Vence hoje: ${tx.description} — $amt")
        }
        dueTomorrow.forEach { tx ->
            val amt = FinanceEngine.formatMaskedCurrency(tx.amount, hideValues)
            lines.add("📅 Amanhã ($tomorrowShort): ${tx.description} — $amt")
        }

        val title = when {
            dueToday.isNotEmpty() -> "F.S. LTDA — Conta(s) vencendo hoje!"
            dueTomorrow.isNotEmpty() -> "F.S. LTDA — Conta(s) vencem amanhã ($tomorrowShort)"
            else -> "F.S. LTDA — Conta(s) pendentes em atraso"
        }

        val summaryLine = lines.first()
        val bigText = lines.joinToString("\n")

        val markPaidActionLabel = if (actionableTxs.size == 1) {
            "✓ Marcar como Pago"
        } else {
            "✓ Quitar todas (${actionableTxs.size})"
        }

        val markPaidIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_MARK_PAID
            putStringArrayListExtra(
                NotificationActionReceiver.EXTRA_TRANSACTION_IDS,
                ArrayList(actionableTxs.map { it.id })
            )
        }
        val markPaidPending = PendingIntent.getBroadcast(
            context,
            101,
            markPaidIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(summaryLine)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openPendingIntent)
            .addAction(0, markPaidActionLabel, markPaidPending)
            .setAutoCancel(true)
            .build()

        return runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
            if (!force) {
                repository.setLastNotificationDate(todayIso)
            }
            true
        }.getOrDefault(false)
    }

    fun scheduleDailyWork(context: Context) {
        val appCtx = context.applicationContext
        val workRequest = PeriodicWorkRequestBuilder<DueDateWorker>(12, TimeUnit.HOURS).build()
        WorkManager.getInstance(appCtx).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            workRequest
        )
        scheduleNextDailyAlarm(appCtx)
    }

    fun scheduleNextDailyAlarm(context: Context) {
        val appCtx = context.applicationContext
        val repo = FinanceRepository(appCtx)
        val prefs = repo.getNotificationPrefs()

        val now = ZonedDateTime.now()
        var nextRun = now
            .withHour(prefs.reminderHour.coerceIn(0, 23))
            .withMinute(prefs.reminderMinute.coerceIn(0, 59))
            .withSecond(0)
            .withNano(0)

        if (!nextRun.isAfter(now)) {
            nextRun = nextRun.plusDays(1)
        }

        val alarmIntent = Intent(appCtx, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_DAILY_ALARM
        }
        val pending = PendingIntent.getBroadcast(
            appCtx,
            ALARM_REQUEST_CODE,
            alarmIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        // setWindow funciona em todas as versões do Android (8 a 15) sem exigir permissão especial de alarme exato
        runCatching {
            alarmManager.setWindow(
                AlarmManager.RTC_WAKEUP,
                nextRun.toInstant().toEpochMilli(),
                15 * 60 * 1000L, // janela de 15 min
                pending
            )
        }
    }
}

class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val appCtx = context.applicationContext
                val repo = FinanceRepository(appCtx)

                when (action) {
                    ACTION_MARK_PAID -> {
                        val ids = intent.getStringArrayListExtra(EXTRA_TRANSACTION_IDS).orEmpty()
                        if (ids.isNotEmpty()) {
                            repo.markTransactionsPaidByIds(ids)
                            NotificationManagerCompat.from(appCtx).cancel(DueDateNotificationHelper.NOTIFICATION_ID)

                            // Atualiza snapshot do Widget após quitar pela barra de notificações
                            runCatching {
                                val txs = repo.fetchTransactions()
                                val accs = repo.fetchAccounts()
                                val snap = FinanceEngine.computeWidgetSnapshot(
                                    transactions = txs,
                                    accounts = accs,
                                    paydayDay = repo.getPaydayDay(),
                                    paydayMode = repo.getPaydayMode(),
                                    privacyMode = repo.isPrivacyMode()
                                )
                                repo.saveWidgetSnapshot(snap)
                                FsFinanceWidgetProvider.updateAllWidgets(appCtx)
                            }
                        }
                    }

                    ACTION_DAILY_ALARM -> {
                        val user = repo.restoreSessionUser()
                        if (user != null && user.id.isNotBlank()) {
                            val txs = repo.fetchTransactions()
                            DueDateNotificationHelper.checkAndNotifyDueDates(appCtx, repo, txs, force = false)
                        }
                        DueDateNotificationHelper.scheduleNextDailyAlarm(appCtx)
                    }
                }
            } catch (_: Exception) {
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_MARK_PAID = "br.com.fsltda.financeiro.ACTION_MARK_PAID"
        const val ACTION_DAILY_ALARM = "br.com.fsltda.financeiro.ACTION_DAILY_ALARM"
        const val EXTRA_TRANSACTION_IDS = "extra_transaction_ids"
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val act = intent?.action ?: return
        if (act == Intent.ACTION_BOOT_COMPLETED || act == Intent.ACTION_MY_PACKAGE_REPLACED) {
            DueDateNotificationHelper.scheduleDailyWork(context.applicationContext)
        }
    }
}

class DueDateWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return runCatching {
            val repo = FinanceRepository(applicationContext)
            val user = repo.restoreSessionUser() ?: return Result.success()
            if (user.id.isNotBlank()) {
                val tx = repo.fetchTransactions()
                val accs = repo.fetchAccounts()
                val snap = FinanceEngine.computeWidgetSnapshot(
                    transactions = tx,
                    accounts = accs,
                    paydayDay = repo.getPaydayDay(),
                    paydayMode = repo.getPaydayMode(),
                    privacyMode = repo.isPrivacyMode()
                )
                repo.saveWidgetSnapshot(snap)
                FsFinanceWidgetProvider.updateAllWidgets(applicationContext)
                DueDateNotificationHelper.checkAndNotifyDueDates(applicationContext, repo, tx)
            }
            Result.success()
        }.getOrElse { Result.retry() }
    }
}
