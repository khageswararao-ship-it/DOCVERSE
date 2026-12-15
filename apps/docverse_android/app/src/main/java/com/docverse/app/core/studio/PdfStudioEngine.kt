package com.docverse.app.core.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min

enum class StudioPageSize(val label: String, val widthPt: Int, val heightPt: Int) {
    A4("A4", 595, 842),
    LETTER("Letter", 612, 792),
    FIT_IMAGE("Fit to Image", 0, 0)
}

enum class StudioMargin(val label: String, val pt: Int) {
    NONE("None", 0),
    SMALL("Small", 18),
    NORMAL("Normal", 36)
}

enum class CompressionLevel(val label: String, val jpegQuality: Int, val dpiScale: Float) {
    LOW("Low (Best Quality)", 85, 1.5f),
    MEDIUM("Medium (Balanced)", 65, 1.15f),
    HIGH("High (Smallest Size)", 42, 0.85f)
}

enum class StudioTemplateKind(val label: String) {
    BLANK("Blank Page"),
    LINED("Ruled Lined"),
    GRID("Graph Grid"),
    CHECKLIST("To-Do Checklist")
}

data class PageEditInstruction(
    val sourcePageIndex0: Int,
    val rotateDegrees: Int = 0
)

/**
 * Pure offline PDF productivity engine using native Android PdfDocument/PdfRenderer
 * + Apache-2.0 PDFBox-Android (zero commercial/AGPL restrictions).
 */
class PdfStudioEngine(context: Context) {

    private val appContext = context.applicationContext

    init {
        PDFBoxResourceLoader.init(appContext)
    }

    /**
     * Converts ordered image files into a single PDF document.
     */
    suspend fun imagesToPdf(
        imageFiles: List<File>,
        outputPdf: File,
        pageSize: StudioPageSize = StudioPageSize.A4,
        landscape: Boolean = false,
        margin: StudioMargin = StudioMargin.SMALL,
        jpegQuality: Int = 90
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(imageFiles.isNotEmpty()) { "Select at least one image" }
            outputPdf.parentFile?.mkdirs()

            val pdf = PdfDocument()
            try {
                imageFiles.forEachIndexed { idx, imgFile ->
                    val decoded = decodeSampledBitmap(imgFile, 1920)
                        ?: throw IllegalArgumentException("Could not decode image ${imgFile.name}")
                    try {
                        val compressed = recompressBitmapForPdf(decoded, jpegQuality)
                        val pageW: Int
                        val pageH: Int
                        if (pageSize == StudioPageSize.FIT_IMAGE) {
                            pageW = compressed.width.coerceAtLeast(100)
                            pageH = compressed.height.coerceAtLeast(100)
                        } else {
                            pageW = if (landscape) pageSize.heightPt else pageSize.widthPt
                            pageH = if (landscape) pageSize.widthPt else pageSize.heightPt
                        }

                        val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, idx + 1).create()
                        val page = pdf.startPage(pageInfo)
                        val canvas = page.canvas
                        canvas.drawColor(Color.WHITE)

                        val pad = if (pageSize == StudioPageSize.FIT_IMAGE) 0 else margin.pt
                        val availW = (pageW - pad * 2).coerceAtLeast(10)
                        val availH = (pageH - pad * 2).coerceAtLeast(10)
                        val scale = min(availW.toFloat() / compressed.width, availH.toFloat() / compressed.height)
                        val drawW = (compressed.width * scale).toInt()
                        val drawH = (compressed.height * scale).toInt()
                        val left = (pageW - drawW) / 2
                        val top = (pageH - drawH) / 2

                        canvas.drawBitmap(
                            compressed,
                            null,
                            Rect(left, top, left + drawW, top + drawH),
                            Paint(Paint.FILTER_BITMAP_FLAG)
                        )
                        pdf.finishPage(page)
                        if (compressed !== decoded) compressed.recycle()
                    } finally {
                        decoded.recycle()
                    }
                }
                FileOutputStream(outputPdf).use { pdf.writeTo(it) }
                outputPdf
            } finally {
                pdf.close()
            }
        }
    }

    /**
     * Converts title + multi-paragraph text/notes into a cleanly paginated PDF.
     */
    suspend fun textToPdf(
        title: String,
        bodyText: String,
        outputPdf: File,
        pageSize: StudioPageSize = StudioPageSize.A4,
        fontSizePt: Float = 12f
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(bodyText.isNotBlank()) { "Enter some text to convert to PDF" }
            outputPdf.parentFile?.mkdirs()

            val effectiveSize = if (pageSize == StudioPageSize.FIT_IMAGE) StudioPageSize.A4 else pageSize
            val pageW = effectiveSize.widthPt
            val pageH = effectiveSize.heightPt
            val marginPt = 42

            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = fontSizePt + 6f
                isFakeBoldText = true
            }
            val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.DKGRAY
                textSize = fontSizePt
            }

            val fullText = if (title.isNotBlank()) "${title.trim()}\n\n${bodyText.trim()}" else bodyText.trim()
            val contentWidth = pageW - marginPt * 2
            val layout = StaticLayout.Builder
                .obtain(fullText, 0, fullText.length, bodyPaint, contentWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(4f, 1.15f)
                .build()

            val pdf = PdfDocument()
            try {
                val maxContentHeight = pageH - marginPt * 2
                var lineIndex = 0
                var pageNumber = 1
                while (lineIndex < layout.lineCount) {
                    val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNumber).create())
                    val canvas = page.canvas
                    canvas.drawColor(Color.WHITE)

                    var y = marginPt.toFloat()
                    if (pageNumber == 1 && title.isNotBlank()) {
                        canvas.drawText(title.trim(), marginPt.toFloat(), y + titlePaint.textSize, titlePaint)
                    }

                    val pageStartTop = layout.getLineTop(lineIndex)
                    while (lineIndex < layout.lineCount) {
                        val lineBottom = layout.getLineBottom(lineIndex)
                        if (lineBottom - pageStartTop > maxContentHeight && lineIndex > 0) {
                            break
                        }
                        val lineText = fullText.substring(layout.getLineStart(lineIndex), layout.getLineEnd(lineIndex))
                        val baseline = marginPt + (layout.getLineBaseline(lineIndex) - pageStartTop)
                        val paint = if (pageNumber == 1 && title.isNotBlank() && lineIndex == 0) titlePaint else bodyPaint
                        if (!(pageNumber == 1 && title.isNotBlank() && lineIndex == 0)) {
                            canvas.drawText(lineText.trimEnd('\n'), marginPt.toFloat(), baseline.toFloat(), paint)
                        }
                        lineIndex++
                    }
                    pdf.finishPage(page)
                    pageNumber++
                }
                FileOutputStream(outputPdf).use { pdf.writeTo(it) }
                outputPdf
            } finally {
                pdf.close()
            }
        }
    }

    /**
     * Exports selected pages (or all pages) from a PDF as PNG or JPG images.
     */
    suspend fun pdfToImages(
        pdfFile: File,
        outputDir: File,
        asPng: Boolean,
        jpegQuality: Int = 90,
        pageNumbers1Based: List<Int>? = null
    ): Result<List<File>> = withContext(Dispatchers.IO) {
        runCatching {
            outputDir.mkdirs()
            val generated = mutableListOf<File>()
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val indices = (pageNumbers1Based ?: (1..renderer.pageCount).toList())
                        .map { it - 1 }
                        .filter { it in 0 until renderer.pageCount }
                        .distinct()
                    require(indices.isNotEmpty()) { "No valid pages selected" }

                    val ext = if (asPng) "png" else "jpg"
                    val format = if (asPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG

                    indices.forEach { idx ->
                        renderer.openPage(idx).use { page ->
                            val scale = 2.0f
                            val w = (page.width * scale).toInt().coerceAtLeast(300)
                            val h = (page.height * scale).toInt().coerceAtLeast(300)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            try {
                                Canvas(bmp).drawColor(Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val outFile = File(outputDir, "page_${idx + 1}.$ext")
                                FileOutputStream(outFile).use { out ->
                                    bmp.compress(format, jpegQuality.coerceIn(30, 100), out)
                                }
                                generated.add(outFile)
                            } finally {
                                bmp.recycle()
                            }
                        }
                    }
                }
            }
            generated
        }
    }

    /**
     * Compresses a PDF by rendering pages cleanly at controlled scale & JPEG quality.
     */
    suspend fun compressPdf(
        inputPdf: File,
        outputPdf: File,
        jpegQuality: Int,
        dpiScale: Float
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            outputPdf.parentFile?.mkdirs()
            val outDoc = PdfDocument()
            try {
                ParcelFileDescriptor.open(inputPdf, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        require(renderer.pageCount > 0) { "PDF has no pages" }
                        for (i in 0 until renderer.pageCount) {
                            renderer.openPage(i).use { page ->
                                val renderW = (page.width * dpiScale).toInt().coerceIn(360, 1800)
                                val renderH = (page.height * dpiScale).toInt().coerceIn(360, 2600)
                                val bmp = Bitmap.createBitmap(renderW, renderH, Bitmap.Config.ARGB_8888)
                                try {
                                    Canvas(bmp).drawColor(Color.WHITE)
                                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    val compressedBmp = recompressBitmapForPdf(bmp, jpegQuality)
                                    val pageInfo = PdfDocument.PageInfo.Builder(page.width, page.height, i + 1).create()
                                    val outPage = outDoc.startPage(pageInfo)
                                    outPage.canvas.drawBitmap(
                                        compressedBmp,
                                        null,
                                        Rect(0, 0, page.width, page.height),
                                        Paint(Paint.FILTER_BITMAP_FLAG)
                                    )
                                    outDoc.finishPage(outPage)
                                    if (compressedBmp !== bmp) compressedBmp.recycle()
                                } finally {
                                    bmp.recycle()
                                }
                            }
                        }
                    }
                }
                FileOutputStream(outputPdf).use { outDoc.writeTo(it) }
                outputPdf
            } finally {
                outDoc.close()
            }
        }
    }

    /**
     * Lossless merge of multiple PDFs in user-selected order.
     */
    suspend fun mergePdfs(inputPdfs: List<File>, outputPdf: File): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(inputPdfs.size >= 2) { "Select at least 2 PDFs to merge" }
                outputPdf.parentFile?.mkdirs()
                val merger = PDFMergerUtility()
                inputPdfs.forEach { merger.addSource(it) }
                merger.destinationFileName = outputPdf.absolutePath
                merger.mergeDocuments(MemoryUsageSetting.setupTempFileOnly())
                outputPdf
            }
        }

    /**
     * Lossless page edit: Extract, Split, Reorder, Delete, and Rotate pages.
     */
    suspend fun editPagesLossless(
        inputPdf: File,
        outputPdf: File,
        instructions: List<PageEditInstruction>
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(instructions.isNotEmpty()) { "Select at least 1 page to keep" }
            outputPdf.parentFile?.mkdirs()
            PDDocument.load(inputPdf).use { sourceDoc ->
                PDDocument().use { outDoc ->
                    instructions.forEach { op ->
                        require(op.sourcePageIndex0 in 0 until sourceDoc.numberOfPages) {
                            "Invalid page index ${op.sourcePageIndex0 + 1}"
                        }
                        val imported = outDoc.importPage(sourceDoc.getPage(op.sourcePageIndex0))
                        if (op.rotateDegrees != 0) {
                            imported.rotation = (imported.rotation + op.rotateDegrees) % 360
                        }
                    }
                    outDoc.save(outputPdf)
                }
            }
            outputPdf
        }
    }

    /**
     * Inserts all pages of [insertPdf] into [basePdf] right after [afterPage1Based] (0 = start).
     */
    suspend fun insertPagesFromPdf(
        basePdf: File,
        insertPdf: File,
        afterPage1Based: Int,
        outputPdf: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            outputPdf.parentFile?.mkdirs()
            PDDocument.load(basePdf).use { baseDoc ->
                PDDocument.load(insertPdf).use { extraDoc ->
                    PDDocument().use { outDoc ->
                        val insertAt = afterPage1Based.coerceIn(0, baseDoc.numberOfPages)
                        for (i in 0 until insertAt) {
                            outDoc.importPage(baseDoc.getPage(i))
                        }
                        for (j in 0 until extraDoc.numberOfPages) {
                            outDoc.importPage(extraDoc.getPage(j))
                        }
                        for (i in insertAt until baseDoc.numberOfPages) {
                            outDoc.importPage(baseDoc.getPage(i))
                        }
                        outDoc.save(outputPdf)
                    }
                }
            }
            outputPdf
        }
    }

    /**
     * Applies a translucent diagonal text watermark across all pages of a PDF.
     */
    suspend fun applyWatermark(
        inputPdf: File,
        outputPdf: File,
        watermarkText: String,
        opacity: Float = 0.25f,
        fontSize: Float = 44f
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(watermarkText.isNotBlank()) { "Enter watermark text" }
            outputPdf.parentFile?.mkdirs()
            PDDocument.load(inputPdf).use { doc ->
                val gs = PDExtendedGraphicsState().apply {
                    nonStrokingAlphaConstant = opacity.coerceIn(0.08f, 0.85f)
                }
                for (i in 0 until doc.numberOfPages) {
                    val page = doc.getPage(i)
                    val box = page.mediaBox
                    val cx = box.width / 2f
                    val cy = box.height / 2f
                    PDPageContentStream(
                        doc,
                        page,
                        PDPageContentStream.AppendMode.APPEND,
                        true,
                        true
                    ).use { cs ->
                        cs.setGraphicsStateParameters(gs)
                        cs.setNonStrokingColor(90, 110, 160)
                        cs.beginText()
                        cs.setFont(PDType1Font.HELVETICA_BOLD, fontSize)
                        val m = Matrix.getRotateInstance(Math.toRadians(38.0), cx - fontSize * 2f, cy - fontSize)
                        cs.setTextMatrix(m)
                        cs.showText(watermarkText.trim())
                        cs.endText()
                    }
                }
                doc.save(outputPdf)
            }
            outputPdf
        }
    }

    /**
     * Stamps a reusable PNG signature image and/or text note onto a specific page (1-based).
     */
    suspend fun applySignatureAndMarkup(
        inputPdf: File,
        outputPdf: File,
        pageNumber1Based: Int,
        signaturePngFile: File?,
        noteText: String?,
        xRatio: Float = 0.62f,
        yRatioFromBottom: Float = 0.14f
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(signaturePngFile != null || !noteText.isNullOrBlank()) {
                "Draw/select a signature or enter markup text"
            }
            outputPdf.parentFile?.mkdirs()
            PDDocument.load(inputPdf).use { doc ->
                val idx = (pageNumber1Based - 1).coerceIn(0, doc.numberOfPages - 1)
                val page = doc.getPage(idx)
                val box = page.mediaBox

                PDPageContentStream(
                    doc,
                    page,
                    PDPageContentStream.AppendMode.APPEND,
                    true,
                    true
                ).use { cs ->
                    if (signaturePngFile != null && signaturePngFile.exists()) {
                        val pdImg = PDImageXObject.createFromFile(signaturePngFile.absolutePath, doc)
                        val sigW = box.width * 0.28f
                        val aspect = pdImg.height.toFloat() / pdImg.width.toFloat().coerceAtLeast(1f)
                        val sigH = sigW * aspect
                        val drawX = (box.width * xRatio).coerceIn(16f, (box.width - sigW - 16f).coerceAtLeast(16f))
                        val drawY = (box.height * yRatioFromBottom).coerceIn(16f, (box.height - sigH - 16f).coerceAtLeast(16f))
                        cs.drawImage(pdImg, drawX, drawY, sigW, sigH)
                    }

                    if (!noteText.isNullOrBlank()) {
                        cs.setNonStrokingColor(20, 45, 110)
                        cs.beginText()
                        cs.setFont(PDType1Font.HELVETICA_BOLD, 12f)
                        cs.newLineAtOffset(36f, box.height - 44f)
                        cs.showText(noteText.trim().take(120))
                        cs.endText()
                    }
                }
                doc.save(outputPdf)
            }
            outputPdf
        }
    }

    /**
     * Encrypts a PDF with a user password (and owner permissions).
     */
    suspend fun protectPdfWithPassword(
        inputPdf: File,
        outputPdf: File,
        password: String
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(password.length >= 4) { "PDF password must be at least 4 characters" }
            outputPdf.parentFile?.mkdirs()
            PDDocument.load(inputPdf).use { doc ->
                val ap = AccessPermission()
                val spp = StandardProtectionPolicy(password, password, ap).apply {
                    encryptionKeyLength = 128
                    permissions = ap
                }
                doc.protect(spp)
                doc.save(outputPdf)
            }
            outputPdf
        }
    }

    /**
     * Removes PDF password protection when the valid password is supplied.
     */
    suspend fun unlockPdfPassword(
        inputPdf: File,
        outputPdf: File,
        currentPassword: String
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(currentPassword.isNotEmpty()) { "Enter current PDF password" }
            outputPdf.parentFile?.mkdirs()
            PDDocument.load(inputPdf, currentPassword).use { doc ->
                doc.isAllSecurityToBeRemoved = true
                doc.save(outputPdf)
            }
            outputPdf
        }
    }

    private fun recompressBitmapForPdf(src: Bitmap, quality: Int): Bitmap {
        val baos = java.io.ByteArrayOutputStream()
        src.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(25, 95), baos)
        val bytes = baos.toByteArray()
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: src
    }

    private fun decodeSampledBitmap(file: File, maxDim: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        var sample = 1
        while (opts.outWidth / sample > maxDim || opts.outHeight / sample > maxDim) {
            sample *= 2
        }
        val loadOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.absolutePath, loadOpts)
    }

    /** Generates clean blank, ruled lined, graph grid, or checklist PDFs ready for notes or printing. */
    suspend fun createTemplatePdf(
        kind: StudioTemplateKind,
        title: String,
        pageCount: Int,
        pageSize: StudioPageSize = StudioPageSize.A4,
        outputPdf: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val width = if (pageSize == StudioPageSize.FIT_IMAGE) 595 else pageSize.widthPt
            val height = if (pageSize == StudioPageSize.FIT_IMAGE) 842 else pageSize.heightPt
            val safePages = pageCount.coerceIn(1, 20)

            val doc = PdfDocument()
            try {
                val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(208, 216, 228)
                    strokeWidth = 0.8f
                    style = Paint.Style.STROKE
                }
                val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(79, 134, 247)
                    strokeWidth = 1.2f
                    style = Paint.Style.STROKE
                }
                val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(24, 34, 56)
                    textSize = 15f
                    isFakeBoldText = true
                }

                for (p in 1..safePages) {
                    val pageInfo = PdfDocument.PageInfo.Builder(width, height, p).create()
                    val page = doc.startPage(pageInfo)
                    val canvas = page.canvas
                    canvas.drawColor(Color.WHITE)

                    var topOffset = 44f
                    if (title.isNotBlank() && p == 1) {
                        canvas.drawText(title.trim(), 42f, 44f, titlePaint)
                        canvas.drawLine(42f, 52f, width - 42f, 52f, accentPaint)
                        topOffset = 74f
                    }

                    when (kind) {
                        StudioTemplateKind.BLANK -> Unit
                        StudioTemplateKind.LINED -> {
                            var y = topOffset
                            while (y < height - 42f) {
                                canvas.drawLine(42f, y, width - 42f, y, linePaint)
                                y += 24f
                            }
                            canvas.drawLine(76f, topOffset - 12f, 76f, height - 42f, accentPaint)
                        }
                        StudioTemplateKind.GRID -> {
                            val step = 20f
                            var x = 40f
                            while (x <= width - 40f) {
                                canvas.drawLine(x, topOffset, x, height - 40f, linePaint)
                                x += step
                            }
                            var y = topOffset
                            while (y <= height - 40f) {
                                canvas.drawLine(40f, y, width - 40f, y, linePaint)
                                y += step
                            }
                        }
                        StudioTemplateKind.CHECKLIST -> {
                            var y = topOffset + 12f
                            while (y < height - 42f) {
                                canvas.drawRect(44f, y - 11f, 58f, y + 3f, accentPaint)
                                canvas.drawLine(70f, y + 3f, width - 42f, y + 3f, linePaint)
                                y += 28f
                            }
                        }
                    }
                    doc.finishPage(page)
                }

                outputPdf.parentFile?.mkdirs()
                FileOutputStream(outputPdf).use { doc.writeTo(it) }
                outputPdf
            } finally {
                doc.close()
            }
        }
    }

    /** Places a form-fill text field, optional verified checkmark stamp, and/or today's date stamp onto a page. */
    suspend fun addFormStampToPdf(
        inputPdf: File,
        outputPdf: File,
        pageIndex1Based: Int,
        fieldText: String,
        includeCheckmark: Boolean,
        includeDate: Boolean,
        yPositionFraction: Float = 0.28f
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val stampParts = mutableListOf<String>()
            if (includeCheckmark) stampParts.add("[YES]")
            if (fieldText.isNotBlank()) stampParts.add(fieldText.trim())
            if (includeDate) {
                val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                stampParts.add("Date: $dateStr")
            }
            require(stampParts.isNotEmpty()) { "Enter form text or select a checkmark/date stamp." }
            val fullText = stampParts.joinToString("   ")

            outputPdf.parentFile?.mkdirs()
            PDDocument.load(inputPdf).use { doc ->
                val targetIndex = (pageIndex1Based - 1).coerceIn(0, (doc.numberOfPages - 1).coerceAtLeast(0))
                val page = doc.getPage(targetIndex)
                val mb = page.mediaBox
                val x = mb.lowerLeftX + 42f
                val y = mb.upperRightY - (mb.height * yPositionFraction.coerceIn(0.08f, 0.90f))

                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                    cs.setNonStrokingColor(20, 62, 140)
                    cs.beginText()
                    cs.setFont(PDType1Font.HELVETICA_BOLD, 11.5f)
                    cs.newLineAtOffset(x, y)
                    cs.showText(sanitizePdfAscii(fullText))
                    cs.endText()
                }
                doc.save(outputPdf)
            }
            outputPdf
        }
    }

    private fun sanitizePdfAscii(raw: String): String {
        val replaced = raw.replace("✓", "YES")
        return buildString(replaced.length) {
            for (ch in replaced) {
                append(if (ch.code in 32..126) ch else ' ')
            }
        }
    }
}
