package com.docverse.app.core.backup

import android.content.Context
import android.os.Build
import com.docverse.app.core.security.PureVaultCrypto
import com.docverse.app.core.vault.VaultDocument
import com.docverse.app.core.vault.VaultRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

data class RegisteredDeviceInfo(
    val deviceId: String,
    val name: String,
    val platform: String,
    val revoked: Boolean
)

data class SyncRunResult(
    val uploadedCount: Int,
    val conflictsCount: Int,
    val failedCount: Int
)

class SyncManager(
    context: Context,
    private val vaultRepo: VaultRepository,
    private val db: BackupAndSyncDb
) {
    private val appContext = context.applicationContext
    private val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
    private val tmpDir = File(appContext.cacheDir, "sync_tmp").apply { mkdirs() }

    suspend fun register(serverUrl: String, email: String, password: String): Result<AccountSessionState> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().apply {
                    put("email", email.trim())
                    put("password", password)
                    put("device_name", deviceName)
                    put("platform", "android")
                }
                val body = postJson("${serverUrl.trimEnd('/')}/v1/auth/register", payload)
                val j = JSONObject(body)
                val updated = db.loadAccountState().copy(
                    email = email.trim(),
                    token = j.getString("token"),
                    deviceId = j.getString("device_id")
                )
                db.saveAccountState(updated)
                updated
            }
        }

    suspend fun login(serverUrl: String, email: String, password: String): Result<AccountSessionState> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().apply {
                    put("email", email.trim())
                    put("password", password)
                    put("device_name", deviceName)
                    put("platform", "android")
                }
                val body = postJson("${serverUrl.trimEnd('/')}/v1/auth/login", payload)
                val j = JSONObject(body)
                val updated = db.loadAccountState().copy(
                    email = email.trim(),
                    token = j.getString("token"),
                    deviceId = j.getString("device_id")
                )
                db.saveAccountState(updated)
                updated
            }
        }

    fun signOut(): AccountSessionState {
        val cleared = db.loadAccountState().copy(email = "", token = "", deviceId = "", syncEnabled = false)
        db.saveAccountState(cleared)
        return cleared
    }

    suspend fun listDevices(serverUrl: String): Result<List<RegisteredDeviceInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            val tok = db.loadAccountState().token
            require(tok.isNotBlank()) { "Sign in to manage devices" }
            val conn = openConn("${serverUrl.trimEnd('/')}/v1/devices", "GET", tok)
            val code = conn.responseCode
            val body = readBody(conn, code)
            require(code in 200..299) { parseError(body, code) }
            val arr = JSONObject(body).getJSONArray("devices")
            val out = mutableListOf<RegisteredDeviceInfo>()
            for (i in 0 until arr.length()) {
                val d = arr.getJSONObject(i)
                out.add(
                    RegisteredDeviceInfo(
                        deviceId = d.getString("device_id"),
                        name = d.getString("device_name"),
                        platform = d.getString("platform"),
                        revoked = d.optBoolean("revoked", false)
                    )
                )
            }
            out
        }
    }

    suspend fun revokeDevice(serverUrl: String, targetDeviceId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val tok = db.loadAccountState().token
            require(tok.isNotBlank()) { "Not signed in" }
            val payload = JSONObject().put("device_id", targetDeviceId)
            val conn = openConn("${serverUrl.trimEnd('/')}/v1/devices/revoke", "POST", tok)
            conn.setRequestProperty("Content-Type", "application/json")
            conn.doOutput = true
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val body = readBody(conn, code)
            require(code in 200..299) { parseError(body, code) }
        }
    }

    /**
     * Syncs ONLY documents inside folders explicitly opted in by the user.
     * Never uploads un-selected folders or the full Vault automatically.
     */
    suspend fun syncSelectedFolders(
        serverUrl: String,
        syncPassphrase: String,
        forceDocIds: Set<String> = emptySet()
    ): Result<SyncRunResult> = withContext(Dispatchers.IO) {
        runCatching {
            val acct = db.loadAccountState()
            require(acct.token.isNotBlank()) { "Sign in to a DOCVERSE account first" }
            require(acct.syncEnabled) { "Enable Selective Sync first" }
            require(syncPassphrase.length >= 6) { "Enter your E2EE Sync Passphrase (min 6 chars)" }

            val syncedFolders = db.getSyncedFolderIds()
            require(syncedFolders.isNotEmpty()) { "Select at least one folder for synchronization" }

            val state = vaultRepo.state.value
            val folderNames = state.folders.associate { it.id to it.name }
            val candidates = state.documents.filter {
                !it.isTrashed && it.folderId != null && it.folderId in syncedFolders
            }

            var uploaded = 0
            var conflicts = 0
            var failed = 0

            for (doc in candidates) {
                val force = doc.id in forceDocIds
                val pushRes = pushSingleEncryptedDoc(
                    serverUrl = serverUrl,
                    token = acct.token,
                    doc = doc,
                    folderName = folderNames[doc.folderId] ?: "Synced",
                    syncPassphrase = syncPassphrase,
                    forceOverwrite = force
                )
                when (pushRes) {
                    "ok" -> {
                        uploaded++
                        db.upsertSyncItem(SyncQueueItem(doc.id, doc.folderId!!, doc.title, doc.sha256Hash, "synced", System.currentTimeMillis()))
                    }
                    "conflict" -> {
                        conflicts++
                        db.upsertSyncItem(SyncQueueItem(doc.id, doc.folderId!!, doc.title, doc.sha256Hash, "conflict", System.currentTimeMillis()))
                    }
                    else -> {
                        failed++
                        db.upsertSyncItem(SyncQueueItem(doc.id, doc.folderId!!, doc.title, doc.sha256Hash, "failed", System.currentTimeMillis()))
                    }
                }
            }

            db.saveAccountState(acct.copy(lastSyncAtMs = System.currentTimeMillis()))
            SyncRunResult(uploaded, conflicts, failed)
        }
    }

    suspend fun pullServerVersionResolveConflict(
        serverUrl: String,
        docId: String,
        targetFolderId: String?,
        filename: String,
        syncPassphrase: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val acct = db.loadAccountState()
            require(acct.token.isNotBlank()) { "Not signed in" }
            val conn = openConn("${serverUrl.trimEnd('/')}/v1/sync/file/$docId", "GET", acct.token)
            val code = conn.responseCode
            if (code !in 200..299) {
                val body = readBody(conn, code)
                throw IllegalStateException(parseError(body, code))
            }
            val encBytes = conn.inputStream.readBytes()
            val plainBytes = decryptSyncEnvelope(syncPassphrase.toCharArray(), encBytes)

            tmpDir.mkdirs()
            val tmpFile = File(tmpDir, "pull_${UUID.randomUUID()}_$filename")
            try {
                tmpFile.writeBytes(plainBytes)
                vaultRepo.importLocalFile(
                    file = tmpFile,
                    displayFilename = "server_$filename",
                    targetFolderId = targetFolderId,
                    auditEvent = "SYNC_CONFLICT_PULL"
                ).getOrThrow()
                db.upsertSyncItem(SyncQueueItem(docId, targetFolderId ?: "", filename, "", "synced", System.currentTimeMillis()))
            } finally {
                tmpFile.delete()
            }
        }
    }

    private suspend fun pushSingleEncryptedDoc(
        serverUrl: String,
        token: String,
        doc: VaultDocument,
        folderName: String,
        syncPassphrase: String,
        forceOverwrite: Boolean
    ): String {
        val decrypted = vaultRepo.decryptForViewing(doc).getOrNull() ?: return "failed"
        return try {
            val plain = decrypted.readBytes()
            val envelope = encryptSyncEnvelope(syncPassphrase.toCharArray(), plain)
            val conn = openConn("${serverUrl.trimEnd('/')}/v1/sync/file/${doc.id}", "PUT", token)
            conn.setRequestProperty("Content-Type", "application/octet-stream")
            conn.setRequestProperty("X-Folder-Id", doc.folderId ?: "")
            conn.setRequestProperty("X-Folder-Name", folderName)
            conn.setRequestProperty("X-Filename", doc.originalFilename)
            conn.setRequestProperty("X-Sha256", doc.sha256Hash)
            if (forceOverwrite) conn.setRequestProperty("X-Force-Overwrite", "true")
            conn.setFixedLengthStreamingMode(envelope.size)
            conn.doOutput = true
            conn.outputStream.use { it.write(envelope) }

            val code = conn.responseCode
            when (code) {
                in 200..299 -> "ok"
                409 -> "conflict"
                else -> "failed"
            }
        } catch (_: Exception) {
            "failed"
        } finally {
            decrypted.delete()
        }
    }

    private fun encryptSyncEnvelope(passphrase: CharArray, plain: ByteArray): ByteArray {
        val salt = PureVaultCrypto.generateSalt()
        val key = PureVaultCrypto.deriveKey(passphrase, salt, iterations = 100_000)
        return try {
            val cipher = PureVaultCrypto.aesGcmEncrypt(key, plain, "docverse-sync-v1".toByteArray())
            ByteArrayOutputStream().apply {
                write(salt)
                write(cipher)
            }.toByteArray()
        } finally {
            key.fill(0)
        }
    }

    private fun decryptSyncEnvelope(passphrase: CharArray, envelope: ByteArray): ByteArray {
        require(envelope.size > 44) { "Corrupted sync envelope" }
        val salt = envelope.copyOfRange(0, 16)
        val cipher = envelope.copyOfRange(16, envelope.size)
        val key = PureVaultCrypto.deriveKey(passphrase, salt, iterations = 100_000)
        return try {
            PureVaultCrypto.aesGcmDecrypt(key, cipher, "docverse-sync-v1".toByteArray())
        } finally {
            key.fill(0)
        }
    }

    private fun openConn(urlStr: String, method: String, token: String? = null): HttpURLConnection {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection)
        conn.requestMethod = method
        conn.connectTimeout = 10_000
        conn.readTimeout = 60_000
        if (!token.isNullOrBlank()) conn.setRequestProperty("Authorization", "Bearer $token")
        return conn
    }

    private fun postJson(urlStr: String, json: JSONObject): String {
        val conn = openConn(urlStr, "POST")
        conn.setRequestProperty("Content-Type", "application/json")
        conn.doOutput = true
        conn.outputStream.use { it.write(json.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val body = readBody(conn, code)
        require(code in 200..299) { parseError(body, code) }
        return body
    }

    private fun readBody(conn: HttpURLConnection, code: Int): String {
        val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
        return stream?.bufferedReader()?.use { it.readText() } ?: ""
    }

    private fun parseError(body: String, code: Int): String = runCatching {
        JSONObject(body).optString("error").ifBlank { "HTTP $code" }
    }.getOrDefault("HTTP $code")
}
