package com.docverse.app.core.backup

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class BackupRecord(
    val id: String,
    val filename: String,
    val docCount: Int,
    val sizeBytes: Long,
    val sha256Checksum: String,
    val destination: String, // local | pendrive | cloud | auto
    val createdAtMs: Long
)

data class SyncQueueItem(
    val documentId: String,
    val folderId: String,
    val title: String,
    val sha256Hash: String,
    val status: String, // pending | synced | conflict | failed
    val updatedAtMs: Long
)

data class AccountSessionState(
    val email: String = "",
    val token: String = "",
    val deviceId: String = "",
    val syncEnabled: Boolean = false,
    val autoBackupFreq: String = "off", // off | daily | weekly
    val lastBackupAtMs: Long = 0L,
    val lastSyncAtMs: Long = 0L
)

class BackupAndSyncDb(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION
) {
    private val prefsFile = File(context.applicationContext.filesDir, "vault_meta/backup_sync_prefs.json")

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE backup_history (
                id TEXT PRIMARY KEY,
                filename TEXT NOT NULL,
                doc_count INTEGER NOT NULL,
                size_bytes INTEGER NOT NULL,
                sha256_checksum TEXT NOT NULL,
                destination TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE sync_queue (
                document_id TEXT PRIMARY KEY,
                folder_id TEXT NOT NULL,
                title TEXT NOT NULL,
                sha256_hash TEXT NOT NULL,
                status TEXT NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE sync_folders (
                folder_id TEXT PRIMARY KEY,
                enabled INTEGER NOT NULL DEFAULT 1
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun recordBackup(filename: String, docCount: Int, sizeBytes: Long, sha256: String, destination: String) {
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("id", UUID.randomUUID().toString())
            put("filename", filename)
            put("doc_count", docCount)
            put("size_bytes", sizeBytes)
            put("sha256_checksum", sha256)
            put("destination", destination)
            put("created_at", now)
        }
        writableDatabase.insert("backup_history", null, values)
        saveAccountState(loadAccountState().copy(lastBackupAtMs = now))
    }

    fun getBackupHistory(): List<BackupRecord> {
        val list = mutableListOf<BackupRecord>()
        readableDatabase.rawQuery(
            "SELECT id, filename, doc_count, size_bytes, sha256_checksum, destination, created_at FROM backup_history ORDER BY created_at DESC LIMIT 30",
            null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    BackupRecord(
                        id = c.getString(0),
                        filename = c.getString(1),
                        docCount = c.getInt(2),
                        sizeBytes = c.getLong(3),
                        sha256Checksum = c.getString(4),
                        destination = c.getString(5),
                        createdAtMs = c.getLong(6)
                    )
                )
            }
        }
        return list
    }

    fun setFolderSyncEnabled(folderId: String, enabled: Boolean) {
        if (enabled) {
            writableDatabase.execSQL(
                "INSERT OR REPLACE INTO sync_folders(folder_id, enabled) VALUES(?, 1)",
                arrayOf<Any>(folderId)
            )
        } else {
            writableDatabase.delete("sync_folders", "folder_id = ?", arrayOf(folderId))
        }
    }

    fun getSyncedFolderIds(): Set<String> {
        val set = mutableSetOf<String>()
        readableDatabase.rawQuery("SELECT folder_id FROM sync_folders WHERE enabled = 1", null).use { c ->
            while (c.moveToNext()) set.add(c.getString(0))
        }
        return set
    }

    fun upsertSyncItem(item: SyncQueueItem) {
        val values = ContentValues().apply {
            put("document_id", item.documentId)
            put("folder_id", item.folderId)
            put("title", item.title)
            put("sha256_hash", item.sha256Hash)
            put("status", item.status)
            put("updated_at", item.updatedAtMs)
        }
        writableDatabase.insertWithOnConflict("sync_queue", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getSyncQueue(): List<SyncQueueItem> {
        val list = mutableListOf<SyncQueueItem>()
        readableDatabase.rawQuery(
            "SELECT document_id, folder_id, title, sha256_hash, status, updated_at FROM sync_queue ORDER BY updated_at DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    SyncQueueItem(
                        documentId = c.getString(0),
                        folderId = c.getString(1),
                        title = c.getString(2),
                        sha256Hash = c.getString(3),
                        status = c.getString(4),
                        updatedAtMs = c.getLong(5)
                    )
                )
            }
        }
        return list
    }

    fun loadAccountState(): AccountSessionState {
        if (!prefsFile.exists()) return AccountSessionState()
        return runCatching {
            val j = JSONObject(prefsFile.readText())
            AccountSessionState(
                email = j.optString("email", ""),
                token = j.optString("token", ""),
                deviceId = j.optString("device_id", ""),
                syncEnabled = j.optBoolean("sync_enabled", false),
                autoBackupFreq = j.optString("auto_backup_freq", "off"),
                lastBackupAtMs = j.optLong("last_backup_at", 0L),
                lastSyncAtMs = j.optLong("last_sync_at", 0L)
            )
        }.getOrDefault(AccountSessionState())
    }

    fun saveAccountState(state: AccountSessionState) {
        prefsFile.parentFile?.mkdirs()
        val j = JSONObject().apply {
            put("email", state.email)
            put("token", state.token)
            put("device_id", state.deviceId)
            put("sync_enabled", state.syncEnabled)
            put("auto_backup_freq", state.autoBackupFreq)
            put("last_backup_at", state.lastBackupAtMs)
            put("last_sync_at", state.lastSyncAtMs)
        }
        prefsFile.writeText(j.toString())
    }

    companion object {
        private const val DB_NAME = "docverse_backup_sync.db"
        private const val DB_VERSION = 1
    }
}
