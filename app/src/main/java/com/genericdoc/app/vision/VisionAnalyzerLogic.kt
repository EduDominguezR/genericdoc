package com.genericdoc.app.vision

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class PointF2D(val x: Float, val y: Float)

/**
 * Logica pura de evaluacion de calidad y ordenamiento geometrico.
 * Independiente de JNI/OpenCV para ser verificable con pruebas unitarias JVM.
 */
object VisionAnalyzerLogic {
    fun evaluateQualityWarning(
        hasQuad: Boolean,
        meanLuma: Double,
        laplacianVariance: Double,
        shadowRange: Double
    ): QualityWarning {
        return when {
            !hasQuad -> QualityWarning.NO_DOCUMENT
            meanLuma < VisionThresholds.LOW_LIGHT_MEAN_LUMA -> QualityWarning.LOW_LIGHT
            laplacianVariance < VisionThresholds.BLUR_LAPLACIAN_VARIANCE_THRESHOLD -> QualityWarning.BLURRY
            shadowRange > VisionThresholds.SHADOW_MAX_MIN_DIFF_THRESHOLD -> QualityWarning.SHADOW
            else -> QualityWarning.NONE
        }
    }

    /**
     * Calcula el rango (max - min) en una cuadricula 3x3 sobre una matriz de luminancia 0..255.
     */
    fun computeShadowGridRangeFromLuma(
        luma: DoubleArray,
        width: Int,
        height: Int,
        quad: DocumentQuad?
    ): Double {
        if (width <= 0 || height <= 0 || luma.size < width * height) return 0.0
        val left = if (quad != null) {
            (quad.asList().minOf { it.x } * width).toInt().coerceIn(0, width - 1)
        } else {
            width / 6
        }
        val top = if (quad != null) {
            (quad.asList().minOf { it.y } * height).toInt().coerceIn(0, height - 1)
        } else {
            height / 6
        }
        val right = if (quad != null) {
            (quad.asList().maxOf { it.x } * width).toInt().coerceIn(left + 1, width)
        } else {
            max(left + 3, (width * 5) / 6)
        }
        val bottom = if (quad != null) {
            (quad.asList().maxOf { it.y } * height).toInt().coerceIn(top + 1, height)
        } else {
            max(top + 3, (height * 5) / 6)
        }

        val roiW = max(3, right - left)
        val roiH = max(3, bottom - top)
        val grid = VisionThresholds.SHADOW_GRID_SIZE
        val cellW = max(1, roiW / grid)
        val cellH = max(1, roiH / grid)

        var minCell = 255.0
        var maxCell = 0.0

        for (row in 0 until grid) {
            for (col in 0 until grid) {
                val startX = left + col * cellW
                val startY = top + row * cellH
                val endX = min(right, startX + cellW)
                val endY = min(bottom, startY + cellH)
                if (endX <= startX || endY <= startY) continue

                var sum = 0.0
                var count = 0
                for (y in startY until endY) {
                    val rowOffset = y * width
                    for (x in startX until endX) {
                        sum += luma[rowOffset + x]
                        count++
                    }
                }
                if (count > 0) {
                    val cellMean = sum / count
                    minCell = min(minCell, cellMean)
                    maxCell = max(maxCell, cellMean)
                }
            }
        }
        return (maxCell - minCell).coerceAtLeast(0.0)
    }

    /**
     * Calcula la varianza del Laplaciano 3x3 sobre luminancia en escala 0..255.
     */
    fun computeLaplacianVarianceFromLuma(
        luma: DoubleArray,
        width: Int,
        height: Int
    ): Double {
        if (width < 3 || height < 3 || luma.size < width * height) return 0.0
        var count = 0
        var sum = 0.0
        var sumSq = 0.0
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val idx = row + x
                val lap = (
                    luma[idx - width] +
                        luma[idx + width] +
                        luma[idx - 1] +
                        luma[idx + 1] -
                        4.0 * luma[idx]
                    )
                sum += lap
                sumSq += lap * lap
                count++
            }
        }
        if (count == 0) return 0.0
        val mean = sum / count
        return (sumSq / count - mean * mean).coerceAtLeast(0.0)
    }

    /**
     * Ordena 4 vertices arbitrarios como topLeft, topRight, bottomRight, bottomLeft y normaliza [0..1].
     */
    fun orderAndNormalizeQuad(
        points: List<PointF2D>,
        width: Float,
        height: Float
    ): DocumentQuad {
        require(points.size == 4) { "Se requieren exactamente 4 vertices" }
        val sortedBySum = points.sortedBy { it.x + it.y }
        val topLeft = sortedBySum.first()
        val bottomRight = sortedBySum.last()
        val remaining = points.filter { it !== topLeft && it !== bottomRight }
        val sortedByDiff = remaining.sortedBy { it.y - it.x }
        val topRight = sortedByDiff.first()
        val bottomLeft = sortedByDiff.last()

        fun norm(p: PointF2D) = NormalizedPoint(
            x = (p.x / width).coerceIn(0f, 1f),
            y = (p.y / height).coerceIn(0f, 1f)
        )

        return DocumentQuad(
            topLeft = norm(topLeft),
            topRight = norm(topRight),
            bottomRight = norm(bottomRight),
            bottomLeft = norm(bottomLeft)
        )
    }

    /**
     * Detecta un cuadrilatero de hoja clara sobre fondo oscuro usando proyeccion de bordes
     * como respaldo puro JVM verificable en pruebas unitarias sin OpenCV nativo.
     */
    fun detectBrightSheetQuadFromLuma(
        luma: DoubleArray,
        width: Int,
        height: Int,
        brightThreshold: Double = 150.0
    ): DocumentQuad? {
        if (width < 16 || height < 16 || luma.size < width * height) return null
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        var brightCount = 0

        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                if (luma[row + x] >= brightThreshold) {
                    brightCount++
                    if (x < minX) minX = x
                    if (y < minY) minY = y
                    if (x > maxX) maxX = x
                    if (y > maxY) maxY = y
                }
            }
        }
        val boxArea = if (maxX > minX && maxY > minY) (maxX - minX) * (maxY - minY) else 0
        val totalArea = width * height
        if (boxArea < totalArea * VisionThresholds.MIN_DOCUMENT_AREA_RATIO) return null
        if (abs(brightCount.toDouble() / boxArea) < 0.45) return null

        return orderAndNormalizeQuad(
            listOf(
                PointF2D(minX.toFloat(), minY.toFloat()),
                PointF2D(maxX.toFloat(), minY.toFloat()),
                PointF2D(maxX.toFloat(), maxY.toFloat()),
                PointF2D(minX.toFloat(), maxY.toFloat())
            ),
            width.toFloat(),
            height.toFloat()
        )
    }
}
