package com.genericdoc.app.vision

import androidx.annotation.StringRes
import com.genericdoc.app.R
import kotlin.math.max
import kotlin.math.roundToInt

enum class CaptureQuality(
    @StringRes val labelRes: Int,
    val targetWidth: Int,
    val targetHeight: Int
) {
    MAX(R.string.capture_quality_max, 0, 0),
    MP_12(R.string.capture_quality_12mp, 4000, 3000),
    MP_8(R.string.capture_quality_8mp, 3264, 2448)
}

enum class PdfCompression(
    @StringRes val labelRes: Int,
    @StringRes val descriptionRes: Int,
    val maxLongSidePx: Int,
    val jpegQuality: Int
) {
    LIGHT(R.string.compression_light, R.string.compression_light_desc, 1400, 68),
    BALANCED(R.string.compression_balanced, R.string.compression_balanced_desc, 2000, 82),
    HIGH_QUALITY(R.string.compression_high, R.string.compression_high_desc, 3000, 93)
}

data class ScaledDimensions(
    val width: Int,
    val height: Int
)

object CaptureResolutionHelper {
    /**
     * Elige la mejor resolucion de una lista de tamanos soportados por la camara
     * segun la preferencia del usuario.
     */
    fun selectBestSize(
        supportedSizes: List<ScaledDimensions>,
        quality: CaptureQuality
    ): ScaledDimensions? {
        if (supportedSizes.isEmpty()) return null
        if (quality == CaptureQuality.MAX) {
            return supportedSizes.maxByOrNull { it.width.toLong() * it.height.toLong() }
        }
        val targetPixels = quality.targetWidth.toLong() * quality.targetHeight.toLong()
        val atLeastTarget = supportedSizes
            .filter { it.width.toLong() * it.height.toLong() >= targetPixels }
            .minByOrNull { it.width.toLong() * it.height.toLong() }
        return atLeastTarget
            ?: supportedSizes.maxByOrNull { it.width.toLong() * it.height.toLong() }
    }

    fun formatResolutionLabel(width: Int, height: Int): String {
        if (width <= 0 || height <= 0) return "Sin detectar"
        val mp = (width.toLong() * height.toLong()) / 1_000_000.0
        return "$width x $height px (${String.format("%.1f", mp)} MP)"
    }

    /**
     * Calcula dimensiones reescaladas manteniendo relacion de aspecto sin ampliar imagenes pequenas.
     */
    fun computeScaledDimensions(
        width: Int,
        height: Int,
        maxLongSidePx: Int
    ): ScaledDimensions {
        if (width <= 0 || height <= 0 || maxLongSidePx <= 0) {
            return ScaledDimensions(width.coerceAtLeast(1), height.coerceAtLeast(1))
        }
        val longSide = max(width, height)
        if (longSide <= maxLongSidePx) {
            return ScaledDimensions(width, height)
        }
        val scale = maxLongSidePx.toDouble() / longSide.toDouble()
        return ScaledDimensions(
            width = (width * scale).roundToInt().coerceAtLeast(1),
            height = (height * scale).roundToInt().coerceAtLeast(1)
        )
    }

    /**
     * Calcula el factor inSampleSize potencia de 2 para decodificar sin agotar memoria.
     */
    fun computeInSampleSize(
        rawWidth: Int,
        rawHeight: Int,
        maxLongSidePx: Int
    ): Int {
        var inSampleSize = 1
        val longSide = max(rawWidth, rawHeight)
        while ((longSide / inSampleSize) > maxLongSidePx * 2) {
            inSampleSize *= 2
        }
        return inSampleSize.coerceAtLeast(1)
    }
}
