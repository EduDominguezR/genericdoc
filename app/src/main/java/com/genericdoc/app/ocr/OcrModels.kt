package com.genericdoc.app.ocr

data class OcrWord(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class OcrPageResult(
    val fullText: String,
    val words: List<OcrWord>,
    val languageUsed: String,
    val engineMessage: String,
    val initSucceeded: Boolean = true,
    val sourceWidth: Int = 0,
    val sourceHeight: Int = 0
)

data class TesseractHealthStatus(
    val dataPath: String,
    val availableLanguages: List<String>,
    val missingBundledLanguages: List<String>,
    val initLanguageSpec: String,
    val initSucceeded: Boolean,
    val detailMessage: String
)
