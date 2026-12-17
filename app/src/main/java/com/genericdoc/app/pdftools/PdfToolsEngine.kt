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
import com.genericdoc.app.ocr.OcrWord
import com.genericdoc.app.vision.BitmapLifecycle
import com.genericdoc.app.vision.CaptureResolutionHelper
import com.genericdoc.app.vision.PdfCompression
import com.genericdoc.app.vision.SignatureStroke
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin helpers for page range parsing and reordering (unit-testable on JVM without Android).
 */
object PdfToolsPure {
    const val MAX_MERGE_TOTAL_BYTES: Long = 64L * 1024L * 1024L

    /**
     * Parses 1-based range strings like "1-3, 5, 2" into ordered, deduplicated 0-based page indices.
     */
    fun parsePageRanges(spec: String, totalPages: Int): List<Int> {
        if (totalPages <= 0) return emptyList()
        val result = LinkedHashSet<Int>()
        val normalized = spec.replace(Regex("\\s*-\\s*"), "-")
        val tokens = normalized.split(Regex("[,;\\s]+")).filter { it.isNotEmpty() }
        for (token in tokens) {
            if (token.contains("-")) {
                val parts = token.split("-")
                if (parts.size == 2 && parts[0].isNotEmpty() && parts[1].isNotEmpty()) {
                    val start = parts[0].toIntOrNull()
                    val end = parts[1].toIntOrNull()
                    if (start != null && end != null) {
                        val low = min(start, end).coerceIn(1, totalPages)
                        val high = max(start, end).coerceIn(1, totalPages)
                        val step = if (start <= end) 1 else -1
                        var p = start.coerceIn(1, totalPages)
                        val target = end.coerceIn(1, totalPages)
                        while (true) {
                            result.add(p - 1)
                            if (p == target || p < low || p > high) break
                            p += step
                        }
                    }
                }
            } else {
                token.toIntOrNull()?.let { oneBased ->
                    if (oneBased in 1..totalPages) result.add(oneBased - 1)
                }
            }
        }
        return result.toList()
    }

    fun swapOrder(indices: List<Int>, fromPos: Int, toPos: Int): List<Int> {
        if (fromPos !in indices.indices || toPos !in indices.indices || fromPos == toPos) return indices
        val mutable = indices.toMutableList()
        val item = mutable.removeAt(fromPos)
        mutable.add(toPos, item)
        return mutable
    }

    fun mergePdfBytes(pdfByteList: List<ByteArray>): ByteArray {
        require(pdfByteList.isNotEmpty()) { "Se requiere al menos un PDF para unir." }
        val totalBytes = pdfByteList.sumOf { it.size.toLong() }
        require(totalBytes <= MAX_MERGE_TOTAL_BYTES) {
            "El tamaño total de los PDF (${totalBytes / (1024 * 1024)} MB) supera el límite de ${MAX_MERGE_TOTAL_BYTES / (1024 * 1024)} MB para unir de forma segura."
        }
        val out = ByteArrayOutputStream()
        mergeDocuments(
            loaders = pdfByteList.map { bytes -> { PDDocument.load(ByteArrayInputStream(bytes)) } },
            saveTo = { outDoc -> outDoc.save(out) }
        )
        return out.toByteArray()
    }

    fun mergePdfFiles(pdfFiles: List<File>, outputFile: File) {
        require(pdfFiles.isNotEmpty()) { "Se requiere al menos un PDF para unir." }
        val totalBytes = pdfFiles.sumOf { it.length() }
        require(totalBytes <= MAX_MERGE_TOTAL_BYTES) {
            "El tamaño total de los PDF (${totalBytes / (1024 * 1024)} MB) supera el límite de ${MAX_MERGE_TOTAL_BYTES / (1024 * 1024)} MB para unir de forma segura."
        }
        mergeDocuments(
            loaders = pdfFiles.map { file -> { PDDocument.load(file) } },
            saveTo = { outDoc -> outDoc.save(outputFile) }
        )
    }

    // PdfBox's outDoc.importPage(...) keeps references to each source PDDocument's COS streams
    // until outDoc.save(...) finishes, so all source documents must stay open until saving.
    private fun mergeDocuments(
        loaders: List<() -> PDDocument>,
        saveTo: (PDDocument) -> Unit
    ) {
        val openDocs = mutableListOf<PDDocument>()
        val outDoc = PDDocument()
        try {
            for (openSrc in loaders) {
                val src = openSrc()
                openDocs.add(src)
                for (i in 0 until src.numberOfPages) {
                    outDoc.importPage(src.getPage(i))
                }
            }
            saveTo(outDoc)
        } finally {
            runCatching { outDoc.close() }
            openDocs.forEach { runCatching { it.close() } }
        }
    }

    fun extractPagesBytes(pdfBytes: ByteArray, zeroBasedPages: List<Int>): ByteArray {
        val out = ByteArrayOutputStream()
        PDDocument.load(ByteArrayInputStream(pdfBytes)).use { srcDoc ->
            extractPagesFromDoc(srcDoc, zeroBasedPages) { it.save(out) }
        }
        return out.toByteArray()
    }

    fun extractPagesFile(srcFile: File, zeroBasedPages: List<Int>, outFile: File) {
        PDDocument.load(srcFile).use { srcDoc ->
            extractPagesFromDoc(srcDoc, zeroBasedPages) { it.save(outFile) }
        }
    }

    private fun extractPagesFromDoc(
        srcDoc: PDDocument,
        zeroBasedPages: List<Int>,
        saveTo: (PDDocument) -> Unit
    ) {
        require(zeroBasedPages.isNotEmpty()) { "Selecciona al menos una página válida." }
        val outDoc = PDDocument()
        try {
            val total = srcDoc.numberOfPages
            val valid = zeroBasedPages.filter { it in 0 until total }
            require(valid.isNotEmpty()) { "Ninguna página seleccionada está dentro del rango (1-$total)." }
            valid.forEach { idx -> outDoc.importPage(srcDoc.getPage(idx)) }
            saveTo(outDoc)
        } finally {
            runCatching { outDoc.close() }
        }
    }

    fun reorderPagesBytes(pdfBytes: ByteArray, newOrderZeroBased: List<Int>): ByteArray {
        return extractPagesBytes(pdfBytes, newOrderZeroBased)
    }

    fun reorderPagesFile(srcFile: File, newOrderZeroBased: List<Int>, outFile: File) {
        extractPagesFile(srcFile, newOrderZeroBased, outFile)
    }

    fun protectPdfBytes(pdfBytes: ByteArray, password: String): ByteArray {
        val out = ByteArrayOutputStream()
        PDDocument.load(ByteArrayInputStream(pdfBytes)).use { doc ->
            protectDoc(doc, password)
            doc.save(out)
        }
        return out.toByteArray()
    }

    fun protectPdfFile(srcFile: File, password: String, outFile: File) {
        PDDocument.load(srcFile).use { doc ->
            protectDoc(doc, password)
            doc.save(outFile)
        }
    }

    private fun protectDoc(doc: PDDocument, password: String) {
        require(password.isNotBlank()) { "La contraseña no puede estar vacía." }
        val ap = AccessPermission()
        val policy = StandardProtectionPolicy(password, password, ap).apply {
            encryptionKeyLength = 256
            permissions = ap
        }
        try {
            doc.protect(policy)
        } catch (_: Throwable) {
            policy.encryptionKeyLength = 128
            doc.protect(policy)
        }
    }

    fun signPdfBytes(
        pdfBytes: ByteArray,
        targetPageZeroBased: Int,
        strokes: List<SignatureStroke>,
        centerXNorm: Float,
        centerYNorm: Float,
        widthFraction: Float
    ): ByteArray {
        val out = ByteArrayOutputStream()
        PDDocument.load(ByteArrayInputStream(pdfBytes)).use { doc ->
            signDoc(doc, targetPageZeroBased, strokes, centerXNorm, centerYNorm, widthFraction)
            doc.save(out)
        }
        return out.toByteArray()
    }

    fun signPdfFile(
        srcFile: File,
        outFile: File,
        targetPageZeroBased: Int,
        strokes: List<SignatureStroke>,
        centerXNorm: Float,
        centerYNorm: Float,
        widthFraction: Float
    ) {
        PDDocument.load(srcFile).use { doc ->
            signDoc(doc, targetPageZeroBased, strokes, centerXNorm, centerYNorm, widthFraction)
            doc.save(outFile)
        }
    }

    private fun signDoc(
        doc: PDDocument,
        targetPageZeroBased: Int,
        strokes: List<SignatureStroke>,
        centerXNorm: Float,
        centerYNorm: Float,
        widthFraction: Float
    ) {
        require(strokes.isNotEmpty()) { "Dibuja una firma primero." }
        val safeIdx = targetPageZeroBased.coerceIn(0, doc.numberOfPages - 1)
        val page = doc.getPage(safeIdx)
        val mediaBox = page.cropBox ?: page.mediaBox ?: PDRectangle.A4
        val pageW = mediaBox.width
        val pageH = mediaBox.height

        val boxW = (pageW * widthFraction.coerceIn(0.12f, 0.70f))
        val boxH = boxW * 0.48f
        val leftPt = mediaBox.lowerLeftX + (centerXNorm.coerceIn(0.1f, 0.9f) * pageW) - boxW * 0.5f
        val bottomPt = mediaBox.lowerLeftY + ((1f - centerYNorm.coerceIn(0.1f, 0.9f)) * pageH) - boxH * 0.5f

        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            cs.saveGraphicsState()
            cs.setStrokingColor(20f / 255f, 24f / 255f, 82f / 255f)
            cs.setLineWidth(max(1.4f, boxW * 0.015f))
            cs.setLineCapStyle(1)
            cs.setLineJoinStyle(1)
            for (stroke in strokes) {
                if (stroke.points.size < 2) continue
                val first = stroke.points.first()
                cs.moveTo(leftPt + first.x * boxW, bottomPt + (1f - first.y) * boxH)
                for (i in 1 until stroke.points.size) {
                    val pt = stroke.points[i]
                    cs.lineTo(leftPt + pt.x * boxW, bottomPt + (1f - pt.y) * boxH)
                }
                cs.stroke()
            }
            cs.restoreGraphicsState()
        }
    }

    fun addWatermarkBytes(
        pdfBytes: ByteArray,
        text: String,
        strokes: List<SignatureStroke>,
        useSignature: Boolean,
        position: WatermarkPosition,
        opacity: Float,
        targetPagesZeroBased: List<Int>
    ): ByteArray {
        val out = ByteArrayOutputStream()
        PDDocument.load(ByteArrayInputStream(pdfBytes)).use { doc ->
            watermarkDoc(doc, text, strokes, useSignature, position, opacity, targetPagesZeroBased)
            doc.save(out)
        }
        return out.toByteArray()
    }

    fun addWatermarkFile(
        srcFile: File,
        outFile: File,
        text: String,
        strokes: List<SignatureStroke>,
        useSignature: Boolean,
        position: WatermarkPosition,
        opacity: Float,
        targetPagesZeroBased: List<Int>
    ) {
        PDDocument.load(srcFile).use { doc ->
            watermarkDoc(doc, text, strokes, useSignature, position, opacity, targetPagesZeroBased)
            doc.save(outFile)
        }
    }

    private fun watermarkDoc(
        doc: PDDocument,
        text: String,
        strokes: List<SignatureStroke>,
        useSignature: Boolean,
        position: WatermarkPosition,
        opacity: Float,
        targetPagesZeroBased: List<Int>
    ) {
        val safePages = targetPagesZeroBased.filter { it in 0 until doc.numberOfPages }
            .ifEmpty { (0 until doc.numberOfPages).toList() }
        val gs = PDExtendedGraphicsState().apply {
            val clamped = opacity.coerceIn(0.08f, 0.90f)
            nonStrokingAlphaConstant = clamped
            strokingAlphaConstant = clamped
        }
        val cleanText = PdfBoxPdfGenerator.filterEncodableForFont(text.trim(), PDType1Font.HELVETICA_BOLD)
            .ifEmpty { "GenericDoc" }

        for (idx in safePages) {
            val page = doc.getPage(idx)
            val box = page.cropBox ?: page.mediaBox ?: PDRectangle.A4
            val pw = box.width
            val ph = box.height

            PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                cs.saveGraphicsState()
                cs.setGraphicsStateParameters(gs)

                if (useSignature && strokes.isNotEmpty()) {
                    val wBox = pw * 0.28f
                    val hBox = wBox * 0.45f
                    val (cx, cy) = positionCenter(position, pw, ph, wBox, hBox, box.lowerLeftX, box.lowerLeftY)
                    val left = cx - wBox * 0.5f
                    val bottom = cy - hBox * 0.5f
                    cs.setStrokingColor(67f / 255f, 56f / 255f, 202f / 255f)
                    cs.setLineWidth(max(1.4f, wBox * 0.015f))
                    for (stroke in strokes) {
                        if (stroke.points.size < 2) continue
                        val p0 = stroke.points.first()
                        cs.moveTo(left + p0.x * wBox, bottom + (1f - p0.y) * hBox)
                        for (i in 1 until stroke.points.size) {
                            val pt = stroke.points[i]
                            cs.lineTo(left + pt.x * wBox, bottom + (1f - pt.y) * hBox)
                        }
                        cs.stroke()
                    }
                } else {
                    val font = PDType1Font.HELVETICA_BOLD
                    val fontSize = if (position == WatermarkPosition.CENTER) {
                        (pw * 0.09f).coerceIn(22f, 56f)
                    } else {
                        (pw * 0.045f).coerceIn(14f, 28f)
                    }
                    val textWidth = runCatching { font.getStringWidth(cleanText) / 1000f * fontSize }
                        .getOrDefault(cleanText.length * fontSize * 0.55f)
                    val (cx, cy) = positionCenter(position, pw, ph, textWidth, fontSize, box.lowerLeftX, box.lowerLeftY)

                    cs.beginText()
                    cs.setFont(font, fontSize)
                    cs.setNonStrokingColor(67f / 255f, 56f / 255f, 202f / 255f)
                    if (position == WatermarkPosition.CENTER) {
                        val angle = Math.toRadians(32.0)
                        val cos = kotlin.math.cos(angle).toFloat()
                        val sin = kotlin.math.sin(angle).toFloat()
                        val tx = cx - (textWidth * 0.5f * cos)
                        val ty = cy - (textWidth * 0.5f * sin)
                        cs.setTextMatrix(Matrix(cos, sin, -sin, cos, tx, ty))
                    } else {
                        cs.setTextMatrix(Matrix.getTranslateInstance(cx - textWidth * 0.5f, cy))
                    }
                    cs.showText(cleanText)
                    cs.endText()
                }
                cs.restoreGraphicsState()
            }
        }
    }

    private fun positionCenter(
        pos: WatermarkPosition,
        pw: Float,
        ph: Float,
        itemW: Float,
        itemH: Float,
        originX: Float,
        originY: Float
    ): Pair<Float, Float> {
        val margin = 28f
        return when (pos) {
            WatermarkPosition.CENTER -> (originX + pw * 0.5f) to (originY + ph * 0.5f)
            WatermarkPosition.TOP_LEFT -> (originX + margin + itemW * 0.5f) to (originY + ph - margin - itemH)
            WatermarkPosition.TOP_RIGHT -> (originX + pw - margin - itemW * 0.5f) to (originY + ph - margin - itemH)
            WatermarkPosition.BOTTOM_LEFT -> (originX + margin + itemW * 0.5f) to (originY + margin + itemH * 0.5f)
            WatermarkPosition.BOTTOM_RIGHT -> (originX + pw - margin - itemW * 0.5f) to (originY + margin + itemH * 0.5f)
        }
    }
}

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
