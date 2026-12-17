package com.genericdoc.app.vision

/**
 * Umbrales configurables para deteccion de documentos y avisos de calidad.
 * Se inician conservadores para evitar falsos positivos en entornos domesticos.
 */
object VisionThresholds {
    // Dimension maxima (~1000 px) para deteccion de bordes en captura y 640 px para analisis en vivo
    const val ANALYSIS_MAX_SIDE_PX = 1000
    const val LIVE_ANALYSIS_MAX_SIDE_PX = 640

    // Deteccion de bordes (Canny + contornos de 4 lados)
    const val CANNY_THRESHOLD_LOW = 55.0
    const val CANNY_THRESHOLD_HIGH = 155.0
    const val MIN_DOCUMENT_AREA_RATIO = 0.14
    const val QUAD_APPROX_EPSILON_FACTOR = 0.025

    // Poca luz: brillo medio de luminancia (0..255)
    const val LOW_LIGHT_MEAN_LUMA = 52.0

    // Sombra: cuadricula 3x3 sobre el area del documento
    // Diferencia maxima permitida entre celda mas brillante y mas oscura
    const val SHADOW_GRID_SIZE = 3
    const val SHADOW_MAX_MIN_DIFF_THRESHOLD = 72.0

    // Borrosa: varianza del Laplaciano (menor valor = imagen mas desenfocada)
    const val BLUR_LAPLACIAN_VARIANCE_THRESHOLD = 45.0

    // Filtros
    const val ADAPTIVE_THRESH_BLOCK_SIZE = 21
    const val ADAPTIVE_THRESH_C = 10.0
    const val ENHANCED_CLAHE_CLIP_LIMIT = 2.2
}
