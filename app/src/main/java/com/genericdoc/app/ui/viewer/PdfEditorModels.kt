package com.genericdoc.app.ui.viewer

import android.graphics.Bitmap
import com.genericdoc.app.pdftools.EditablePdfPage
import java.io.File

sealed interface PdfEditorStatus {
    data object Loading : PdfEditorStatus
    data object Ready : PdfEditorStatus
    data object MissingFile : PdfEditorStatus
    data object EncryptedPdf : PdfEditorStatus
    data class Error(val message: String) : PdfEditorStatus
}

data class PendingPdfRangeImport(
    val file: File,
    val displayName: String,
    val totalPages: Int,
    val rangeInput: String,
    val errorMessage: String? = null
)

data class PdfEditorUiState(
    val docId: Long = 0L,
    val title: String = "",
    val status: PdfEditorStatus = PdfEditorStatus.Loading,
    val pages: List<EditablePdfPage> = emptyList(),
    val selectedUids: Set<Long> = emptySet(),
    val hasUnsavedChanges: Boolean = false,
    val isBusy: Boolean = false,
    val busyMessage: String = "",
    val thumbnails: Map<Long, Bitmap> = emptyMap(),
    val pendingRangeImport: PendingPdfRangeImport? = null,
    val hasPendingViewerRefresh: Boolean = false,
    val actionMessage: String? = null
)
