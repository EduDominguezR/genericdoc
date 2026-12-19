package com.genericdoc.app.pdftools

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.genericdoc.app.export.PdfBoxPdfGenerator
import com.genericdoc.app.ocr.OcrEngine
import com.genericdoc.app.vision.BitmapLifecycle
import com.genericdoc.app.vision.CaptureResolutionHelper
import com.genericdoc.app.vision.PdfCompression
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

object PdfToolsEngine {
    private const val MAX_LONG_IMAGE_HEIGHT = 12_000

    fun copyUriToTempFile(context: Context, uri: Uri): File {
        val dir = File(context.cacheDir, "pdftools_tmp").apply { mkdirs() }
        val file = File.createTempFile("in_", ".pdf", dir)
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(file).use { output -> input.copyTo(output) }
            } ?: throw IllegalStateException("No se pudo abrir el archivo PDF seleccionado.")
            require(file.length() > 0L) { "El archivo PDF está vacío." }
            return file
        } catch (t: Throwable) {
            runCatching { file.delete() }
            throw t
        }
    }

    fun inspectPdfFromUri(context: Context, uri: Uri, displayName: String): LoadedPdfInfo {
        val tempFile = copyUriToTempFile(context, uri)
        return try {
            val fileSize = tempFile.length()
            ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val count = renderer.pageCount
                    val thumbs = ArrayList<Bitmap>(count)
                    val maxThumbs = min(count, 40)
                    for (i in 0 until maxThumbs) {
                        renderer.openPage(i).use { page ->
                            val thumbW = 160
                            val thumbH = max(1, (page.height * (thumbW.toFloat() / max(1, page.width))).toInt())
                            val bmp = Bitmap.createBitmap(thumbW, thumbH, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            thumbs.add(bmp)
                        }
                    }
                    LoadedPdfInfo(
                        uri = uri,
                        displayName = displayName,
                        pageCount = count,
                        fileSizeBytes = fileSize,
                        thumbnails = thumbs
                    )
                }
            }
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    suspend fun pdfToImagesFromFile(
        srcFile: File,
        outputDir: File,
        baseName: String,
        format: ToolImageFormat,
        dpi: ToolImageDpi,
        onProgress: (String) -> Unit
    ): List<Triple<String, String, File>> {
        outputDir.mkdirs()
        val results = mutableListOf<Triple<String, String, File>>()
        ParcelFileDescriptor.open(srcFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val count = renderer.pageCount
                for (i in 0 until count) {
                    currentCoroutineContext().ensureActive()
                    onProgress("Renderizando página ${i + 1} de $count...")
                    val fileName = "${baseName}_pag_${i + 1}.${format.extension}"
                    val outFile = File(outputDir, fileName)
                    val bmp = renderPageAtDpi(renderer, i, dpi.dpi)
                    try {
                        check(!bmp.isRecycled) { "Bitmap ya liberado en pdfToImagesFromFile." }
                        val compressFmt = if (format == ToolImageFormat.PNG) {
                            Bitmap.CompressFormat.PNG
                        } else {
                            Bitmap.CompressFormat.JPEG
                        }
                        FileOutputStream(outFile).use { fos ->
                            bmp.compress(compressFmt, 90, fos)
                        }
                    } finally {
                        BitmapLifecycle.recycleIfNotIn(bmp)
                    }
                    results.add(Triple(fileName, format.mimeType, outFile))
                }
            }
        }
        return results
    }

    suspend fun pdfToLongImagesFromFile(
        srcFile: File,
        outputDir: File,
        baseName: String,
        format: ToolImageFormat,
        onProgress: (String) -> Unit
    ): List<Triple<String, String, File>> {
        outputDir.mkdirs()
        val chunks = mutableListOf<Triple<String, String, File>>()
        ParcelFileDescriptor.open(srcFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val count = renderer.pageCount
                val targetWidth = 1080
                val pageHeights = IntArray(count)
                for (i in 0 until count) {
                    currentCoroutineContext().ensureActive()
                    renderer.openPage(i).use { page ->
                        val ratio = targetWidth.toFloat() / max(1, page.width)
                        pageHeights[i] = max(1, (page.height * ratio).toInt())
                    }
                }

                // Partition into memory-safe chunks <= MAX_LONG_IMAGE_HEIGHT, rendering 1 page bitmap at a time.
                val ranges = mutableListOf<IntRange>()
                var startIdx = 0
                while (startIdx < count) {
                    var chunkH = 0
                    var endIdx = startIdx
                    while (endIdx < count) {
                        val h = pageHeights[endIdx]
                        val gap = if (endIdx == startIdx) 0 else 12
                        if (endIdx > startIdx && chunkH + gap + h > MAX_LONG_IMAGE_HEIGHT) break
                        chunkH += gap + h
                        endIdx++
                    }
                    ranges.add(startIdx until endIdx)
                    startIdx = endIdx
                }

                val compressFmt = if (format == ToolImageFormat.PNG) {
                    Bitmap.CompressFormat.PNG
                } else {
                    Bitmap.CompressFormat.JPEG
                }

                ranges.forEachIndexed { chunkIdx, pageRange ->
                    currentCoroutineContext().ensureActive()
                    var chunkH = 0
                    for (i in pageRange) {
                        val gap = if (i == pageRange.first) 0 else 12
                        chunkH += gap + pageHeights[i]
                    }
                    val stitched = Bitmap.createBitmap(targetWidth, max(1, chunkH), Bitmap.Config.ARGB_8888)
                    val suffix = if (ranges.size == 1) "" else "_parte_${chunkIdx + 1}"
                    val fileName = "${baseName}_larga$suffix.${format.extension}"
                    val outFile = File(outputDir, fileName)
                    try {
                        val canvas = Canvas(stitched)
                        canvas.drawColor(Color.WHITE)
                        var yCursor = 0f
                        for (i in pageRange) {
                            currentCoroutineContext().ensureActive()
                            onProgress("Procesando página ${i + 1} de $count...")
                            val pageBmp = renderer.openPage(i).use { page ->
                                Bitmap.createBitmap(targetWidth, pageHeights[i], Bitmap.Config.ARGB_8888).also { bmp ->
                                    bmp.eraseColor(Color.WHITE)
                                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                }
                            }
                            try {
                                canvas.drawBitmap(pageBmp, 0f, yCursor, null)
                                yCursor += pageHeights[i] + 12f
                            } finally {
                                BitmapLifecycle.recycleIfNotIn(pageBmp, stitched)
                            }
                        }
                        check(!stitched.isRecycled) { "Bitmap unido ya liberado en pdfToLongImagesFromFile." }
                        FileOutputStream(outFile).use { fos ->
                            stitched.compress(compressFmt, 88, fos)
                        }
                    } finally {
                        BitmapLifecycle.recycleIfNotIn(stitched)
                    }
                    chunks.add(Triple(fileName, format.mimeType, outFile))
                }
            }
        }
        return chunks
    }

    suspend fun compressPdfFromFile(
        srcFile: File,
        outFile: File,
        compression: PdfCompression,
        onProgress: (String) -> Unit
    ) {
        val outDoc = PDDocument()
        val srcTextDoc = runCatching { PDDocument.load(srcFile) }.getOrNull()
        try {
            val stripper = PDFTextStripper()
            ParcelFileDescriptor.open(srcFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val total = renderer.pageCount
                    for (i in 0 until total) {
                        currentCoroutineContext().ensureActive()
                        onProgress("Comprimiendo página ${i + 1} de $total...")
                        val pageBmp = renderer.openPage(i).use { page ->
                            val dims = CaptureResolutionHelper.computeScaledDimensions(
                                page.width * 2,
                                page.height * 2,
                                compression.maxLongSidePx
                            )
                            Bitmap.createBitmap(dims.width, dims.height, Bitmap.Config.ARGB_8888).also { bmp ->
                                bmp.eraseColor(Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            }
                        }
                        val jpegOut = ByteArrayOutputStream()
                        try {
                            check(!pageBmp.isRecycled) { "Bitmap ya liberado en compressPdfFromFile." }
                            pageBmp.compress(Bitmap.CompressFormat.JPEG, compression.jpegQuality, jpegOut)
                        } finally {
                            BitmapLifecycle.recycleIfNotIn(pageBmp)
                        }

                        val srcPageBox = srcTextDoc?.takeIf { i < it.numberOfPages }
                            ?.getPage(i)?.mediaBox ?: PDRectangle.A4
                        val newPage = PDPage(srcPageBox)
                        outDoc.addPage(newPage)

                        val pdImage = JPEGFactory.createFromByteArray(outDoc, jpegOut.toByteArray())
                        val pageText = if (srcTextDoc != null && i < srcTextDoc.numberOfPages) {
                            runCatching {
                                stripper.startPage = i + 1
                                stripper.endPage = i + 1
                                stripper.getText(srcTextDoc)
                            }.getOrDefault("")
                        } else {
                            ""
                        }

                        PDPageContentStream(outDoc, newPage).use { cs ->
                            cs.drawImage(pdImage, 0f, 0f, srcPageBox.width, srcPageBox.height)
                            val cleanText = PdfBoxPdfGenerator.filterEncodableForFont(pageText, PDType1Font.HELVETICA)
                            if (cleanText.isNotEmpty()) {
                                cs.beginText()
                                cs.setFont(PDType1Font.HELVETICA, 8f)
                                cs.setRenderingMode(RenderingMode.NEITHER)
                                cs.newLineAtOffset(12f, 12f)
                                cs.showText(cleanText.take(2500))
                                cs.endText()
                            }
                        }
                    }
                }
            }
            outDoc.save(outFile)
        } finally {
            runCatching { outDoc.close() }
            runCatching { srcTextDoc?.close() }
        }
    }

    suspend fun convertPdfToWordFromFile(
        context: Context,
        srcFile: File,
        onProgress: (String) -> Unit
    ): ByteArray {
        val pagesParagraphs = extractParagraphsOrRunOcr(context, srcFile, onProgress)
        return OfficeXmlWriters.buildDocxBytes(pagesParagraphs)
    }

    suspend fun convertPdfToPptxFromFile(
        srcFile: File,
        onProgress: (String) -> Unit
    ): ByteArray {
        val slides = mutableListOf<SlideJpegData>()
        ParcelFileDescriptor.open(srcFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val count = renderer.pageCount
                for (i in 0 until count) {
                    currentCoroutineContext().ensureActive()
                    onProgress("Generando diapositiva ${i + 1} de $count...")
                    val bmp = renderPageAtDpi(renderer, i, 170)
                    try {
                        check(!bmp.isRecycled) { "Bitmap ya liberado en convertPdfToPptxFromFile." }
                        val jpegOut = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.JPEG, 86, jpegOut)
                        slides.add(SlideJpegData(bmp.width, bmp.height, jpegOut.toByteArray()))
                    } finally {
                        BitmapLifecycle.recycleIfNotIn(bmp)
                    }
                }
            }
        }
        return OfficeXmlWriters.buildPptxBytes(slides)
    }

    suspend fun convertPdfToExcelFromFile(
        context: Context,
        srcFile: File,
        onProgress: (String) -> Unit
    ): ByteArray {
        val allRows = mutableListOf<List<String>>()
        val srcDoc = runCatching { PDDocument.load(srcFile) }.getOrNull()
        try {
            val stripper = PDFTextStripper()
            val pageCount = srcDoc?.numberOfPages ?: 0
            ParcelFileDescriptor.open(srcFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val count = max(pageCount, renderer.pageCount)
                    for (i in 0 until count) {
                        currentCoroutineContext().ensureActive()
                        val embeddedText = if (srcDoc != null && i < srcDoc.numberOfPages) {
                            runCatching {
                                stripper.startPage = i + 1
                                stripper.endPage = i + 1
                                stripper.getText(srcDoc)
                            }.getOrDefault("")
                        } else {
                            ""
                        }

                        if (embeddedText.isNotBlank()) {
                            onProgress("Extrayendo tabla página ${i + 1} de $count...")
                            allRows.addAll(OfficeXmlWriters.rawLinesToTableRows(embeddedText.lines()))
                        } else {
                            onProgress("Aplicando OCR a página ${i + 1} de $count...")
                            val bmp = renderPageAtDpi(renderer, i, 200)
                            val ocr = try {
                                OcrEngine.recognizePage(context, bmp)
                            } finally {
                                BitmapLifecycle.recycleIfNotIn(bmp)
                            }
                            val tableRows = OfficeXmlWriters.ocrWordsToTableRows(ocr.words)
                            if (tableRows.isNotEmpty()) {
                                allRows.addAll(tableRows)
                            } else if (ocr.fullText.isNotBlank()) {
                                allRows.addAll(OfficeXmlWriters.rawLinesToTableRows(ocr.fullText.lines()))
                            }
                        }
                    }
                }
            }
        } finally {
            runCatching { srcDoc?.close() }
        }
        return OfficeXmlWriters.buildXlsxBytes(allRows)
    }

    private suspend fun extractParagraphsOrRunOcr(
        context: Context,
        srcFile: File,
        onProgress: (String) -> Unit
    ): List<List<String>> {
        val pagesOut = mutableListOf<List<String>>()
        val srcDoc = runCatching { PDDocument.load(srcFile) }.getOrNull()
        try {
            val stripper = PDFTextStripper()
            ParcelFileDescriptor.open(srcFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val count = max(srcDoc?.numberOfPages ?: 0, renderer.pageCount)
                    for (i in 0 until count) {
                        currentCoroutineContext().ensureActive()
                        val embedded = if (srcDoc != null && i < srcDoc.numberOfPages) {
                            runCatching {
                                stripper.startPage = i + 1
                                stripper.endPage = i + 1
                                stripper.getText(srcDoc).trim()
                            }.getOrDefault("")
                        } else {
                            ""
                        }

                        val rawText = if (embedded.isNotBlank()) {
                            onProgress("Leyendo texto página ${i + 1} de $count...")
                            embedded
                        } else {
                            onProgress("Aplicando OCR a página ${i + 1} de $count...")
                            val bmp = renderPageAtDpi(renderer, i, 200)
                            val ocr = try {
                                OcrEngine.recognizePage(context, bmp)
                            } finally {
                                BitmapLifecycle.recycleIfNotIn(bmp)
                            }
                            ocr.fullText
                        }

                        val blocks = rawText.split(Regex("\\n\\s*\\n"))
                            .map { it.replace('\n', ' ').trim() }
                            .filter { it.isNotEmpty() }
                        pagesOut.add(blocks.ifEmpty { listOf("") })
                    }
                }
            }
        } finally {
            runCatching { srcDoc?.close() }
        }
        return pagesOut
    }

    private fun renderPageAtDpi(renderer: PdfRenderer, pageIndex: Int, dpi: Int): Bitmap {
        return renderer.openPage(pageIndex).use { page ->
            val scale = (dpi / 72f).coerceIn(1f, 4.2f)
            val rawW = max(1, (page.width * scale).toInt())
            val rawH = max(1, (page.height * scale).toInt())
            // Cap max dimension at 2800 px to avoid OOM on large PDFs
            val dims = CaptureResolutionHelper.computeScaledDimensions(rawW, rawH, 2800)
            Bitmap.createBitmap(dims.width, dims.height, Bitmap.Config.ARGB_8888).also { bmp ->
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            }
        }
    }
}
