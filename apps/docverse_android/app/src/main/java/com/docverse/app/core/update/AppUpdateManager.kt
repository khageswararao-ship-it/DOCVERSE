package com.docverse.app.core.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.docverse.app.BuildConfig
import com.docverse.app.core.connect.ConnectDb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class AvailableAppUpdate(
    val versionCode: Int,
    val versionName: String,
    val releaseNotes: String,
    val downloadUrl: String
)

sealed interface UpdateInstallEvent {
    data object Succeeded : UpdateInstallEvent
    data object Cancelled : UpdateInstallEvent
    data class Failed(val reason: String) : UpdateInstallEvent
}

object AppUpdateManager {

    private val _installEvents = MutableSharedFlow<UpdateInstallEvent>(extraBufferCapacity = 8)
    val installEvents: SharedFlow<UpdateInstallEvent> = _installEvents.asSharedFlow()

    internal fun emitInstallEvent(event: UpdateInstallEvent) {
        _installEvents.tryEmit(event)
    }

    suspend fun checkForUpdate(): Result<AvailableAppUpdate?> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL("${ConnectDb.DEFAULT_SERVER_URL}/v1/app/version").openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 6000
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Update check returned HTTP $code")
            }
            val body = conn.inputStream.use { it.readBytes().decodeToString() }
            val j = JSONObject(body)
            val remoteCode = j.optInt("version_code", 0)
            val remoteName = j.optString("version_name", "")
            val notes = j.optString("release_notes", "")
            val dlUrl = j.optString("download_url", "").trim()
            if (remoteCode > BuildConfig.VERSION_CODE && remoteName.isNotBlank()) {
                AvailableAppUpdate(remoteCode, remoteName, notes, dlUrl)
            } else {
                null
            }
        }
    }

    suspend fun downloadUpdateApk(
        context: Context,
        downloadUrl: String,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(downloadUrl.startsWith("https://") || downloadUrl.startsWith("http://localhost")) {
                "Update URL must use HTTPS"
            }
            val outDir = File(context.cacheDir, "app_updates").apply { mkdirs() }
            outDir.listFiles()?.forEach { it.delete() }
            val outFile = File(outDir, "DOCVERSE_update.apk")

            var currentUrl = downloadUrl
            var redirects = 0
            var conn: HttpURLConnection
            while (true) {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 15000
                    readTimeout = 30000
                }
                val resp = conn.responseCode
                if (resp in 300..399 && redirects < 6) {
                    val loc = conn.getHeaderField("Location") ?: break
                    conn.disconnect()
                    currentUrl = loc
                    redirects++
                } else {
                    break
                }
            }

            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("Download failed (HTTP ${conn.responseCode})")
            }

            val total = conn.contentLengthLong.coerceAtLeast(1L)
            var downloaded = 0L
            conn.inputStream.use { input ->
                outFile.outputStream().buffered().use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        downloaded += n
                        onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }
            require(outFile.length() > 100_000L) { "Downloaded APK is incomplete" }
            val magic = ByteArray(2)
            outFile.inputStream().use { it.read(magic) }
            require(magic[0] == 'P'.code.toByte() && magic[1] == 'K'.code.toByte()) {
                "Downloaded file is not a valid Android APK package"
            }
            outFile
        }
    }

    /**
     * Installs the downloaded APK directly via Android's PackageInstaller session —
     * opens the system "Update DOCVERSE?" confirmation overlay in-app without any browser or external website.
     */
    suspend fun launchApkInstaller(context: Context, apkFile: File): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(apkFile.exists() && apkFile.length() > 100_000L) { "Update APK file missing." }
            val appCtx = context.applicationContext
            val pkgInstaller = appCtx.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(appCtx.packageName)
            }
            val sessionId = pkgInstaller.createSession(params)
            val session = pkgInstaller.openSession(sessionId)
            try {
                session.openWrite("docverse_update.apk", 0, apkFile.length()).use { out ->
                    apkFile.inputStream().buffered().use { input ->
                        input.copyTo(out, bufferSize = 32 * 1024)
                    }
                    session.fsync(out)
                }

                val callbackIntent = Intent(appCtx, AppUpdateInstallReceiver::class.java)
                val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
                val pi = PendingIntent.getBroadcast(appCtx, sessionId, callbackIntent, flags)
                session.commit(pi.intentSender)
            } catch (t: Throwable) {
                runCatching { session.abandon() }
                throw t
            }
        }
    }

    fun canInstallDirectly(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }
}
