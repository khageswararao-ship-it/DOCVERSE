package com.docverse.app.core.schedule

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.docverse.app.MainActivity
import java.util.concurrent.TimeUnit

class ScheduleWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val jobId = inputData.getString(KEY_JOB_ID) ?: return Result.failure()
        val jobType = inputData.getString(KEY_JOB_TYPE) ?: ScheduleJobType.SENDER_REMINDER
        val summary = inputData.getString(KEY_SUMMARY) ?: "Scheduled DOCVERSE Task"

        val db = ScheduleDb(applicationContext)
        if (jobType == ScheduleJobType.TIME_LOCKED_RECEIVE) {
            db.updateStatus(jobId, ScheduleStatus.UNLOCKED)
        }

        val (title, body) = when (jobType) {
            ScheduleJobType.TIME_LOCKED_RECEIVE ->
                "Time-Locked Document Unlocked" to "$summary can now be opened in DOCVERSE Schedule."
            ScheduleJobType.NEARBY_QUEUE ->
                "Nearby Transfer Ready" to "Tap to send $summary via Bluetooth or Local Wi-Fi."
            else ->
                "Scheduled Send Reminder" to "Ready to send $summary — open DOCVERSE Connect for receiver's 5-min ID."
        }

        postNotification(jobId.hashCode(), title, body)
        return Result.success()
    }

    private fun postNotification(notifId: Int, title: String, body: String) {
        val mgr = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "DOCVERSE Schedule & Reminders",
                NotificationManager.IMPORTANCE_HIGH
            )
            mgr.createNotificationChannel(ch)
        }

        val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            applicationContext,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()

        mgr.notify(notifId, notif)
    }

    companion object {
        private const val CHANNEL_ID = "docverse_schedule_channel"
        const val KEY_JOB_ID = "job_id"
        const val KEY_JOB_TYPE = "job_type"
        const val KEY_SUMMARY = "summary"

        fun enqueue(context: Context, job: ScheduledJob, targetTimeMs: Long) {
            val delayMs = (targetTimeMs - System.currentTimeMillis()).coerceAtLeast(2_000L)
            val data = Data.Builder()
                .putString(KEY_JOB_ID, job.id)
                .putString(KEY_JOB_TYPE, job.jobType)
                .putString(KEY_SUMMARY, job.documentSummary)
                .build()

            val req = OneTimeWorkRequestBuilder<ScheduleWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setInputData(data)
                .addTag("docverse_job_${job.id}")
                .build()

            WorkManager.getInstance(context.applicationContext).enqueue(req)
        }

        fun cancel(context: Context, jobId: String) {
            WorkManager.getInstance(context.applicationContext).cancelAllWorkByTag("docverse_job_$jobId")
        }
    }
}
