package com.docverse.app.core.vault

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.docverse.app.core.device.DeviceFileItem
import com.docverse.app.core.device.DeviceFilesScanner
import com.docverse.app.core.security.SecurityAuditDb
import com.docverse.app.core.security.VaultCryptoManager
import com.docverse.app.core.share.AppShareHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class VaultUiState(
    val folders: List<VaultFolder> = emptyList(),
    val documents: List<VaultDocument> = emptyList(),
    val totalEncryptedBytes: Long = 0L,
    val duplicateGroups: List<List<VaultDocument>> = emptyList()
)

enum class VaultTypeFilter(val label: String) {
    ALL("All"),
    PDF("PDF"),
    IMAGES("Images"),
    DOCS("Office/Docs"),
    TEXT("Text")
}

enum class VaultSortOrder(val label: String) {
    DATE_DESC("Newest"),
    NAME_ASC("Name A–Z"),
    SIZE_DESC("Largest")
}

class VaultRepository(
    context: Context,
    private val cryptoManager: VaultCryptoManager,
    private val auditDb: SecurityAuditDb
) {
    private val appContext = context.applicationContext
    private val db = VaultDb(appContext)
    private val blobsDir = File(appContext.filesDir, "vault_blobs").apply { mkdirs() }
    private val readerTmpDir = File(appContext.cacheDir, "reader_tmp").apply { mkdirs() }

    private val _state = MutableStateFlow(VaultUiState())
    val state: StateFlow<VaultUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        val folders = db.getAllFolders()
        val docs = db.getAllDocuments()
        val activeDocs = docs.filter { !it.isTrashed }
        val totalBytes = activeDocs.sumOf { it.sizeBytes }
        val dupes = activeDocs
            .groupBy { it.sha256Hash }
            .values
            .filter { it.size > 1 }

        _state.value = VaultUiState(
            folders = folders,
            documents = docs,
            totalEncryptedBytes = totalBytes,
            duplicateGroups = dupes
        )
    }

    suspend fun importDocument(uri: Uri, targetFolderId: String?): Result<VaultDocument> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (rawName, reportedSize) = queryDisplayNameAndSize(uri)
                val ext = rawName.substringAfterLast('.', "").lowercase()
                val mime = appContext.contentResolver.getType(uri) ?: inferMime(ext)
                encryptAndStoreStream(
                    rawName = rawName,
                    reportedSize = reportedSize,
                    mimeType = mime,
                    targetFolderId = targetFolderId
                ) {
                    appContext.contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException("Unable to read selected file")
                }
            }
        }

    suspend fun importDeviceItem(item: DeviceFileItem, targetFolderId: String?): Result<VaultDocument> =
        withContext(Dispatchers.IO) {
            runCatching {
                encryptAndStoreStream(
                    rawName = item.name,
                    reportedSize = item.sizeBytes,
                    mimeType = item.mimeType,
                    targetFolderId = targetFolderId
                ) {
                    DeviceFilesScanner.openInputStream(appContext, item)
                        ?: throw IllegalStateException("Permission required to read ${item.name}")
                }
            }
        }

    private fun encryptAndStoreStream(
        rawName: String,
        reportedSize: Long,
        mimeType: String,
        targetFolderId: String?,
        openStream: () -> java.io.InputStream
    ): VaultDocument {
        require(cryptoManager.isUnlocked()) { "Unlock Vault before importing documents" }

        val cleanName = sanitizeFilename(rawName)
        val ext = cleanName.substringAfterLast('.', "").lowercase()
        val title = cleanName.substringBeforeLast('.', cleanName).ifBlank { cleanName }
        val mime = mimeType.ifBlank { inferMime(ext) }

        // Check free storage before writing
        val (freeBytes, _) = AppShareHelper.getDeviceFreeSpaceSummary()
        if (reportedSize > 0 && freeBytes < reportedSize + 10L * 1024L * 1024L) {
            throw IllegalStateException("Not enough free device storage to import $cleanName safely")
        }

        val docId = UUID.randomUUID().toString()
        val blobName = "$docId.enc"
        val blobFile = File(blobsDir, blobName)

        val artifact = try {
            openStream().use { input ->
                cryptoManager.encryptStreamWithNewFileKey(input, blobFile)
            }
        } catch (e: Exception) {
            blobFile.delete()
            throw e
        }

        if (artifact.plainSizeBytes <= 0L) {
            blobFile.delete()
            throw IllegalArgumentException("Selected file is empty")
        }

        // Validate header & count pages if PDF
        var pageCount = 0
        var pdfLocked = false
        if (ext == "pdf" || mime == "application/pdf") {
            readerTmpDir.mkdirs()
            val tempProbe = File(readerTmpDir, "probe_$docId.pdf")
            try {
                tempProbe.outputStream().buffered().use { out ->
                    cryptoManager.decryptFileToStream(blobFile, artifact.wrappedFileKeyB64, out)
                }
                if (!hasPdfHeader(tempProbe)) {
                    blobFile.delete()
                    throw IllegalArgumentException("File does not appear to be a valid PDF document")
                }
                val (pages, locked) = inspectPdfPages(tempProbe)
                pageCount = pages
                pdfLocked = locked
            } finally {
                tempProbe.delete()
            }
        }

        val now = System.currentTimeMillis()
        val doc = VaultDocument(
            id = docId,
            folderId = targetFolderId,
            title = title,
            originalFilename = cleanName,
            mimeType = mime,
            fileExtension = ext,
            sizeBytes = artifact.plainSizeBytes,
            sha256Hash = artifact.sha256Hex,
            encryptedBlobName = blobName,
            wrappedFileKeyB64 = artifact.wrappedFileKeyB64,
            pageCount = pageCount,
            isFavorite = false,
            isTrashed = false,
            trashedAtMs = null,
            lastReadPage = 1,
            lastOpenedAtMs = null,
            tags = emptyList(),
            isPdfPasswordLocked = pdfLocked,
            ocrText = null,
            createdAtMs = now,
            updatedAtMs = now
        )
        db.insertDocument(doc)
        auditDb.logEvent("VAULT_IMPORT", "Imported encrypted file ($ext, ${AppShareHelper.formatBytes(doc.sizeBytes)})")
        refresh()
        return doc
    }

    suspend fun copyDocument(doc: VaultDocument, targetFolderId: String?): Result<VaultDocument> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(cryptoManager.isUnlocked()) { "Unlock Vault first" }
                val srcBlob = File(blobsDir, doc.encryptedBlobName)
                require(srcBlob.exists()) { "Encrypted source blob missing" }

                readerTmpDir.mkdirs()
                blobsDir.mkdirs()
                val tempPlain = File(readerTmpDir, "copy_${UUID.randomUUID()}.${doc.fileExtension}")
                val newId = UUID.randomUUID().toString()
                val newBlobName = "$newId.enc"
                val newBlobFile = File(blobsDir, newBlobName)

                try {
                    tempPlain.outputStream().buffered().use { out ->
                        cryptoManager.decryptFileToStream(srcBlob, doc.wrappedFileKeyB64, out)
                    }
                    val artifact = tempPlain.inputStream().buffered().use { input ->
                        cryptoManager.encryptStreamWithNewFileKey(input, newBlobFile)
                    }
                    val now = System.currentTimeMillis()
                    val copied = doc.copy(
                        id = newId,
                        folderId = targetFolderId,
                        title = "${doc.title} (Copy)",
                        encryptedBlobName = newBlobName,
                        wrappedFileKeyB64 = artifact.wrappedFileKeyB64,
                        isFavorite = false,
                        isTrashed = false,
                        trashedAtMs = null,
                        createdAtMs = now,
                        updatedAtMs = now
                    )
                    db.insertDocument(copied)
                    doc.tags.forEach { db.addTagToDocument(newId, it) }
                    refresh()
                    copied
                } catch (e: Exception) {
                    newBlobFile.delete()
                    throw e
                } finally {
                    tempPlain.delete()
                }
            }
        }

    suspend fun exportDocumentToUri(doc: VaultDocument, destUri: Uri): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(cryptoManager.isUnlocked()) { "Unlock Vault first" }
                val blobFile = File(blobsDir, doc.encryptedBlobName)
                require(blobFile.exists()) { "Encrypted vault blob missing" }
                appContext.contentResolver.openOutputStream(destUri)?.use { out ->
                    cryptoManager.decryptFileToStream(blobFile, doc.wrappedFileKeyB64, out)
                } ?: throw IllegalStateException("Cannot write to selected destination")
                auditDb.logEvent("VAULT_EXPORT", "Exported document copy (${doc.fileExtension})")
            }
        }

    suspend fun importLocalFile(
        file: File,
        displayFilename: String,
        targetFolderId: String? = null,
        ocrText: String? = null,
        isPdfPasswordLocked: Boolean = false,
        auditEvent: String = "STUDIO_SAVE"
    ): Result<VaultDocument> = withContext(Dispatchers.IO) {
        runCatching {
            require(cryptoManager.isUnlocked()) { "Unlock Vault first" }
            require(file.exists() && file.length() > 0L) { "Generated file is empty" }

            val cleanName = sanitizeFilename(displayFilename)
            val ext = cleanName.substringAfterLast('.', "").lowercase()
            val title = cleanName.substringBeforeLast('.', cleanName).ifBlank { cleanName }
            val mime = inferMime(ext)

            blobsDir.mkdirs()
            val docId = UUID.randomUUID().toString()
            val blobName = "$docId.enc"
            val blobFile = File(blobsDir, blobName)

            val artifact = try {
                file.inputStream().buffered().use { input ->
                    cryptoManager.encryptStreamWithNewFileKey(input, blobFile)
                }
            } catch (e: Exception) {
                blobFile.delete()
                throw e
            }

            val pageCount = if (ext == "pdf" && !isPdfPasswordLocked) readPdfPageCount(file) else 0
            val now = System.currentTimeMillis()
            val doc = VaultDocument(
                id = docId,
                folderId = targetFolderId,
                title = title,
                originalFilename = cleanName,
                mimeType = mime,
                fileExtension = ext,
                sizeBytes = artifact.plainSizeBytes,
                sha256Hash = artifact.sha256Hex,
                encryptedBlobName = blobName,
                wrappedFileKeyB64 = artifact.wrappedFileKeyB64,
                pageCount = pageCount,
                isFavorite = false,
                isTrashed = false,
                trashedAtMs = null,
                lastReadPage = 1,
                lastOpenedAtMs = null,
                tags = emptyList(),
                isPdfPasswordLocked = isPdfPasswordLocked,
                ocrText = ocrText,
                createdAtMs = now,
                updatedAtMs = now
            )
            db.insertDocument(doc)
            auditDb.logEvent(auditEvent, "Saved $cleanName (${AppShareHelper.formatBytes(doc.sizeBytes)})")
            refresh()
            doc
        }
    }

    suspend fun replaceDocumentWithLocalFile(
        targetDoc: VaultDocument,
        newFile: File,
        isPdfPasswordLocked: Boolean = targetDoc.isPdfPasswordLocked
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(cryptoManager.isUnlocked()) { "Unlock Vault first" }
            require(newFile.exists() && newFile.length() > 0L) { "Updated file is empty" }

            blobsDir.mkdirs()
            val newBlobName = "${UUID.randomUUID()}.enc"
            val newBlobFile = File(blobsDir, newBlobName)

            val artifact = try {
                newFile.inputStream().buffered().use { input ->
                    cryptoManager.encryptStreamWithNewFileKey(input, newBlobFile)
                }
            } catch (e: Exception) {
                newBlobFile.delete()
                throw e
            }

            val pageCount = if (targetDoc.fileExtension == "pdf" && !isPdfPasswordLocked) readPdfPageCount(newFile) else 0
            db.replaceDocumentBlobMetadata(
                docId = targetDoc.id,
                newBlobName = newBlobName,
                newWrappedKey = artifact.wrappedFileKeyB64,
                newSizeBytes = artifact.plainSizeBytes,
                newSha256 = artifact.sha256Hex,
                newPageCount = pageCount,
                isPdfPasswordLocked = isPdfPasswordLocked
            )
            File(blobsDir, targetDoc.encryptedBlobName).delete()
            auditDb.logEvent("STUDIO_REPLACE", "Updated ${targetDoc.originalFilename}")
            refresh()
        }
    }

    fun updateOcrText(docId: String, text: String) {
        db.updateOcrText(docId, text)
        refresh()
    }

    suspend fun decryptForViewing(doc: VaultDocument): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(cryptoManager.isUnlocked()) { "Unlock Vault first" }
                val blobFile = File(blobsDir, doc.encryptedBlobName)
                require(blobFile.exists()) { "Encrypted document missing on storage" }

                readerTmpDir.mkdirs()
                val extSuffix = if (doc.fileExtension.isNotBlank()) ".${doc.fileExtension}" else ""
                val tempOut = File(readerTmpDir, "view_${doc.id}$extSuffix")
                tempOut.outputStream().buffered().use { out ->
                    cryptoManager.decryptFileToStream(blobFile, doc.wrappedFileKeyB64, out)
                }
                tempOut
            }
        }

    fun cleanupViewerTempFiles() {
        if (readerTmpDir.exists()) {
            readerTmpDir.listFiles()?.forEach { it.delete() }
        }
    }

    fun createFolder(name: String, parentId: String?) {
        ensureFolder(name, parentId)
    }

    fun ensureFolder(name: String, parentId: String? = null): VaultFolder {
        val clean = sanitizeFolderName(name)
        val existing = state.value.folders.find {
            it.parentId == parentId && it.name.equals(clean, ignoreCase = true)
        }
        if (existing != null) return existing
        val now = System.currentTimeMillis()
        val folder = VaultFolder(
            id = UUID.randomUUID().toString(),
            parentId = parentId,
            name = clean.ifBlank { "Folder" },
            createdAtMs = now,
            updatedAtMs = now
        )
        db.insertFolder(folder)
        refresh()
        return folder
    }

    fun renameFolder(folderId: String, newName: String) {
        val clean = sanitizeFolderName(newName)
        if (clean.isBlank()) return
        db.renameFolder(folderId, clean)
        refresh()
    }

    fun deleteFolder(folderId: String) {
        db.deleteFolder(folderId)
        refresh()
    }

    fun renameDocument(docId: String, newTitle: String) {
        val clean = sanitizeFolderName(newTitle)
        if (clean.isBlank()) return
        db.updateTitle(docId, clean)
        refresh()
    }

    fun moveDocuments(docIds: List<String>, targetFolderId: String?) {
        db.updateFolder(docIds, targetFolderId)
        refresh()
    }

    fun setFavorite(docIds: List<String>, favorite: Boolean) {
        db.setFavorite(docIds, favorite)
        refresh()
    }

    fun moveToTrash(docIds: List<String>) {
        db.setTrashed(docIds, true)
        auditDb.logEvent("VAULT_TRASH", "Moved ${docIds.size} item(s) to Recycle Bin")
        refresh()
    }

    fun restoreFromTrash(docIds: List<String>) {
        db.setTrashed(docIds, false)
        auditDb.logEvent("VAULT_RESTORE", "Restored ${docIds.size} item(s) from Recycle Bin")
        refresh()
    }

    fun deleteForever(docs: List<VaultDocument>) {
        docs.forEach { doc ->
            File(blobsDir, doc.encryptedBlobName).delete()
            db.deleteDocumentRow(doc.id)
        }
        auditDb.logEvent("VAULT_DELETE_PERMANENT", "Permanently deleted ${docs.size} document(s)")
        refresh()
    }

    fun purgeExpiredRecentlyDeleted(retentionDays: Int = 30): Int {
        val cutoffMs = System.currentTimeMillis() - retentionDays.toLong() * 24L * 60L * 60L * 1000L
        val expired = state.value.documents.filter {
            it.isTrashed && (it.trashedAtMs ?: 0L) in 1L..cutoffMs
        }
        if (expired.isNotEmpty()) {
            deleteForever(expired)
        }
        return expired.size
    }

    fun addTag(docId: String, tag: String) {
        db.addTagToDocument(docId, tag)
        refresh()
    }

    fun removeTag(docId: String, tag: String) {
        db.removeTagFromDocument(docId, tag)
        refresh()
    }

    fun updateReadingProgress(docId: String, page: Int, totalPages: Int? = null) {
        db.updateReadingProgress(docId, page, totalPages)
        refresh()
    }

    fun getBookmarks(docId: String): List<DocumentBookmark> = db.getBookmarks(docId)

    fun toggleBookmark(docId: String, pageNumber: Int): Boolean =
        db.toggleBookmark(docId, pageNumber, "Page $pageNumber")

    fun getNotes(docId: String): List<DocumentNote> = db.getNotes(docId)

    fun addNote(docId: String, pageNumber: Int, text: String) {
        db.addNote(docId, pageNumber, text)
    }

    fun deleteNote(noteId: Long) {
        db.deleteNote(noteId)
    }

    private fun queryDisplayNameAndSize(uri: Uri): Pair<String, Long> {
        var name = "document_${System.currentTimeMillis()}"
        var size = -1L
        appContext.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0 && !cursor.isNull(nameIdx)) name = cursor.getString(nameIdx)
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
            }
        }
        return name to size
    }

    private fun sanitizeFilename(raw: String): String =
        raw.replace("\\", "/")
            .substringAfterLast('/')
            .replace(Regex("[^a-zA-Z0-9._ \\-()]"), "_")
            .trim()
            .ifBlank { "document_${System.currentTimeMillis()}" }

    private fun sanitizeFolderName(raw: String): String =
        raw.replace(Regex("[/\\\\<>:\"|?*]"), "_").trim()

    private fun hasPdfHeader(file: File): Boolean = runCatching {
        val buf = ByteArray(5)
        file.inputStream().use { it.read(buf) } == 5 && String(buf) == "%PDF-"
    }.getOrDefault(false)

    private fun inspectPdfPages(file: File): Pair<Int, Boolean> = try {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { it.pageCount to false }
        }
    } catch (_: SecurityException) {
        0 to true
    } catch (_: Exception) {
        0 to false
    }

    private fun readPdfPageCount(file: File): Int = inspectPdfPages(file).first

    private fun inferMime(ext: String): String = when (ext) {
        "pdf" -> "application/pdf"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "txt" -> "text/plain"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        else -> "application/octet-stream"
    }
}
