package com.docverse.app.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.media.MediaPlayer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.docverse.app.core.device.DeviceFileItem
import com.docverse.app.core.device.DeviceFilesScanner
import com.docverse.app.core.share.AppShareHelper
import com.docverse.app.core.theme.DocverseColors
import com.docverse.app.core.theme.DocverseGlassCard
import com.docverse.app.core.theme.DocverseGradientButton
import com.docverse.app.core.vault.DocumentBookmark
import com.docverse.app.core.vault.DocumentNote
import com.docverse.app.core.vault.VaultDocument
import com.docverse.app.core.vault.VaultRepository
import com.docverse.app.core.viewer.OfficeAndMediaParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentViewerScreen(
    doc: VaultDocument,
    vaultRepo: VaultRepository,
    onClose: () -> Unit
) {
    var decryptedFile by remember { mutableStateOf<File?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(true) }

    LaunchedEffect(doc.id) {
        isLoading = true
        loadError = null
        vaultRepo.decryptForViewing(doc)
            .onSuccess { decryptedFile = it }
            .onFailure { loadError = it.message ?: "Failed to decrypt document" }
        isLoading = false
    }

    DisposableEffect(doc.id) {
        onDispose {
            decryptedFile?.delete()
            vaultRepo.cleanupViewerTempFiles()
        }
    }

    if (isLoading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = DocverseColors.ElectricBlue)
                Spacer(modifier = Modifier.height(12.dp))
                Text("Decrypting ${doc.title}...")
            }
        }
        return
    }

    if (loadError != null || decryptedFile == null) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(doc.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = {
                        IconButton(onClick = onClose) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                    }
                )
            }
        ) { pad ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(pad)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text("Unable to Open Document", fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(loadError ?: "Unknown error", color = MaterialTheme.colorScheme.error)
                        Spacer(modifier = Modifier.height(14.dp))
                        OutlinedButton(onClick = onClose) { Text("Back to Vault") }
                    }
                }
            }
        }
        return
    }

    val file = decryptedFile!!
    if (!InlinePreviewRouter(doc = doc, file = file, vaultRepo = vaultRepo, onClose = onClose)) {
        UnsupportedPreviewBody(doc = doc, onClose = onClose)
    }
}

@Composable
private fun InlinePreviewRouter(
    doc: VaultDocument,
    file: File,
    vaultRepo: VaultRepository,
    onClose: () -> Unit
): Boolean {
    return when (doc.fileExtension.lowercase()) {
        "pdf" -> {
            PdfReaderBody(doc = doc, pdfFile = file, vaultRepo = vaultRepo, onClose = onClose)
            true
        }
        "jpg", "jpeg", "png", "webp", "bmp" -> {
            ImageViewerBody(doc = doc, imageFile = file, onClose = onClose)
            true
        }
        "txt", "md", "json", "xml", "log", "rtf" -> {
            TextViewerBody(doc = doc, textFile = file, onClose = onClose)
            true
        }
        "docx" -> {
            DocxViewerBody(doc = doc, docxFile = file, onClose = onClose)
            true
        }
        "csv", "xlsx" -> {
            SpreadsheetViewerBody(doc = doc, sheetFile = file, onClose = onClose)
            true
        }
        "mp4", "mkv", "webm", "mov", "3gp", "m4v" -> {
            VideoPlayerBody(doc = doc, videoFile = file, onClose = onClose)
            true
        }
        "mp3", "m4a", "wav", "ogg", "aac", "flac" -> {
            AudioPlayerBody(doc = doc, audioFile = file, onClose = onClose)
            true
        }
        else -> false
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceFileViewerScreen(
    item: DeviceFileItem,
    vaultRepo: VaultRepository,
    onExternalIntentLaunched: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var previewFile by remember { mutableStateOf<File?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(item.id) {
        isLoading = true
        loadError = null
        DeviceFilesScanner.copyToCacheForViewer(context, item)
            .onSuccess { previewFile = it }
            .onFailure { loadError = it.message ?: "Unable to read mobile file" }
        isLoading = false
    }

    DisposableEffect(item.id) {
        onDispose {
            // Only remove cached copies, never touch the user's original external file!
            previewFile?.let { file ->
                if (file.absolutePath.startsWith(context.cacheDir.absolutePath)) {
                    file.delete()
                }
            }
        }
    }

    if (isLoading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = DocverseColors.ElectricBlue)
                Spacer(modifier = Modifier.height(12.dp))
                Text("Opening ${item.name}...")
            }
        }
        return
    }

    val ext = item.extension.lowercase()
    val syntheticDoc = remember(item.id) {
        VaultDocument(
            id = "dev_${item.id.hashCode()}",
            folderId = null,
            title = item.name,
            originalFilename = item.name,
            mimeType = item.mimeType,
            fileExtension = ext,
            sizeBytes = item.sizeBytes,
            sha256Hash = "",
            encryptedBlobName = "",
            wrappedFileKeyB64 = "",
            pageCount = 0,
            isFavorite = false,
            isTrashed = false,
            trashedAtMs = null,
            lastReadPage = 1,
            lastOpenedAtMs = null,
            tags = emptyList(),
            isPdfPasswordLocked = false,
            ocrText = null,
            createdAtMs = item.lastModifiedMs,
            updatedAtMs = item.lastModifiedMs
        )
    }

    val file = previewFile
    if (file != null && loadError == null) {
        if (InlinePreviewRouter(doc = syntheticDoc, file = file, vaultRepo = vaultRepo, onClose = onClose)) {
            return
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { pad ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(item.name, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "${item.folderLabel} • ${AppShareHelper.formatBytes(item.sizeBytes)} • ${ext.uppercase()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (loadError != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(loadError!!, color = MaterialTheme.colorScheme.error)
                    }
                    if (statusBanner != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(statusBanner!!, color = DocverseColors.ElectricBlue)
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    DocverseGradientButton(
                        onClick = {
                            onExternalIntentLaunched()
                            DeviceFilesScanner.openWithExternalApp(context, item)
                                .onFailure { statusBanner = "No app found: ${it.message}" }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Open With Mobile App")
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                vaultRepo.importDeviceItem(item, null)
                                    .onSuccess { statusBanner = "Encrypted & saved copy inside Vault!" }
                                    .onFailure { statusBanner = "Vault save failed: ${it.message}" }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Protect Copy in Encrypted Vault")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PdfReaderBody(
    doc: VaultDocument,
    pdfFile: File,
    vaultRepo: VaultRepository,
    onClose: () -> Unit
) {
    var renderer by remember { mutableStateOf<PdfRenderer?>(null) }
    var pfd by remember { mutableStateOf<ParcelFileDescriptor?>(null) }
    var pageCount by remember { mutableIntStateOf(0) }
    var renderError by remember { mutableStateOf<String?>(null) }

    val renderMutex = remember { Mutex() }
    val bitmapCache = remember(doc.id) {
        object : LruCache<Int, Bitmap>(28 * 1024) {
            override fun sizeOf(key: Int, value: Bitmap): Int = value.byteCount / 1024
        }
    }

    var darkReadingMode by remember { mutableStateOf(false) }
    var fullScreen by remember { mutableStateOf(false) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var showThumbnails by remember { mutableStateOf(false) }
    var showBookmarksSheet by remember { mutableStateOf(false) }
    var showNotesSheet by remember { mutableStateOf(false) }

    var bookmarks by remember(doc.id) { mutableStateOf(vaultRepo.getBookmarks(doc.id)) }
    var notes by remember(doc.id) { mutableStateOf(vaultRepo.getNotes(doc.id)) }

    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = (doc.lastReadPage - 1).coerceAtLeast(0)
    )
    val currentPage by remember {
        derivedStateOf { (listState.firstVisibleItemIndex + 1).coerceAtLeast(1) }
    }
    val scope = rememberCoroutineScope()

    DisposableEffect(pdfFile.absolutePath) {
        val openedPfd = runCatching {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
        }.getOrElse {
            renderError = it.message ?: "Unable to open PDF descriptor"
            null
        }
        val openedRenderer = openedPfd?.let {
            runCatching { PdfRenderer(it) }.getOrElse { err ->
                renderError = if (err is SecurityException || doc.isPdfPasswordLocked) {
                    "This PDF is password-protected. Use Studio → PDF Password Protection → Unlock PDF to view it."
                } else {
                    err.message ?: "Unable to parse PDF"
                }
                null
            }
        }
        pfd = openedPfd
        renderer = openedRenderer
        pageCount = openedRenderer?.pageCount ?: 0

        onDispose {
            runCatching { openedRenderer?.close() }
            runCatching { openedPfd?.close() }
            bitmapCache.evictAll()
        }
    }

    // Save reading progress as user scrolls
    LaunchedEffect(currentPage, pageCount) {
        if (pageCount > 0) {
            vaultRepo.updateReadingProgress(doc.id, currentPage, pageCount)
        }
    }

    val isCurrentBookmarked = bookmarks.any { it.pageNumber == currentPage }
    val nightInvertFilter = remember {
        ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    -1f, 0f, 0f, 0f, 255f,
                    0f, -1f, 0f, 0f, 255f,
                    0f, 0f, -1f, 0f, 255f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
    }

    val transformState = rememberTransformableState { zoomChange, _, _ ->
        zoomScale = (zoomScale * zoomChange).coerceIn(1f, 3.2f)
    }

    Scaffold(
        topBar = {
            if (!fullScreen) {
                TopAppBar(
                    title = {
                        Column {
                            Text(doc.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (pageCount > 0) {
                                Text(
                                    text = "Page $currentPage of $pageCount",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = DocverseColors.CyanAccent,
                                    modifier = Modifier.clickable { showJumpDialog = true }
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onClose) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            vaultRepo.toggleBookmark(doc.id, currentPage)
                            bookmarks = vaultRepo.getBookmarks(doc.id)
                        }) {
                            Icon(
                                imageVector = if (isCurrentBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                contentDescription = "Bookmark Page",
                                tint = if (isCurrentBookmarked) DocverseColors.AmberWarn else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(onClick = { darkReadingMode = !darkReadingMode }) {
                            Icon(
                                Icons.Rounded.DarkMode,
                                contentDescription = "Night Reading",
                                tint = if (darkReadingMode) DocverseColors.ElectricBlue else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(onClick = { fullScreen = true }) {
                            Icon(Icons.Rounded.Fullscreen, contentDescription = "Fullscreen")
                        }
                    }
                )
            }
        },
        bottomBar = {
            if (!fullScreen && pageCount > 0) {
                Surface(tonalElevation = 4.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { showThumbnails = !showThumbnails }) {
                            Icon(Icons.Rounded.GridView, contentDescription = "Thumbnails")
                        }
                        IconButton(onClick = { showBookmarksSheet = true }) {
                            Icon(Icons.Rounded.Bookmarks, contentDescription = "Bookmarks")
                        }
                        IconButton(onClick = { showNotesSheet = true }) {
                            Icon(Icons.Rounded.EditNote, contentDescription = "Page Notes")
                        }
                        IconButton(onClick = { zoomScale = (zoomScale - 0.35f).coerceAtLeast(1f) }) {
                            Icon(Icons.Rounded.ZoomOut, contentDescription = "Zoom Out")
                        }
                        Text(
                            text = "${(zoomScale * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.clickable { zoomScale = 1f }
                        )
                        IconButton(onClick = { zoomScale = (zoomScale + 0.35f).coerceAtMost(3.2f) }) {
                            Icon(Icons.Rounded.ZoomIn, contentDescription = "Zoom In")
                        }
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(if (darkReadingMode) androidx.compose.ui.graphics.Color.Black else MaterialTheme.colorScheme.background)
        ) {
            if (renderError != null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(renderError!!, color = MaterialTheme.colorScheme.error)
                }
            } else if (renderer != null && pageCount > 0) {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (showThumbnails && !fullScreen) {
                        LazyRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp, horizontal = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items((0 until pageCount).toList()) { pageIdx ->
                                val isCurr = (pageIdx + 1) == currentPage
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    tonalElevation = if (isCurr) 6.dp else 1.dp,
                                    color = if (isCurr) DocverseColors.ElectricBlue else MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.clickable {
                                        scope.launch { listState.animateScrollToItem(pageIdx) }
                                    }
                                ) {
                                    Text(
                                        text = "P.${pageIdx + 1}",
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        color = if (isCurr) androidx.compose.ui.graphics.Color.White else MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .transformable(state = transformState)
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        zoomScale = if (zoomScale > 1.2f) 1f else 2f
                                    },
                                    onTap = {
                                        if (fullScreen) fullScreen = false
                                    }
                                )
                            }
                            .graphicsLayer {
                                scaleX = zoomScale
                                scaleY = zoomScale
                            },
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(pageCount, key = { it }) { pageIndex ->
                            PdfPageItem(
                                renderer = renderer!!,
                                pageIndex = pageIndex,
                                renderMutex = renderMutex,
                                cache = bitmapCache,
                                colorFilter = if (darkReadingMode) nightInvertFilter else null
                            )
                        }
                    }
                }
            }

            if (fullScreen) {
                IconButton(
                    onClick = { fullScreen = false },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                ) {
                    Icon(
                        Icons.Rounded.FullscreenExit,
                        contentDescription = "Exit Fullscreen",
                        tint = DocverseColors.ElectricBlue
                    )
                }
            }
        }
    }

    if (showJumpDialog && pageCount > 0) {
        var pageInput by remember { mutableStateOf(currentPage.toString()) }
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            title = { Text("Go to Page (1 – $pageCount)") },
            text = {
                OutlinedTextField(
                    value = pageInput,
                    onValueChange = { pageInput = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Page number") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                DocverseGradientButton(onClick = {
                    val target = (pageInput.toIntOrNull() ?: currentPage).coerceIn(1, pageCount)
                    scope.launch { listState.scrollToItem(target - 1) }
                    showJumpDialog = false
                }) { Text("Jump") }
            },
            dismissButton = { TextButton(onClick = { showJumpDialog = false }) { Text("Cancel") } }
        )
    }

    if (showBookmarksSheet) {
        ModalBottomSheet(onDismissRequest = { showBookmarksSheet = false }) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Bookmarks (${bookmarks.size})", fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(10.dp))
                if (bookmarks.isEmpty()) {
                    Text("Tap the bookmark icon at the top to save pages.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    bookmarks.forEach { bm: DocumentBookmark ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch { listState.scrollToItem((bm.pageNumber - 1).coerceAtLeast(0)) }
                                    showBookmarksSheet = false
                                }
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Page ${bm.pageNumber}", fontWeight = FontWeight.SemiBold)
                            Text("Jump →", color = DocverseColors.ElectricBlue)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }

    if (showNotesSheet) {
        var noteText by remember { mutableStateOf("") }
        ModalBottomSheet(onDismissRequest = { showNotesSheet = false }) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Notes • Page $currentPage", fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("Add annotation note for page $currentPage") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                DocverseGradientButton(
                    onClick = {
                        vaultRepo.addNote(doc.id, currentPage, noteText)
                        notes = vaultRepo.getNotes(doc.id)
                        noteText = ""
                    },
                    enabled = noteText.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Save Page Note") }

                Spacer(modifier = Modifier.height(12.dp))
                notes.forEach { note: DocumentNote ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    scope.launch { listState.scrollToItem((note.pageNumber - 1).coerceAtLeast(0)) }
                                    showNotesSheet = false
                                }
                        ) {
                            Text("Page ${note.pageNumber}", style = MaterialTheme.typography.labelSmall, color = DocverseColors.CyanAccent)
                            Text(note.noteText)
                        }
                        IconButton(onClick = {
                            vaultRepo.deleteNote(note.id)
                            notes = vaultRepo.getNotes(doc.id)
                        }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete Note")
                        }
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun PdfPageItem(
    renderer: PdfRenderer,
    pageIndex: Int,
    renderMutex: Mutex,
    cache: LruCache<Int, Bitmap>,
    colorFilter: ColorFilter?
) {
    val screenWidthPx = (LocalConfiguration.current.screenWidthDp * 2.2f).toInt().coerceIn(720, 1600)
    var bitmap by remember(pageIndex) { mutableStateOf(cache.get(pageIndex)) }
    var aspectRatio by remember(pageIndex) { mutableFloatStateOf(0.707f) }

    LaunchedEffect(pageIndex) {
        if (bitmap != null) {
            aspectRatio = bitmap!!.width.toFloat() / bitmap!!.height.toFloat().coerceAtLeast(1f)
            return@LaunchedEffect
        }
        val rendered = withContext(Dispatchers.IO) {
            renderMutex.withLock {
                cache.get(pageIndex)?.let { return@withLock it }
                renderer.openPage(pageIndex).use { page ->
                    val ratio = page.width.toFloat() / page.height.toFloat().coerceAtLeast(1f)
                    val targetW = screenWidthPx
                    val targetH = (targetW / ratio).toInt().coerceAtLeast(100)
                    val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    canvas.drawColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    cache.put(pageIndex, bmp)
                    bmp
                }
            }
        }
        aspectRatio = rendered.width.toFloat() / rendered.height.toFloat().coerceAtLeast(1f)
        bitmap = rendered
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .aspectRatio(aspectRatio)
            .clip(RoundedCornerShape(8.dp))
            .background(androidx.compose.ui.graphics.Color.White),
        contentAlignment = Alignment.Center
    ) {
        val currentBmp = bitmap
        if (currentBmp != null) {
            Image(
                bitmap = currentBmp.asImageBitmap(),
                contentDescription = "Page ${pageIndex + 1}",
                contentScale = ContentScale.Fit,
                colorFilter = colorFilter,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            CircularProgressIndicator(modifier = Modifier.size(28.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImageViewerBody(
    doc: VaultDocument,
    imageFile: File,
    onClose: () -> Unit
) {
    val bmp = remember(imageFile.absolutePath) { BitmapFactory.decodeFile(imageFile.absolutePath) }
    var scale by remember { mutableFloatStateOf(1f) }
    val transformState = rememberTransformableState { zoomChange, _, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 4f)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(doc.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { pad ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .transformable(transformState),
            contentAlignment = Alignment.Center
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = doc.title,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { scaleX = scale; scaleY = scale }
                )
            } else {
                Text("Unable to decode image.")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TextViewerBody(
    doc: VaultDocument,
    textFile: File,
    onClose: () -> Unit
) {
    val content = remember(textFile.absolutePath) {
        runCatching { textFile.readText() }.getOrElse { "Unable to read text file." }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(doc.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { pad ->
        SelectionContainer {
            Text(
                text = content,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(pad)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UnsupportedPreviewBody(
    doc: VaultDocument,
    onClose: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(doc.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { pad ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(doc.originalFilename, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("Size: ${AppShareHelper.formatBytes(doc.sizeBytes)}")
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "This ${doc.fileExtension.uppercase()} document is safely encrypted inside your Vault. Use Export Copy from the Vault menu to open it in an external Office viewer.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    DocverseGradientButton(onClick = onClose) { Text("Back to Vault") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DocxViewerBody(
    doc: VaultDocument,
    docxFile: File,
    onClose: () -> Unit
) {
    var paragraphs by remember { mutableStateOf<List<String>?>(null) }
    var err by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(docxFile.absolutePath) {
        withContext(Dispatchers.IO) {
            runCatching { docxFile.inputStream().use { OfficeAndMediaParser.extractDocxParagraphs(it) } }
                .onSuccess { paragraphs = it }
                .onFailure { err = it.message ?: "Unable to parse DOCX" }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(doc.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { pad ->
        when {
            err != null -> Box(modifier = Modifier.fillMaxSize().padding(pad).padding(20.dp)) {
                Text("Could not preview DOCX: $err", color = MaterialTheme.colorScheme.error)
            }
            paragraphs == null -> Box(modifier = Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = DocverseColors.ElectricBlue)
            }
            else -> SelectionContainer {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(pad).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (paragraphs!!.isEmpty()) {
                        item { Text("No text paragraphs found in this document.") }
                    } else {
                        items(paragraphs!!) { p ->
                            Text(p, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpreadsheetViewerBody(
    doc: VaultDocument,
    sheetFile: File,
    onClose: () -> Unit
) {
    var rows by remember { mutableStateOf<List<List<String>>?>(null) }
    var err by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(sheetFile.absolutePath) {
        withContext(Dispatchers.IO) {
            runCatching {
                if (doc.fileExtension.equals("csv", ignoreCase = true)) {
                    OfficeAndMediaParser.parseCsvRows(sheetFile.readText())
                } else {
                    sheetFile.inputStream().use { OfficeAndMediaParser.extractXlsxRows(it) }
                }
            }
                .onSuccess { rows = it }
                .onFailure { err = it.message ?: "Unable to parse spreadsheet" }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(doc.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { pad ->
        when {
            err != null -> Box(modifier = Modifier.fillMaxSize().padding(pad).padding(20.dp)) {
                Text("Could not open table: $err", color = MaterialTheme.colorScheme.error)
            }
            rows == null -> Box(modifier = Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = DocverseColors.ElectricBlue)
            }
            else -> {
                val hScroll = rememberScrollState()
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(pad).padding(12.dp).horizontalScroll(hScroll),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(rows!!) { r ->
                        DocverseGlassCard {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                r.forEach { cell ->
                                    Text(
                                        text = cell.ifBlank { "—" },
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.width(120.dp),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VideoPlayerBody(
    doc: VaultDocument,
    videoFile: File,
    onClose: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(doc.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { pad ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .background(androidx.compose.ui.graphics.Color.Black),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        val mc = MediaController(ctx)
                        mc.setAnchorView(this)
                        setMediaController(mc)
                        setVideoURI(Uri.fromFile(videoFile))
                        setOnPreparedListener { it.isLooping = false; start() }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AudioPlayerBody(
    doc: VaultDocument,
    audioFile: File,
    onClose: () -> Unit
) {
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var posMs by remember { mutableIntStateOf(0) }
    var durMs by remember { mutableIntStateOf(1) }

    DisposableEffect(audioFile.absolutePath) {
        val mp = MediaPlayer().apply {
            runCatching {
                setDataSource(audioFile.absolutePath)
                prepare()
                durMs = duration.coerceAtLeast(1)
                start()
                isPlaying = true
                setOnCompletionListener { isPlaying = false }
            }
        }
        player = mp
        onDispose {
            runCatching { mp.stop() }
            runCatching { mp.release() }
        }
    }

    LaunchedEffect(player, isPlaying) {
        while (player != null && isPlaying) {
            runCatching { posMs = player!!.currentPosition }
            delay(400L)
        }
    }

    fun fmtMs(ms: Int): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        return "%d:%02d".format(totalSec / 60, totalSec % 60)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(doc.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { pad ->
        Box(
            modifier = Modifier.fillMaxSize().padding(pad).padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            DocverseGlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = true) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = DocverseColors.ElectricBlue, modifier = Modifier.size(64.dp))
                    Text(doc.originalFilename, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Slider(
                        value = posMs.toFloat().coerceIn(0f, durMs.toFloat()),
                        onValueChange = { next ->
                            posMs = next.toInt()
                            runCatching { player?.seekTo(posMs) }
                        },
                        valueRange = 0f..durMs.toFloat()
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(fmtMs(posMs), style = MaterialTheme.typography.labelSmall)
                        Text(fmtMs(durMs), style = MaterialTheme.typography.labelSmall)
                    }
                    DocverseGradientButton(onClick = {
                        val mp = player ?: return@DocverseGradientButton
                        if (mp.isPlaying) {
                            mp.pause()
                            isPlaying = false
                        } else {
                            mp.start()
                            isPlaying = true
                        }
                    }) {
                        Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isPlaying) "Pause" else "Play")
                    }
                }
            }
        }
    }
}
