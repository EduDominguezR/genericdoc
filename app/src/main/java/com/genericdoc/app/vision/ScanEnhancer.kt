package com.genericdoc.app.vision

import android.graphics.Bitmap
import android.util.Log
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Mejora de imagen en dispositivo con OpenCV al estilo escáner de documentos.
 * Las funciones de cálculo de parámetros y dimensiones son puras y testeables en JVM.
 */
object ScanEnhancer {
    private const val TAG = "GenericDocEnhancer"

    const val PREVIEW_MAX_SIDE_PX = 1200
    const val EXPORT_MAX_SIDE_PX = 4096
    const val THUMBNAIL_MAX_SIDE_PX = 180
    const val BACKGROUND_ESTIMATE_MAX_SIDE_PX = 400

    const val MIN_INTENSITY = 0
    const val MAX_INTENSITY = 100
    const val DEFAULT_INTENSITY = 100

    const val BW_MIN_BLOCK_SIZE = 31
    const val BW_MAX_BLOCK_SIZE = 51

    data class MagicColorParams(
        val shadowStrength: Double,
        val claheClipLimit: Double,
        val unsharpAmount: Double,
        val whiteBalanceStrength: Double
    )

    data class CleanGrayParams(
        val shadowStrength: Double,
        val contrastGain: Double,
        val brightnessBoost: Double
    )

    data class BwParams(
        val shadowStrength: Double,
        val blockSize: Int,
        val adaptiveC: Double,
        val morphOpenSize: Int
    )

    data class EnhancedPlusParams(
        val shadowStrength: Double,
        val whiteBalanceStrength: Double,
        val claheClipLimit: Double,
        val unsharpAmount: Double,
        val whiteClipGain: Double
    )

    data class ShadowFreeParams(
        val shadowStrength: Double
    )

    data class ReceiptParams(
        val shadowStrength: Double,
        val contrastGain: Double,
        val blockSize: Int,
        val adaptiveC: Double,
        val softBlendWeight: Double
    )

    data class PencilWhiteboardParams(
        val shadowStrength: Double,
        val claheClipLimit: Double,
        val unsharpAmount: Double,
        val contrastGain: Double
    )

    data class VividColorParams(
        val whiteBalanceStrength: Double,
        val saturationScale: Double,
        val contrastGain: Double,
        val unsharpAmount: Double
    )

    fun clampIntensity(intensity: Int): Int = intensity.coerceIn(MIN_INTENSITY, MAX_INTENSITY)

    fun supportsIntensity(preset: FilterPreset): Boolean = preset != FilterPreset.ORIGINAL

    fun ensureOddInRange(value: Int, minOdd: Int, maxOdd: Int): Int {
        val safeMin = if (minOdd % 2 == 0) minOdd + 1 else minOdd
        val safeMax = if (maxOdd % 2 == 0) maxOdd - 1 else maxOdd
        val clamped = value.coerceIn(safeMin, safeMax)
        return if (clamped % 2 == 0) {
            if (clamped + 1 <= safeMax) clamped + 1 else clamped - 1
        } else {
            clamped
        }
    }

    fun computeSafeDimensions(width: Int, height: Int, maxLongSidePx: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0 || maxLongSidePx <= 0) return 1 to 1
        val longSide = max(width, height)
        if (longSide <= maxLongSidePx) return width to height
        val scale = maxLongSidePx.toDouble() / longSide.toDouble()
        val w = max(1, (width * scale).roundToInt())
        val h = max(1, (height * scale).roundToInt())
        return w to h
    }

    fun computeBackgroundKernelSize(bgWidth: Int, bgHeight: Int): Int {
        val minSide = max(1, min(bgWidth, bgHeight))
        val raw = (minSide / 16).coerceAtLeast(7)
        return ensureOddInRange(raw, 7, 31)
    }

    fun computeMagicColorParams(intensity: Int): MagicColorParams {
        val t = clampIntensity(intensity) / 100.0
        return MagicColorParams(
            shadowStrength = 0.25 + 0.70 * t,
            claheClipLimit = 1.1 + 1.9 * t,
            unsharpAmount = 0.12 + 0.42 * t,
            whiteBalanceStrength = 0.20 + 0.75 * t
        )
    }

    fun computeCleanGrayParams(intensity: Int): CleanGrayParams {
        val t = clampIntensity(intensity) / 100.0
        return CleanGrayParams(
            shadowStrength = 0.30 + 0.68 * t,
            contrastGain = 1.0 + 0.38 * t,
            brightnessBoost = 4.0 + 12.0 * t
        )
    }

    fun computeBwParams(intensity: Int, imageWidth: Int, imageHeight: Int): BwParams {
        val t = clampIntensity(intensity) / 100.0
        val minSide = max(1, min(imageWidth, imageHeight))
        val rawBlock = if (minSide < 600) {
            BW_MIN_BLOCK_SIZE
        } else {
            (BW_MIN_BLOCK_SIZE + (minSide / 120)).coerceIn(BW_MIN_BLOCK_SIZE, BW_MAX_BLOCK_SIZE)
        }
        val blockSize = ensureOddInRange(rawBlock, BW_MIN_BLOCK_SIZE, BW_MAX_BLOCK_SIZE)
        // Intensidad mayor -> fondo más limpio (C más alto), manteniendo trazo legible.
        val adaptiveC = 6.0 + 14.0 * t
        val shadowStrength = 0.45 + 0.55 * t
        val morphOpenSize = if (minSide >= 900) 2 else 2
        return BwParams(
            shadowStrength = shadowStrength,
            blockSize = blockSize,
            adaptiveC = adaptiveC,
            morphOpenSize = morphOpenSize
        )
    }

    fun computeEnhancedPlusParams(intensity: Int): EnhancedPlusParams {
        val t = clampIntensity(intensity) / 100.0
        return EnhancedPlusParams(
            shadowStrength = 0.55 + 0.45 * t,
            whiteBalanceStrength = 0.45 + 0.50 * t,
            claheClipLimit = 1.6 + (VisionThresholds.ENHANCED_PLUS_CLAHE_CLIP_LIMIT - 1.6) * t,
            unsharpAmount = 0.35 + 0.65 * t,
            whiteClipGain = 1.04 + 0.14 * t
        )
    }

    fun computeShadowFreeParams(intensity: Int): ShadowFreeParams {
        val t = clampIntensity(intensity) / 100.0
        return ShadowFreeParams(shadowStrength = 0.25 + 0.75 * t)
    }

    fun computeReceiptParams(intensity: Int, imageWidth: Int, imageHeight: Int): ReceiptParams {
        val t = clampIntensity(intensity) / 100.0
        val minSide = max(1, min(imageWidth, imageHeight))
        val rawBlock = VisionThresholds.RECEIPT_MIN_BLOCK_SIZE + (minSide / 140)
        val blockSize = ensureOddInRange(
            rawBlock,
            VisionThresholds.RECEIPT_MIN_BLOCK_SIZE,
            VisionThresholds.RECEIPT_MAX_BLOCK_SIZE
        )
        return ReceiptParams(
            shadowStrength = 0.65 + 0.35 * t,
            contrastGain = 1.20 + 0.55 * t,
            blockSize = blockSize,
            adaptiveC = 5.0 + 9.0 * t,
            softBlendWeight = 0.35 + 0.45 * t
        )
    }

    fun computePencilWhiteboardParams(intensity: Int): PencilWhiteboardParams {
        val t = clampIntensity(intensity) / 100.0
        return PencilWhiteboardParams(
            shadowStrength = 0.45 + 0.50 * t,
            claheClipLimit = 1.4 + (VisionThresholds.PENCIL_CLAHE_CLIP_LIMIT - 1.4) * t,
            unsharpAmount = 0.30 + 0.65 * t,
            contrastGain = 1.08 + 0.34 * t
        )
    }

    fun computeVividColorParams(intensity: Int): VividColorParams {
        val t = clampIntensity(intensity) / 100.0
        return VividColorParams(
            whiteBalanceStrength = 0.15 + 0.45 * t,
            saturationScale = 1.08 + 0.32 * t,
            contrastGain = 1.04 + 0.18 * t,
            unsharpAmount = 0.10 + 0.30 * t
        )
    }

    fun computeWhiteBalanceGains(
        meanR: Double,
        meanG: Double,
        meanB: Double,
        strength: Double
    ): Triple<Double, Double, Double> {
        val s = strength.coerceIn(0.0, 1.0)
        val safeR = max(meanR, 1.0)
        val safeG = max(meanG, 1.0)
        val safeB = max(meanB, 1.0)
        val avg = (safeR + safeG + safeB) / 3.0
        val rawR = (avg / safeR).coerceIn(0.75, 1.35)
        val rawG = (avg / safeG).coerceIn(0.75, 1.35)
        val rawB = (avg / safeB).coerceIn(0.75, 1.35)
        return Triple(
            1.0 + (rawR - 1.0) * s,
            1.0 + (rawG - 1.0) * s,
            1.0 + (rawB - 1.0) * s
        )
    }

    /**
     * Aplica mejora de documento en dispositivo con OpenCV.
     * Escala preventivamente si la imagen supera [maxLongSidePx] y reintenta a menor escala
     * en caso de OutOfMemoryError (por ejemplo fotos de 12 MP en dispositivos con poca RAM).
     */
    fun enhance(
        bitmap: Bitmap,
        preset: FilterPreset,
        intensity: Int = DEFAULT_INTENSITY,
        brightnessOffset: Float = 0f,
        contrastScale: Float = 1f,
        sharpness: Float = 0f,
        maxLongSidePx: Int = PREVIEW_MAX_SIDE_PX
    ): Bitmap {
        if (!VisionEngine.ensureInitialized()) return bitmap
        val safeIntensity = clampIntensity(intensity)
        val safeSharpness = sharpness.coerceIn(0f, 1f)
        val (baseW, baseH) = computeSafeDimensions(bitmap.width, bitmap.height, maxLongSidePx)
        val attemptScales = floatArrayOf(1.0f, 0.72f, 0.50f)

        for (scale in attemptScales) {
            val targetW = max(16, (baseW * scale).roundToInt())
            val targetH = max(16, (baseH * scale).roundToInt())
            var inputBmp: Bitmap = bitmap
            try {
                inputBmp = if (targetW != bitmap.width || targetH != bitmap.height) {
                    Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
                } else {
                    bitmap
                }
                return runOpenCvPipeline(
                    bitmap = inputBmp,
                    preset = preset,
                    intensity = safeIntensity,
                    brightnessOffset = brightnessOffset,
                    contrastScale = contrastScale,
                    sharpness = safeSharpness
                )
            } catch (oom: OutOfMemoryError) {
                Log.w(TAG, "OOM en ScanEnhancer ($preset) a ${targetW}x${targetH}, reintentando", oom)
                System.gc()
            } catch (t: Throwable) {
                Log.e(TAG, "Error aplicando filtro $preset con OpenCV", t)
                return bitmap
            } finally {
                BitmapLifecycle.recycleIfNotIn(inputBmp, bitmap)
            }
        }
        return bitmap
    }

    private fun runOpenCvPipeline(
        bitmap: Bitmap,
        preset: FilterPreset,
        intensity: Int,
        brightnessOffset: Float,
        contrastScale: Float,
        sharpness: Float
    ): Bitmap {
        val src = Mat()
        val adjusted = Mat()
        val filtered = Mat()
        val out = Mat()
        try {
            Utils.bitmapToMat(bitmap, src)
            val alpha = contrastScale.toDouble().coerceIn(0.5, 2.2)
            val beta = (brightnessOffset * 100.0).coerceIn(-80.0, 80.0)
            src.convertTo(adjusted, -1, alpha, beta)

            when (preset) {
                FilterPreset.ORIGINAL -> adjusted.copyTo(filtered)
                FilterPreset.ENHANCED -> applyMagicColor(adjusted, filtered, intensity)
                FilterPreset.GRAYSCALE -> applyCleanGray(adjusted, filtered, intensity)
                FilterPreset.BLACK_AND_WHITE -> applyDocumentBw(adjusted, filtered, intensity)
                FilterPreset.ENHANCED_PLUS -> applyEnhancedPlus(adjusted, filtered, intensity)
                FilterPreset.SHADOW_FREE -> applyShadowFree(adjusted, filtered, intensity)
                FilterPreset.RECEIPT -> applyReceipt(adjusted, filtered, intensity)
                FilterPreset.PENCIL_WHITEBOARD -> applyPencilWhiteboard(adjusted, filtered, intensity)
                FilterPreset.VIVID_COLOR -> applyVividColor(adjusted, filtered, intensity)
            }

            if (sharpness > 0.01f) {
                applyUnsharpMask(filtered, out, amount = sharpness.toDouble() * 1.15, sigma = 1.2)
            } else {
                filtered.copyTo(out)
            }

            val result = Bitmap.createBitmap(out.cols(), out.rows(), Bitmap.Config.ARGB_8888)
            try {
                Utils.matToBitmap(out, result)
            } catch (t: Throwable) {
                BitmapLifecycle.recycleIfNotIn(result)
                throw t
            }
            return result
        } finally {
            runCatching { src.release() }
            runCatching { adjusted.release() }
            runCatching { filtered.release() }
            runCatching { out.release() }
        }
    }

    private fun applyMagicColor(rgbaIn: Mat, rgbaOut: Mat, intensity: Int) {
        val params = computeMagicColorParams(intensity)
        val bgr = Mat()
        val balanced = Mat()
        val shadowFree = Mat()
        val lab = Mat()
        val claheBgr = Mat()
        val blurred = Mat()
        val sharpened = Mat()
        val labChannels = ArrayList<Mat>(3)
        val clahe = Imgproc.createCLAHE(params.claheClipLimit, Size(8.0, 8.0))
        try {
            Imgproc.cvtColor(rgbaIn, bgr, Imgproc.COLOR_RGBA2BGR)
            applyGrayWorldWhiteBalance(bgr, balanced, params.whiteBalanceStrength)
            removeShadowsColor(balanced, shadowFree, params.shadowStrength)

            Imgproc.cvtColor(shadowFree, lab, Imgproc.COLOR_BGR2Lab)
            Core.split(lab, labChannels)
            clahe.apply(labChannels[0], labChannels[0])
            Core.merge(labChannels, lab)
            Imgproc.cvtColor(lab, claheBgr, Imgproc.COLOR_Lab2BGR)

            Imgproc.GaussianBlur(claheBgr, blurred, Size(0.0, 0.0), 1.4)
            Core.addWeighted(
                claheBgr,
                1.0 + params.unsharpAmount,
                blurred,
                -params.unsharpAmount,
                0.0,
                sharpened
            )

            val finalBgr = if (intensity < MAX_INTENSITY) {
                val blend = Mat()
                try {
                    val t = intensity / 100.0
                    Core.addWeighted(bgr, 1.0 - t, sharpened, t, 0.0, blend)
                    Imgproc.cvtColor(blend, rgbaOut, Imgproc.COLOR_BGR2RGBA)
                    return
                } finally {
                    blend.release()
                }
            } else {
                sharpened
            }
            Imgproc.cvtColor(finalBgr, rgbaOut, Imgproc.COLOR_BGR2RGBA)
        } finally {
            runCatching { bgr.release() }
            runCatching { balanced.release() }
            runCatching { shadowFree.release() }
            runCatching { lab.release() }
            runCatching { claheBgr.release() }
            runCatching { blurred.release() }
            runCatching { sharpened.release() }
            labChannels.forEach { runCatching { it.release() } }
        }
    }

    private fun applyCleanGray(rgbaIn: Mat, rgbaOut: Mat, intensity: Int) {
        val params = computeCleanGrayParams(intensity)
        val gray = Mat()
        val shadowFree = Mat()
        val normalized = Mat()
        val contrasted = Mat()
        try {
            Imgproc.cvtColor(rgbaIn, gray, Imgproc.COLOR_RGBA2GRAY)
            removeShadowsGray(gray, shadowFree, params.shadowStrength)
            Core.normalize(shadowFree, normalized, 0.0, 255.0, Core.NORM_MINMAX)
            normalized.convertTo(contrasted, -1, params.contrastGain, params.brightnessBoost)
            if (intensity < MAX_INTENSITY) {
                val blend = Mat()
                try {
                    val t = intensity / 100.0
                    Core.addWeighted(gray, 1.0 - t, contrasted, t, 0.0, blend)
                    Imgproc.cvtColor(blend, rgbaOut, Imgproc.COLOR_GRAY2RGBA)
                    return
                } finally {
                    blend.release()
                }
            }
            Imgproc.cvtColor(contrasted, rgbaOut, Imgproc.COLOR_GRAY2RGBA)
        } finally {
            runCatching { gray.release() }
            runCatching { shadowFree.release() }
            runCatching { normalized.release() }
            runCatching { contrasted.release() }
        }
    }

    private fun applyDocumentBw(rgbaIn: Mat, rgbaOut: Mat, intensity: Int) {
        val params = computeBwParams(intensity, rgbaIn.cols(), rgbaIn.rows())
        val gray = Mat()
        val shadowFree = Mat()
        val smooth = Mat()
        val bw = Mat()
        val opened = Mat()
        val kernel = Imgproc.getStructuringElement(
            Imgproc.MORPH_RECT,
            Size(params.morphOpenSize.toDouble(), params.morphOpenSize.toDouble())
        )
        try {
            Imgproc.cvtColor(rgbaIn, gray, Imgproc.COLOR_RGBA2GRAY)
            removeShadowsGray(gray, shadowFree, params.shadowStrength)
            Imgproc.GaussianBlur(shadowFree, smooth, Size(3.0, 3.0), 0.0)
            Imgproc.adaptiveThreshold(
                smooth,
                bw,
                255.0,
                Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C,
                Imgproc.THRESH_BINARY,
                params.blockSize,
                params.adaptiveC
            )
            // Pequeña apertura morfológica sobre el fondo blanco (invertir para eliminar motas oscuras)
            Core.bitwise_not(bw, opened)
            Imgproc.morphologyEx(opened, opened, Imgproc.MORPH_OPEN, kernel)
            Core.bitwise_not(opened, opened)
            Imgproc.cvtColor(opened, rgbaOut, Imgproc.COLOR_GRAY2RGBA)
        } finally {
            runCatching { gray.release() }
            runCatching { shadowFree.release() }
            runCatching { smooth.release() }
            runCatching { bw.release() }
            runCatching { opened.release() }
            runCatching { kernel.release() }
        }
    }

    private fun applyEnhancedPlus(rgbaIn: Mat, rgbaOut: Mat, intensity: Int) {
        val params = computeEnhancedPlusParams(intensity)
        val bgr = Mat()
        val balanced = Mat()
        val shadowFree = Mat()
        val lab = Mat()
        val claheBgr = Mat()
        val boosted = Mat()
        val sharpened = Mat()
        val blend = Mat()
        val labChannels = ArrayList<Mat>(3)
        val clahe = Imgproc.createCLAHE(params.claheClipLimit, Size(8.0, 8.0))
        try {
            Imgproc.cvtColor(rgbaIn, bgr, Imgproc.COLOR_RGBA2BGR)
            applyGrayWorldWhiteBalance(bgr, balanced, params.whiteBalanceStrength)
            removeShadowsColor(balanced, shadowFree, params.shadowStrength)

            Imgproc.cvtColor(shadowFree, lab, Imgproc.COLOR_BGR2Lab)
            Core.split(lab, labChannels)
            clahe.apply(labChannels[0], labChannels[0])
            Core.merge(labChannels, lab)
            Imgproc.cvtColor(lab, claheBgr, Imgproc.COLOR_Lab2BGR)

            // Empuja ligeramente blancos altos para un papel más limpio manteniendo texto oscuro
            claheBgr.convertTo(boosted, -1, params.whiteClipGain, -6.0 * (params.whiteClipGain - 1.0) * 12.0)
            applyUnsharpMask(boosted, sharpened, amount = params.unsharpAmount, sigma = 1.25)

            if (intensity < MAX_INTENSITY) {
                val t = intensity / 100.0
                Core.addWeighted(bgr, 1.0 - t, sharpened, t, 0.0, blend)
                Imgproc.cvtColor(blend, rgbaOut, Imgproc.COLOR_BGR2RGBA)
            } else {
                Imgproc.cvtColor(sharpened, rgbaOut, Imgproc.COLOR_BGR2RGBA)
            }
        } finally {
            runCatching { bgr.release() }
            runCatching { balanced.release() }
            runCatching { shadowFree.release() }
            runCatching { lab.release() }
            runCatching { claheBgr.release() }
            runCatching { boosted.release() }
            runCatching { sharpened.release() }
            runCatching { blend.release() }
            labChannels.forEach { runCatching { it.release() } }
        }
    }

    private fun applyShadowFree(rgbaIn: Mat, rgbaOut: Mat, intensity: Int) {
        val params = computeShadowFreeParams(intensity)
        val bgr = Mat()
        val shadowFree = Mat()
        try {
            Imgproc.cvtColor(rgbaIn, bgr, Imgproc.COLOR_RGBA2BGR)
            removeShadowsColor(bgr, shadowFree, params.shadowStrength)
            Imgproc.cvtColor(shadowFree, rgbaOut, Imgproc.COLOR_BGR2RGBA)
        } finally {
            runCatching { bgr.release() }
            runCatching { shadowFree.release() }
        }
    }

    private fun applyReceipt(rgbaIn: Mat, rgbaOut: Mat, intensity: Int) {
        val params = computeReceiptParams(intensity, rgbaIn.cols(), rgbaIn.rows())
        val gray = Mat()
        val shadowFree = Mat()
        val normalized = Mat()
        val contrasted = Mat()
        val smooth = Mat()
        val binary = Mat()
        val blended = Mat()
        try {
            Imgproc.cvtColor(rgbaIn, gray, Imgproc.COLOR_RGBA2GRAY)
            removeShadowsGray(gray, shadowFree, params.shadowStrength)
            Core.normalize(shadowFree, normalized, 0.0, 255.0, Core.NORM_MINMAX)
            normalized.convertTo(contrasted, -1, params.contrastGain, -18.0)
            Imgproc.GaussianBlur(contrasted, smooth, Size(3.0, 3.0), 0.0)
            Imgproc.adaptiveThreshold(
                smooth,
                binary,
                255.0,
                Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C,
                Imgproc.THRESH_BINARY,
                params.blockSize,
                params.adaptiveC
            )
            // Umbral adaptativo suave mezclado con gris contrastado para recuperar papel térmico desvaído
            Core.addWeighted(contrasted, 1.0 - params.softBlendWeight, binary, params.softBlendWeight, 0.0, blended)
            Imgproc.cvtColor(blended, rgbaOut, Imgproc.COLOR_GRAY2RGBA)
        } finally {
            runCatching { gray.release() }
            runCatching { shadowFree.release() }
            runCatching { normalized.release() }
            runCatching { contrasted.release() }
            runCatching { smooth.release() }
            runCatching { binary.release() }
            runCatching { blended.release() }
        }
    }

    private fun applyPencilWhiteboard(rgbaIn: Mat, rgbaOut: Mat, intensity: Int) {
        val params = computePencilWhiteboardParams(intensity)
        val bgr = Mat()
        val shadowFree = Mat()
        val lab = Mat()
        val claheBgr = Mat()
        val contrasted = Mat()
        val sharpened = Mat()
        val blend = Mat()
        val labChannels = ArrayList<Mat>(3)
        val clahe = Imgproc.createCLAHE(params.claheClipLimit, Size(6.0, 6.0))
        try {
            Imgproc.cvtColor(rgbaIn, bgr, Imgproc.COLOR_RGBA2BGR)
            removeShadowsColor(bgr, shadowFree, params.shadowStrength)
            Imgproc.cvtColor(shadowFree, lab, Imgproc.COLOR_BGR2Lab)
            Core.split(lab, labChannels)
            clahe.apply(labChannels[0], labChannels[0])
            Core.merge(labChannels, lab)
            Imgproc.cvtColor(lab, claheBgr, Imgproc.COLOR_Lab2BGR)
            claheBgr.convertTo(contrasted, -1, params.contrastGain, -8.0)
            applyUnsharpMask(contrasted, sharpened, amount = params.unsharpAmount, sigma = 1.1)

            if (intensity < MAX_INTENSITY) {
                val t = intensity / 100.0
                Core.addWeighted(bgr, 1.0 - t, sharpened, t, 0.0, blend)
                Imgproc.cvtColor(blend, rgbaOut, Imgproc.COLOR_BGR2RGBA)
            } else {
                Imgproc.cvtColor(sharpened, rgbaOut, Imgproc.COLOR_BGR2RGBA)
            }
        } finally {
            runCatching { bgr.release() }
            runCatching { shadowFree.release() }
            runCatching { lab.release() }
            runCatching { claheBgr.release() }
            runCatching { contrasted.release() }
            runCatching { sharpened.release() }
            runCatching { blend.release() }
            labChannels.forEach { runCatching { it.release() } }
        }
    }

    private fun applyVividColor(rgbaIn: Mat, rgbaOut: Mat, intensity: Int) {
        val params = computeVividColorParams(intensity)
        val bgr = Mat()
        val balanced = Mat()
        val hsv = Mat()
        val boostedBgr = Mat()
        val contrasted = Mat()
        val sharpened = Mat()
        val hsvChannels = ArrayList<Mat>(3)
        try {
            Imgproc.cvtColor(rgbaIn, bgr, Imgproc.COLOR_RGBA2BGR)
            applyGrayWorldWhiteBalance(bgr, balanced, params.whiteBalanceStrength)
            Imgproc.cvtColor(balanced, hsv, Imgproc.COLOR_BGR2HSV)
            Core.split(hsv, hsvChannels)
            hsvChannels[1].convertTo(hsvChannels[1], -1, params.saturationScale, 0.0)
            Core.merge(hsvChannels, hsv)
            Imgproc.cvtColor(hsv, boostedBgr, Imgproc.COLOR_HSV2BGR)
            boostedBgr.convertTo(contrasted, -1, params.contrastGain, 0.0)
            applyUnsharpMask(contrasted, sharpened, amount = params.unsharpAmount, sigma = 1.2)
            Imgproc.cvtColor(sharpened, rgbaOut, Imgproc.COLOR_BGR2RGBA)
        } finally {
            runCatching { bgr.release() }
            runCatching { balanced.release() }
            runCatching { hsv.release() }
            runCatching { boostedBgr.release() }
            runCatching { contrasted.release() }
            runCatching { sharpened.release() }
            hsvChannels.forEach { runCatching { it.release() } }
        }
    }

    private fun applyUnsharpMask(src: Mat, dst: Mat, amount: Double, sigma: Double) {
        val blurred = Mat()
        try {
            Imgproc.GaussianBlur(src, blurred, Size(0.0, 0.0), sigma)
            Core.addWeighted(src, 1.0 + amount, blurred, -amount, 0.0, dst)
        } finally {
            runCatching { blurred.release() }
        }
    }

    private fun applyGrayWorldWhiteBalance(bgrIn: Mat, bgrOut: Mat, strength: Double) {
        val mean = Core.mean(bgrIn)
        // OpenCV BGR order: [0]=B, [1]=G, [2]=R
        val (gR, gG, gB) = computeWhiteBalanceGains(
            meanR = mean.`val`[2],
            meanG = mean.`val`[1],
            meanB = mean.`val`[0],
            strength = strength
        )
        val channels = ArrayList<Mat>(3)
        try {
            Core.split(bgrIn, channels)
            channels[0].convertTo(channels[0], -1, gB, 0.0)
            channels[1].convertTo(channels[1], -1, gG, 0.0)
            channels[2].convertTo(channels[2], -1, gR, 0.0)
            Core.merge(channels, bgrOut)
        } finally {
            channels.forEach { runCatching { it.release() } }
        }
    }

    private fun removeShadowsColor(bgrIn: Mat, bgrOut: Mat, strength: Double) {
        val channels = ArrayList<Mat>(3)
        val outChannels = ArrayList<Mat>(3)
        try {
            Core.split(bgrIn, channels)
            for (ch in channels) {
                val clean = Mat()
                removeShadowsGray(ch, clean, strength)
                outChannels.add(clean)
            }
            Core.merge(outChannels, bgrOut)
        } finally {
            channels.forEach { runCatching { it.release() } }
            outChannels.forEach { runCatching { it.release() } }
        }
    }

    /**
     * Estima la iluminación de fondo en una copia reducida (~400 px) usando
     * dilatación + medianBlur grande, reescala al tamaño original y normaliza
     * image / max(background, 1) * 255.
     */
    private fun removeShadowsGray(grayIn: Mat, grayOut: Mat, strength: Double) {
        val (bgW, bgH) = computeSafeDimensions(
            width = grayIn.cols(),
            height = grayIn.rows(),
            maxLongSidePx = BACKGROUND_ESTIMATE_MAX_SIDE_PX
        )
        val kSize = computeBackgroundKernelSize(bgW, bgH)
        val small = Mat()
        val dilated = Mat()
        val bgSmall = Mat()
        val bgFull = Mat()
        val srcFloat = Mat()
        val bgFloat = Mat()
        val bgSafe = Mat()
        val divided = Mat()
        val normalized = Mat()
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(7.0, 7.0))
        try {
            if (bgW != grayIn.cols() || bgH != grayIn.rows()) {
                Imgproc.resize(grayIn, small, Size(bgW.toDouble(), bgH.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
            } else {
                grayIn.copyTo(small)
            }
            Imgproc.dilate(small, dilated, kernel)
            Imgproc.medianBlur(dilated, bgSmall, kSize)
            if (bgSmall.cols() != grayIn.cols() || bgSmall.rows() != grayIn.rows()) {
                Imgproc.resize(
                    bgSmall,
                    bgFull,
                    Size(grayIn.cols().toDouble(), grayIn.rows().toDouble()),
                    0.0,
                    0.0,
                    Imgproc.INTER_LINEAR
                )
            } else {
                bgSmall.copyTo(bgFull)
            }

            grayIn.convertTo(srcFloat, CvType.CV_32F)
            bgFull.convertTo(bgFloat, CvType.CV_32F)
            Core.max(bgFloat, Scalar(1.0), bgSafe)
            Core.divide(srcFloat, bgSafe, divided, 255.0)
            divided.convertTo(normalized, CvType.CV_8UC1)

            val s = strength.coerceIn(0.0, 1.0)
            if (s < 0.999) {
                Core.addWeighted(grayIn, 1.0 - s, normalized, s, 0.0, grayOut)
            } else {
                normalized.copyTo(grayOut)
            }
        } finally {
            runCatching { small.release() }
            runCatching { dilated.release() }
            runCatching { bgSmall.release() }
            runCatching { bgFull.release() }
            runCatching { srcFloat.release() }
            runCatching { bgFloat.release() }
            runCatching { bgSafe.release() }
            runCatching { divided.release() }
            runCatching { normalized.release() }
            runCatching { kernel.release() }
        }
    }
}
