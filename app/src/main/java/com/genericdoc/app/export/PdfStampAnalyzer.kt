package com.genericdoc.app.export

import android.graphics.Bitmap
import android.graphics.Color
import com.genericdoc.app.ocr.OcrWord
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import kotlin.math.max
import kotlin.math.min

enum class StampCorner {
    BOTTOM_RIGHT,
    BOTTOM_LEFT,
    TOP_RIGHT,
    TOP_LEFT
}

/**
 * Coordinates in Android Canvas / top-left PDF page coordinate system (pt, 1 cm = 28.3465 pt),
 * plus PDF bottom-left coordinates (pdfBottomYPt) for PdfBox.
 */
data class PdfStampPlacement(
    val corner: StampCorner,
    val xPt: Float,
    val topYPt: Float,
    val pdfBottomYPt: Float,
    val sizePt: Float
)

interface PixelDarknessSampler {
    /**
     * Returns ratio [0f..1f] of dark pixels (luminance < threshold) inside normalized bitmap rect [leftNorm..rightNorm, topNorm..bottomNorm].
     */
    fun darkPixelRatio(leftNorm: Float, topNorm: Float, rightNorm: Float, bottomNorm: Float): Float
}

class BitmapPixelDarknessSampler(private val bitmap: Bitmap) : PixelDarknessSampler {
    override fun darkPixelRatio(
        leftNorm: Float,
        topNorm: Float,
        rightNorm: Float,
        bottomNorm: Float
    ): Float {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return 0f
        val x0 = (leftNorm * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
        val x1 = (rightNorm * bitmap.width).toInt().coerceIn(x0 + 1, bitmap.width)
        val y0 = (topNorm * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
        val y1 = (bottomNorm * bitmap.height).toInt().coerceIn(y0 + 1, bitmap.height)

        val stepX = max(1, (x1 - x0) / 28)
        val stepY = max(1, (y1 - y0) / 28)
        var total = 0
        var dark = 0
        var y = y0
        while (y < y1) {
            var x = x0
            while (x < x1) {
                val p = bitmap.getPixel(x, y)
                val r = Color.red(p)
                val g = Color.green(p)
                val b = Color.blue(p)
                val luma = (r * 299 + g * 587 + b * 114) / 1000
                if (luma < 175) dark++
                total++
                x += stepX
            }
            y += stepY
        }
        return if (total == 0) 0f else dark.toFloat() / total.toFloat()
    }
}

object PdfStampAnalyzer {
    const val PT_PER_CM = 72f / 2.54f
    const val MAX_STAMP_CM = 6.0f
    const val MIN_STAMP_CM = 3.0f
    const val MAX_DARK_PIXEL_RATIO = 0.045f
    private const val EDGE_MARGIN_PT = 18f

    fun maxStampSizePt(pageSize: PdfPageSize): Float {
        val absMaxPt = MAX_STAMP_CM * PT_PER_CM
        val a4MinPt = 595.28f
        val pageMinPt = min(pageSize.widthPt.toFloat(), pageSize.heightPt.toFloat())
        val proportional = absMaxPt * (pageMinPt / a4MinPt).coerceAtMost(1f)
        return min(absMaxPt, proportional)
    }

    fun minStampSizePt(pageSize: PdfPageSize): Float {
        val absMinPt = MIN_STAMP_CM * PT_PER_CM
        return min(absMinPt, maxStampSizePt(pageSize) * 0.72f)
    }

    /**
     * Computes placement for the stamp on the last page.
     * Picks the corner with the least content (OCR boxes + dark bitmap pixels),
     * scaling down to [minStampSizePt] if needed, or returns null if all corners overlap content.
     */
    fun findPlacement(
        pageSize: PdfPageSize,
        bitmapWidth: Int,
        bitmapHeight: Int,
        words: List<OcrWord>,
        pixelSampler: PixelDarknessSampler?
    ): PdfStampPlacement? {
        val pageW = pageSize.widthPt.toFloat()
        val pageH = pageSize.heightPt.toFloat()
        val margin = 16f
        val availW = (pageW - margin * 2f).coerceAtLeast(1f)
        val availH = (pageH - margin * 2f).coerceAtLeast(1f)
        val imgW = bitmapWidth.coerceAtLeast(1).toFloat()
        val imgH = bitmapHeight.coerceAtLeast(1).toFloat()
        val scale = min(availW / imgW, availH / imgH)
        val drawW = imgW * scale
        val drawH = imgH * scale
        val offsetX = (pageW - drawW) / 2f
        val offsetY = (pageH - drawH) / 2f

        val wordBoxesPt = words.map { w ->
            val left = offsetX + w.left.coerceIn(0f, imgW) * scale
            val top = offsetY + w.top.coerceIn(0f, imgH) * scale
            val right = offsetX + w.right.coerceIn(0f, imgW) * scale
            val bottom = offsetY + w.bottom.coerceIn(0f, imgH) * scale
            floatArrayOf(left, top, right, bottom)
        }

        val maxPt = maxStampSizePt(pageSize)
        val minPt = minStampSizePt(pageSize)
        val candidateSizes = listOf(
            maxPt,
            (maxPt + minPt) * 0.5f,
            minPt
        ).distinct()

        val corners = listOf(
            StampCorner.BOTTOM_RIGHT,
            StampCorner.BOTTOM_LEFT,
            StampCorner.TOP_RIGHT,
            StampCorner.TOP_LEFT
        )

        var bestPlacement: PdfStampPlacement? = null
        var bestScore = Float.MAX_VALUE

        for (sizePt in candidateSizes) {
            var foundAtThisSize = false
            for (corner in corners) {
                val (xPt, topYPt) = cornerPositionTopLeft(corner, pageW, pageH, sizePt)
                val rightPt = xPt + sizePt
                val bottomPt = topYPt + sizePt

                // Check OCR word box intersection (with 4pt safety pad)
                val pad = 4f
                val hitsOcr = wordBoxesPt.any { box ->
                    box[2] >= xPt - pad &&
                        box[0] <= rightPt + pad &&
                        box[3] >= topYPt - pad &&
                        box[1] <= bottomPt + pad
                }
                if (hitsOcr) continue

                val darkRatio = if (pixelSampler != null && drawW > 0f && drawH > 0f) {
                    val normL = ((xPt - offsetX) / drawW).coerceIn(0f, 1f)
                    val normR = ((rightPt - offsetX) / drawW).coerceIn(0f, 1f)
                    val normT = ((topYPt - offsetY) / drawH).coerceIn(0f, 1f)
                    val normB = ((bottomPt - offsetY) / drawH).coerceIn(0f, 1f)
                    if (normR <= normL || normB <= normT) {
                        0f
                    } else {
                        pixelSampler.darkPixelRatio(normL, normT, normR, normB)
                    }
                } else {
                    0f
                }

                if (darkRatio <= MAX_DARK_PIXEL_RATIO) {
                    val cornerTieBreak = when (corner) {
                        StampCorner.BOTTOM_RIGHT -> 0.0001f
                        StampCorner.BOTTOM_LEFT -> 0.0002f
                        StampCorner.TOP_RIGHT -> 0.0003f
                        StampCorner.TOP_LEFT -> 0.0004f
                    }
                    val score = darkRatio + cornerTieBreak
                    if (score < bestScore) {
                        bestScore = score
                        foundAtThisSize = true
                        val pdfBottomY = (pageH - topYPt - sizePt).coerceAtLeast(EDGE_MARGIN_PT)
                        bestPlacement = PdfStampPlacement(
                            corner = corner,
                            xPt = xPt,
                            topYPt = topYPt,
                            pdfBottomYPt = pdfBottomY,
                            sizePt = sizePt
                        )
                    }
                }
            }
            if (foundAtThisSize && bestPlacement != null) {
                return bestPlacement
            }
        }
        return null
    }

    private fun cornerPositionTopLeft(
        corner: StampCorner,
        pageW: Float,
        pageH: Float,
        sizePt: Float
    ): Pair<Float, Float> {
        return when (corner) {
            StampCorner.TOP_LEFT -> EDGE_MARGIN_PT to EDGE_MARGIN_PT
            StampCorner.TOP_RIGHT -> (pageW - EDGE_MARGIN_PT - sizePt) to EDGE_MARGIN_PT
            StampCorner.BOTTOM_RIGHT -> (pageW - EDGE_MARGIN_PT - sizePt) to (pageH - EDGE_MARGIN_PT - sizePt)
            StampCorner.BOTTOM_LEFT -> EDGE_MARGIN_PT to (pageH - EDGE_MARGIN_PT - sizePt)
        }
    }

    /**
     * Draws the semi-transparent vector GenericDoc stamp and QR code with PdfBox-Android.
     */
    fun drawOnPdfBox(cs: PDPageContentStream, placement: PdfStampPlacement) {
        val matrix = QrMatrixEncoder.encodeOrNull(QrMatrixEncoder.STAMP_URL) ?: return
        val x = placement.xPt
        val yBottom = placement.pdfBottomYPt
        val s = placement.sizePt

        cs.saveGraphicsState()
        cs.setHorizontalScaling(100f)

        val bgAlpha = PDExtendedGraphicsState().apply {
            nonStrokingAlphaConstant = 0.14f
            strokingAlphaConstant = 0.55f
        }
        cs.setGraphicsStateParameters(bgAlpha)
        cs.setNonStrokingColor(67f / 255f, 56f / 255f, 202f / 255f)
        cs.setStrokingColor(67f / 255f, 56f / 255f, 202f / 255f)
        cs.setLineWidth(max(0.9f, s * 0.014f))
        cs.addRect(x, yBottom, s, s)
        cs.fillAndStroke()

        val fgAlpha = PDExtendedGraphicsState().apply {
            nonStrokingAlphaConstant = 0.65f
            strokingAlphaConstant = 0.65f
        }
        cs.setGraphicsStateParameters(fgAlpha)

        val pad = s * 0.07f
        val logoSize = s * 0.14f
        val topY = yBottom + s
        val logoBottom = topY - pad - logoSize
        cs.setNonStrokingColor(109f / 255f, 40f / 255f, 217f / 255f)
        cs.addRect(x + pad, logoBottom, logoSize * 0.8f, logoSize)
        cs.fill()

        val textX = x + pad + logoSize
        val line1H = (s * 0.052f).coerceIn(4.0f, 6.8f)
        val line2H = (s * 0.066f).coerceIn(4.8f, 8.2f)
        cs.setStrokingColor(30f / 255f, 27f / 255f, 75f / 255f)
        cs.setLineCapStyle(1)
        cs.setLineJoinStyle(1)
        drawVectorLabel(
            cs = cs,
            text = "ESCANEADO CON",
            startX = textX,
            baselineY = topY - pad - line1H,
            charH = line1H,
            strokeWidth = max(0.45f, line1H * 0.16f)
        )
        drawVectorLabel(
            cs = cs,
            text = "GENERICDOC",
            startX = textX,
            baselineY = topY - pad - line1H * 1.45f - line2H,
            charH = line2H,
            strokeWidth = max(0.55f, line2H * 0.18f)
        )

        // Full opacity (alpha = 1.0) exclusively for QR quiet zone and QR modules
        val qrOpaqueAlpha = PDExtendedGraphicsState().apply {
            nonStrokingAlphaConstant = 1.0f
            strokingAlphaConstant = 1.0f
        }
        cs.setGraphicsStateParameters(qrOpaqueAlpha)

        val quietModules = QrMatrixEncoder.QUIET_ZONE_MODULES
        val totalModules = matrix.size + quietModules * 2
        val qrOuterSide = s * 0.64f
        val qrOuterX = x + (s - qrOuterSide) / 2f
        val qrOuterBottom = yBottom + s * 0.06f

        cs.setNonStrokingColor(1f, 1f, 1f)
        cs.addRect(qrOuterX, qrOuterBottom, qrOuterSide, qrOuterSide)
        cs.fill()

        val cell = qrOuterSide / totalModules.toFloat()
        val quietOffset = quietModules * cell
        val qrX = qrOuterX + quietOffset
        val qrTop = qrOuterBottom + qrOuterSide - quietOffset

        cs.setNonStrokingColor(0f, 0f, 0f)
        for (r in matrix.indices) {
            for (c in matrix[r].indices) {
                if (matrix[r][c]) {
                    val cx = qrX + c * cell
                    val cy = qrTop - (r + 1) * cell
                    cs.addRect(cx, cy, cell, cell)
                }
            }
        }
        cs.fill()
        cs.restoreGraphicsState()
    }

    /**
     * Renders stamp caption as pure PDF vector paths (moveTo/lineTo/stroke) so no font or
     * extractable text operator (showText) is emitted into the searchable OCR text layer.
     */
    private fun drawVectorLabel(
        cs: PDPageContentStream,
        text: String,
        startX: Float,
        baselineY: Float,
        charH: Float,
        strokeWidth: Float
    ) {
        val charW = charH * 0.62f
        val advance = charW * 1.32f
        cs.setLineWidth(strokeWidth)
        text.uppercase().forEachIndexed { idx, ch ->
            val segs = vectorGlyphSegments(ch)
            if (segs.isNotEmpty()) {
                val ox = startX + idx * advance
                for (seg in segs) {
                    cs.moveTo(ox + seg[0] * charW, baselineY + seg[1] * charH)
                    cs.lineTo(ox + seg[2] * charW, baselineY + seg[3] * charH)
                }
                cs.stroke()
            }
        }
    }

    private fun vectorGlyphSegments(ch: Char): List<FloatArray> = when (ch) {
        'A' -> listOf(
            floatArrayOf(0f, 0f, 0.5f, 1f),
            floatArrayOf(0.5f, 1f, 1f, 0f),
            floatArrayOf(0.2f, 0.42f, 0.8f, 0.42f)
        )
        'C' -> listOf(
            floatArrayOf(1f, 0.85f, 0.25f, 1f),
            floatArrayOf(0.25f, 1f, 0f, 0.5f),
            floatArrayOf(0f, 0.5f, 0.25f, 0f),
            floatArrayOf(0.25f, 0f, 1f, 0.15f)
        )
        'D' -> listOf(
            floatArrayOf(0f, 0f, 0f, 1f),
            floatArrayOf(0f, 1f, 0.7f, 1f),
            floatArrayOf(0.7f, 1f, 1f, 0.65f),
            floatArrayOf(1f, 0.65f, 1f, 0.35f),
            floatArrayOf(1f, 0.35f, 0.7f, 0f),
            floatArrayOf(0.7f, 0f, 0f, 0f)
        )
        'E' -> listOf(
            floatArrayOf(1f, 1f, 0f, 1f),
            floatArrayOf(0f, 1f, 0f, 0f),
            floatArrayOf(0f, 0f, 1f, 0f),
            floatArrayOf(0f, 0.5f, 0.8f, 0.5f)
        )
        'G' -> listOf(
            floatArrayOf(1f, 0.85f, 0.3f, 1f),
            floatArrayOf(0.3f, 1f, 0f, 0.5f),
            floatArrayOf(0f, 0.5f, 0.3f, 0f),
            floatArrayOf(0.3f, 0f, 1f, 0.15f),
            floatArrayOf(1f, 0.15f, 1f, 0.48f),
            floatArrayOf(1f, 0.48f, 0.55f, 0.48f)
        )
        'I' -> listOf(
            floatArrayOf(0.2f, 1f, 0.8f, 1f),
            floatArrayOf(0.5f, 1f, 0.5f, 0f),
            floatArrayOf(0.2f, 0f, 0.8f, 0f)
        )
        'N' -> listOf(
            floatArrayOf(0f, 0f, 0f, 1f),
            floatArrayOf(0f, 1f, 1f, 0f),
            floatArrayOf(1f, 0f, 1f, 1f)
        )
        'O' -> listOf(
            floatArrayOf(0.25f, 1f, 0.75f, 1f),
            floatArrayOf(0.75f, 1f, 1f, 0.65f),
            floatArrayOf(1f, 0.65f, 1f, 0.35f),
            floatArrayOf(1f, 0.35f, 0.75f, 0f),
            floatArrayOf(0.75f, 0f, 0.25f, 0f),
            floatArrayOf(0.25f, 0f, 0f, 0.35f),
            floatArrayOf(0f, 0.35f, 0f, 0.65f),
            floatArrayOf(0f, 0.65f, 0.25f, 1f)
        )
        'R' -> listOf(
            floatArrayOf(0f, 0f, 0f, 1f),
            floatArrayOf(0f, 1f, 0.8f, 1f),
            floatArrayOf(0.8f, 1f, 1f, 0.75f),
            floatArrayOf(1f, 0.75f, 0.8f, 0.5f),
            floatArrayOf(0.8f, 0.5f, 0f, 0.5f),
            floatArrayOf(0.45f, 0.5f, 1f, 0f)
        )
        'S' -> listOf(
            floatArrayOf(0.95f, 0.9f, 0.25f, 1f),
            floatArrayOf(0.25f, 1f, 0f, 0.75f),
            floatArrayOf(0f, 0.75f, 0.25f, 0.52f),
            floatArrayOf(0.25f, 0.52f, 0.75f, 0.48f),
            floatArrayOf(0.75f, 0.48f, 1f, 0.25f),
            floatArrayOf(1f, 0.25f, 0.75f, 0f),
            floatArrayOf(0.75f, 0f, 0.05f, 0.1f)
        )
        else -> emptyList()
    }
}
