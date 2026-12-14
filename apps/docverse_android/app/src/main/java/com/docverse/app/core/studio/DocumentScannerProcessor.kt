package com.docverse.app.core.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume

enum class ScanFilter(val label: String) {
    ORIGINAL("Original"),
    CRISP_ENHANCE("Document Enhance"),
    GRAYSCALE("Grayscale"),
    BW_HIGH_CONTRAST("B&W Scan")
}

data class CropBounds(
    val leftRatio: Float = 0f,
    val topRatio: Float = 0f,
    val rightRatio: Float = 1f,
    val bottomRatio: Float = 1f
)

class DocumentScannerProcessor(context: Context) {

    private val appContext = context.applicationContext
    private val signaturesDir = File(appContext.filesDir, "signatures").apply { mkdirs() }

    /**
     * Loads a scanned/captured image, applies EXIF orientation, rotation, crop, and filter,
     * and writes a processed JPEG ready to display or assemble into a PDF.
     */
    suspend fun processScanPage(
        sourceFile: File,
        destFile: File,
        filter: ScanFilter,
        extraRotateDegrees: Int = 0,
        crop: CropBounds = CropBounds()
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            destFile.parentFile?.mkdirs()
            val raw = decodeSampledCorrected(sourceFile, 1800)
                ?: throw IllegalArgumentException("Could not read scanned image")

            val rotated = if (extraRotateDegrees % 360 != 0) {
                val m = Matrix().apply { postRotate((extraRotateDegrees % 360).toFloat()) }
                val r = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
                if (r !== raw) raw.recycle()
                r
            } else {
                raw
            }

            val cropped = applyCrop(rotated, crop)
            if (cropped !== rotated) rotated.recycle()

            val filtered = applyFilter(cropped, filter)
            if (filtered !== cropped) cropped.recycle()

            try {
                FileOutputStream(destFile).use { out ->
                    filtered.compress(Bitmap.CompressFormat.JPEG, 88, out)
                }
                destFile
            } finally {
                filtered.recycle()
            }
        }
    }

    /**
     * Pure offline text recognition (OCR) via bundled ML Kit Latin model. No internet or GenAI.
     */
    suspend fun extractTextOffline(imageFiles: List<File>): String = withContext(Dispatchers.IO) {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val combined = StringBuilder()
        try {
            for ((idx, file) in imageFiles.withIndex()) {
                if (!file.exists()) continue
                val pageText = recognizeSingleImage(recognizer, file)
                if (pageText.isNotBlank()) {
                    if (combined.isNotEmpty()) combined.append("\n\n")
                    combined.append("--- Page ${idx + 1} ---\n").append(pageText.trim())
                }
            }
        } finally {
            recognizer.close()
        }
        combined.toString()
    }

    private suspend fun recognizeSingleImage(
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        file: File
    ): String = suspendCancellableCoroutine { cont ->
        val inputImage = try {
            InputImage.fromFilePath(appContext, Uri.fromFile(file))
        } catch (_: Exception) {
            cont.resume("")
            return@suspendCancellableCoroutine
        }
        recognizer.process(inputImage)
            .addOnSuccessListener { result ->
                if (cont.isActive) cont.resume(result.text)
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume("")
            }
    }

    fun listSavedSignatures(): List<File> =
        signaturesDir.listFiles { f -> f.extension.equals("png", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()

    fun saveSignatureBitmap(bitmap: Bitmap, namePrefix: String = "sig"): File {
        signaturesDir.mkdirs()
        val file = File(signaturesDir, "${namePrefix}_${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return file
    }

    fun deleteSignature(file: File) {
        file.delete()
    }

    private fun applyCrop(src: Bitmap, crop: CropBounds): Bitmap {
        val l = (crop.leftRatio.coerceIn(0f, 0.9f) * src.width).toInt()
        val t = (crop.topRatio.coerceIn(0f, 0.9f) * src.height).toInt()
        val r = (crop.rightRatio.coerceIn(crop.leftRatio + 0.1f, 1f) * src.width).toInt()
        val b = (crop.bottomRatio.coerceIn(crop.topRatio + 0.1f, 1f) * src.height).toInt()
        val w = (r - l).coerceAtLeast(32)
        val h = (b - t).coerceAtLeast(32)
        if (l == 0 && t == 0 && w == src.width && h == src.height) return src
        return Bitmap.createBitmap(src, l, t, w, h)
    }

    private fun applyFilter(src: Bitmap, filter: ScanFilter): Bitmap {
        if (filter == ScanFilter.ORIGINAL) return src
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        when (filter) {
            ScanFilter.GRAYSCALE -> {
                val cm = ColorMatrix().apply { setSaturation(0f) }
                paint.colorFilter = ColorMatrixColorFilter(cm)
                canvas.drawBitmap(src, 0f, 0f, paint)
            }

            ScanFilter.CRISP_ENHANCE -> {
                // High-contrast crisp document preset
                val contrast = 1.45f
                val brightness = -38f
                val cm = ColorMatrix(
                    floatArrayOf(
                        contrast, 0f, 0f, 0f, brightness,
                        0f, contrast, 0f, 0f, brightness,
                        0f, 0f, contrast, 0f, brightness,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                paint.colorFilter = ColorMatrixColorFilter(cm)
                canvas.drawBitmap(src, 0f, 0f, paint)
            }

            ScanFilter.BW_HIGH_CONTRAST -> {
                val gray = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
                val gCanvas = Canvas(gray)
                val gPaint = Paint().apply {
                    colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
                }
                gCanvas.drawBitmap(src, 0f, 0f, gPaint)

                val w = gray.width
                val h = gray.height
                val pixels = IntArray(w * h)
                gray.getPixels(pixels, 0, w, 0, 0, w, h)

                // Compute adaptive global mean luminance for fast document thresholding
                var sum = 0L
                for (p in pixels) sum += (p and 0xFF)
                val mean = (sum / pixels.size.coerceAtLeast(1)).toInt()
                val threshold = (mean - 18).coerceIn(70, 175)

                for (i in pixels.indices) {
                    val lum = pixels[i] and 0xFF
                    pixels[i] = if (lum >= threshold) Color.WHITE else Color.BLACK
                }
                out.setPixels(pixels, 0, w, 0, 0, w, h)
                gray.recycle()
            }

            ScanFilter.ORIGINAL -> Unit
        }
        return out
    }

    private fun decodeSampledCorrected(file: File, maxDim: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        var sample = 1
        while (opts.outWidth / sample > maxDim || opts.outHeight / sample > maxDim) {
            sample *= 2
        }
        val bmp = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return null

        val exifDeg = runCatching {
            val exif = ExifInterface(file.absolutePath)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)

        if (exifDeg == 0f) return bmp
        val m = Matrix().apply { postRotate(exifDeg) }
        val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        if (rotated !== bmp) bmp.recycle()
        return rotated
    }
}
