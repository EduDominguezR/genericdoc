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
    const val ENHANCED_PLUS_CLAHE_CLIP_LIMIT = 3.2
    const val RECEIPT_MIN_BLOCK_SIZE = 21
    const val RECEIPT_MAX_BLOCK_SIZE = 41
    const val PENCIL_CLAHE_CLIP_LIMIT = 2.6

    // Ajuste automático (análisis reducido ~800–1000 px)
    const val AUTO_ADJUST_ANALYSIS_MAX_SIDE_PX = 900
    const val CUT_OFF_EDGE_TOLERANCE = 0.025f
    const val FALLBACK_MARGIN_INSET = 0.02f

    // Detección alternativa (Canny suave + cierre morfológico)
    const val FALLBACK_CANNY_LOW = 30.0
    const val FALLBACK_CANNY_HIGH = 100.0
    const val FALLBACK_MORPH_CLOSE_SIZE = 11.0
    const val FALLBACK_ADAPTIVE_BLOCK_SIZE = 31
    const val FALLBACK_ADAPTIVE_C = 9.0

    // Perspectiva y enderezado fino (deskew)
    const val MIN_ASPECT_RATIO = 0.35
    const val MAX_ASPECT_RATIO = 2.85
    const val DESKEW_MIN_ANGLE_DEG = 0.4
    const val DESKEW_MAX_ANGLE_DEG = 12.0
    const val ORIENTATION_CONFIDENCE_RATIO = 1.65

    // Elección automática de filtro según estadísticas de contenido
    const val AUTO_FILTER_COLOR_SAT_THRESHOLD = 42.0
    const val AUTO_FILTER_COLOR_STD_THRESHOLD = 38.0
    const val AUTO_FILTER_LOW_SAT_THRESHOLD = 22.0
    const val AUTO_FILTER_DARK_INK_RATIO_MIN = 0.03
    const val AUTO_FILTER_DARK_INK_RATIO_MAX = 0.48
    const val AUTO_FILTER_LIGHT_BG_LUMA = 140.0
}
