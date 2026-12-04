package br.com.fsltda.financeiro.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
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
import java.time.LocalDate
import java.util.concurrent.TimeUnit

object DueDateNotificationHelper {

    private const val CHANNEL_ID = "fs_ltda_due_dates"
    private const val NOTIFICATION_ID = 1042
    private const val WORK_NAME = "fs_ltda_daily_due_check"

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
            "Alertas de Vencimento",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Avisos diários sobre lançamentos que vencem hoje ou amanhã."
        }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(channel)
    }

    fun checkAndNotifyDueDates(
        context: Context,
        repository: FinanceRepository,
        transactions: List<Transaction>,
        force: Boolean = false
    ) {
        if (!hasNotificationPermission(context)) return

        val today = LocalDate.now()
        val tomorrow = today.plusDays(1)
        val todayIso = FinanceEngine.formatDateISO(today)

        if (!force && repository.getLastNotificationDate() == todayIso) return

        val unpaid = transactions.filter { FinanceEngine.normalizeStatus(it.paidStatus) != "paid" }
        val dueToday = unpaid.filter { FinanceEngine.parseIsoDate(it.dueDate) == today }
        val dueTomorrow = unpaid.filter { FinanceEngine.parseIsoDate(it.dueDate) == tomorrow }

        if (dueToday.isEmpty() && dueTomorrow.isEmpty()) return

        val parts = mutableListOf<String>()
        if (dueToday.isNotEmpty()) {
            parts.add("Vencem hoje: ${dueToday.joinToString(", ") { it.description }}.")
        }
        if (dueTomorrow.isNotEmpty()) {
            parts.add("Vencem amanhã: ${dueTomorrow.joinToString(", ") { it.description }}.")
        }

        ensureChannel(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val bodyText = parts.joinToString(" ")
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("F.S. LTDA — Contas a vencer")
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
            repository.setLastNotificationDate(todayIso)
        }
    }

    fun scheduleDailyWork(context: Context) {
        val workRequest = PeriodicWorkRequestBuilder<DueDateWorker>(12, TimeUnit.HOURS).build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            workRequest
        )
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
                DueDateNotificationHelper.checkAndNotifyDueDates(applicationContext, repo, tx)
            }
            Result.success()
        }.getOrElse { Result.retry() }
    }
}
