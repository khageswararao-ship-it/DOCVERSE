package com.docverse.app.core.backup

import android.content.Context
import android.net.Uri
import com.docverse.app.core.security.PureVaultCrypto
import com.docverse.app.core.vault.VaultFolder
import com.docverse.app.core.vault.VaultRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID

data class BackupEntryPayload(
    val folderName: String,
    val filename: String,
    val sha256Hex: String,
    val bytes: ByteArray
)

data class BackupSummaryResult(
    val docCount: Int,
    val totalPlainBytes: Long,
    val packageSha256: String,
    val allEntriesVerified: Boolean
)

data class RestoreSummaryResult(
    val restoredCount: Int,
    val skippedDuplicates: Int
)

/**
 * Pure JVM .pdfvault encrypted backup packager & verifier.
 * Format: "DVBP" (4 bytes) | version (int=1) | salt (16 bytes) | encryptedCount (int) |
 * encrypted chunks: each entry encrypted with PBKDF2-HMAC-SHA256 + AES-256-GCM.
 */
object PureBackupPackager {
    private val MAGIC = byteArrayOf('D'.code.toByte(), 'V'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte())
    private val AAD_ENTRY = "docverse-pdfvault-v1".toByteArray(Charsets.UTF_8)

    fun writeBackup(
        password: CharArray,
        entries: List<BackupEntryPayload>,
        output: OutputStream,
        pbkdf2Iterations: Int = PureVaultCrypto.DEFAULT_PBKDF2_ITERATIONS
    ) {
        val salt = PureVaultCrypto.generateSalt()
        val key = PureVaultCrypto.deriveKey(password, salt, pbkdf2Iterations)
        try {
            val dos = DataOutputStream(output.buffered())
            dos.write(MAGIC)
            dos.writeInt(1)
            dos.writeInt(pbkdf2Iterations)
            dos.write(salt)
            dos.writeInt(entries.size)

            entries.forEach { entry ->
                val inner = ByteArrayOutputStream().apply {
                    DataOutputStream(this).use { d ->
                        val fBytes = entry.folderName.toByteArray(Charsets.UTF_8)
                        val nBytes = entry.filename.toByteArray(Charsets.UTF_8)
                        val sBytes = entry.sha256Hex.toByteArray(Charsets.UTF_8)
                        d.writeInt(fBytes.size); d.write(fBytes)
                        d.writeInt(nBytes.size); d.write(nBytes)
                        d.writeInt(sBytes.size); d.write(sBytes)
                        d.writeInt(entry.bytes.size); d.write(entry.bytes)
                        d.flush()
                    }
                }.toByteArray()
                val cipher = PureVaultCrypto.aesGcmEncrypt(key, inner, AAD_ENTRY)
                dos.writeInt(cipher.size)
                dos.write(cipher)
            }
            dos.flush()
        } finally {
            key.fill(0)
        }
    }

    fun readAndVerifyBackup(
        password: CharArray,
        input: InputStream,
        onEntryDecoded: (BackupEntryPayload) -> Unit = {}
    ): BackupSummaryResult {
        val dis = DataInputStream(input.buffered())
        val magic = ByteArray(4)
        dis.readFully(magic)
        require(magic.contentEquals(MAGIC)) { "Not a valid .pdfvault backup file" }

        val version = dis.readInt()
        require(version == 1) { "Unsupported .pdfvault version $version" }
        val iterations = dis.readInt()
        require(iterations in 1_000..1_000_000) { "Invalid backup KDF iterations" }

        val salt = ByteArray(16)
        dis.readFully(salt)
        val count = dis.readInt()
        require(count in 0..100_000) { "Invalid backup entry count" }

        val key = PureVaultCrypto.deriveKey(password, salt, iterations)
        var totalBytes = 0L
        var allValid = true
        try {
            repeat(count) {
                val encLen = dis.readInt()
                val cipher = ByteArray(encLen)
                dis.readFully(cipher)
                val plain = PureVaultCrypto.aesGcmDecrypt(key, cipher, AAD_ENTRY)

                DataInputStream(ByteArrayInputStream(plain)).use { inner ->
                    val fBytes = ByteArray(inner.readInt()); inner.readFully(fBytes)
                    val nBytes = ByteArray(inner.readInt()); inner.readFully(nBytes)
                    val sBytes = ByteArray(inner.readInt()); inner.readFully(sBytes)
                    val data = ByteArray(inner.readInt()); inner.readFully(data)

                    val expectedSha = String(sBytes, Charsets.UTF_8)
                    val actualSha = sha256Hex(data)
                    if (expectedSha.isNotBlank() && actualSha != expectedSha) {
                        allValid = false
                    }
                    totalBytes += data.size
                    onEntryDecoded(
                        BackupEntryPayload(
                            folderName = String(fBytes, Charsets.UTF_8),
                            filename = String(nBytes, Charsets.UTF_8),
                            sha256Hex = actualSha,
                            bytes = data
                        )
                    )
                }
            }
        } finally {
            key.fill(0)
        }

        return BackupSummaryResult(
            docCount = count,
            totalPlainBytes = totalBytes,
            packageSha256 = "",
            allEntriesVerified = allValid
        )
    }

    private fun sha256Hex(data: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
}

class BackupEngine(
    context: Context,
    private val vaultRepo: VaultRepository,
    private val db: BackupAndSyncDb
) {
    private val appContext = context.applicationContext
    private val autoBackupDir = File(appContext.filesDir, "auto_backups").apply { mkdirs() }
    private val tmpDir = File(appContext.cacheDir, "backup_tmp").apply { mkdirs() }

    suspend fun createBackupToUri(
        password: String,
        destUri: Uri,
        displayFilename: String,
        destinationLabel: String = "pendrive"
    ): Result<BackupSummaryResult> = withContext(Dispatchers.IO) {
        runCatching {
            require(password.length >= 6) { "Use a backup password of at least 6 characters" }
            tmpDir.mkdirs()
            val stagingFile = File(tmpDir, "pkg_${UUID.randomUUID()}.pdfvault")
            try {
                val (entries, totalPlain) = collectActiveEntries()
                stagingFile.outputStream().use { out ->
                    PureBackupPackager.writeBackup(password.toCharArray(), entries, out)
                }
                val sha = computeFileSha256(stagingFile)
                appContext.contentResolver.openOutputStream(destUri)?.use { destOut ->
                    stagingFile.inputStream().use { it.copyTo(destOut) }
                } ?: throw IllegalStateException("Cannot write .pdfvault to destination")

                db.recordBackup(displayFilename, entries.size, stagingFile.length(), sha, destinationLabel)
                BackupSummaryResult(entries.size, totalPlain, sha, true)
            } finally {
                stagingFile.delete()
            }
        }
    }

    suspend fun createLocalSnapshot(password: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            autoBackupDir.mkdirs()
            val filename = "docverse_${System.currentTimeMillis()}.pdfvault"
            val outFile = File(autoBackupDir, filename)
            val (entries, _) = collectActiveEntries()
            outFile.outputStream().use { out ->
                PureBackupPackager.writeBackup(password.toCharArray(), entries, out)
            }
            val sha = computeFileSha256(outFile)
            db.recordBackup(filename, entries.size, outFile.length(), sha, "local")
            outFile
        }
    }

    suspend fun verifyBackupUri(uri: Uri, password: String): Result<BackupSummaryResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                tmpDir.mkdirs()
                val tmpPkg = File(tmpDir, "ver_${UUID.randomUUID()}.pdfvault")
                try {
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        tmpPkg.outputStream().use { input.copyTo(it) }
                    } ?: throw IllegalStateException("Cannot open .pdfvault file")
                    val sha = computeFileSha256(tmpPkg)
                    val summary = tmpPkg.inputStream().use { input ->
                        PureBackupPackager.readAndVerifyBackup(password.toCharArray(), input)
                    }
                    summary.copy(packageSha256 = sha)
                } finally {
                    tmpPkg.delete()
                }
            }
        }

    suspend fun restoreFromUri(uri: Uri, password: String): Result<RestoreSummaryResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                tmpDir.mkdirs()
                val existingHashes = vaultRepo.state.value.documents
                    .filter { !it.isTrashed }
                    .map { it.sha256Hash }
                    .toMutableSet()

                val decodedEntries = mutableListOf<BackupEntryPayload>()
                appContext.contentResolver.openInputStream(uri)?.use { input ->
                    PureBackupPackager.readAndVerifyBackup(password.toCharArray(), input) { entry ->
                        decodedEntries.add(entry)
                    }
                } ?: throw IllegalStateException("Cannot open .pdfvault file")

                var restored = 0
                var skipped = 0
                for (entry in decodedEntries) {
                    if (entry.sha256Hex in existingHashes) {
                        skipped++
                        continue
                    }
                    val folderId = ensureFolderPath(entry.folderName)
                    val tmpFile = File(tmpDir, "rest_${UUID.randomUUID()}_${entry.filename}")
                    try {
                        tmpFile.writeBytes(entry.bytes)
                        vaultRepo.importLocalFile(
                            file = tmpFile,
                            displayFilename = entry.filename,
                            targetFolderId = folderId,
                            auditEvent = "BACKUP_RESTORE"
                        ).getOrThrow()
                        existingHashes.add(entry.sha256Hex)
                        restored++
                    } finally {
                        tmpFile.delete()
                    }
                }
                RestoreSummaryResult(restoredCount = restored, skippedDuplicates = skipped)
            }
        }

    private suspend fun collectActiveEntries(): Pair<List<BackupEntryPayload>, Long> {
        val state = vaultRepo.state.value
        val foldersById = state.folders.associateBy { it.id }
        val activeDocs = state.documents.filter { !it.isTrashed }
        val entries = mutableListOf<BackupEntryPayload>()
        var totalPlain = 0L

        for (doc in activeDocs) {
            val decrypted = vaultRepo.decryptForViewing(doc).getOrNull() ?: continue
            try {
                val bytes = decrypted.readBytes()
                totalPlain += bytes.size
                val folderPath = buildFolderPath(doc.folderId, foldersById)
                entries.add(
                    BackupEntryPayload(
                        folderName = folderPath,
                        filename = doc.originalFilename,
                        sha256Hex = doc.sha256Hash,
                        bytes = bytes
                    )
                )
            } finally {
                decrypted.delete()
            }
        }
        return entries to totalPlain
    }

    private fun buildFolderPath(folderId: String?, byId: Map<String, VaultFolder>): String {
        if (folderId == null) return ""
        val parts = mutableListOf<String>()
        var curr = byId[folderId]
        val seen = mutableSetOf<String>()
        while (curr != null && seen.add(curr.id)) {
            parts.add(curr.name)
            curr = curr.parentId?.let { byId[it] }
        }
        return parts.reversed().joinToString("/")
    }

    private fun ensureFolderPath(path: String): String? {
        val clean = path.trim().trim('/')
        if (clean.isEmpty()) return null
        var parentId: String? = null
        clean.split("/").filter { it.isNotBlank() }.forEach { seg ->
            val existing = vaultRepo.state.value.folders.firstOrNull {
                it.parentId == parentId && it.name.equals(seg, ignoreCase = true)
            }
            parentId = if (existing != null) {
                existing.id
            } else {
                vaultRepo.createFolder(seg, parentId)
                vaultRepo.state.value.folders.firstOrNull {
                    it.parentId == parentId && it.name.equals(seg, ignoreCase = true)
                }?.id
            }
        }
        return parentId
    }

    private fun computeFileSha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
