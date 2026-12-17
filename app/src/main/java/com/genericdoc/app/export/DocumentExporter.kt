package com.genericdoc.app.export

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.StringRes
import androidx.core.content.FileProvider
import com.genericdoc.app.R
import com.genericdoc.app.vision.BitmapLifecycle
import com.genericdoc.app.vision.CaptureResolutionHelper
import com.genericdoc.app.vision.PdfCompression
import com.genericdoc.app.vision.VisionEngine
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToLong

fun defaultDocumentName(date: Date = Date()): String {
    return "Doc_${SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(date)}"
}

enum class ExportFormat(
    @StringRes val labelRes: Int,
    val extension: String,
    val mimeType: String,
    val storageName: String = extension.uppercase(Locale.US)
) {
    PDF(R.string.format_pdf, "pdf", "application/pdf", "PDF"),
    JPEG(R.string.format_jpeg, "jpg", "image/jpeg", "JPEG"),
    PNG(R.string.format_png, "png", "image/png", "PNG")
}

data class ExportOutcome(
    val displayPath: String,
    val shareUri: Uri,
    val mimeType: String,
    val engineSummary: String
)

object ExportSizeEstimator {
    /**
     * Estima el tamaño final del PDF en bytes a partir de los buffers JPEG reales
     * de cada página más los objetos de estructura PDF y texto OCR.
     */
    fun estimatePdfBytes(
        pageJpegByteSizes: List<Int>,
        includeOcrLayer: Boolean,
        ocrWordCount: Int
    ): Long {
        if (pageJpegByteSizes.isEmpty()) return 0L
        val pdfHeaderAndCatalogBytes = 1024L
        val perPageObjectOverhead = 520L
        val ocrBytesPerWord = if (includeOcrLayer) 42L else 0L
        return pdfHeaderAndCatalogBytes +
            pageJpegByteSizes.sumOf { it.toLong() + perPageObjectOverhead } +
            (ocrWordCount.toLong() * ocrBytesPerWord)
    }

    fun formatBytesReadable(bytes: Long): String {
        if (bytes <= 0L) return "0 KB"
        val kb = bytes / 1024.0
        return if (kb < 1024.0) {
            "${kb.roundToLong().coerceAtLeast(1L)} KB"
        } else {
            val mb = kb / 1024.0
            "${String.format(Locale.US, "%.2f", mb)} MB"
        }
    }
}

object DocumentExporter {
    fun buildExportFileFromInputs(
        pages: List<PdfPageInput>,
        format: ExportFormat,
        pageSize: PdfPageSize,
        includeOcrLayer: Boolean,
        outputFile: File,
        compression: PdfCompression = PdfCompression.BALANCED,
        includeGenericDocStamp: Boolean = false
    ): Pair<Long, String> {
        require(pages.isNotEmpty()) { "Se requiere al menos una página." }
        outputFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
        return when (format) {
            ExportFormat.PDF -> {
                val stampPlacement = if (includeGenericDocStamp) {
                    val last = pages.last()
                    var tempBmp: Bitmap? = null
                    val bmpForStamp = last.bitmap ?: run {
                        last.imageFile?.let { f ->
                            VisionEngine.decodeFileSampled(f.absolutePath, 1000)?.also { tempBmp = it }
                        }
                    }
                    try {
                        val w = if (last.bitmapWidth > 0) last.bitmapWidth else (bmpForStamp?.width ?: 1000)
                        val h = if (last.bitmapHeight > 0) last.bitmapHeight else (bmpForStamp?.height ?: 1400)
                        PdfStampAnalyzer.findPlacement(
                            pageSize = pageSize,
                            bitmapWidth = w,
                            bitmapHeight = h,
                            words = last.words,
                            pixelSampler = bmpForStamp?.let { BitmapPixelDarknessSampler(it) }
                        )
                    } finally {
                        BitmapLifecycle.recycleIfNotIn(tempBmp, last.bitmap)
                    }
                } else {
                    null
                }

                val res = PdfBoxPdfGenerator.buildSearchablePdfToFile(
                    pages = pages,
                    pageSize = pageSize,
                    includeOcrLayer = includeOcrLayer,
                    outputFile = outputFile,
                    compression = compression,
                    stampPlacement = stampPlacement
                )
                res.byteCount to res.engineLabel
            }
            ExportFormat.JPEG -> {
                val first = pages.first()
                var owned: Bitmap? = null
                val bmp = first.bitmap ?: run {
                    val f = first.imageFile ?: throw IllegalStateException("Imagen no encontrada.")
                    VisionEngine.decodeFileFullResSafe(f.absolutePath)?.also { owned = it }
                        ?: throw IllegalStateException("No se pudo decodificar la imagen.")
                }
                var targetBmp: Bitmap? = null
                try {
                    val dims = CaptureResolutionHelper.computeScaledDimensions(
                        width = bmp.width,
                        height = bmp.height,
                        maxLongSidePx = compression.maxLongSidePx
                    )
                    val resolved = if (dims.width != bmp.width || dims.height != bmp.height) {
                        Bitmap.createScaledBitmap(bmp, dims.width, dims.height, true)
                    } else {
                        bmp
                    }
                    targetBmp = resolved
                    check(!resolved.isRecycled) { "Bitmap ya liberado al exportar JPEG." }
                    FileOutputStream(outputFile).buffered().use { out ->
                        resolved.compress(Bitmap.CompressFormat.JPEG, compression.jpegQuality, out)
                    }
                    outputFile.length() to "JPEG (${compression.name})"
                } finally {
                    BitmapLifecycle.recycleIfNotIn(targetBmp, bmp, first.bitmap)
                    BitmapLifecycle.recycleIfNotIn(owned, first.bitmap)
                }
            }
            ExportFormat.PNG -> {
                val first = pages.first()
                var owned: Bitmap? = null
                val bmp = first.bitmap ?: run {
                    val f = first.imageFile ?: throw IllegalStateException("Imagen no encontrada.")
                    VisionEngine.decodeFileFullResSafe(f.absolutePath)?.also { owned = it }
                        ?: throw IllegalStateException("No se pudo decodificar la imagen.")
                }
                var targetBmp: Bitmap? = null
                try {
                    val scaledDims = CaptureResolutionHelper.computeScaledDimensions(
                        bmp.width,
                        bmp.height,
                        compression.maxLongSidePx
                    )
                    val resolved = if (scaledDims.width != bmp.width || scaledDims.height != bmp.height) {
                        Bitmap.createScaledBitmap(bmp, scaledDims.width, scaledDims.height, true)
                    } else {
                        bmp
                    }
                    targetBmp = resolved
                    check(!resolved.isRecycled) { "Bitmap ya liberado al exportar PNG." }
                    FileOutputStream(outputFile).buffered().use { out ->
                        resolved.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                    outputFile.length() to "PNG (${compression.name})"
                } finally {
                    BitmapLifecycle.recycleIfNotIn(targetBmp, bmp, first.bitmap)
                    BitmapLifecycle.recycleIfNotIn(owned, first.bitmap)
                }
            }
        }
    }

    fun estimateExportSizeBytesFromFiles(
        imagePaths: List<String>,
        format: ExportFormat,
        compression: PdfCompression,
        includeOcrLayer: Boolean,
        ocrWordCount: Int
    ): Long {
        if (imagePaths.isEmpty()) return 0L
        return when (format) {
            ExportFormat.PDF -> {
                val sizes = imagePaths.map { path ->
                    val bmp = VisionEngine.decodeFileSampled(path, compression.maxLongSidePx)
                    if (bmp == null) {
                        0
                    } else {
                        try {
                            PdfBoxPdfGenerator.encodePageJpegForCompression(bmp, compression).first.size
                        } finally {
                            BitmapLifecycle.recycleIfNotIn(bmp)
                        }
                    }
                }
                ExportSizeEstimator.estimatePdfBytes(sizes, includeOcrLayer, ocrWordCount)
            }
            ExportFormat.JPEG -> {
                val bmp = VisionEngine.decodeFileSampled(imagePaths.first(), compression.maxLongSidePx) ?: return 0L
                try {
                    PdfBoxPdfGenerator.encodePageJpegForCompression(bmp, compression).first.size.toLong()
                } finally {
                    BitmapLifecycle.recycleIfNotIn(bmp)
                }
            }
            ExportFormat.PNG -> {
                val bmp = VisionEngine.decodeFileSampled(imagePaths.first(), compression.maxLongSidePx) ?: return 0L
                try {
                    check(!bmp.isRecycled) { "Bitmap ya liberado al estimar PNG." }
                    val out = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                    out.size().toLong()
                } finally {
                    BitmapLifecycle.recycleIfNotIn(bmp)
                }
            }
        }
    }

    fun saveToDeviceFromFile(
        context: Context,
        baseName: String,
        format: ExportFormat,
        sourceFile: File,
        engineSummary: String
    ): ExportOutcome {
        val safeName = sanitizeFileName(baseName)
        val fileName = "$safeName.${format.extension}"
        val cacheUri = copyFileToShareCache(context, fileName, sourceFile)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (format == ExportFormat.PDF) {
                MediaStore.Downloads.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val relPath = if (format == ExportFormat.PDF) {
                Environment.DIRECTORY_DOWNLOADS + "/GenericDoc"
            } else {
                Environment.DIRECTORY_PICTURES + "/GenericDoc"
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, format.mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val inserted = resolver.insert(collection, values)
            if (inserted != null) {
                resolver.openOutputStream(inserted)?.use { out ->
                    FileInputStream(sourceFile).use { input -> input.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(inserted, values, null, null)
                return ExportOutcome(
                    displayPath = "$relPath/$fileName",
                    shareUri = inserted,
                    mimeType = format.mimeType,
                    engineSummary = engineSummary
                )
            }
        }

        val docsDir = File(context.filesDir, "docs").apply { mkdirs() }
        val localFile = File(docsDir, fileName)
        if (sourceFile.absolutePath != localFile.absolutePath) {
            sourceFile.copyTo(localFile, overwrite = true)
        }
        return ExportOutcome(
            displayPath = localFile.absolutePath,
            shareUri = cacheUri,
            mimeType = format.mimeType,
            engineSummary = engineSummary
        )
    }

    fun prepareShareFileFromFile(
        context: Context,
        baseName: String,
        format: ExportFormat,
        sourceFile: File
    ): Uri {
        val fileName = "${sanitizeFileName(baseName)}.${format.extension}"
        return copyFileToShareCache(context, fileName, sourceFile)
    }

    fun exportsCacheDir(context: Context): File = File(context.cacheDir, "exports").apply { mkdirs() }

    fun sanitizeFileName(raw: String, fallback: String = "GenericDoc_${System.currentTimeMillis()}"): String {
        return raw.trim().replace(FILE_NAME_UNSAFE_REGEX, "_").ifEmpty { fallback }
    }

    fun buildShareIntent(uris: List<Uri>, mimeType: String): Intent {
        require(uris.isNotEmpty()) { "Se requiere al menos un URI para compartir." }
        return if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = mimeType
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    fun launchShareChooser(context: Context, uris: List<Uri>, mimeType: String, title: String) {
        if (uris.isEmpty()) return
        val chooser = Intent.createChooser(buildShareIntent(uris, mimeType), title).apply {
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    private fun copyFileToShareCache(context: Context, fileName: String, sourceFile: File): Uri {
        val exportDir = exportsCacheDir(context)
        val target = File(exportDir, fileName)
        if (sourceFile.absolutePath != target.absolutePath) {
            sourceFile.copyTo(target, overwrite = true)
        }
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            target
        )
    }

    private val FILE_NAME_UNSAFE_REGEX = Regex("[^a-zA-Z0-9._-]")
}
