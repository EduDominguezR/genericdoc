package com.genericdoc.app.ui.viewer

import android.graphics.Bitmap
import com.genericdoc.app.data.local.DocumentEntity
import com.genericdoc.app.data.local.PageEntity
import com.genericdoc.app.data.local.SearchNormalizer
import java.io.File
import kotlin.math.max
import kotlin.math.min

enum class DocumentEditKind {
    NONE,
    SCANNED,
    PDF
}

sealed interface ViewerSourceDecision {
    data class ScannedImages(
        val imagePaths: List<String>,
        val ocrTexts: List<String>
    ) : ViewerSourceDecision

    data class PdfDocument(
        val pdfPath: String
    ) : ViewerSourceDecision

    data object MissingFiles : ViewerSourceDecision
}

object ViewerSourceResolver {
    fun isLegacyToolPdfWithoutSource(document: DocumentEntity): Boolean =
        document.pageSize.equals("PDF", ignoreCase = true) && document.sourceFilePath.isBlank()

    fun resolve(
        document: DocumentEntity,
        pages: List<PageEntity>,
        fileExists: (String) -> Boolean = { File(it).exists() }
    ): ViewerSourceDecision {
        val sortedExistingPages = pages
            .sortedBy { it.pageIndex }
            .filter { it.imagePath.isNotBlank() && fileExists(it.imagePath) }
        val isToolOrPdfOnly = document.pageSize.equals("PDF", ignoreCase = true) || sortedExistingPages.isEmpty()

        if (isToolOrPdfOnly &&
            document.sourceFilePath.isNotBlank() &&
            document.sourceFilePath.endsWith(".pdf", ignoreCase = true) &&
            fileExists(document.sourceFilePath)
        ) {
            return ViewerSourceDecision.PdfDocument(document.sourceFilePath)
        }

        if (sortedExistingPages.isNotEmpty()) {
            return ViewerSourceDecision.ScannedImages(
                imagePaths = sortedExistingPages.map { it.imagePath },
                ocrTexts = sortedExistingPages.map { it.ocrText }
            )
        }

        if (isLegacyToolPdfWithoutSource(document) &&
            document.thumbnailPath.isNotBlank() &&
            fileExists(document.thumbnailPath)
        ) {
            return ViewerSourceDecision.ScannedImages(
                imagePaths = listOf(document.thumbnailPath),
                ocrTexts = listOf(document.ocrFullText)
            )
        }

        if (document.sourceFilePath.isNotBlank() && fileExists(document.sourceFilePath)) {
            val lower = document.sourceFilePath.lowercase()
            if (lower.endsWith(".pdf")) {
                return ViewerSourceDecision.PdfDocument(document.sourceFilePath)
            }
            if (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png")) {
                return ViewerSourceDecision.ScannedImages(
                    imagePaths = listOf(document.sourceFilePath),
                    ocrTexts = listOf(document.ocrFullText)
                )
            }
        }

        return ViewerSourceDecision.MissingFiles
    }

    fun resolveEditKind(
        document: DocumentEntity,
        pages: List<PageEntity>,
        fileExists: (String) -> Boolean = { File(it).exists() }
    ): DocumentEditKind {
        if (isLegacyToolPdfWithoutSource(document)) return DocumentEditKind.NONE
        return when (resolve(document, pages, fileExists)) {
            is ViewerSourceDecision.PdfDocument -> DocumentEditKind.PDF
            is ViewerSourceDecision.ScannedImages -> {
                if (document.pageSize.equals("PDF", ignoreCase = true)) {
                    DocumentEditKind.NONE
                } else {
                    DocumentEditKind.SCANNED
                }
            }
            ViewerSourceDecision.MissingFiles -> DocumentEditKind.NONE
        }
    }

    fun findFirstMatchingPageIndex(pageOcrTexts: List<String>, rawQuery: String): Int {
        if (rawQuery.isBlank() || pageOcrTexts.isEmpty()) return 0
        val idx = pageOcrTexts.indexOfFirst { text ->
            SearchNormalizer.findMatchRanges(text, rawQuery).isNotEmpty()
        }
        return if (idx >= 0) idx else 0
    }

    fun visibleWindowIndices(
        firstVisible: Int,
        lastVisible: Int,
        totalPages: Int,
        radius: Int = 1
    ): IntRange {
        if (totalPages <= 0) return IntRange.EMPTY
        val safeFirst = max(0, firstVisible.coerceAtMost(totalPages - 1) - radius)
        val safeLast = min(totalPages - 1, max(firstVisible, lastVisible).coerceAtLeast(0) + radius)
        return safeFirst..safeLast
    }
}

sealed interface DocumentViewerStatus {
    data object Loading : DocumentViewerStatus
    data object Ready : DocumentViewerStatus
    data object MissingFile : DocumentViewerStatus
    data object EncryptedPdf : DocumentViewerStatus
    data class Error(val message: String) : DocumentViewerStatus
}

data class DocumentViewerUiState(
    val docId: Long = 0L,
    val title: String = "",
    val exportFormat: String = "",
    val updatedAt: Long = 0L,
    val thumbnailPath: String = "",
    val pageCount: Int = 0,
    val initialPageIndex: Int = 0,
    val editKind: DocumentEditKind = DocumentEditKind.NONE,
    val isLegacyToolPreview: Boolean = false,
    val status: DocumentViewerStatus = DocumentViewerStatus.Loading,
    val pageBitmaps: Map<Int, Bitmap> = emptyMap(),
    val pageAspectRatios: Map<Int, Float> = emptyMap(),
    val actionMessage: String? = null
)
