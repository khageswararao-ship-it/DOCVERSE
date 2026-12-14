package com.docverse.app.core.connect

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class ConnectFileItem(
    val fileId: String,
    val filename: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256Hash: String,
    val uploaded: Boolean = false
)

data class ConnectSessionCreated(
    val code: String,
    val receiverSecret: String,
    val expiresInSec: Int,
    val expiresAtMs: Long
)

data class ConnectIncomingRequest(
    val senderDeviceName: String,
    val senderPubKeyB64: String,
    val messageCipherB64: String,
    val totalBytes: Long,
    val files: List<ConnectFileItem>
)

data class ConnectSessionStatus(
    val code: String,
    val status: String,
    val expiresAtMs: Long,
    val request: ConnectIncomingRequest?
)

data class ConnectRequestSubmitted(
    val code: String,
    val senderSecret: String,
    val receiverDeviceName: String,
    val receiverPubKeyB64: String,
    val status: String
)

class InternetConnectClient {

    suspend fun healthCheck(serverUrl: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = openConn("${serverUrl.trimEnd('/')}/healthz", "GET")
            val code = conn.responseCode
            val body = readBody(conn, code)
            require(code in 200..299) { parseError(body, code) }
            val json = JSONObject(body)
            "Connected (${json.optString("service")}, active sessions: ${json.optInt("active_sessions")})"
        }
    }

    suspend fun createSession(
        serverUrl: String,
        deviceName: String,
        receiverPubKeyB64: String
    ): Result<ConnectSessionCreated> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("receiver_device_name", deviceName)
                put("receiver_pubkey_b64", receiverPubKeyB64)
            }
            val body = postJson("${serverUrl.trimEnd('/')}/v1/connect/session", payload)
            val json = JSONObject(body)
            ConnectSessionCreated(
                code = json.getString("code"),
                receiverSecret = json.getString("receiver_secret"),
                expiresInSec = json.getInt("expires_in"),
                expiresAtMs = json.getLong("expires_at")
            )
        }
    }

    suspend fun fetchReceiverPubKey(serverUrl: String, code: String): Result<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanCode = code.trim().uppercase()
                val conn = openConn("${serverUrl.trimEnd('/')}/v1/connect/session/$cleanCode/pubkey", "GET")
                val respCode = conn.responseCode
                val body = readBody(conn, respCode)
                require(respCode in 200..299) { parseError(body, respCode) }
                val json = JSONObject(body)
                json.optString("receiver_device_name", "Receiver") to json.getString("receiver_pubkey_b64")
            }
        }

    suspend fun submitRequest(
        serverUrl: String,
        code: String,
        senderDeviceName: String,
        senderPubKeyB64: String,
        messageCipherB64: String,
        files: List<ConnectFileItem>
    ): Result<ConnectRequestSubmitted> = withContext(Dispatchers.IO) {
        runCatching {
            val arr = JSONArray()
            files.forEach { f ->
                arr.put(
                    JSONObject().apply {
                        put("file_id", f.fileId)
                        put("filename", f.filename)
                        put("mime_type", f.mimeType)
                        put("size_bytes", f.sizeBytes)
                        put("sha256_hash", f.sha256Hash)
                    }
                )
            }
            val payload = JSONObject().apply {
                put("code", code)
                put("sender_device_name", senderDeviceName)
                put("sender_pubkey_b64", senderPubKeyB64)
                put("message_ciphertext_b64", messageCipherB64)
                put("files", arr)
            }
            val body = postJson("${serverUrl.trimEnd('/')}/v1/connect/request", payload)
            val json = JSONObject(body)
            ConnectRequestSubmitted(
                code = json.getString("code"),
                senderSecret = json.getString("sender_secret"),
                receiverDeviceName = json.optString("receiver_device_name", "Receiver"),
                receiverPubKeyB64 = json.optString("receiver_pubkey_b64", ""),
                status = json.getString("status")
            )
        }
    }

    suspend fun pollStatus(
        serverUrl: String,
        code: String,
        secret: String
    ): Result<ConnectSessionStatus> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = openConn("${serverUrl.trimEnd('/')}/v1/connect/session/$code/status", "GET")
            conn.setRequestProperty("X-Session-Secret", secret)
            val respCode = conn.responseCode
            val body = readBody(conn, respCode)
            require(respCode in 200..299) { parseError(body, respCode) }
            parseSessionStatus(JSONObject(body))
        }
    }

    suspend fun respond(
        serverUrl: String,
        code: String,
        receiverSecret: String,
        accept: Boolean
    ): Result<ConnectSessionStatus> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("code", code)
                put("receiver_secret", receiverSecret)
                put("decision", if (accept) "accept" else "reject")
            }
            val body = postJson("${serverUrl.trimEnd('/')}/v1/connect/respond", payload)
            parseSessionStatus(JSONObject(body))
        }
    }

    suspend fun cancelSession(serverUrl: String, code: String, secret: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val conn = openConn("${serverUrl.trimEnd('/')}/v1/connect/session/$code", "DELETE")
                conn.setRequestProperty("X-Session-Secret", secret)
                val respCode = conn.responseCode
                val body = readBody(conn, respCode)
                require(respCode in 200..299) { parseError(body, respCode) }
            }
        }

    suspend fun completeSession(serverUrl: String, code: String, receiverSecret: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val conn = openConn("${serverUrl.trimEnd('/')}/v1/connect/session/$code/complete", "POST")
                conn.setRequestProperty("X-Session-Secret", receiverSecret)
                conn.doOutput = true
                conn.outputStream.use { }
                val respCode = conn.responseCode
                val body = readBody(conn, respCode)
                require(respCode in 200..299) { parseError(body, respCode) }
            }
        }

    suspend fun uploadEncryptedFile(
        serverUrl: String,
        code: String,
        senderSecret: String,
        fileId: String,
        encryptedFile: File,
        onProgress: (Float) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val total = encryptedFile.length().coerceAtLeast(1L)
            val conn = openConn("${serverUrl.trimEnd('/')}/v1/relay/$code/$fileId", "PUT")
            conn.setRequestProperty("X-Session-Secret", senderSecret)
            conn.setRequestProperty("Content-Type", "application/octet-stream")
            conn.setFixedLengthStreamingMode(encryptedFile.length())
            conn.doOutput = true

            encryptedFile.inputStream().buffered().use { input ->
                conn.outputStream.buffered().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var sent = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        sent += n
                        onProgress((sent.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                    }
                    out.flush()
                }
            }

            val respCode = conn.responseCode
            val body = readBody(conn, respCode)
            require(respCode in 200..299) { parseError(body, respCode) }
        }
    }

    suspend fun downloadEncryptedFile(
        serverUrl: String,
        code: String,
        receiverSecret: String,
        fileId: String,
        destFile: File,
        expectedPlainBytes: Long,
        onProgress: (Float) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = openConn("${serverUrl.trimEnd('/')}/v1/relay/$code/$fileId", "GET")
            conn.setRequestProperty("X-Session-Secret", receiverSecret)
            val respCode = conn.responseCode
            if (respCode !in 200..299) {
                val errBody = readBody(conn, respCode)
                throw IllegalStateException(parseError(errBody, respCode))
            }

            val total = conn.contentLengthLong.takeIf { it > 0 } ?: expectedPlainBytes.coerceAtLeast(1L)
            destFile.parentFile?.mkdirs()
            conn.inputStream.buffered().use { input ->
                destFile.outputStream().buffered().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var got = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        got += n
                        onProgress((got.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                    }
                    out.flush()
                }
            }
        }
    }

    private fun openConn(urlStr: String, method: String): HttpURLConnection {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection)
        conn.requestMethod = method
        conn.connectTimeout = 10_000
        conn.readTimeout = 60_000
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

    private fun parseSessionStatus(json: JSONObject): ConnectSessionStatus {
        val reqObj = json.optJSONObject("request")
        val req = reqObj?.let {
            val arr = it.optJSONArray("files") ?: JSONArray()
            val files = mutableListOf<ConnectFileItem>()
            for (i in 0 until arr.length()) {
                val f = arr.getJSONObject(i)
                files.add(
                    ConnectFileItem(
                        fileId = f.getString("file_id"),
                        filename = f.getString("filename"),
                        mimeType = f.optString("mime_type", "application/octet-stream"),
                        sizeBytes = f.optLong("size_bytes", 0L),
                        sha256Hash = f.optString("sha256_hash", ""),
                        uploaded = f.optBoolean("uploaded", false)
                    )
                )
            }
            ConnectIncomingRequest(
                senderDeviceName = it.optString("sender_device_name", "Sender"),
                senderPubKeyB64 = it.optString("sender_pubkey_b64", ""),
                messageCipherB64 = it.optString("message_ciphertext_b64", ""),
                totalBytes = it.optLong("total_bytes", 0L),
                files = files
            )
        }
        return ConnectSessionStatus(
            code = json.getString("code"),
            status = json.getString("status"),
            expiresAtMs = 0L,
            request = req
        )
    }
}
