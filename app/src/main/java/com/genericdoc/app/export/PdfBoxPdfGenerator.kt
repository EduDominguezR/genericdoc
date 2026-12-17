package com.genericdoc.app.export

import android.graphics.Bitmap
import android.util.Log
import androidx.annotation.StringRes
import com.genericdoc.app.R
import com.genericdoc.app.ocr.OcrWord
import com.genericdoc.app.vision.BitmapLifecycle
import com.genericdoc.app.vision.CaptureResolutionHelper
import com.genericdoc.app.vision.PdfCompression
import com.genericdoc.app.vision.VisionEngine
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.util.Matrix
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.Normalizer
import kotlin.math.max
import kotlin.math.min

enum class PdfPageSize(
    @StringRes val labelRes: Int,
    val widthPt: Double,
    val heightPt: Double,
    val storageName: String
) {
    A4(R.string.page_size_a4, 595.28, 841.89, "A4"),
    A5(R.string.page_size_a5, 419.53, 595.28, "A5"),
    LETTER(R.string.page_size_letter, 612.0, 792.0, "Letter"),
    LEGAL(R.string.page_size_legal, 612.0, 1008.0, "Legal")
}

data class PdfPageInput(
    val bitmap: Bitmap? = null,
    val imageFile: File? = null,
    val words: List<OcrWord> = emptyList(),
    val bitmapWidth: Int = bitmap?.width ?: 0,
    val bitmapHeight: Int = bitmap?.height ?: 0
)

data class PdfGenerationResult(
    val bytes: ByteArray,
    val engineLabel: String
)

data class PdfFileGenerationResult(
    val file: File,
    val byteCount: Long,
    val engineLabel: String
)

data class PdfImagePlacement(
    val pageWidthPt: Float,
    val pageHeightPt: Float,
    val imgLeftPt: Float,
    val imgBottomPt: Float,
    val drawWidthPt: Float,
    val drawHeightPt: Float,
    val scale: Float
)

data class PdfOcrWordLayout(
    val text: String,
    val pdfX: Float,
    val pdfBaselineY: Float,
    val fontSizePt: Float,
    val horizontalScalePct: Float,
    val boxLeftPt: Float,
    val boxBottomPt: Float,
    val boxWidthPt: Float,
    val boxHeightPt: Float
)

object PdfBoxPdfGenerator {
    private val combiningMarks = Regex("\\p{InCombiningDiacriticalMarks}+")

    fun sanitizeWinAnsi(input: String): String {
        if (input.isEmpty()) return ""
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                '\n', '\r', '\t' -> sb.append(' ')
                '\u20AC' -> sb.append('€') // Euro exists in WinAnsiEncoding (0x80)
                '\u201C', '\u201D', '\u00AB', '\u00BB' -> sb.append('"')
                '\u2018', '\u2019', '\u2032' -> sb.append('\'')
                '\u2013', '\u2014', '\u2212' -> sb.append('-')
                '\u2026' -> sb.append("...")
                '\u2022' -> sb.append('*')
                '\u00A0' -> sb.append(' ')
                else -> {
                    val code = ch.code
                    if (code in 32..126 || code in 160..255) {
                        sb.append(ch)
                    } else {
                        val decomposed = Normalizer.normalize(ch.toString(), Normalizer.Form.NFD)
                        val stripped = combiningMarks.replace(decomposed, "")
                        val fallback = stripped.firstOrNull { c ->
                            c.code in 32..126 || c.code in 160..255
                        }
                        if (fallback != null) {
                            sb.append(fallback)
                        } else if (!ch.isISOControl()) {
                            sb.append('?')
                        }
                    }
                }
            }
        }
        return sb.toString()
    }

    fun filterEncodableForFont(text: String, font: PDFont = PDType1Font.HELVETICA): String {
        val pre = sanitizeWinAnsi(text).trim()
        if (pre.isEmpty()) return ""
        val sb = StringBuilder(pre.length)
        for (ch in pre) {
            val s = ch.toString()
            val canEncode = runCatching {
                font.encode(s)
                true
            }.getOrDefault(false)
            if (canEncode) {
                sb.append(ch)
            } else {
                val base = combiningMarks.replace(
                    Normalizer.normalize(s, Normalizer.Form.NFD),
                    ""
                )
                val ascii = base.firstOrNull { c ->
                    runCatching {
                        font.encode(c.toString())
                        true
                    }.getOrDefault(false)
                }
                if (ascii != null) {
                    sb.append(ascii)
                } else if (ch != ' ') {
                    sb.append('?')
                }
            }
        }
        return sb.toString().trim()
    }

    fun encodePageJpegForCompression(
        bitmap: Bitmap,
        compression: PdfCompression
    ): Triple<ByteArray, Int, Int> {
        check(!bitmap.isRecycled) { "No se puede comprimir un bitmap ya liberado para PDF." }
        val dims = CaptureResolutionHelper.computeScaledDimensions(
            width = bitmap.width,
            height = bitmap.height,
            maxLongSidePx = compression.maxLongSidePx
        )
        val scaled = if (dims.width != bitmap.width || dims.height != bitmap.height) {
            Bitmap.createScaledBitmap(bitmap, dims.width, dims.height, true)
        } else {
            bitmap
        }
        return try {
            check(!scaled.isRecycled) { "Bitmap escalado ya liberado para PDF." }
            val jpegOut = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, compression.jpegQuality, jpegOut)
            val w = scaled.width
            val h = scaled.height
            Triple(jpegOut.toByteArray(), w, h)
        } finally {
            BitmapLifecycle.recycleIfNotIn(scaled, bitmap)
        }
    }

    fun computeImagePlacement(
        origW: Int,
        origH: Int,
        pageSize: PdfPageSize,
        marginPt: Float = 16f
    ): PdfImagePlacement {
        val pageW = pageSize.widthPt.toFloat()
        val pageH = pageSize.heightPt.toFloat()
        val safeOrigW = origW.coerceAtLeast(1).toFloat()
        val safeOrigH = origH.coerceAtLeast(1).toFloat()
        val availW = (pageW - marginPt * 2f).coerceAtLeast(1f)
        val availH = (pageH - marginPt * 2f).coerceAtLeast(1f)
        val scale = min(availW / safeOrigW, availH / safeOrigH)
        val drawW = safeOrigW * scale
        val drawH = safeOrigH * scale
        val imgLeft = (pageW - drawW) / 2f
        val imgBottom = (pageH - drawH) / 2f
        return PdfImagePlacement(
            pageWidthPt = pageW,
            pageHeightPt = pageH,
            imgLeftPt = imgLeft,
            imgBottomPt = imgBottom,
            drawWidthPt = drawW,
            drawHeightPt = drawH,
            scale = scale
        )
    }

    /**
     * Converts an OCR word box from top-down source image pixels to bottom-up PDF page points
     * matching [placement], computing exact baseline, font height, and horizontal width scale.
     */
    fun computeOcrWordLayout(
        word: OcrWord,
        origW: Int,
        origH: Int,
        placement: PdfImagePlacement,
        font: PDFont = PDType1Font.HELVETICA
    ): PdfOcrWordLayout? {
        val cleanWord = filterEncodableForFont(word.text, font)
        if (cleanWord.isEmpty()) return null

        val maxW = origW.coerceAtLeast(1).toFloat()
        val maxH = origH.coerceAtLeast(1).toFloat()
        val srcLeft = word.left.coerceIn(0f, maxW)
        val srcRight = word.right.coerceIn(srcLeft, maxW)
        val srcTop = word.top.coerceIn(0f, maxH)
        val srcBottom = word.bottom.coerceIn(srcTop, maxH)

        val imgTopPt = placement.imgBottomPt + placement.drawHeightPt
        val boxLeftPt = placement.imgLeftPt + srcLeft * placement.scale
        val boxRightPt = placement.imgLeftPt + srcRight * placement.scale
        val boxTopPt = imgTopPt - srcTop * placement.scale
        val boxBottomPt = imgTopPt - srcBottom * placement.scale

        val boxWidthPt = max(1f, boxRightPt - boxLeftPt)
        val boxHeightPt = max(1f, boxTopPt - boxBottomPt)
        val fontSizePt = (boxHeightPt * 0.85f).coerceIn(2f, placement.drawHeightPt)
        val pdfBaselineY = (boxBottomPt + boxHeightPt * 0.15f)
            .coerceIn(placement.imgBottomPt, imgTopPt)

        val unscaledWidthPt = runCatching {
            (font.getStringWidth(cleanWord) / 1000f) * fontSizePt
        }.getOrDefault(cleanWord.length * fontSizePt * 0.55f).coerceAtLeast(0.5f)
        val hScalePct = ((boxWidthPt / unscaledWidthPt) * 100f).coerceIn(10f, 800f)

        return PdfOcrWordLayout(
            text = cleanWord,
            pdfX = boxLeftPt,
            pdfBaselineY = pdfBaselineY,
            fontSizePt = fontSizePt,
            horizontalScalePct = hScalePct,
            boxLeftPt = boxLeftPt,
            boxBottomPt = boxBottomPt,
            boxWidthPt = boxWidthPt,
            boxHeightPt = boxHeightPt
        )
    }

    fun writeOcrTextLayer(
        cs: PDPageContentStream,
        words: List<OcrWord>,
        origW: Int,
        origH: Int,
        placement: PdfImagePlacement,
        font: PDFont = PDType1Font.HELVETICA
    ) {
        if (words.isEmpty()) return
        cs.saveGraphicsState()
        cs.setRenderingMode(RenderingMode.NEITHER)
        cs.beginText()
        for (word in words) {
            val layout = computeOcrWordLayout(
                word = word,
                origW = origW,
                origH = origH,
                placement = placement,
                font = font
            ) ?: continue
            cs.setFont(font, layout.fontSizePt)
            cs.setHorizontalScaling(layout.horizontalScalePct)
            cs.setTextMatrix(Matrix.getTranslateInstance(layout.pdfX, layout.pdfBaselineY))
            cs.showText(layout.text)
        }
        cs.endText()
        cs.setHorizontalScaling(100f)
        cs.setRenderingMode(RenderingMode.FILL)
        cs.restoreGraphicsState()
    }

    /**
     * Generates a searchable PDF using PdfBox-Android directly into [outputFile].
     * Uses temp-file scratch memory and processes strictly one page at a time to bound RAM.
     */
    fun buildSearchablePdfToFile(
        pages: List<PdfPageInput>,
        pageSize: PdfPageSize,
        includeOcrLayer: Boolean,
        outputFile: File,
        compression: PdfCompression = PdfCompression.BALANCED,
        stampPlacement: PdfStampPlacement? = null
    ): PdfFileGenerationResult {
        require(pages.isNotEmpty()) { "Se requiere al menos una página para generar el PDF." }
        outputFile.parentFile?.let { if (!it.exists()) it.mkdirs() }

        val doc = PDDocument(MemoryUsageSetting.setupTempFileOnly())
        try {
            val font = PDType1Font.HELVETICA

            pages.forEachIndexed { pageIndex, input ->
                var ownedBitmap: Bitmap? = null
                val sourceBmp = input.bitmap ?: run {
                    val file = input.imageFile
                        ?: throw IllegalStateException("Falta imagen de origen en página ${pageIndex + 1}.")
                    val decoded = VisionEngine.decodeFileFullResSafe(file.absolutePath)
                        ?: throw IllegalStateException("No se pudo decodificar la página ${pageIndex + 1}.")
                    ownedBitmap = decoded
                    decoded
                }

                val origW = (if (input.bitmapWidth > 0) input.bitmapWidth else sourceBmp.width).coerceAtLeast(1)
                val origH = (if (input.bitmapHeight > 0) input.bitmapHeight else sourceBmp.height).coerceAtLeast(1)

                val (jpegBytes, _, _) = try {
                    encodePageJpegForCompression(sourceBmp, compression)
                } finally {
                    BitmapLifecycle.recycleIfNotIn(ownedBitmap, input.bitmap)
                }

                val placement = computeImagePlacement(origW, origH, pageSize)
                val pdPage = PDPage(PDRectangle(placement.pageWidthPt, placement.pageHeightPt))
                doc.addPage(pdPage)
                val pdImage = JPEGFactory.createFromByteArray(doc, jpegBytes)

                PDPageContentStream(doc, pdPage).use { cs ->
                    cs.drawImage(
                        pdImage,
                        placement.imgLeftPt,
                        placement.imgBottomPt,
                        placement.drawWidthPt,
                        placement.drawHeightPt
                    )

                    if (includeOcrLayer && input.words.isNotEmpty()) {
                        writeOcrTextLayer(
                            cs = cs,
                            words = input.words,
                            origW = origW,
                            origH = origH,
                            placement = placement,
                            font = font
                        )
                    }

                    if (pageIndex == pages.lastIndex && stampPlacement != null) {
                        runCatching {
                            PdfStampAnalyzer.drawOnPdfBox(cs, stampPlacement)
                        }.onFailure { err ->
                            runCatching { Log.w("PdfBoxPdfGenerator", "Se omite el sello del PDF por error al dibujarlo.", err) }
                        }
                    }
                }
            }

            doc.save(outputFile)
            val engineSummary = buildString {
                append("PdfBox (${pageSize.storageName}, ${compression.name}")
                if (includeOcrLayer) append(", OCR")
                if (stampPlacement != null) append(", stamp")
                append(")")
            }
            return PdfFileGenerationResult(
                file = outputFile,
                byteCount = outputFile.length(),
                engineLabel = engineSummary
            )
        } finally {
            runCatching { doc.close() }
        }
    }

    fun buildSearchablePdf(
        pages: List<PdfPageInput>,
        pageSize: PdfPageSize,
        includeOcrLayer: Boolean,
        compression: PdfCompression = PdfCompression.BALANCED,
        stampPlacement: PdfStampPlacement? = null
    ): PdfGenerationResult {
        val tempFile = File.createTempFile("genericdoc_pdf_", ".pdf")
        return try {
            val fileResult = buildSearchablePdfToFile(
                pages = pages,
                pageSize = pageSize,
                includeOcrLayer = includeOcrLayer,
                outputFile = tempFile,
                compression = compression,
                stampPlacement = stampPlacement
            )
            PdfGenerationResult(
                bytes = fileResult.file.readBytes(),
                engineLabel = fileResult.engineLabel
            )
        } finally {
            runCatching { tempFile.delete() }
        }
    }
}
