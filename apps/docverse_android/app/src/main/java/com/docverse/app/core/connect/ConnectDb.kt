package com.docverse.app.core.connect

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class TransferHistoryEntry(
    val id: String,
    val direction: String,       // send | receive
    val transport: String,       // internet_relay | bluetooth | wifi_local
    val peerDeviceName: String,
    val fileCount: Int,
    val totalBytes: Long,
    val messageText: String,
    val status: String,          // delivered | received | rejected | expired | cancelled | failed
    val createdAtMs: Long,
    val completedAtMs: Long?
)

data class SavedConnectContact(
    val id: String,
    val displayName: String,
    val peerDeviceName: String,
    val lastTransport: String,
    val lastPeerRef: String,
    val updatedAtMs: Long
)

class ConnectDb(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION
) {
    private val prefsFile = File(context.applicationContext.filesDir, "vault_meta/connect_prefs.json")

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS transfer_history (
                id TEXT PRIMARY KEY,
                direction TEXT NOT NULL,
                transport TEXT NOT NULL,
                peer_device_name TEXT NOT NULL,
                file_count INTEGER NOT NULL,
                total_bytes INTEGER NOT NULL,
                message_text TEXT NOT NULL,
                status TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                completed_at INTEGER
            )
            """.trimIndent()
        )
        createSavedContactsTable(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        createSavedContactsTable(db)
    }

    private fun createSavedContactsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS saved_contacts (
                id TEXT PRIMARY KEY,
                display_name TEXT NOT NULL,
                peer_device_name TEXT NOT NULL,
                last_transport TEXT NOT NULL,
                last_peer_ref TEXT NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    fun recordTransfer(
        direction: String,
        transport: String,
        peerDeviceName: String,
        fileCount: Int,
        totalBytes: Long,
        messageText: String,
        status: String
    ) {
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("id", UUID.randomUUID().toString())
            put("direction", direction)
            put("transport", transport)
            put("peer_device_name", peerDeviceName)
            put("file_count", fileCount)
            put("total_bytes", totalBytes)
            put("message_text", messageText)
            put("status", status)
            put("created_at", now)
            put("completed_at", now)
        }
        writableDatabase.insert("transfer_history", null, values)
    }

    fun getHistory(limit: Int = 40): List<TransferHistoryEntry> {
        val list = mutableListOf<TransferHistoryEntry>()
        readableDatabase.rawQuery(
            """
            SELECT id, direction, transport, peer_device_name, file_count,
                   total_bytes, message_text, status, created_at, completed_at
            FROM transfer_history
            ORDER BY created_at DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    TransferHistoryEntry(
                        id = c.getString(0),
                        direction = c.getString(1),
                        transport = c.getString(2),
                        peerDeviceName = c.getString(3),
                        fileCount = c.getInt(4),
                        totalBytes = c.getLong(5),
                        messageText = c.getString(6),
                        status = c.getString(7),
                        createdAtMs = c.getLong(8),
                        completedAtMs = if (c.isNull(9)) null else c.getLong(9)
                    )
                )
            }
        }
        return list
    }

    fun loadServerUrl(): String {
        if (!prefsFile.exists()) return DEFAULT_SERVER_URL
        val saved = runCatching {
            JSONObject(prefsFile.readText()).optString("server_url", DEFAULT_SERVER_URL)
        }.getOrDefault(DEFAULT_SERVER_URL)
        if (saved.isBlank() || saved == "http://10.0.2.2:8080") {
            return DEFAULT_SERVER_URL
        }
        return saved
    }

    fun saveServerUrl(url: String) {
        prefsFile.parentFile?.mkdirs()
        prefsFile.writeText(JSONObject().put("server_url", url.trim().trimEnd('/')).toString())
    }

    fun saveOrUpdateContact(
        displayName: String,
        peerDeviceName: String,
        lastTransport: String,
        lastPeerRef: String
    ): SavedConnectContact {
        val cleanName = displayName.trim().ifBlank { peerDeviceName.trim() }
        val cleanPeer = peerDeviceName.trim().ifBlank { cleanName }
        val existing = listSavedContacts().find {
            it.peerDeviceName.equals(cleanPeer, ignoreCase = true) ||
                (lastPeerRef.isNotBlank() && it.lastPeerRef.equals(lastPeerRef.trim(), ignoreCase = true))
        }
        val now = System.currentTimeMillis()
        val contact = SavedConnectContact(
            id = existing?.id ?: UUID.randomUUID().toString(),
            displayName = cleanName,
            peerDeviceName = cleanPeer,
            lastTransport = lastTransport,
            lastPeerRef = lastPeerRef.trim(),
            updatedAtMs = now
        )
        writableDatabase.insertWithOnConflict("saved_contacts", null, ContentValues().apply {
            put("id", contact.id)
            put("display_name", contact.displayName)
            put("peer_device_name", contact.peerDeviceName)
            put("last_transport", contact.lastTransport)
            put("last_peer_ref", contact.lastPeerRef)
            put("updated_at", contact.updatedAtMs)
        }, SQLiteDatabase.CONFLICT_REPLACE)
        return contact
    }

    fun listSavedContacts(): List<SavedConnectContact> {
        val out = mutableListOf<SavedConnectContact>()
        readableDatabase.rawQuery(
            "SELECT id, display_name, peer_device_name, last_transport, last_peer_ref, updated_at FROM saved_contacts ORDER BY updated_at DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    SavedConnectContact(
                        id = c.getString(0),
                        displayName = c.getString(1),
                        peerDeviceName = c.getString(2),
                        lastTransport = c.getString(3),
                        lastPeerRef = c.getString(4),
                        updatedAtMs = c.getLong(5)
                    )
                )
            }
        }
        return out
    }

    fun deleteSavedContact(id: String) {
        writableDatabase.delete("saved_contacts", "id = ?", arrayOf(id))
    }

    fun friendlyNameForPeer(peerDeviceName: String): String {
        val saved = listSavedContacts().find { it.peerDeviceName.equals(peerDeviceName, ignoreCase = true) }
        return saved?.displayName ?: peerDeviceName
    }

    companion object {
        private const val DB_NAME = "docverse_connect.db"
        private const val DB_VERSION = 2
        const val DEFAULT_SERVER_URL = "https://docverse-backend.onrender.com"
    }
}
