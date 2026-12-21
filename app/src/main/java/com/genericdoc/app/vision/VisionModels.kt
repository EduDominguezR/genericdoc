package com.genericdoc.app.vision

import androidx.annotation.StringRes
import com.genericdoc.app.R

/**
 * Punto normalizado en coordenadas [0f, 1f] respecto a la imagen de entrada.
 */
data class NormalizedPoint(
    val x: Float,
    val y: Float
)

/**
 * Cuadrilatero ordenado del documento detectado:
 * topLeft -> topRight -> bottomRight -> bottomLeft.
 */
data class DocumentQuad(
    val topLeft: NormalizedPoint,
    val topRight: NormalizedPoint,
    val bottomRight: NormalizedPoint,
    val bottomLeft: NormalizedPoint
) {
    fun asList(): List<NormalizedPoint> = listOf(topLeft, topRight, bottomRight, bottomLeft)

    companion object {
        fun defaultInset(inset: Float = 0.08f): DocumentQuad = DocumentQuad(
            topLeft = NormalizedPoint(inset, inset),
            topRight = NormalizedPoint(1f - inset, inset),
            bottomRight = NormalizedPoint(1f - inset, 1f - inset),
            bottomLeft = NormalizedPoint(inset, 1f - inset)
        )
    }
}

enum class FilterPreset(@StringRes val labelRes: Int) {
    ORIGINAL(R.string.filter_original),
    ENHANCED(R.string.filter_enhanced),
    GRAYSCALE(R.string.filter_grayscale),
    BLACK_AND_WHITE(R.string.filter_bw),
    ENHANCED_PLUS(R.string.filter_enhanced_plus),
    SHADOW_FREE(R.string.filter_shadow_free),
    RECEIPT(R.string.filter_receipt),
    PENCIL_WHITEBOARD(R.string.filter_pencil_whiteboard),
    VIVID_COLOR(R.string.filter_vivid_color);

    companion object {
        fun fromName(raw: String?): FilterPreset =
            if (raw.isNullOrBlank()) ORIGINAL else entries.firstOrNull { it.name == raw } ?: ORIGINAL
    }
}

enum class QualityWarning {
    NONE,
    NO_DOCUMENT,
    LOW_LIGHT,
    BLURRY,
    SHADOW,
    CUT_OFF
}

data class FrameAnalysisResult(
    val quad: DocumentQuad?,
    val warning: QualityWarning,
    val meanLuma: Double,
    val laplacianVariance: Double,
    val shadowRange: Double
)
