package com.docverse.app.ui.screens

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.docverse.app.core.studio.CropBounds
import com.docverse.app.core.studio.DocumentScannerProcessor
import com.docverse.app.core.studio.PdfStudioEngine
import com.docverse.app.core.studio.ScanFilter
import com.docverse.app.core.studio.StudioMargin
import com.docverse.app.core.studio.StudioPageSize
import com.docverse.app.core.theme.DocverseColors
import com.docverse.app.core.theme.DocverseGlassCard
import com.docverse.app.core.theme.DocverseGradientButton
import com.docverse.app.core.vault.VaultRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

private data class ScannedPageItem(
    val rawFile: File,
    var processedFile: File,
    var filter: ScanFilter = ScanFilter.CRISP_ENHANCE,
    var rotateDeg: Int = 0,
    var crop: CropBounds = CropBounds()
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioScannerScreen(
    scannerProcessor: DocumentScannerProcessor,
    studioEngine: PdfStudioEngine,
    vaultRepo: VaultRepository,
    onExternalIntentLaunched: () -> Unit,
    onBack: () -> Unit
) {
    val pages = remember { mutableStateListOf<ScannedPageItem>() }
    var activeIndex by remember { mutableIntStateOf(0) }
    var isBusy by remember { mutableStateOf(false) }
    var runOfflineOcr by remember { mutableStateOf(true) }
    var outputTitle by remember { mutableStateOf("Scan_${System.currentTimeMillis() / 1000}") }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val scanTmpDir = remember { File(context.cacheDir, "scanner_tmp").apply { mkdirs() } }

    suspend fun addAndProcessRaw(rawFile: File) {
        val outFile = File(scanTmpDir, "proc_${UUID.randomUUID()}.jpg")
        scannerProcessor.processScanPage(rawFile, outFile, ScanFilter.CRISP_ENHANCE)
        pages.add(ScannedPageItem(rawFile = rawFile, processedFile = outFile))
        activeIndex = pages.lastIndex
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        val raw = pendingCameraFile
        pendingCameraFile = null
        if (success && raw != null && raw.exists() && raw.length() > 0L) {
            scope.launch {
                isBusy = true
                addAndProcessRaw(raw)
                isBusy = false
            }
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            isBusy = true
            scanTmpDir.mkdirs()
            uris.forEach { uri ->
                val raw = File(scanTmpDir, "gal_${UUID.randomUUID()}.jpg")
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        raw.outputStream().use { out -> input.copyTo(out) }
                    }
                }
                if (raw.exists() && raw.length() > 0L) {
                    addAndProcessRaw(raw)
                }
            }
            isBusy = false
        }
    }

    val currentItem = pages.getOrNull(activeIndex)
    var leftTrim by remember(activeIndex, pages.size) { mutableFloatStateOf(currentItem?.crop?.leftRatio ?: 0f) }
    var rightTrim by remember(activeIndex, pages.size) { mutableFloatStateOf(currentItem?.crop?.rightRatio ?: 1f) }
    var topTrim by remember(activeIndex, pages.size) { mutableFloatStateOf(currentItem?.crop?.topRatio ?: 0f) }
    var bottomTrim by remember(activeIndex, pages.size) { mutableFloatStateOf(currentItem?.crop?.bottomRatio ?: 1f) }
    var previewVersion by remember { mutableIntStateOf(0) }

    val previewBitmap = remember(currentItem?.processedFile?.absolutePath, previewVersion) {
        currentItem?.processedFile?.let { f ->
            if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
        }
    }

    LaunchedEffect(Unit) { scanTmpDir.mkdirs() }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Document Scanner", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                DocverseGradientButton(
                    onClick = {
                        scanTmpDir.mkdirs()
                        val photo = File(scanTmpDir, "cam_${UUID.randomUUID()}.jpg")
                        pendingCameraFile = photo
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photo)
                        onExternalIntentLaunched()
                        cameraLauncher.launch(uri)
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.AddAPhoto, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Camera Scan")
                }

                OutlinedButton(
                    onClick = {
                        onExternalIntentLaunched()
                        galleryLauncher.launch(arrayOf("image/*"))
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.AddPhotoAlternate, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Import Photo")
                }
            }

            if (isBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

            if (pages.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(pages) { idx, _ ->
                        FilterChip(
                            selected = idx == activeIndex,
                            onClick = { activeIndex = idx },
                            label = { Text("Page ${idx + 1}") }
                        )
                    }
                }
            }

            if (currentItem != null) {
                DocverseGlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = true) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(260.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.Black),
                            contentAlignment = Alignment.Center
                        ) {
                            if (previewBitmap != null) {
                                Image(
                                    bitmap = previewBitmap.asImageBitmap(),
                                    contentDescription = "Scanned Page",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ScanFilter.entries.forEach { f ->
                                FilterChip(
                                    selected = currentItem.filter == f,
                                    onClick = {
                                        scope.launch {
                                            isBusy = true
                                            val newOut = File(scanTmpDir, "proc_${UUID.randomUUID()}.jpg")
                                            scannerProcessor.processScanPage(
                                                currentItem.rawFile,
                                                newOut,
                                                f,
                                                currentItem.rotateDeg,
                                                currentItem.crop
                                            ).onSuccess {
                                                currentItem.processedFile.delete()
                                                pages[activeIndex] = currentItem.copy(processedFile = it, filter = f)
                                                previewVersion++
                                            }
                                            isBusy = false
                                        }
                                    },
                                    label = { Text(f.label) }
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        isBusy = true
                                        val nextDeg = (currentItem.rotateDeg + 90) % 360
                                        val newOut = File(scanTmpDir, "proc_${UUID.randomUUID()}.jpg")
                                        scannerProcessor.processScanPage(
                                            currentItem.rawFile,
                                            newOut,
                                            currentItem.filter,
                                            nextDeg,
                                            currentItem.crop
                                        ).onSuccess {
                                            currentItem.processedFile.delete()
                                            pages[activeIndex] = currentItem.copy(processedFile = it, rotateDeg = nextDeg)
                                            previewVersion++
                                        }
                                        isBusy = false
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.RotateRight, null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Rotate 90°")
                            }

                            OutlinedButton(
                                onClick = {
                                    val removed = pages.removeAt(activeIndex)
                                    removed.rawFile.delete()
                                    removed.processedFile.delete()
                                    if (activeIndex >= pages.size) activeIndex = (pages.size - 1).coerceAtLeast(0)
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Delete, null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Remove Page")
                            }
                        }

                        Text("Crop Margins", fontWeight = FontWeight.SemiBold)
                        Text("Horizontal Crop: ${(leftTrim * 100).toInt()}% – ${(rightTrim * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Slider(value = leftTrim, onValueChange = { leftTrim = it.coerceAtMost(rightTrim - 0.2f) }, valueRange = 0f..0.45f, modifier = Modifier.weight(1f))
                            Slider(value = rightTrim, onValueChange = { rightTrim = it.coerceAtLeast(leftTrim + 0.2f) }, valueRange = 0.55f..1f, modifier = Modifier.weight(1f))
                        }
                        Text("Vertical Crop: ${(topTrim * 100).toInt()}% – ${(bottomTrim * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Slider(value = topTrim, onValueChange = { topTrim = it.coerceAtMost(bottomTrim - 0.2f) }, valueRange = 0f..0.45f, modifier = Modifier.weight(1f))
                            Slider(value = bottomTrim, onValueChange = { bottomTrim = it.coerceAtLeast(topTrim + 0.2f) }, valueRange = 0.55f..1f, modifier = Modifier.weight(1f))
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    isBusy = true
                                    val newCrop = CropBounds(leftTrim, topTrim, rightTrim, bottomTrim)
                                    val newOut = File(scanTmpDir, "proc_${UUID.randomUUID()}.jpg")
                                    scannerProcessor.processScanPage(
                                        currentItem.rawFile,
                                        newOut,
                                        currentItem.filter,
                                        currentItem.rotateDeg,
                                        newCrop
                                    ).onSuccess {
                                        currentItem.processedFile.delete()
                                        pages[activeIndex] = currentItem.copy(processedFile = it, crop = newCrop)
                                        previewVersion++
                                    }
                                    isBusy = false
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Apply Crop") }
                    }
                }

                DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = outputTitle,
                            onValueChange = { outputTitle = it },
                            label = { Text("Scanned PDF Title") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { runOfflineOcr = !runOfflineOcr }
                        ) {
                            Checkbox(checked = runOfflineOcr, onCheckedChange = { runOfflineOcr = it })
                            Text("Extract Searchable Text Offline (OCR)")
                        }
                        DocverseGradientButton(
                            onClick = {
                                scope.launch {
                                    isBusy = true
                                    val procFiles = pages.map { it.processedFile }
                                    val outPdf = File(scanTmpDir, "scan_${UUID.randomUUID()}.pdf")
                                    val ocr = if (runOfflineOcr) scannerProcessor.extractTextOffline(procFiles) else null
                                    studioEngine.imagesToPdf(
                                        imageFiles = procFiles,
                                        outputPdf = outPdf,
                                        pageSize = StudioPageSize.A4,
                                        margin = StudioMargin.NONE,
                                        jpegQuality = 88
                                    ).onSuccess { pdfFile ->
                                        val name = "${outputTitle.trim().ifBlank { "Scan" }}.pdf"
                                        vaultRepo.importLocalFile(
                                            file = pdfFile,
                                            displayFilename = name,
                                            ocrText = ocr,
                                            auditEvent = "STUDIO_SCAN"
                                        ).onSuccess {
                                            snackbarHostState.showSnackbar("Saved $name (${pages.size} page(s)) to Vault!")
                                            pages.forEach { it.rawFile.delete(); it.processedFile.delete() }
                                            pages.clear()
                                        }
                                        pdfFile.delete()
                                    }.onFailure { snackbarHostState.showSnackbar("Scan save failed: ${it.message}") }
                                    isBusy = false
                                }
                            },
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Save ${pages.size}-Page PDF to Encrypted Vault")
                        }
                    }
                }
            }
        }
    }
}
