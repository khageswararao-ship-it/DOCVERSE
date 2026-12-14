package com.docverse.app.core.security

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class SecurityAuditEntry(
    val id: Long,
    val eventType: String,
    val detail: String,
    val createdAtMs: Long
)

/**
 * Local SQLite store for security audit events.
 * Never logs passwords, PINs, recovery keys, or encryption keys.
 */
class SecurityAuditDb(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE security_audit_logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                event_type TEXT NOT NULL,
                detail TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Future migrations preserved safely
    }

    fun logEvent(eventType: String, detail: String) {
        val values = ContentValues().apply {
            put("event_type", eventType)
            put("detail", detail)
            put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insert("security_audit_logs", null, values)
    }

    fun getRecentLogs(limit: Int = 50): List<SecurityAuditEntry> {
        val list = mutableListOf<SecurityAuditEntry>()
        readableDatabase.rawQuery(
            "SELECT id, event_type, detail, created_at FROM security_audit_logs ORDER BY id DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list.add(
                    SecurityAuditEntry(
                        id = cursor.getLong(0),
                        eventType = cursor.getString(1),
                        detail = cursor.getString(2),
                        createdAtMs = cursor.getLong(3)
                    )
                )
            }
        }
        return list
    }

    companion object {
        private const val DB_NAME = "docverse_security_audit.db"
        private const val DB_VERSION = 1
    }
}
