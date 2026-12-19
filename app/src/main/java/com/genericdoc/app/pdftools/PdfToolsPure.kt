package com.genericdoc.app.pdftools

import com.genericdoc.app.export.PdfBoxPdfGenerator
import com.genericdoc.app.vision.SignatureStroke
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin helpers for page range parsing and PDFBox transformations (unit-testable on JVM without Android).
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
