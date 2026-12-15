package com.docverse.app.core.update

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import com.docverse.app.BuildConfig
import com.docverse.app.core.connect.ConnectDb
import kotlinx.coroutines.Dispatchers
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

object AppUpdateManager {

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

    fun launchApkInstaller(context: Context, apkFile: File): Result<Unit> = runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun canInstallDirectly(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }
}
