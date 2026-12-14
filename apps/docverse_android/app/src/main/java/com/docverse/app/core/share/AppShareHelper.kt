package com.docverse.app.core.share

import android.content.Context
import android.content.Intent
import android.os.Environment
import android.os.StatFs
import androidx.core.content.FileProvider
import java.io.File

object AppShareHelper {

    /**
     * Shares DOCVERSE's currently installed APK offline via Android's Share Sheet
     * (Bluetooth, Nearby Share, WhatsApp, Files, etc.) so anyone can install it for free.
     */
    fun shareOfflineApk(context: Context, onLaunched: () -> Unit): Result<Unit> = runCatching {
        val sourceApk = File(context.applicationInfo.sourceDir)
        require(sourceApk.exists()) { "Installed APK not accessible on device" }

        val shareDir = File(context.cacheDir, "shared_apk").apply { mkdirs() }
        val targetApk = File(shareDir, "DOCVERSE_Offline.apk")
        sourceApk.copyTo(targetApk, overwrite = true)

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            targetApk
        )

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/vnd.android.package-archive"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(
                Intent.EXTRA_TEXT,
                "Install DOCVERSE — 100% Free, Ad-Free, Zero-AI Private PDF Vault & Offline Sharing!"
            )
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        onLaunched()
        val chooser = Intent.createChooser(shareIntent, "Share DOCVERSE App (.apk)")
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }

    /**
     * Exports the Recovery Key to a temporary text share intent so the user can save it offline.
     */
    fun exportRecoveryKey(context: Context, recoveryKey: String, onLaunched: () -> Unit): Result<Unit> = runCatching {
        val exportDir = File(context.cacheDir, "recovery_export").apply { mkdirs() }
        val outFile = File(exportDir, "DOCVERSE_Recovery_Key.txt")
        outFile.writeText(
            """
            DOCVERSE VAULT RECOVERY KEY
            ===========================
            Keep this file offline in a safe place (e.g., USB drive or printed paper).
            Anyone with this key can unlock your local DOCVERSE Vault and reset your password.

            Recovery Key:
            $recoveryKey
            """.trimIndent()
        )

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            outFile
        )

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "DOCVERSE Recovery Key")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        onLaunched()
        val chooser = Intent.createChooser(shareIntent, "Save Recovery Key Offline")
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }

    fun getDeviceFreeSpaceSummary(): Pair<Long, Long> {
        val stat = StatFs(Environment.getDataDirectory().path)
        val total = stat.blockSizeLong * stat.blockCountLong
        val free = stat.blockSizeLong * stat.availableBlocksLong
        return free to total
    }

    fun formatBytes(bytes: Long): String {
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format("%.1f GB", bytes / gb)
            bytes >= mb -> String.format("%.1f MB", bytes / mb)
            bytes >= kb -> String.format("%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }
}
