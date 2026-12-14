package com.docverse.app.core.schedule

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

object ScheduleStatus {
    const val QUEUED = "queued"
    const val UPLOADING = "uploading"
    const val UPLOADED = "uploaded"
    const val DELIVERED = "delivered"
    const val RECEIVED = "received"
    const val UNLOCKED = "unlocked"
    const val EXPIRED = "expired"
    const val FAILED = "failed"
}

object ScheduleJobType {
    const val SENDER_REMINDER = "sender_reminder"
    const val NEARBY_QUEUE = "nearby_queue"
    const val TIME_LOCKED_SEND = "time_locked_send"
    const val TIME_LOCKED_RECEIVE = "time_locked_receive"
}

data class ScheduledJob(
    val id: String,
    val jobType: String,
    val documentIdsJson: String,
    val documentSummary: String,
    val messageText: String,
    val transport: String,
    val scheduledForMs: Long,
    val unlockAtMs: Long,
    val status: String,
    val packagePath: String?,
    val remoteRef: String?,
    val createdAtMs: Long
)

class ScheduleDb(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE scheduled_jobs (
                id TEXT PRIMARY KEY,
                job_type TEXT NOT NULL,
                document_ids_json TEXT NOT NULL,
                document_summary TEXT NOT NULL,
                message_text TEXT NOT NULL,
                transport TEXT NOT NULL,
                scheduled_for INTEGER NOT NULL,
                unlock_at INTEGER NOT NULL,
                status TEXT NOT NULL,
                package_path TEXT,
                remote_ref TEXT,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun insertJob(job: ScheduledJob) {
        val values = ContentValues().apply {
            put("id", job.id)
            put("job_type", job.jobType)
            put("document_ids_json", job.documentIdsJson)
            put("document_summary", job.documentSummary)
            put("message_text", job.messageText)
            put("transport", job.transport)
            put("scheduled_for", job.scheduledForMs)
            put("unlock_at", job.unlockAtMs)
            put("status", job.status)
            put("package_path", job.packagePath)
            put("remote_ref", job.remoteRef)
            put("created_at", job.createdAtMs)
        }
        writableDatabase.insertOrThrow("scheduled_jobs", null, values)
    }

    fun updateStatus(id: String, newStatus: String) {
        val values = ContentValues().apply { put("status", newStatus) }
        writableDatabase.update("scheduled_jobs", values, "id = ?", arrayOf(id))
    }

    fun deleteJob(id: String) {
        writableDatabase.delete("scheduled_jobs", "id = ?", arrayOf(id))
    }

    fun getAllJobs(): List<ScheduledJob> {
        val list = mutableListOf<ScheduledJob>()
        readableDatabase.rawQuery(
            """
            SELECT id, job_type, document_ids_json, document_summary, message_text,
                   transport, scheduled_for, unlock_at, status, package_path, remote_ref, created_at
            FROM scheduled_jobs
            ORDER BY scheduled_for ASC
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    ScheduledJob(
                        id = c.getString(0),
                        jobType = c.getString(1),
                        documentIdsJson = c.getString(2),
                        documentSummary = c.getString(3),
                        messageText = c.getString(4),
                        transport = c.getString(5),
                        scheduledForMs = c.getLong(6),
                        unlockAtMs = c.getLong(7),
                        status = c.getString(8),
                        packagePath = if (c.isNull(9)) null else c.getString(9),
                        remoteRef = if (c.isNull(10)) null else c.getString(10),
                        createdAtMs = c.getLong(11)
                    )
                )
            }
        }
        return list
    }

    companion object {
        private const val DB_NAME = "docverse_schedule.db"
        private const val DB_VERSION = 1
    }
}
