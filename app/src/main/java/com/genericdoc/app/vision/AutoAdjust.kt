package com.genericdoc.app.vision

import android.graphics.Bitmap
import android.util.Log
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDouble
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class QuadDetectionStrategy {
    CANNY_PRIMARY,
    ADAPTIVE_THRESHOLD,
    CANNY_MORPH_CLOSE,
    FULL_IMAGE_FALLBACK
}

data class ImageContentStats(
    val meanLuma: Double,
    val meanSaturation: Double,
    val colorSpread: Double,
    val darkInkRatio: Double
)

data class AutoAdjustResult(
    val quad: DocumentQuad,
    val isCutOff: Boolean,
    val deskewAngleDegrees: Double,
    val autoRotationDegrees: Int,
    val recommendedFilter: FilterPreset,
    val detectionStrategy: QuadDetectionStrategy,
    val stats: ImageContentStats
)

/**
 * Pipeline de ajuste automático local en dispositivo (OpenCV).
 * Las funciones de evaluación geométrica, recorte, deskew y elección de filtro son puras
 * para verificarse en JVM sin JNI nativo.
 */
object AutoAdjust {
    private const val TAG = "GenericDocAutoAdjust"

    fun safeFallbackQuad(inset: Float = VisionThresholds.FALLBACK_MARGIN_INSET): DocumentQuad {
        val safe = inset.coerceIn(0f, 0.08f)
        return DocumentQuad(
            topLeft = NormalizedPoint(safe, safe),
            topRight = NormalizedPoint(1f - safe, safe),
            bottomRight = NormalizedPoint(1f - safe, 1f - safe),
            bottomLeft = NormalizedPoint(safe, 1f - safe)
        )
    }

    /**
     * Determina si el cuadrilátero detectado toca o queda demasiado cerca del borde de la foto.
     */
    fun isQuadCutOff(
        quad: DocumentQuad,
        tolerance: Float = VisionThresholds.CUT_OFF_EDGE_TOLERANCE
    ): Boolean {
        val safeTol = tolerance.coerceIn(0f, 0.25f)
        val maxBound = 1f - safeTol
        return quad.asList().any { p ->
            p.x <= safeTol || p.x >= maxBound || p.y <= safeTol || p.y >= maxBound
        }
    }

    /**
     * Limita la relación de aspecto estimada de la perspectiva para evitar deformaciones absurdas.
     */
    fun clampAspectRatio(
        rawWidth: Double,
        rawHeight: Double,
        minRatio: Double = VisionThresholds.MIN_ASPECT_RATIO,
        maxRatio: Double = VisionThresholds.MAX_ASPECT_RATIO
    ): Pair<Int, Int> {
        val safeW = rawWidth.coerceAtLeast(64.0)
        val safeH = rawHeight.coerceAtLeast(64.0)
        val ratio = safeW / safeH
        return when {
            ratio < minRatio -> {
                val targetW = max(64, (safeH * minRatio).roundToInt())
                targetW to safeH.roundToInt().coerceAtLeast(64)
            }
            ratio > maxRatio -> {
                val targetH = max(64, (safeW / maxRatio).roundToInt())
                safeW.roundToInt().coerceAtLeast(64) to targetH
            }
            else -> safeW.roundToInt().coerceAtLeast(64) to safeH.roundToInt().coerceAtLeast(64)
        }
    }

    /**
     * Normaliza el ángulo bruto de minAreaRect (rango OpenCV típico [-90, 0] o [0, 90])
     * al giro fino más pequeño en grados y descarta inclinaciones imperceptibles o excesivas.
     */
    fun normalizeDeskewAngle(
        rawAngleDeg: Double,
        minAbsDeg: Double = VisionThresholds.DESKEW_MIN_ANGLE_DEG,
        maxAbsDeg: Double = VisionThresholds.DESKEW_MAX_ANGLE_DEG
    ): Double {
        if (!rawAngleDeg.isFinite()) return 0.0
        var angle = rawAngleDeg
        while (angle <= -45.0) angle += 90.0
        while (angle > 45.0) angle -= 90.0
        val correction = -angle
        val absAngle = abs(correction)
        return if (absAngle in minAbsDeg..maxAbsDeg) correction else 0.0
    }

    /**
     * Heurística conservadora de orientación: solo sugiere girar 90°/270° si el eje vertical
     * del texto/trazos es claramente dominante frente al horizontal con margen de confianza.
     * Si la señal es ambigua, devuelve 0 para no girar páginas por error.
     */
    fun chooseSafeOrientationCorrection(
        horizontalProjectionVar: Double,
        verticalProjectionVar: Double,
        confidenceRatio: Double = VisionThresholds.ORIENTATION_CONFIDENCE_RATIO
    ): Int {
        val h = max(horizontalProjectionVar, 1e-6)
        val v = max(verticalProjectionVar, 1e-6)
        return when {
            // Líneas de texto verticales -> varianza de proyección vertical domina claramente
            v / h >= confidenceRatio -> 90
            else -> 0
        }
    }

    /**
     * Decide el filtro automático según estadísticas de contenido de la página.
     * - Foto / contenido con mucho color o saturación -> VIVID_COLOR.
     * - Poca saturación + texto y usuario eligió B/N como predeterminado -> BLACK_AND_WHITE.
     * - Documento de texto sobre fondo claro -> ENHANCED.
     * - Resto (contenido ambiguo o muy oscuro) -> ORIGINAL.
     */
    fun chooseRecommendedFilter(
        stats: ImageContentStats,
        defaultPreset: FilterPreset = FilterPreset.ENHANCED
    ): FilterPreset {
        val isRichColor = stats.meanSaturation >= VisionThresholds.AUTO_FILTER_COLOR_SAT_THRESHOLD ||
            stats.colorSpread >= VisionThresholds.AUTO_FILTER_COLOR_STD_THRESHOLD
        if (isRichColor) {
            return FilterPreset.VIVID_COLOR
        }

        val hasTextDensity = stats.darkInkRatio in
            VisionThresholds.AUTO_FILTER_DARK_INK_RATIO_MIN..VisionThresholds.AUTO_FILTER_DARK_INK_RATIO_MAX
        if (hasTextDensity &&
            stats.meanSaturation <= VisionThresholds.AUTO_FILTER_LOW_SAT_THRESHOLD &&
            defaultPreset == FilterPreset.BLACK_AND_WHITE
        ) {
            return FilterPreset.BLACK_AND_WHITE
        }

        if (stats.meanLuma >= VisionThresholds.AUTO_FILTER_LIGHT_BG_LUMA &&
            stats.darkInkRatio >= VisionThresholds.AUTO_FILTER_DARK_INK_RATIO_MIN
        ) {
            return FilterPreset.ENHANCED
        }

        return FilterPreset.ORIGINAL
    }

    /**
     * Ejecuta el análisis completo sobre una copia reducida (~900 px en lado largo).
     * Libera todos los `Mat` y bitmaps temporales en `finally`.
     */
    fun analyze(
        bitmap: Bitmap,
        defaultPreset: FilterPreset = FilterPreset.ENHANCED
    ): AutoAdjustResult {
        val fallbackStats = ImageContentStats(
            meanLuma = 180.0,
            meanSaturation = 0.0,
            colorSpread = 0.0,
            darkInkRatio = 0.0
        )
        if (!VisionEngine.ensureInitialized() || bitmap.isRecycled) {
            return AutoAdjustResult(
                quad = safeFallbackQuad(),
                isCutOff = false,
                deskewAngleDegrees = 0.0,
                autoRotationDegrees = 0,
                recommendedFilter = defaultPreset,
                detectionStrategy = QuadDetectionStrategy.FULL_IMAGE_FALLBACK,
                stats = fallbackStats
            )
        }

        val src = Mat()
        val resized = Mat()
        val gray = Mat()
        val bgr = Mat()
        val hsv = Mat()
        try {
            Utils.bitmapToMat(bitmap, src)
            val scale = VisionOpenCvOps.computeScaleFactor(
                src.cols(),
                src.rows(),
                VisionThresholds.AUTO_ADJUST_ANALYSIS_MAX_SIDE_PX
            )
            if (scale < 1.0) {
                Imgproc.resize(
                    src,
                    resized,
                    Size(
                        max(16, (src.cols() * scale).roundToInt()).toDouble(),
                        max(16, (src.rows() * scale).roundToInt()).toDouble()
                    ),
                    0.0,
                    0.0,
                    Imgproc.INTER_AREA
                )
            } else {
                src.copyTo(resized)
            }

            Imgproc.cvtColor(resized, gray, Imgproc.COLOR_RGBA2GRAY)
            Imgproc.cvtColor(resized, bgr, Imgproc.COLOR_RGBA2BGR)
            Imgproc.cvtColor(bgr, hsv, Imgproc.COLOR_BGR2HSV)

            // 1) Estrategia primaria (Canny existente)
            val primaryQuad = VisionOpenCvOps.detectQuadFromGray(gray)
            // 2) Estrategia secundaria (umbral adaptativo + cierre)
            val adaptiveQuad = if (primaryQuad == null) {
                VisionOpenCvOps.detectQuadAdaptiveThreshold(gray)
            } else null
            // 3) Estrategia terciaria (Canny suave + cierre morfológico)
            val morphQuad = if (primaryQuad == null && adaptiveQuad == null) {
                VisionOpenCvOps.detectQuadCannyMorphClose(gray)
            } else null

            val (quad, strategy, cutOff) = when {
                primaryQuad != null -> Triple(primaryQuad, QuadDetectionStrategy.CANNY_PRIMARY, isQuadCutOff(primaryQuad))
                adaptiveQuad != null -> Triple(adaptiveQuad, QuadDetectionStrategy.ADAPTIVE_THRESHOLD, isQuadCutOff(adaptiveQuad))
                morphQuad != null -> Triple(morphQuad, QuadDetectionStrategy.CANNY_MORPH_CLOSE, isQuadCutOff(morphQuad))
                else -> Triple(safeFallbackQuad(), QuadDetectionStrategy.FULL_IMAGE_FALLBACK, false)
            }

            val stats = computeContentStats(gray, bgr, hsv)
            val recommended = chooseRecommendedFilter(stats, defaultPreset)
            val deskew = estimateDeskewAngleFromGray(gray)
            val autoRot = estimateOrientationCorrectionFromGray(gray)

            return AutoAdjustResult(
                quad = quad,
                isCutOff = cutOff,
                deskewAngleDegrees = deskew,
                autoRotationDegrees = autoRot,
                recommendedFilter = recommended,
                detectionStrategy = strategy,
                stats = stats
            )
        } catch (t: Throwable) {
            Log.e(TAG, "Error en análisis AutoAdjust", t)
            return AutoAdjustResult(
                quad = safeFallbackQuad(),
                isCutOff = false,
                deskewAngleDegrees = 0.0,
                autoRotationDegrees = 0,
                recommendedFilter = defaultPreset,
                detectionStrategy = QuadDetectionStrategy.FULL_IMAGE_FALLBACK,
                stats = fallbackStats
            )
        } finally {
            runCatching { src.release() }
            runCatching { resized.release() }
            runCatching { gray.release() }
            runCatching { bgr.release() }
            runCatching { hsv.release() }
        }
    }

    private fun computeContentStats(gray: Mat, bgr: Mat, hsv: Mat): ImageContentStats {
        val meanLuma = Core.mean(gray).`val`[0]
        val meanHsv = Core.mean(hsv)
        val meanSat = meanHsv.`val`[1]

        val meanBgr = MatOfDouble()
        val stdBgr = MatOfDouble()
        val darkMask = Mat()
        try {
            Core.meanStdDev(bgr, meanBgr, stdBgr)
            val sB = stdBgr.get(0, 0)?.get(0) ?: 0.0
            val sG = stdBgr.get(1, 0)?.get(0) ?: 0.0
            val sR = stdBgr.get(2, 0)?.get(0) ?: 0.0
            val mB = meanBgr.get(0, 0)?.get(0) ?: 0.0
            val mG = meanBgr.get(1, 0)?.get(0) ?: 0.0
            val mR = meanBgr.get(2, 0)?.get(0) ?: 0.0
            val avgMean = (mB + mG + mR) / 3.0
            val channelSpread = sqrt(((mB - avgMean) * (mB - avgMean) + (mG - avgMean) * (mG - avgMean) + (mR - avgMean) * (mR - avgMean)) / 3.0)
            val colorSpread = max(channelSpread * 2.0, (sB + sG + sR) / 3.0 * 0.65)

            Imgproc.adaptiveThreshold(
                gray,
                darkMask,
                255.0,
                Imgproc.ADAPTIVE_THRESH_MEAN_C,
                Imgproc.THRESH_BINARY_INV,
                25,
                14.0
            )
            val totalPixels = max(1.0, (gray.rows() * gray.cols()).toDouble())
            val darkRatio = Core.countNonZero(darkMask) / totalPixels

            return ImageContentStats(
                meanLuma = meanLuma,
                meanSaturation = meanSat,
                colorSpread = colorSpread,
                darkInkRatio = darkRatio
            )
        } finally {
            meanBgr.release()
            stdBgr.release()
            darkMask.release()
        }
    }

    private fun estimateDeskewAngleFromGray(gray: Mat): Double {
        val binary = Mat()
        val nonZero = Mat()
        val pts2f = MatOfPoint2f()
        try {
            Imgproc.adaptiveThreshold(
                gray,
                binary,
                255.0,
                Imgproc.ADAPTIVE_THRESH_MEAN_C,
                Imgproc.THRESH_BINARY_INV,
                25,
                15.0
            )
            val total = max(1, gray.rows() * gray.cols())
            val inkPixels = Core.countNonZero(binary)
            if (inkPixels < total * 0.01 || inkPixels > total * 0.55) {
                return 0.0
            }
            Core.findNonZero(binary, nonZero)
            if (nonZero.empty()) return 0.0
            nonZero.convertTo(pts2f, CvType.CV_32F)
            val rect = Imgproc.minAreaRect(pts2f)
            return normalizeDeskewAngle(rect.angle)
        } catch (_: Throwable) {
            return 0.0
        } finally {
            binary.release()
            nonZero.release()
            pts2f.release()
        }
    }

    private fun estimateOrientationCorrectionFromGray(gray: Mat): Int {
        val binary = Mat()
        val rowProj = Mat()
        val colProj = Mat()
        val rowMean = MatOfDouble()
        val rowStd = MatOfDouble()
        val colMean = MatOfDouble()
        val colStd = MatOfDouble()
        try {
            Imgproc.adaptiveThreshold(
                gray,
                binary,
                255.0,
                Imgproc.ADAPTIVE_THRESH_MEAN_C,
                Imgproc.THRESH_BINARY_INV,
                25,
                15.0
            )
            val inkRatio = Core.countNonZero(binary).toDouble() / max(1, gray.rows() * gray.cols()).toDouble()
            if (inkRatio < 0.02 || inkRatio > 0.45) return 0

            Core.reduce(binary, rowProj, 1, Core.REDUCE_AVG, CvType.CV_32F)
            Core.reduce(binary, colProj, 0, Core.REDUCE_AVG, CvType.CV_32F)
            Core.meanStdDev(rowProj, rowMean, rowStd)
            Core.meanStdDev(colProj, colMean, colStd)

            val hVar = (rowStd.get(0, 0)?.get(0) ?: 0.0).let { it * it }
            val vVar = (colStd.get(0, 0)?.get(0) ?: 0.0).let { it * it }
            return chooseSafeOrientationCorrection(hVar, vVar)
        } catch (_: Throwable) {
            return 0
        } finally {
            binary.release()
            rowProj.release()
            colProj.release()
            rowMean.release()
            rowStd.release()
            colMean.release()
            colStd.release()
        }
    }
}
