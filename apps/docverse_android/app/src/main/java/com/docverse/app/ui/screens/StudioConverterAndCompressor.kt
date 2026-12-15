package com.docverse.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.docverse.app.core.share.AppShareHelper
import com.docverse.app.core.studio.CompressionLevel
import com.docverse.app.core.studio.PdfStudioEngine
import com.docverse.app.core.studio.StudioMargin
import com.docverse.app.core.studio.StudioPageSize
import com.docverse.app.core.studio.StudioTemplateKind
import com.docverse.app.core.theme.DocverseColors
import com.docverse.app.core.theme.DocverseGlassCard
import com.docverse.app.core.theme.DocverseGradientButton
import com.docverse.app.core.vault.VaultDocument
import com.docverse.app.core.vault.VaultRepository
import com.docverse.app.core.vault.VaultUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

private enum class ConverterMode(val label: String) {
    IMAGES_TO_PDF("Images → PDF"),
    TEXT_TO_PDF("Notes → PDF"),
    PDF_TO_IMAGES("PDF → Images"),
    TEMPLATES("Templates")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioConverterScreen(
    studioEngine: PdfStudioEngine,
    vaultRepo: VaultRepository,
    vaultState: VaultUiState,
    onExternalIntentLaunched: () -> Unit,
    onBack: () -> Unit
) {
    var mode by remember { mutableStateOf(ConverterMode.IMAGES_TO_PDF) }
    var isBusy by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // Images -> PDF state
    val pickedImageNames = remember { mutableStateListOf<Pair<String, File>>() }
    var pageSize by remember { mutableStateOf(StudioPageSize.A4) }
    var landscape by remember { mutableStateOf(false) }
    var margin by remember { mutableStateOf(StudioMargin.SMALL) }
    var highQuality by remember { mutableStateOf(true) }
    var pdfOutputName by remember { mutableStateOf("Converted_${System.currentTimeMillis() / 1000}") }

    // Text -> PDF state
    var noteTitle by remember { mutableStateOf("") }
    var noteBody by remember { mutableStateOf("") }
    var textFontSize by remember { mutableFloatStateOf(12f) }

    // PDF -> Images state
    var selectedPdfForImg by remember { mutableStateOf<VaultDocument?>(null) }
    var showPdfPicker by remember { mutableStateOf(false) }
    var exportPng by remember { mutableStateOf(true) }
    var pageRangeText by remember { mutableStateOf("") }

    // Templates -> PDF state
    var templateKind by remember { mutableStateOf(StudioTemplateKind.LINED) }
    var templateTitle by remember { mutableStateOf("") }
    var templatePageCountText by remember { mutableStateOf("2") }

    val studioTmp = remember { File(context.cacheDir, "studio_tmp").apply { mkdirs() } }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            isBusy = true
            withContext(Dispatchers.IO) {
                studioTmp.mkdirs()
                uris.forEachIndexed { idx, uri ->
                    val tempImg = File(studioTmp, "imp_${UUID.randomUUID()}_$idx.jpg")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        tempImg.outputStream().use { out -> input.copyTo(out) }
                    }
                    if (tempImg.exists() && tempImg.length() > 0L) {
                        pickedImageNames.add("Image ${pickedImageNames.size + 1}" to tempImg)
                    }
                }
            }
            isBusy = false
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("PDF Converter", fontWeight = FontWeight.Bold) },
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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ConverterMode.entries.forEach { m ->
                    FilterChip(
                        selected = mode == m,
                        onClick = { mode = m },
                        label = { Text(m.label) }
                    )
                }
            }

            if (isBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

            when (mode) {
                ConverterMode.IMAGES_TO_PDF -> {
                    DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = {
                                    onExternalIntentLaunched()
                                    imagePicker.launch(arrayOf("image/*"))
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.AddPhotoAlternate, null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Add Photos (${pickedImageNames.size} selected)")
                            }

                            pickedImageNames.forEachIndexed { idx, (label, file) ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("${idx + 1}. $label (${AppShareHelper.formatBytes(file.length())})", modifier = Modifier.weight(1f))
                                    Row {
                                        if (idx > 0) {
                                            IconButton(onClick = {
                                                val item = pickedImageNames.removeAt(idx)
                                                pickedImageNames.add(idx - 1, item)
                                            }) { Icon(Icons.Rounded.ArrowUpward, "Up") }
                                        }
                                        if (idx < pickedImageNames.lastIndex) {
                                            IconButton(onClick = {
                                                val item = pickedImageNames.removeAt(idx)
                                                pickedImageNames.add(idx + 1, item)
                                            }) { Icon(Icons.Rounded.ArrowDownward, "Down") }
                                        }
                                        IconButton(onClick = {
                                            pickedImageNames.removeAt(idx).second.delete()
                                        }) { Icon(Icons.Rounded.Delete, "Remove") }
                                    }
                                }
                            }

                            Text("Page Size", fontWeight = FontWeight.SemiBold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StudioPageSize.entries.forEach { ps ->
                                    FilterChip(selected = pageSize == ps, onClick = { pageSize = ps }, label = { Text(ps.label) })
                                }
                            }

                            if (pageSize != StudioPageSize.FIT_IMAGE) {
                                Text("Orientation & Margins", fontWeight = FontWeight.SemiBold)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(selected = !landscape, onClick = { landscape = false }, label = { Text("Portrait") })
                                    FilterChip(selected = landscape, onClick = { landscape = true }, label = { Text("Landscape") })
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    StudioMargin.entries.forEach { m ->
                                        FilterChip(selected = margin == m, onClick = { margin = m }, label = { Text(m.label) })
                                    }
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = highQuality, onClick = { highQuality = true }, label = { Text("High Quality (90%)") })
                                FilterChip(selected = !highQuality, onClick = { highQuality = false }, label = { Text("Compact (72%)") })
                            }

                            OutlinedTextField(
                                value = pdfOutputName,
                                onValueChange = { pdfOutputName = it },
                                label = { Text("Output PDF Name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            DocverseGradientButton(
                                onClick = {
                                    scope.launch {
                                        isBusy = true
                                        studioTmp.mkdirs()
                                        val outPdf = File(studioTmp, "imgpdf_${UUID.randomUUID()}.pdf")
                                        val files = pickedImageNames.map { it.second }
                                        val res = studioEngine.imagesToPdf(
                                            imageFiles = files,
                                            outputPdf = outPdf,
                                            pageSize = pageSize,
                                            landscape = landscape,
                                            margin = margin,
                                            jpegQuality = if (highQuality) 90 else 72
                                        )
                                        res.onSuccess { pdfFile ->
                                            val name = "${pdfOutputName.trim().ifBlank { "Converted" }}.pdf"
                                            vaultRepo.importLocalFile(pdfFile, name)
                                                .onSuccess {
                                                    snackbarHostState.showSnackbar("Saved $name into encrypted Vault!")
                                                    pickedImageNames.forEach { it.second.delete() }
                                                    pickedImageNames.clear()
                                                }
                                                .onFailure { snackbarHostState.showSnackbar("Vault save error: ${it.message}") }
                                            pdfFile.delete()
                                        }.onFailure {
                                            snackbarHostState.showSnackbar("Conversion failed: ${it.message}")
                                        }
                                        isBusy = false
                                    }
                                },
                                enabled = pickedImageNames.isNotEmpty() && !isBusy,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Convert & Save PDF to Vault") }
                        }
                    }
                }

                ConverterMode.TEXT_TO_PDF -> {
                    DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = noteTitle,
                                onValueChange = { noteTitle = it },
                                label = { Text("Document Title (optional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = noteBody,
                                onValueChange = { noteBody = it },
                                label = { Text("Write or paste your notes / text here...") },
                                minLines = 6,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text("Font Size: ${textFontSize.toInt()} pt")
                            Slider(
                                value = textFontSize,
                                onValueChange = { textFontSize = it },
                                valueRange = 10f..18f
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = pageSize == StudioPageSize.A4, onClick = { pageSize = StudioPageSize.A4 }, label = { Text("A4") })
                                FilterChip(selected = pageSize == StudioPageSize.LETTER, onClick = { pageSize = StudioPageSize.LETTER }, label = { Text("Letter") })
                            }
                            DocverseGradientButton(
                                onClick = {
                                    scope.launch {
                                        isBusy = true
                                        studioTmp.mkdirs()
                                        val outPdf = File(studioTmp, "txtpdf_${UUID.randomUUID()}.pdf")
                                        studioEngine.textToPdf(noteTitle, noteBody, outPdf, pageSize, textFontSize)
                                            .onSuccess { pdfFile ->
                                                val safeName = "${noteTitle.trim().ifBlank { "Notes_${System.currentTimeMillis() / 1000}" }}.pdf"
                                                vaultRepo.importLocalFile(pdfFile, safeName)
                                                    .onSuccess {
                                                        snackbarHostState.showSnackbar("Saved $safeName to Vault!")
                                                        noteBody = ""
                                                    }
                                                    .onFailure { snackbarHostState.showSnackbar("Save error: ${it.message}") }
                                                pdfFile.delete()
                                            }
                                            .onFailure { snackbarHostState.showSnackbar("Failed: ${it.message}") }
                                        isBusy = false
                                    }
                                },
                                enabled = noteBody.isNotBlank() && !isBusy,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Create PDF in Vault") }
                        }
                    }
                }

                ConverterMode.PDF_TO_IMAGES -> {
                    DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = { showPdfPicker = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.PictureAsPdf, null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(selectedPdfForImg?.title ?: "Select Unlocked PDF from Vault")
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = exportPng, onClick = { exportPng = true }, label = { Text("PNG (Lossless)") })
                                FilterChip(selected = !exportPng, onClick = { exportPng = false }, label = { Text("JPG (Compact)") })
                            }
                            OutlinedTextField(
                                value = pageRangeText,
                                onValueChange = { pageRangeText = it },
                                label = { Text("Pages (blank = all, or e.g. 1,3,5)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            DocverseGradientButton(
                                onClick = {
                                    val doc = selectedPdfForImg ?: return@DocverseGradientButton
                                    scope.launch {
                                        isBusy = true
                                        vaultRepo.decryptForViewing(doc).onSuccess { plainPdf ->
                                            val outDir = File(studioTmp, "pdf2img_${UUID.randomUUID()}")
                                            val pages = parsePageList(pageRangeText)
                                            studioEngine.pdfToImages(plainPdf, outDir, exportPng, 90, pages)
                                                .onSuccess { files ->
                                                    var saved = 0
                                                    files.forEach { img ->
                                                        vaultRepo.importLocalFile(img, "${doc.title}_${img.name}")
                                                            .onSuccess { saved++ }
                                                        img.delete()
                                                    }
                                                    outDir.deleteRecursively()
                                                    snackbarHostState.showSnackbar("Saved $saved image(s) into Vault!")
                                                }
                                                .onFailure { snackbarHostState.showSnackbar("Error: ${it.message}") }
                                            plainPdf.delete()
                                        }.onFailure {
                                            snackbarHostState.showSnackbar("Decrypt failed: ${it.message}")
                                        }
                                        isBusy = false
                                    }
                                },
                                enabled = selectedPdfForImg != null && !isBusy,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Export Pages to Vault") }
                        }
                    }
                }

                ConverterMode.TEMPLATES -> {
                    DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Quick PDF Templates", fontWeight = FontWeight.SemiBold)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                StudioTemplateKind.entries.forEach { k ->
                                    FilterChip(
                                        selected = templateKind == k,
                                        onClick = { templateKind = k },
                                        label = { Text(k.label) }
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = templateTitle,
                                onValueChange = { templateTitle = it },
                                label = { Text("Template Header Title (optional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = templatePageCountText,
                                onValueChange = { templatePageCountText = it.filter { c -> c.isDigit() } },
                                label = { Text("Number of Pages (1–20)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = pageSize == StudioPageSize.A4, onClick = { pageSize = StudioPageSize.A4 }, label = { Text("A4") })
                                FilterChip(selected = pageSize == StudioPageSize.LETTER, onClick = { pageSize = StudioPageSize.LETTER }, label = { Text("Letter") })
                            }
                            DocverseGradientButton(
                                onClick = {
                                    scope.launch {
                                        isBusy = true
                                        studioTmp.mkdirs()
                                        val count = (templatePageCountText.toIntOrNull() ?: 1).coerceIn(1, 20)
                                        val outPdf = File(studioTmp, "tpl_${UUID.randomUUID()}.pdf")
                                        studioEngine.createTemplatePdf(templateKind, templateTitle, count, pageSize, outPdf)
                                            .onSuccess { pdf ->
                                                val safeName = "${templateTitle.trim().ifBlank { templateKind.label.replace(" ", "_") }}.pdf"
                                                vaultRepo.importLocalFile(pdf, safeName)
                                                    .onSuccess { snackbarHostState.showSnackbar("Created $safeName in Vault!") }
                                                    .onFailure { snackbarHostState.showSnackbar("Save error: ${it.message}") }
                                                pdf.delete()
                                            }
                                            .onFailure { snackbarHostState.showSnackbar("Failed: ${it.message}") }
                                        isBusy = false
                                    }
                                },
                                enabled = !isBusy,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Create Template PDF in Vault") }
                        }
                    }
                }
            }
        }
    }

    if (showPdfPicker) {
        VaultPdfPickerSheet(
            documents = vaultState.documents.filter { !it.isTrashed && it.fileExtension == "pdf" && !it.isPdfPasswordLocked },
            onDismiss = { showPdfPicker = false },
            onSelect = {
                selectedPdfForImg = it
                showPdfPicker = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioCompressorScreen(
    studioEngine: PdfStudioEngine,
    vaultRepo: VaultRepository,
    vaultState: VaultUiState,
    onBack: () -> Unit
) {
    var selectedDoc by remember { mutableStateOf<VaultDocument?>(null) }
    var showPicker by remember { mutableStateOf(false) }
    var preset by remember { mutableStateOf(CompressionLevel.MEDIUM) }
    var useCustom by remember { mutableStateOf(false) }
    var customQuality by remember { mutableFloatStateOf(60f) }
    var replaceOriginal by remember { mutableStateOf(false) }
    var isCompressing by remember { mutableStateOf(false) }
    var previewFile by remember { mutableStateOf<File?>(null) }
    var previewBytes by remember { mutableStateOf<Long?>(null) }

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val studioTmp = remember { File(context.cacheDir, "studio_tmp").apply { mkdirs() } }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("PDF Compressor", fontWeight = FontWeight.Bold) },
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
            DocverseGlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = true) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { showPicker = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.PictureAsPdf, null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(selectedDoc?.let { "${it.title} (${AppShareHelper.formatBytes(it.sizeBytes)})" } ?: "Choose PDF from Vault")
                    }

                    Text("Compression Level", fontWeight = FontWeight.SemiBold)
                    CompressionLevel.entries.forEach { lvl ->
                        FilterChip(
                            selected = !useCustom && preset == lvl,
                            onClick = {
                                useCustom = false
                                preset = lvl
                                previewFile?.delete()
                                previewFile = null
                                previewBytes = null
                            },
                            label = { Text(lvl.label) }
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = useCustom, onCheckedChange = { useCustom = it })
                        Text("Custom JPEG Quality (${customQuality.toInt()}%)")
                    }
                    if (useCustom) {
                        Slider(
                            value = customQuality,
                            onValueChange = { customQuality = it },
                            valueRange = 25f..95f
                        )
                    }

                    if (isCompressing) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

                    OutlinedButton(
                        onClick = {
                            val doc = selectedDoc ?: return@OutlinedButton
                            scope.launch {
                                isCompressing = true
                                previewFile?.delete()
                                vaultRepo.decryptForViewing(doc).onSuccess { plainPdf ->
                                    studioTmp.mkdirs()
                                    val outPdf = File(studioTmp, "comp_${UUID.randomUUID()}.pdf")
                                    val q = if (useCustom) customQuality.toInt() else preset.jpegQuality
                                    val scale = if (useCustom) 1.05f else preset.dpiScale
                                    studioEngine.compressPdf(plainPdf, outPdf, q, scale)
                                        .onSuccess { compressed ->
                                            previewFile = compressed
                                            previewBytes = compressed.length()
                                        }
                                        .onFailure { snackbarHostState.showSnackbar("Compression error: ${it.message}") }
                                    plainPdf.delete()
                                }.onFailure { snackbarHostState.showSnackbar("Error: ${it.message}") }
                                isCompressing = false
                            }
                        },
                        enabled = selectedDoc != null && !isCompressing,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Compress, null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Compress & Preview Size")
                    }
                }
            }

            if (selectedDoc != null && previewBytes != null && previewFile != null) {
                val orig = selectedDoc!!.sizeBytes
                val comp = previewBytes!!
                val savedPct = if (orig > 0) (((orig - comp).toDouble() / orig.toDouble()) * 100.0).toInt() else 0

                DocverseGlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = true) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Before vs After Preview", fontWeight = FontWeight.Bold)
                        Text("Original: ${AppShareHelper.formatBytes(orig)}")
                        Text(
                            text = "Compressed: ${AppShareHelper.formatBytes(comp)} ($savedPct% smaller)",
                            color = if (comp < orig) DocverseColors.EmeraldOk else DocverseColors.AmberWarn,
                            fontWeight = FontWeight.Bold
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = replaceOriginal, onCheckedChange = { replaceOriginal = it })
                            Text("Replace original document (confirm overwrite)")
                        }
                        DocverseGradientButton(
                            onClick = {
                                val doc = selectedDoc!!
                                val out = previewFile!!
                                scope.launch {
                                    if (replaceOriginal) {
                                        vaultRepo.replaceDocumentWithLocalFile(doc, out)
                                            .onSuccess { snackbarHostState.showSnackbar("Replaced original in Vault!") }
                                            .onFailure { snackbarHostState.showSnackbar("Replace failed: ${it.message}") }
                                    } else {
                                        vaultRepo.importLocalFile(out, "${doc.title}_compressed.pdf", doc.folderId)
                                            .onSuccess { snackbarHostState.showSnackbar("Saved compressed copy to Vault!") }
                                            .onFailure { snackbarHostState.showSnackbar("Save failed: ${it.message}") }
                                    }
                                    out.delete()
                                    previewFile = null
                                    previewBytes = null
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (replaceOriginal) "Overwrite Original in Vault" else "Save New Copy to Vault")
                        }
                    }
                }
            }
        }
    }

    if (showPicker) {
        VaultPdfPickerSheet(
            documents = vaultState.documents.filter { !it.isTrashed && it.fileExtension == "pdf" && !it.isPdfPasswordLocked },
            onDismiss = { showPicker = false },
            onSelect = {
                selectedDoc = it
                previewFile?.delete()
                previewFile = null
                previewBytes = null
                showPicker = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultPdfPickerSheet(
    documents: List<VaultDocument>,
    onDismiss: () -> Unit,
    onSelect: (VaultDocument) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Choose PDF from Vault", fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(10.dp))
            if (documents.isEmpty()) {
                Text(
                    "No eligible unlocked PDFs in Vault yet. Import or scan a PDF first.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                documents.forEach { doc ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(doc) }
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(doc.title, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        Text(
                            "${if (doc.pageCount > 0) "${doc.pageCount}p • " else ""}${AppShareHelper.formatBytes(doc.sizeBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

private fun parsePageList(input: String): List<Int>? {
    val clean = input.trim()
    if (clean.isEmpty()) return null
    val result = mutableListOf<Int>()
    clean.split(",").forEach { part ->
        val token = part.trim()
        if (token.contains("-")) {
            val bounds = token.split("-")
            val start = bounds.getOrNull(0)?.trim()?.toIntOrNull()
            val end = bounds.getOrNull(1)?.trim()?.toIntOrNull()
            if (start != null && end != null && start <= end) {
                for (p in start..end) result.add(p)
            }
        } else {
            token.toIntOrNull()?.let { result.add(it) }
        }
    }
    return result.ifEmpty { null }
}
