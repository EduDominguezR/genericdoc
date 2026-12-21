package com.genericdoc.app.vision

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDouble
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Low-level OpenCV geometry, quality metric, and rotation helpers shared by [VisionEngine].
 */
internal object VisionOpenCvOps {

    fun detectQuadFromGray(gray: Mat): DocumentQuad? {
        val blurred = Mat()
        val edges = Mat()
        val dilated = Mat()
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0))
        val hierarchy = Mat()
        try {
            return detectQuadFromGrayReusable(
                gray = gray,
                blurred = blurred,
                edges = edges,
                dilated = dilated,
                kernel = kernel,
                hierarchy = hierarchy
            )
        } finally {
            blurred.release()
            edges.release()
            dilated.release()
            kernel.release()
            hierarchy.release()
        }
    }

    fun detectQuadFromGrayReusable(
        gray: Mat,
        blurred: Mat,
        edges: Mat,
        dilated: Mat,
        kernel: Mat,
        hierarchy: Mat
    ): DocumentQuad? {
        Imgproc.GaussianBlur(gray, blurred, Size(5.0, 5.0), 0.0)
        Imgproc.Canny(
            blurred,
            edges,
            VisionThresholds.CANNY_THRESHOLD_LOW,
            VisionThresholds.CANNY_THRESHOLD_HIGH
        )
        Imgproc.dilate(edges, dilated, kernel)
        return findBestQuadContour(dilated, gray.cols(), gray.rows(), hierarchy)
    }

    /**
     * Segunda estrategia: umbral adaptativo + cierre morfológico para documentos
     * con bajo contraste o sombras sobre el borde.
     */
    fun detectQuadAdaptiveThreshold(gray: Mat): DocumentQuad? {
        val blurred = Mat()
        val thresh = Mat()
        val closed = Mat()
        val hierarchy = Mat()
        val kernel = Imgproc.getStructuringElement(
            Imgproc.MORPH_RECT,
            Size(VisionThresholds.FALLBACK_MORPH_CLOSE_SIZE, VisionThresholds.FALLBACK_MORPH_CLOSE_SIZE)
        )
        try {
            Imgproc.GaussianBlur(gray, blurred, Size(5.0, 5.0), 0.0)
            Imgproc.adaptiveThreshold(
                blurred,
                thresh,
                255.0,
                Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C,
                Imgproc.THRESH_BINARY_INV,
                VisionThresholds.FALLBACK_ADAPTIVE_BLOCK_SIZE,
                VisionThresholds.FALLBACK_ADAPTIVE_C
            )
            Imgproc.morphologyEx(thresh, closed, Imgproc.MORPH_CLOSE, kernel)
            return findBestQuadContour(closed, gray.cols(), gray.rows(), hierarchy)
        } finally {
            blurred.release()
            thresh.release()
            closed.release()
            hierarchy.release()
            kernel.release()
        }
    }

    /**
     * Tercera estrategia: Canny más sensible + cierre morfológico grande.
     */
    fun detectQuadCannyMorphClose(gray: Mat): DocumentQuad? {
        val blurred = Mat()
        val edges = Mat()
        val closed = Mat()
        val hierarchy = Mat()
        val kernel = Imgproc.getStructuringElement(
            Imgproc.MORPH_RECT,
            Size(VisionThresholds.FALLBACK_MORPH_CLOSE_SIZE, VisionThresholds.FALLBACK_MORPH_CLOSE_SIZE)
        )
        try {
            Imgproc.GaussianBlur(gray, blurred, Size(5.0, 5.0), 0.0)
            Imgproc.Canny(
                blurred,
                edges,
                VisionThresholds.FALLBACK_CANNY_LOW,
                VisionThresholds.FALLBACK_CANNY_HIGH
            )
            Imgproc.morphologyEx(edges, closed, Imgproc.MORPH_CLOSE, kernel)
            return findBestQuadContour(closed, gray.cols(), gray.rows(), hierarchy)
        } finally {
            blurred.release()
            edges.release()
            closed.release()
            hierarchy.release()
            kernel.release()
        }
    }

    private fun findBestQuadContour(
        binary: Mat,
        width: Int,
        height: Int,
        hierarchy: Mat
    ): DocumentQuad? {
        val contours = ArrayList<MatOfPoint>()
        try {
            Imgproc.findContours(
                binary,
                contours,
                hierarchy,
                Imgproc.RETR_EXTERNAL,
                Imgproc.CHAIN_APPROX_SIMPLE
            )

            val imageArea = (width * height).toDouble()
            val minArea = imageArea * VisionThresholds.MIN_DOCUMENT_AREA_RATIO
            var bestArea = 0.0
            var bestQuad: Array<Point>? = null

            for (contour in contours) {
                val area = Imgproc.contourArea(contour)
                if (area < minArea || area <= bestArea) continue

                val contour2f = MatOfPoint2f(*contour.toArray())
                val approx2f = MatOfPoint2f()
                val approxInt = MatOfPoint()
                try {
                    val peri = Imgproc.arcLength(contour2f, true)
                    Imgproc.approxPolyDP(
                        contour2f,
                        approx2f,
                        VisionThresholds.QUAD_APPROX_EPSILON_FACTOR * peri,
                        true
                    )
                    val pts = approx2f.toArray()
                    if (pts.size == 4) {
                        approx2f.convertTo(approxInt, CvType.CV_32S)
                        if (Imgproc.isContourConvex(approxInt)) {
                            bestArea = area
                            bestQuad = pts
                        }
                    }
                } finally {
                    contour2f.release()
                    approx2f.release()
                    approxInt.release()
                }
            }

            val quadPts = bestQuad ?: return null
            return orderAndNormalizeQuad(quadPts, width.toFloat(), height.toFloat())
        } finally {
            contours.forEach { it.release() }
        }
    }

    private fun orderAndNormalizeQuad(
        pts: Array<Point>,
        width: Float,
        height: Float
    ): DocumentQuad {
        val sortedBySum = pts.sortedBy { it.x + it.y }
        val topLeft = sortedBySum.first()
        val bottomRight = sortedBySum.last()
        val remaining = pts.filter { it !== topLeft && it !== bottomRight }
        val sortedByDiff = remaining.sortedBy { it.y - it.x }
        val topRight = sortedByDiff.first()
        val bottomLeft = sortedByDiff.last()

        fun norm(p: Point) = NormalizedPoint(
            x = (p.x.toFloat() / width).coerceIn(0f, 1f),
            y = (p.y.toFloat() / height).coerceIn(0f, 1f)
        )

        return DocumentQuad(
            topLeft = norm(topLeft),
            topRight = norm(topRight),
            bottomRight = norm(bottomRight),
            bottomLeft = norm(bottomLeft)
        )
    }

    fun computeLaplacianVariance(gray: Mat): Double {
        val lap = Mat()
        val mean = MatOfDouble()
        val stdDev = MatOfDouble()
        try {
            return computeLaplacianVarianceReusable(gray, lap, mean, stdDev)
        } finally {
            lap.release()
            mean.release()
            stdDev.release()
        }
    }

    fun computeLaplacianVarianceReusable(
        gray: Mat,
        lap: Mat,
        mean: MatOfDouble,
        stdDev: MatOfDouble
    ): Double {
        Imgproc.Laplacian(gray, lap, CvType.CV_64F)
        Core.meanStdDev(lap, mean, stdDev)
        val sigma = stdDev.get(0, 0)?.get(0) ?: 0.0
        return sigma * sigma
    }

    fun computeShadowGridRange(gray: Mat, quad: DocumentQuad?): Double {
        val roiRect = if (quad != null) {
            val xs = quad.asList().map { it.x }
            val ys = quad.asList().map { it.y }
            val left = ((xs.minOrNull() ?: 0f) * gray.cols()).roundToInt().coerceIn(0, gray.cols() - 1)
            val top = ((ys.minOrNull() ?: 0f) * gray.rows()).roundToInt().coerceIn(0, gray.rows() - 1)
            val right = ((xs.maxOrNull() ?: 1f) * gray.cols()).roundToInt().coerceIn(left + 1, gray.cols())
            val bottom = ((ys.maxOrNull() ?: 1f) * gray.rows()).roundToInt().coerceIn(top + 1, gray.rows())
            Rect(left, top, max(3, right - left), max(3, bottom - top))
        } else {
            Rect(
                gray.cols() / 6,
                gray.rows() / 6,
                max(3, (gray.cols() * 2) / 3),
                max(3, (gray.rows() * 2) / 3)
            )
        }

        val roi = Mat(gray, roiRect)
        try {
            val grid = VisionThresholds.SHADOW_GRID_SIZE
            val cellW = max(1, roi.cols() / grid)
            val cellH = max(1, roi.rows() / grid)
            var minCell = 255.0
            var maxCell = 0.0

            for (row in 0 until grid) {
                for (col in 0 until grid) {
                    val x = col * cellW
                    val y = row * cellH
                    val w = min(cellW, roi.cols() - x)
                    val h = min(cellH, roi.rows() - y)
                    if (w <= 0 || h <= 0) continue
                    val cell = Mat(roi, Rect(x, y, w, h))
                    val mean = try {
                        Core.mean(cell).`val`[0]
                    } finally {
                        cell.release()
                    }
                    minCell = min(minCell, mean)
                    maxCell = max(maxCell, mean)
                }
            }
            return (maxCell - minCell).coerceAtLeast(0.0)
        } finally {
            roi.release()
        }
    }

    fun applyRotation(src: Mat, dst: Mat, degrees: Int): Mat {
        val norm = ((degrees % 360) + 360) % 360
        return when (norm) {
            90 -> {
                Core.rotate(src, dst, Core.ROTATE_90_CLOCKWISE)
                dst
            }
            180 -> {
                Core.rotate(src, dst, Core.ROTATE_180)
                dst
            }
            270 -> {
                Core.rotate(src, dst, Core.ROTATE_90_COUNTERCLOCKWISE)
                dst
            }
            else -> src
        }
    }

    fun computeScaleFactor(width: Int, height: Int, maxSide: Int): Double {
        val longest = max(width, height)
        return if (longest > maxSide) maxSide.toDouble() / longest.toDouble() else 1.0
    }
}
