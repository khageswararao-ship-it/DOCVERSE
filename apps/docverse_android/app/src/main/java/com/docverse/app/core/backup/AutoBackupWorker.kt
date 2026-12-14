package com.docverse.app.core.backup

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.docverse.app.MainActivity
import java.util.concurrent.TimeUnit

/**
 * Triggers periodic offline backup reminders so encryption passwords never have to be persisted in plaintext.
 */
class AutoBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val mgr = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            mgr.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "DOCVERSE Backup Reminders",
                    NotificationManager.IMPORTANCE_DEFAULT
                )
            )
        }

        val pi = PendingIntent.getActivity(
            applicationContext,
            707,
            Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_save)
            .setContentTitle("DOCVERSE Encrypted Backup Due")
            .setContentText("Tap to create a fresh .pdfvault backup of your offline documents.")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()

        mgr.notify(707, notif)
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "docverse_auto_backup_reminder"
        private const val CHANNEL_ID = "docverse_backup_channel"

        fun configureSchedule(context: Context, frequency: String) {
            val wm = WorkManager.getInstance(context.applicationContext)
            val days = when (frequency) {
                "daily" -> 1L
                "weekly" -> 7L
                else -> {
                    wm.cancelUniqueWork(WORK_NAME)
                    return
                }
            }
            val req = PeriodicWorkRequestBuilder<AutoBackupWorker>(days, TimeUnit.DAYS).build()
            wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }
}
