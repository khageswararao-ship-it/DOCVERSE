package com.docverse.app.core.device

import android.Manifest
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.Locale

enum class DeviceFileCategory(val label: String) {
    ALL("All Mobile"),
    PDF("PDFs"),
    DOCS("Docs & Text"),
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    AUDIO("Audio"),
    ARCHIVES("Archives & APK")
}

object PureDeviceFileClassifier {
    private val docExtensions = setOf(
        "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp",
        "txt", "md", "csv", "json", "xml", "log", "rtf", "html", "htm"
    )
    private val photoExtensions = setOf(
        "jpg", "jpeg", "png", "webp", "heic", "heif", "bmp", "gif"
    )
    private val videoExtensions = setOf(
        "mp4", "mkv", "mov", "webm", "avi", "3gp", "m4v"
    )
    private val audioExtensions = setOf(
        "mp3", "m4a", "wav", "ogg", "aac", "flac"
    )
    private val archiveExtensions = setOf(
        "zip", "rar", "7z", "tar", "gz", "apk", "pdfvault", "dvlock"
    )

    fun classifyExtension(extension: String): DeviceFileCategory {
        val ext = extension.trim().lowercase(Locale.ROOT).removePrefix(".")
        return when {
            ext == "pdf" -> DeviceFileCategory.PDF
            ext in docExtensions -> DeviceFileCategory.DOCS
            ext in photoExtensions -> DeviceFileCategory.PHOTOS
            ext in videoExtensions -> DeviceFileCategory.VIDEOS
            ext in audioExtensions -> DeviceFileCategory.AUDIO
            ext in archiveExtensions -> DeviceFileCategory.ARCHIVES
            else -> DeviceFileCategory.DOCS
        }
    }

    fun isKnownBrowseableExtension(extension: String): Boolean {
        val ext = extension.trim().lowercase(Locale.ROOT).removePrefix(".")
        return ext == "pdf" ||
            ext in docExtensions ||
            ext in photoExtensions ||
            ext in videoExtensions ||
            ext in audioExtensions ||
            ext in archiveExtensions
    }

    fun isInlineViewableExtension(extension: String): Boolean {
        val ext = extension.trim().lowercase(Locale.ROOT).removePrefix(".")
        return ext == "pdf" ||
            ext in setOf("jpg", "jpeg", "png", "webp", "bmp") ||
            ext in setOf("txt", "md", "csv", "json", "xml", "log", "docx", "xlsx") ||
            ext in videoExtensions ||
            ext in audioExtensions
    }

    fun findLargeFiles(
        items: List<DeviceFileItem>,
        minBytes: Long = 50L * 1024L * 1024L
    ): List<DeviceFileItem> = items.filter { it.sizeBytes >= minBytes }.sortedByDescending { it.sizeBytes }

    fun findPotentialDuplicates(items: List<DeviceFileItem>): List<DeviceFileItem> {
        return items
            .filter { it.sizeBytes > 1024L }
            .groupBy { it.name.trim().lowercase(Locale.ROOT) to it.sizeBytes }
            .values
            .filter { it.size > 1 }
            .flatMap { group -> group.sortedBy { it.lastModifiedMs } }
    }

    fun inferMimeType(extension: String): String {
        return when (extension.trim().lowercase(Locale.ROOT).removePrefix(".")) {
            "pdf" -> "application/pdf"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "mp4" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "wav" -> "audio/wav"
            "ogg" -> "audio/ogg"
            "txt", "md", "log" -> "text/plain"
            "csv" -> "text/csv"
            "json" -> "application/json"
            "xml" -> "text/xml"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            "apk" -> "application/vnd.android.package-archive"
            "zip" -> "application/zip"
            else -> "application/octet-stream"
        }
    }
}

data class DeviceFileItem(
    val id: String,
    val name: String,
    val path: String?,
    val contentUri: Uri?,
    val extension: String,
    val mimeType: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val category: DeviceFileCategory,
    val folderLabel: String
)

sealed interface DeleteDeviceResult {
    data object Deleted : DeleteDeviceResult
    data class RequiresConsent(val intentSender: IntentSender) : DeleteDeviceResult
    data class Failed(val reason: String) : DeleteDeviceResult
}

data class StoragePermissionStatus(
    val hasAllFilesAccess: Boolean,
    val hasMediaAccess: Boolean
) {
    val hasAnyReadAccess: Boolean get() = hasAllFilesAccess || hasMediaAccess
}

object DeviceFilesScanner {

    fun requiredRuntimePermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO
            )
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    fun checkPermissions(context: Context): StoragePermissionStatus {
        val allFiles = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }

        val media = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_IMAGES
            ) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_MEDIA_VIDEO
                ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }

        return StoragePermissionStatus(
            hasAllFilesAccess = allFiles,
            hasMediaAccess = media
        )
    }

    fun buildAllFilesAccessIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun buildDefaultReaderSettingsIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(
                Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildItemFromViewUri(context: Context, uri: Uri): DeviceFileItem {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "document.pdf"
        var size = 0L
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nIdx >= 0 && !c.isNull(nIdx)) name = c.getString(nIdx)
                    if (sIdx >= 0 && !c.isNull(sIdx)) size = c.getLong(sIdx)
                }
            }
        }
        val mime = context.contentResolver.getType(uri) ?: "application/pdf"
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT).ifBlank {
            when {
                mime.contains("pdf") -> "pdf"
                mime.startsWith("image/") -> "jpg"
                mime.startsWith("text/") -> "txt"
                else -> "pdf"
            }
        }
        return DeviceFileItem(
            id = "ext:$uri",
            name = name,
            path = if (uri.scheme == "file") uri.path else null,
            contentUri = uri,
            extension = ext,
            mimeType = mime,
            sizeBytes = size,
            lastModifiedMs = System.currentTimeMillis(),
            category = PureDeviceFileClassifier.classifyExtension(ext),
            folderLabel = "Opened Externally"
        )
    }

    suspend fun scanDeviceFiles(context: Context, maxItems: Int = 2000): List<DeviceFileItem> =
        withContext(Dispatchers.IO) {
            val status = checkPermissions(context)
            if (!status.hasAnyReadAccess) return@withContext emptyList()

            val results = LinkedHashMap<String, DeviceFileItem>()
            val rootDir = Environment.getExternalStorageDirectory()
            val rootPrefix = rootDir.absolutePath.trimEnd('/')

            if (status.hasAllFilesAccess && rootDir.exists()) {
                val stack = ArrayDeque<File>()
                stack.addLast(rootDir)
                while (stack.isNotEmpty() && results.size < maxItems * 2) {
                    val dir = stack.removeLast()
                    val abs = dir.absolutePath
                    val rel = abs.removePrefix(rootPrefix).trimStart('/')
                    if (rel.startsWith("Android/data", ignoreCase = true) ||
                        rel.startsWith("Android/obb", ignoreCase = true) ||
                        rel.contains("/.", ignoreCase = true)
                    ) {
                        continue
                    }

                    val children = dir.listFiles() ?: continue
                    for (child in children) {
                        if (child.name.startsWith(".")) continue
                        if (child.isDirectory) {
                            stack.addLast(child)
                        } else if (child.isFile && child.length() > 0L) {
                            val ext = child.extension.lowercase(Locale.ROOT)
                            if (!PureDeviceFileClassifier.isKnownBrowseableExtension(ext)) continue
                            val canonicalKey = child.absolutePath
                            val folderLbl = child.parentFile?.absolutePath
                                ?.removePrefix(rootPrefix)
                                ?.trimStart('/')
                                ?.ifBlank { "Internal Storage" }
                                ?: "Internal Storage"
                            results[canonicalKey] = DeviceFileItem(
                                id = canonicalKey,
                                name = child.name,
                                path = child.absolutePath,
                                contentUri = Uri.fromFile(child),
                                extension = ext,
                                mimeType = PureDeviceFileClassifier.inferMimeType(ext),
                                sizeBytes = child.length(),
                                lastModifiedMs = child.lastModified(),
                                category = PureDeviceFileClassifier.classifyExtension(ext),
                                folderLabel = folderLbl
                            )
                        }
                    }
                }
            }

            // Supplement with MediaStore (essential on Android 13+ if user granted Photos & Videos without All Files Access)
            if (status.hasMediaAccess) {
                queryMediaStoreCollection(
                    context = context,
                    collectionUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    rootPrefix = rootPrefix,
                    forcedCategory = DeviceFileCategory.PHOTOS,
                    results = results,
                    maxItems = maxItems
                )
                queryMediaStoreCollection(
                    context = context,
                    collectionUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    rootPrefix = rootPrefix,
                    forcedCategory = DeviceFileCategory.VIDEOS,
                    results = results,
                    maxItems = maxItems
                )
                if (!status.hasAllFilesAccess) {
                    queryMediaStoreCollection(
                        context = context,
                        collectionUri = MediaStore.Files.getContentUri("external"),
                        rootPrefix = rootPrefix,
                        forcedCategory = null,
                        results = results,
                        maxItems = maxItems
                    )
                }
            }

            results.values
                .sortedByDescending { it.lastModifiedMs }
                .take(maxItems)
        }

    private fun queryMediaStoreCollection(
        context: Context,
        collectionUri: Uri,
        rootPrefix: String,
        forcedCategory: DeviceFileCategory?,
        results: LinkedHashMap<String, DeviceFileItem>,
        maxItems: Int
    ) {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.DATA
        )
        val sortOrder = "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
        runCatching {
            context.contentResolver.query(collectionUri, projection, null, null, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val modCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val mimeCol = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val dataCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)

                while (cursor.moveToNext() && results.size < maxItems * 2) {
                    val mediaId = cursor.getLong(idCol)
                    val displayName = if (nameCol >= 0) cursor.getString(nameCol) else null
                    val filePath = if (dataCol >= 0) cursor.getString(dataCol) else null
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    if (size <= 0L) continue

                    val name = displayName ?: filePath?.substringAfterLast('/') ?: "file_$mediaId"
                    if (name.startsWith(".")) continue
                    val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                    if (forcedCategory == null && !PureDeviceFileClassifier.isKnownBrowseableExtension(ext)) {
                        continue
                    }

                    val key = filePath?.takeIf { it.isNotBlank() } ?: "ms:$collectionUri:$mediaId"
                    if (results.containsKey(key)) continue

                    val itemUri = ContentUris.withAppendedId(collectionUri, mediaId)
                    val modSec = if (modCol >= 0) cursor.getLong(modCol) else 0L
                    val mime = (if (mimeCol >= 0) cursor.getString(mimeCol) else null)
                        ?.takeIf { it.isNotBlank() }
                        ?: PureDeviceFileClassifier.inferMimeType(ext)
                    val folder = filePath
                        ?.substringBeforeLast('/', "")
                        ?.removePrefix(rootPrefix)
                        ?.trimStart('/')
                        ?.ifBlank { "Internal Storage" }
                        ?: "Media Library"

                    results[key] = DeviceFileItem(
                        id = key,
                        name = name,
                        path = filePath,
                        contentUri = itemUri,
                        extension = ext,
                        mimeType = mime,
                        sizeBytes = size,
                        lastModifiedMs = modSec * 1000L,
                        category = forcedCategory ?: PureDeviceFileClassifier.classifyExtension(ext),
                        folderLabel = folder
                    )
                }
            }
        }
    }

    fun openInputStream(context: Context, item: DeviceFileItem): InputStream? {
        item.path?.let { p ->
            val f = File(p)
            if (f.exists() && f.canRead()) {
                return f.inputStream().buffered()
            }
        }
        item.contentUri?.let { uri ->
            return context.contentResolver.openInputStream(uri)?.buffered()
        }
        return null
    }

    suspend fun copyToCacheForViewer(context: Context, item: DeviceFileItem): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                item.path?.let { p ->
                    val existing = File(p)
                    if (existing.exists() && existing.canRead()) {
                        return@runCatching existing
                    }
                }
                val cacheDir = File(context.cacheDir, "device_preview").apply { mkdirs() }
                val safeName = item.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val target = File(cacheDir, safeName)
                openInputStream(context, item)?.use { input ->
                    target.outputStream().buffered().use { out ->
                        input.copyTo(out)
                    }
                } ?: throw IllegalStateException("Cannot read ${item.name}. Check storage permissions.")
                target
            }
        }

    fun openWithExternalApp(context: Context, item: DeviceFileItem): Result<Unit> = runCatching {
        val shareUri: Uri = when {
            item.path != null && File(item.path).exists() -> {
                val file = File(item.path)
                val cacheCopy = if (file.canRead()) {
                    // Copy lightweight link or use FileProvider if inside configured roots; copy to cache/exports if outside
                    val shareDir = File(context.cacheDir, "exports").apply { mkdirs() }
                    val out = File(shareDir, file.name)
                    if (file.length() <= 150L * 1024L * 1024L) {
                        file.inputStream().use { inp -> out.outputStream().use { o -> inp.copyTo(o) } }
                        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", out)
                    } else {
                        item.contentUri ?: Uri.fromFile(file)
                    }
                } else {
                    item.contentUri ?: throw IllegalStateException("Cannot access file")
                }
                cacheCopy
            }
            item.contentUri != null -> item.contentUri
            else -> throw IllegalStateException("No readable URI for ${item.name}")
        }

        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(shareUri, item.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(viewIntent, "Open ${item.name} with")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }

    suspend fun deleteDeviceFilePermanently(context: Context, item: DeviceFileItem): DeleteDeviceResult =
        withContext(Dispatchers.IO) {
            try {
                // 1. Direct filesystem deletion when All Files Access or app write permission exists
                item.path?.let { filePath ->
                    val file = File(filePath)
                    if (!file.exists()) {
                        cleanMediaStoreRecord(context, filePath, item.contentUri)
                        return@withContext DeleteDeviceResult.Deleted
                    }
                    if (file.delete()) {
                        cleanMediaStoreRecord(context, filePath, item.contentUri)
                        return@withContext DeleteDeviceResult.Deleted
                    }
                }

                // 2. MediaStore URI deletion / official OS delete confirmation flow
                val uri = item.contentUri
                if (uri != null) {
                    try {
                        val deletedRows = context.contentResolver.delete(uri, null, null)
                        if (deletedRows > 0) {
                            return@withContext DeleteDeviceResult.Deleted
                        }
                    } catch (rse: SecurityException) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && rse is RecoverableSecurityException) {
                            return@withContext DeleteDeviceResult.RequiresConsent(rse.userAction.actionIntent.intentSender)
                        }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        val pendingIntent = MediaStore.createDeleteRequest(context.contentResolver, listOf(uri))
                        return@withContext DeleteDeviceResult.RequiresConsent(pendingIntent.intentSender)
                    }
                }
                DeleteDeviceResult.Failed("Grant 'Allow All Files' access or delete permission to remove ${item.name}")
            } catch (e: Exception) {
                DeleteDeviceResult.Failed(e.message ?: "Unable to delete ${item.name}")
            }
        }

    private fun cleanMediaStoreRecord(context: Context, filePath: String, contentUri: Uri?) {
        runCatching {
            if (contentUri != null && contentUri.scheme == "content") {
                context.contentResolver.delete(contentUri, null, null)
            } else {
                context.contentResolver.delete(
                    MediaStore.Files.getContentUri("external"),
                    "${MediaStore.MediaColumns.DATA} = ?",
                    arrayOf(filePath)
                )
            }
            MediaScannerConnection.scanFile(context, arrayOf(filePath), null, null)
        }
    }
}
