package com.docverse.app.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MergeType
import androidx.compose.material.icons.rounded.PictureAsPdf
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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.docverse.app.core.studio.DocumentScannerProcessor
import com.docverse.app.core.studio.PageEditInstruction
import com.docverse.app.core.studio.PdfStudioEngine
import com.docverse.app.core.theme.DocverseColors
import com.docverse.app.core.theme.DocverseGlassCard
import com.docverse.app.core.theme.DocverseGradientButton
import com.docverse.app.core.vault.VaultDocument
import com.docverse.app.core.vault.VaultRepository
import com.docverse.app.core.vault.VaultUiState
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

private enum class EditorTab(val label: String) {
    MERGE("Merge"),
    PAGES("Pages / Split / Rotate"),
    SIGN_WATERMARK("Sign & Watermark"),
    INSERT("Insert Pages")
}

private data class MutablePageRow(
    val sourcePage1Based: Int,
    var rotateDeg: Int = 0,
    var keep: Boolean = true
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioEditorScreen(
    studioEngine: PdfStudioEngine,
    scannerProcessor: DocumentScannerProcessor,
    vaultRepo: VaultRepository,
    vaultState: VaultUiState,
    onBack: () -> Unit
) {
    var tab by remember { mutableStateOf(EditorTab.MERGE) }
    var isBusy by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val studioTmp = remember { File(context.cacheDir, "studio_tmp").apply { mkdirs() } }

    // Merge state
    val mergeDocs = remember { mutableStateListOf<VaultDocument>() }
    var showMergePicker by remember { mutableStateOf(false) }
    var mergedName by remember { mutableStateOf("Merged_${System.currentTimeMillis() / 1000}") }

    // Pages / Split / Rotate / Delete / Reorder state
    var editTargetDoc by remember { mutableStateOf<VaultDocument?>(null) }
    var showEditDocPicker by remember { mutableStateOf(false) }
    val pageRows = remember { mutableStateListOf<MutablePageRow>() }

    // Sign & Watermark state
    var markupDoc by remember { mutableStateOf<VaultDocument?>(null) }
    var showMarkupPicker by remember { mutableStateOf(false) }
    var watermarkText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }
    var targetPageNum by remember { mutableStateOf("1") }
    var showSignaturePad by remember { mutableStateOf(false) }
    var savedSignatures by remember { mutableStateOf(scannerProcessor.listSavedSignatures()) }
    var selectedSignatureFile by remember { mutableStateOf<File?>(savedSignatures.firstOrNull()) }
    var formFillText by remember { mutableStateOf("") }
    var includeCheckmark by remember { mutableStateOf(false) }
    var includeDateStamp by remember { mutableStateOf(false) }
    var stampYFraction by remember { mutableStateOf(0.28f) }

    // Insert pages state
    var baseInsertDoc by remember { mutableStateOf<VaultDocument?>(null) }
    var extraInsertDoc by remember { mutableStateOf<VaultDocument?>(null) }
    var insertPickerTarget by remember { mutableIntStateOf(0) }
    var insertAfterPage by remember { mutableStateOf("1") }

    val unlockedPdfs = remember(vaultState.documents) {
        vaultState.documents.filter { !it.isTrashed && it.fileExtension == "pdf" && !it.isPdfPasswordLocked }
    }

    LaunchedEffect(editTargetDoc?.id) {
        pageRows.clear()
        val doc = editTargetDoc ?: return@LaunchedEffect
        val count = if (doc.pageCount > 0) doc.pageCount else withContext(Dispatchers.IO) {
            var pages = 0
            vaultRepo.decryptForViewing(doc).onSuccess { f ->
                runCatching { PDDocument.load(f).use { pages = it.numberOfPages } }
                f.delete()
            }
            pages
        }
        for (p in 1..count) pageRows.add(MutablePageRow(sourcePage1Based = p))
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("PDF Editor & Sign", fontWeight = FontWeight.Bold) },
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
                EditorTab.entries.forEach { t ->
                    FilterChip(selected = tab == t, onClick = { tab = t }, label = { Text(t.label) })
                }
            }

            if (isBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

            when (tab) {
                EditorTab.MERGE -> {
                    DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = { showMergePicker = true }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Rounded.Add, null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Add PDF to Merge (${mergeDocs.size} added)")
                            }

                            mergeDocs.forEachIndexed { idx, d ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("${idx + 1}. ${d.title}", modifier = Modifier.weight(1f))
                                    Row {
                                        if (idx > 0) {
                                            IconButton(onClick = {
                                                val item = mergeDocs.removeAt(idx)
                                                mergeDocs.add(idx - 1, item)
                                            }) { Icon(Icons.Rounded.ArrowUpward, "Move Up") }
                                        }
                                        if (idx < mergeDocs.lastIndex) {
                                            IconButton(onClick = {
                                                val item = mergeDocs.removeAt(idx)
                                                mergeDocs.add(idx + 1, item)
                                            }) { Icon(Icons.Rounded.ArrowDownward, "Move Down") }
                                        }
                                        IconButton(onClick = { mergeDocs.removeAt(idx) }) {
                                            Icon(Icons.Rounded.Delete, "Remove")
                                        }
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = mergedName,
                                onValueChange = { mergedName = it },
                                label = { Text("Merged Output Name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            DocverseGradientButton(
                                onClick = {
                                    scope.launch {
                                        isBusy = true
                                        val temps = mutableListOf<File>()
                                        var decryptOk = true
                                        for (d in mergeDocs) {
                                            val res = vaultRepo.decryptForViewing(d)
                                            if (res.isSuccess) {
                                                // Copy each to unique file so identical doc selected twice works too
                                                val copy = File(studioTmp, "merge_src_${UUID.randomUUID()}.pdf")
                                                res.getOrThrow().copyTo(copy, overwrite = true)
                                                temps.add(copy)
                                            } else {
                                                decryptOk = false
                                                break
                                            }
                                        }
                                        if (decryptOk) {
                                            val out = File(studioTmp, "merged_${UUID.randomUUID()}.pdf")
                                            studioEngine.mergePdfs(temps, out).onSuccess { merged ->
                                                val name = "${mergedName.trim().ifBlank { "Merged" }}.pdf"
                                                vaultRepo.importLocalFile(merged, name)
                                                    .onSuccess {
                                                        snackbarHostState.showSnackbar("Merged into $name!")
                                                        mergeDocs.clear()
                                                    }
                                                    .onFailure { snackbarHostState.showSnackbar("Save error: ${it.message}") }
                                                merged.delete()
                                            }.onFailure { snackbarHostState.showSnackbar("Merge error: ${it.message}") }
                                        }
                                        temps.forEach { it.delete() }
                                        isBusy = false
                                    }
                                },
                                enabled = mergeDocs.size >= 2 && !isBusy,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.MergeType, null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Merge PDFs Losslessly")
                            }
                        }
                    }
                }

                EditorTab.PAGES -> {
                    DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = { showEditDocPicker = true }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Rounded.PictureAsPdf, null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(editTargetDoc?.title ?: "Select PDF to Edit Pages")
                            }

                            pageRows.forEachIndexed { idx, row ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        Checkbox(
                                            checked = row.keep,
                                            onCheckedChange = { checked ->
                                                pageRows[idx] = row.copy(keep = checked)
                                            }
                                        )
                                        Text(
                                            "Page ${row.sourcePage1Based}" +
                                                if (row.rotateDeg != 0) " (${row.rotateDeg}°)" else ""
                                        )
                                    }
                                    Row {
                                        IconButton(onClick = {
                                            pageRows[idx] = row.copy(rotateDeg = (row.rotateDeg + 90) % 360)
                                        }) { Icon(Icons.AutoMirrored.Rounded.RotateRight, "Rotate") }
                                        if (idx > 0) {
                                            IconButton(onClick = {
                                                val item = pageRows.removeAt(idx)
                                                pageRows.add(idx - 1, item)
                                            }) { Icon(Icons.Rounded.ArrowUpward, "Move Up") }
                                        }
                                        if (idx < pageRows.lastIndex) {
                                            IconButton(onClick = {
                                                val item = pageRows.removeAt(idx)
                                                pageRows.add(idx + 1, item)
                                            }) { Icon(Icons.Rounded.ArrowDownward, "Move Down") }
                                        }
                                    }
                                }
                            }

                            DocverseGradientButton(
                                onClick = {
                                    val doc = editTargetDoc ?: return@DocverseGradientButton
                                    val kept = pageRows.filter { it.keep }
                                    if (kept.isEmpty()) return@DocverseGradientButton
                                    scope.launch {
                                        isBusy = true
                                        vaultRepo.decryptForViewing(doc).onSuccess { plain ->
                                            val out = File(studioTmp, "edited_${UUID.randomUUID()}.pdf")
                                            val ops = kept.map { PageEditInstruction(it.sourcePage1Based - 1, it.rotateDeg) }
                                            studioEngine.editPagesLossless(plain, out, ops).onSuccess { res ->
                                                vaultRepo.importLocalFile(res, "${doc.title}_edited.pdf", doc.folderId)
                                                    .onSuccess { snackbarHostState.showSnackbar("Saved ${doc.title}_edited.pdf!") }
                                                    .onFailure { snackbarHostState.showSnackbar("Save failed: ${it.message}") }
                                                res.delete()
                                            }.onFailure { snackbarHostState.showSnackbar("Edit error: ${it.message}") }
                                            plain.delete()
                                        }
                                        isBusy = false
                                    }
                                },
                                enabled = pageRows.any { it.keep } && !isBusy,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Save Edited PDF Copy to Vault") }
                        }
                    }
                }

                EditorTab.SIGN_WATERMARK -> {
                    DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = { showMarkupPicker = true }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Rounded.PictureAsPdf, null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(markupDoc?.title ?: "Select PDF to Sign / Watermark")
                            }

                            OutlinedButton(onClick = { showSignaturePad = !showSignaturePad }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Rounded.Draw, null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(if (showSignaturePad) "Hide Signature Pad" else "Draw New Signature")
                            }

                            if (showSignaturePad) {
                                SignaturePadBox(
                                    onSaveSignature = { bmp ->
                                        val saved = scannerProcessor.saveSignatureBitmap(bmp)
                                        savedSignatures = scannerProcessor.listSavedSignatures()
                                        selectedSignatureFile = saved
                                        showSignaturePad = false
                                        scope.launch { snackbarHostState.showSnackbar("Saved reusable signature!") }
                                    }
                                )
                            }

                            if (savedSignatures.isNotEmpty()) {
                                Text("Saved Signatures (${savedSignatures.size})", fontWeight = FontWeight.SemiBold)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilterChip(
                                        selected = selectedSignatureFile == null,
                                        onClick = { selectedSignatureFile = null },
                                        label = { Text("No Signature") }
                                    )
                                    savedSignatures.forEachIndexed { idx, sig ->
                                        FilterChip(
                                            selected = selectedSignatureFile?.absolutePath == sig.absolutePath,
                                            onClick = { selectedSignatureFile = sig },
                                            label = { Text("Signature #${idx + 1}") }
                                        )
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = targetPageNum,
                                onValueChange = { targetPageNum = it.filter { c -> c.isDigit() } },
                                label = { Text("Target Page for Signature & Note") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            OutlinedTextField(
                                value = noteText,
                                onValueChange = { noteText = it },
                                label = { Text("Header Note / Stamp Text (optional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            OutlinedTextField(
                                value = watermarkText,
                                onValueChange = { watermarkText = it },
                                label = { Text("Diagonal Watermark on All Pages (e.g. CONFIDENTIAL)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            Text("Form Fill & Quick Stamps", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            OutlinedTextField(
                                value = formFillText,
                                onValueChange = { formFillText = it },
                                label = { Text("Form Field Answer / Name / Approved Stamp (optional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = includeCheckmark,
                                    onClick = { includeCheckmark = !includeCheckmark },
                                    label = { Text("Checkmark [YES]") }
                                )
                                FilterChip(
                                    selected = includeDateStamp,
                                    onClick = { includeDateStamp = !includeDateStamp },
                                    label = { Text("Today's Date") }
                                )
                                FilterChip(
                                    selected = stampYFraction < 0.4f,
                                    onClick = { stampYFraction = 0.22f },
                                    label = { Text("Top") }
                                )
                                FilterChip(
                                    selected = stampYFraction in 0.4f..0.7f,
                                    onClick = { stampYFraction = 0.52f },
                                    label = { Text("Middle") }
                                )
                                FilterChip(
                                    selected = stampYFraction > 0.7f,
                                    onClick = { stampYFraction = 0.80f },
                                    label = { Text("Bottom") }
                                )
                            }

                            DocverseGradientButton(
                                onClick = {
                                    val doc = markupDoc ?: return@DocverseGradientButton
                                    scope.launch {
                                        isBusy = true
                                        vaultRepo.decryptForViewing(doc).onSuccess { plain ->
                                            var working = plain
                                            val tempIntermediates = mutableListOf<File>()
                                            val pNum = targetPageNum.toIntOrNull() ?: 1

                                            if (selectedSignatureFile != null || noteText.isNotBlank()) {
                                                val signed = File(studioTmp, "signed_${UUID.randomUUID()}.pdf")
                                                studioEngine.applySignatureAndMarkup(
                                                    working,
                                                    signed,
                                                    pNum,
                                                    selectedSignatureFile,
                                                    noteText.ifBlank { null }
                                                ).onSuccess {
                                                    working = it
                                                    tempIntermediates.add(it)
                                                }
                                            }

                                            if (formFillText.isNotBlank() || includeCheckmark || includeDateStamp) {
                                                val formOut = File(studioTmp, "form_${UUID.randomUUID()}.pdf")
                                                studioEngine.addFormStampToPdf(
                                                    inputPdf = working,
                                                    outputPdf = formOut,
                                                    pageIndex1Based = pNum,
                                                    fieldText = formFillText,
                                                    includeCheckmark = includeCheckmark,
                                                    includeDate = includeDateStamp,
                                                    yPositionFraction = stampYFraction
                                                ).onSuccess {
                                                    working = it
                                                    tempIntermediates.add(it)
                                                }
                                            }

                                            if (watermarkText.isNotBlank()) {
                                                val wmOut = File(studioTmp, "wm_${UUID.randomUUID()}.pdf")
                                                studioEngine.applyWatermark(working, wmOut, watermarkText).onSuccess {
                                                    working = it
                                                    tempIntermediates.add(it)
                                                }
                                            }

                                            if (working !== plain) {
                                                vaultRepo.importLocalFile(working, "${doc.title}_signed.pdf", doc.folderId)
                                                    .onSuccess { snackbarHostState.showSnackbar("Saved ${doc.title}_signed.pdf to Vault!") }
                                                    .onFailure { snackbarHostState.showSnackbar("Save error: ${it.message}") }
                                            } else {
                                                snackbarHostState.showSnackbar("Add a signature, note, form stamp, or watermark first.")
                                            }

                                            tempIntermediates.forEach { it.delete() }
                                            plain.delete()
                                        }
                                        isBusy = false
                                    }
                                },
                                enabled = markupDoc != null && !isBusy &&
                                    (selectedSignatureFile != null || noteText.isNotBlank() || watermarkText.isNotBlank() ||
                                        formFillText.isNotBlank() || includeCheckmark || includeDateStamp),
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Apply & Save Signed PDF Copy") }
                        }
                    }
                }

                EditorTab.INSERT -> {
                    DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = { insertPickerTarget = 1 }, modifier = Modifier.fillMaxWidth()) {
                                Text(baseInsertDoc?.title?.let { "Base: $it" } ?: "Choose Base PDF")
                            }
                            OutlinedButton(onClick = { insertPickerTarget = 2 }, modifier = Modifier.fillMaxWidth()) {
                                Text(extraInsertDoc?.title?.let { "Insert: $it" } ?: "Choose PDF to Insert")
                            }
                            OutlinedTextField(
                                value = insertAfterPage,
                                onValueChange = { insertAfterPage = it.filter { c -> c.isDigit() } },
                                label = { Text("Insert After Page (0 = Beginning)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            DocverseGradientButton(
                                onClick = {
                                    val b = baseInsertDoc ?: return@DocverseGradientButton
                                    val e = extraInsertDoc ?: return@DocverseGradientButton
                                    scope.launch {
                                        isBusy = true
                                        val f1 = vaultRepo.decryptForViewing(b).getOrNull()
                                        val f2 = vaultRepo.decryptForViewing(e).getOrNull()
                                        if (f1 != null && f2 != null) {
                                            val f2Copy = File(studioTmp, "ins_${UUID.randomUUID()}.pdf")
                                            f2.copyTo(f2Copy, overwrite = true)
                                            val out = File(studioTmp, "inserted_${UUID.randomUUID()}.pdf")
                                            studioEngine.insertPagesFromPdf(f1, f2Copy, insertAfterPage.toIntOrNull() ?: 0, out)
                                                .onSuccess { res ->
                                                    vaultRepo.importLocalFile(res, "${b.title}_combined.pdf", b.folderId)
                                                        .onSuccess { snackbarHostState.showSnackbar("Saved combined PDF to Vault!") }
                                                    res.delete()
                                                }
                                                .onFailure { snackbarHostState.showSnackbar("Insert error: ${it.message}") }
                                            f2Copy.delete()
                                        }
                                        f1?.delete(); f2?.delete()
                                        isBusy = false
                                    }
                                },
                                enabled = baseInsertDoc != null && extraInsertDoc != null && !isBusy,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Insert Pages & Save Copy") }
                        }
                    }
                }
            }
        }
    }

    if (showMergePicker) {
        VaultPdfPickerSheet(unlockedPdfs, onDismiss = { showMergePicker = false }) {
            mergeDocs.add(it)
            showMergePicker = false
        }
    }
    if (showEditDocPicker) {
        VaultPdfPickerSheet(unlockedPdfs, onDismiss = { showEditDocPicker = false }) {
            editTargetDoc = it
            showEditDocPicker = false
        }
    }
    if (showMarkupPicker) {
        VaultPdfPickerSheet(unlockedPdfs, onDismiss = { showMarkupPicker = false }) {
            markupDoc = it
            showMarkupPicker = false
        }
    }
    if (insertPickerTarget != 0) {
        VaultPdfPickerSheet(unlockedPdfs, onDismiss = { insertPickerTarget = 0 }) {
            if (insertPickerTarget == 1) baseInsertDoc = it else extraInsertDoc = it
            insertPickerTarget = 0
        }
    }
}

@Composable
private fun SignaturePadBox(onSaveSignature: (Bitmap) -> Unit) {
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var currentStroke by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var canvasSize by remember { mutableStateOf(IntSize(600, 260)) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White)
                .border(1.dp, DocverseColors.ElectricBlue, RoundedCornerShape(14.dp))
                .onSizeChanged { canvasSize = it }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { offset -> currentStroke = listOf(offset) },
                        onDrag = { change, _ ->
                            change.consume()
                            currentStroke = currentStroke + change.position
                        },
                        onDragEnd = {
                            if (currentStroke.isNotEmpty()) strokes.add(currentStroke)
                            currentStroke = emptyList()
                        }
                    )
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val all = strokes + if (currentStroke.isNotEmpty()) listOf(currentStroke) else emptyList()
                all.forEach { pts ->
                    if (pts.size > 1) {
                        val path = Path().apply {
                            moveTo(pts.first().x, pts.first().y)
                            for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
                        }
                        drawPath(
                            path = path,
                            color = Color(0xFF0F172A),
                            style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                }
            }
            if (strokes.isEmpty() && currentStroke.isEmpty()) {
                Text(
                    "Sign inside this box",
                    color = Color.Gray,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { strokes.clear(); currentStroke = emptyList() },
                modifier = Modifier.weight(1f)
            ) { Text("Clear") }

            DocverseGradientButton(
                onClick = {
                    val w = canvasSize.width.coerceAtLeast(300)
                    val h = canvasSize.height.coerceAtLeast(150)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val canvas = AndroidCanvas(bmp)
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.rgb(15, 23, 42)
                        style = Paint.Style.STROKE
                        strokeWidth = 7f
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                    }
                    strokes.forEach { pts ->
                        if (pts.size > 1) {
                            val p = AndroidPath().apply {
                                moveTo(pts.first().x, pts.first().y)
                                for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
                            }
                            canvas.drawPath(p, paint)
                        }
                    }
                    onSaveSignature(bmp)
                },
                enabled = strokes.isNotEmpty(),
                modifier = Modifier.weight(1f)
            ) { Text("Save Signature") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioProtectionScreen(
    studioEngine: PdfStudioEngine,
    vaultRepo: VaultRepository,
    vaultState: VaultUiState,
    onBack: () -> Unit
) {
    var selectedDoc by remember { mutableStateOf<VaultDocument?>(null) }
    var showPicker by remember { mutableStateOf(false) }
    var lockMode by remember { mutableStateOf(true) }
    var password by remember { mutableStateOf("") }
    var isBusy by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val studioTmp = remember { File(context.cacheDir, "studio_tmp").apply { mkdirs() } }

    val pdfs = remember(vaultState.documents, lockMode) {
        vaultState.documents.filter {
            !it.isTrashed && it.fileExtension == "pdf" &&
                (if (lockMode) !it.isPdfPasswordLocked else it.isPdfPasswordLocked)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("PDF Protection", fontWeight = FontWeight.Bold) },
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = lockMode,
                    onClick = { lockMode = true; selectedDoc = null },
                    label = { Text("Add PDF Password") }
                )
                FilterChip(
                    selected = !lockMode,
                    onClick = { lockMode = false; selectedDoc = null },
                    label = { Text("Unlock PDF") }
                )
            }

            if (isBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

            DocverseGlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = true) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { showPicker = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(if (lockMode) Icons.Rounded.Lock else Icons.Rounded.LockOpen, null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(selectedDoc?.title ?: "Select PDF from Vault")
                    }

                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text(if (lockMode) "Set PDF Password (min 4 chars)" else "Enter Current PDF Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        text = if (lockMode) {
                            "Uses standard 128-bit PDF encryption before exporting or sharing."
                        } else {
                            "Requires the valid PDF password to remove document encryption."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    DocverseGradientButton(
                        onClick = {
                            val doc = selectedDoc ?: return@DocverseGradientButton
                            scope.launch {
                                isBusy = true
                                vaultRepo.decryptForViewing(doc).onSuccess { plain ->
                                    val out = File(studioTmp, "prot_${UUID.randomUUID()}.pdf")
                                    val res = if (lockMode) {
                                        studioEngine.protectPdfWithPassword(plain, out, password)
                                    } else {
                                        studioEngine.unlockPdfPassword(plain, out, password)
                                    }
                                    res.onSuccess { processed ->
                                        val suffix = if (lockMode) "_locked.pdf" else "_unlocked.pdf"
                                        vaultRepo.importLocalFile(
                                            file = processed,
                                            displayFilename = "${doc.title}$suffix",
                                            targetFolderId = doc.folderId,
                                            isPdfPasswordLocked = lockMode
                                        ).onSuccess {
                                            snackbarHostState.showSnackbar("Saved ${doc.title}$suffix to Vault!")
                                            password = ""
                                        }
                                        processed.delete()
                                    }.onFailure { snackbarHostState.showSnackbar("Failed: ${it.message}") }
                                    plain.delete()
                                }
                                isBusy = false
                            }
                        },
                        enabled = selectedDoc != null && password.isNotEmpty() && !isBusy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (lockMode) "Encrypt & Save Protected PDF" else "Unlock & Save PDF Copy")
                    }
                }
            }
        }
    }

    if (showPicker) {
        VaultPdfPickerSheet(pdfs, onDismiss = { showPicker = false }) {
            selectedDoc = it
            showPicker = false
        }
    }
}
