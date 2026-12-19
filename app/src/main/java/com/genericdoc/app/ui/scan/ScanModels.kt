package com.genericdoc.app.ui.scan

import android.graphics.Bitmap
import com.genericdoc.app.data.local.DocumentListItem
import com.genericdoc.app.data.prefs.AppOperationMode
import com.genericdoc.app.data.prefs.UserSettings
import com.genericdoc.app.export.ExportFormat
import com.genericdoc.app.export.PdfPageSize
import com.genericdoc.app.ocr.OcrPageResult
import com.genericdoc.app.ocr.TesseractHealthStatus
import com.genericdoc.app.online.UpdateCheckOutcome
import com.genericdoc.app.ui.theme.ThemeMode
import com.genericdoc.app.vision.DocumentQuad
import com.genericdoc.app.vision.FilterPreset
import com.genericdoc.app.vision.NormalizedPoint
import com.genericdoc.app.vision.PdfCompression
import com.genericdoc.app.vision.QualityWarning
import com.genericdoc.app.vision.SignatureStroke

data class CameraLiveState(
    val quad: DocumentQuad? = null,
    val warning: QualityWarning = QualityWarning.NO_DOCUMENT
)

object ScanWindowPolicy {
    const val DISPLAY_RADIUS = 1

    fun isInDisplayWindow(index: Int, activePageIndex: Int): Boolean {
        if (index < 0 || activePageIndex < 0) return false
        return kotlin.math.abs(index - activePageIndex) <= DISPLAY_RADIUS
    }

    fun indicesInWindow(activePageIndex: Int, pageCount: Int): Set<Int> {
        if (pageCount <= 0 || activePageIndex !in 0 until pageCount) return emptySet()
        val start = (activePageIndex - DISPLAY_RADIUS).coerceAtLeast(0)
        val end = (activePageIndex + DISPLAY_RADIUS).coerceAtMost(pageCount - 1)
        return (start..end).toSet()
    }
}

data class ScannedPage(
    val id: Long,
    val originalPath: String,
    val warpedPath: String? = null,
    val filteredPath: String? = null,
    val displayBitmap: Bitmap? = null,
    val displayIsFiltered: Boolean = false,
    val quad: DocumentQuad,
    val rotationDegrees: Int = 0,
    val brightnessOffset: Float = 0f,
    val contrastScale: Float = 1f,
    val filterPreset: FilterPreset = FilterPreset.ENHANCED,
    val signatureStrokes: List<SignatureStroke> = emptyList(),
    val watermarkText: String = "",
    val ocrResult: OcrPageResult? = null,
    val editRevision: Long = 0L
)

data class PendingDraftSummary(
    val pageCount: Int,
    val updatedAt: Long
)

data class SpikeState(
    val isRunning: Boolean = false,
    val openCvOk: Boolean = false,
    val pdfBoxOk: Boolean = false,
    val tesseractHealth: TesseractHealthStatus? = null,
    val originalBitmap: Bitmap? = null,
    val warpedBitmap: Bitmap? = null,
    val detectedQuad: DocumentQuad? = null,
    val recognizedText: String = "",
    val statusMessage: String = "Listo para comprobar OpenCV + Tesseract + PdfBox"
)

data class SaveUiState(
    val documentName: String = "Documento_GenericDoc",
    val format: ExportFormat = ExportFormat.PDF,
    val pageSize: PdfPageSize = PdfPageSize.A4,
    val compression: PdfCompression = PdfCompression.BALANCED,
    val includeOcr: Boolean = true,
    val estimatedSizeLabel: String = "Calculando...",
    val isEstimatingSize: Boolean = false,
    val isExporting: Boolean = false,
    val progressMessage: String = "",
    val savedMessage: String? = null,
    val errorMessage: String? = null,
    val availableLanguages: List<String> = emptyList()
)

data class LibraryUiState(
    val searchQuery: String = "",
    val documents: List<DocumentListItem> = emptyList(),
    val hasMoreSearchResults: Boolean = false,
    val selectedIds: Set<Long> = emptySet(),
    val pendingDraft: PendingDraftSummary? = null,
    val showFirstSaveCelebration: Boolean = false,
    val statusMessage: String? = null
)

data class UpdateUiState(
    val isChecking: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Float? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val downloadedApkPath: String? = null,
    val downloadedDisplayLocation: String? = null,
    val pendingInstallApkPath: String? = null,
    val awaitingInstallPermission: Boolean = false,
    val statusMessage: String? = null,
    val availableUpdate: UpdateCheckOutcome.UpdateAvailable? = null
)

data class ScanUiState(
    val settingsLoaded: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val settings: UserSettings = UserSettings(),
    val openCvReady: Boolean = false,
    val ocrInitWarning: String? = null,
    val isConnectionActive: Boolean = false,
    val isEnhancingOnline: Boolean = false,
    val onlineStatusMessage: String? = null,
    val uiErrorMessage: String? = null,
    val pages: List<ScannedPage> = emptyList(),
    val activePageIndex: Int = 0,
    val isPracticeBatch: Boolean = false,
    val isProcessingPage: Boolean = false,
    val editingDocumentId: Long? = null,
    val hasUnsavedEditChanges: Boolean = false,
    val isPdfAppendMode: Boolean = false,
    val pendingPdfAppendImagePaths: List<String> = emptyList(),
    val spike: SpikeState = SpikeState(),
    val save: SaveUiState = SaveUiState(),
    val library: LibraryUiState = LibraryUiState(),
    val update: UpdateUiState = UpdateUiState()
) {
    val activePage: ScannedPage?
        get() = pages.getOrNull(activePageIndex)

    val isOnlineModeEffective: Boolean
        get() = AppModePolicy.isEffectiveOnline(settings.appMode)
}

object AppModePolicy {
    fun isEffectiveOnline(mode: AppOperationMode): Boolean =
        mode == AppOperationMode.ONLINE

    fun canUseRemoteEnhance(
        mode: AppOperationMode,
        onlineEnhanceEnabled: Boolean
    ): Boolean = isEffectiveOnline(mode) && onlineEnhanceEnabled

    fun canUseUpdateService(mode: AppOperationMode): Boolean =
        isEffectiveOnline(mode)

    fun shouldShowFirstLaunchModeDialog(
        settingsLoaded: Boolean,
        tutorialCompleted: Boolean,
        appModeDialogShown: Boolean
    ): Boolean = settingsLoaded && tutorialCompleted && !appModeDialogShown
}

object ScanBatchOps {
    fun fullImageQuad(): DocumentQuad = DocumentQuad(
        topLeft = NormalizedPoint(0f, 0f),
        topRight = NormalizedPoint(1f, 0f),
        bottomRight = NormalizedPoint(1f, 1f),
        bottomLeft = NormalizedPoint(0f, 1f)
    )

    fun movePage(
        pages: List<ScannedPage>,
        fromIndex: Int,
        delta: Int
    ): Pair<List<ScannedPage>, Int> {
        val toIndex = fromIndex + delta
        if (fromIndex !in pages.indices || toIndex !in pages.indices || delta == 0) {
            return pages to fromIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
        }
        val mutable = pages.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        return mutable to toIndex
    }

    fun deletePage(
        pages: List<ScannedPage>,
        indexToDelete: Int,
        currentActiveIndex: Int
    ): Pair<List<ScannedPage>, Int>? {
        if (pages.size <= 1 || indexToDelete !in pages.indices) return null
        val mutable = pages.toMutableList()
        mutable.removeAt(indexToDelete)
        val nextActive = when {
            currentActiveIndex > indexToDelete -> currentActiveIndex - 1
            currentActiveIndex >= mutable.size -> mutable.lastIndex
            else -> currentActiveIndex
        }.coerceIn(0, mutable.lastIndex)
        return mutable to nextActive
    }

    enum class FreshScanDecision {
        PROCEED_DIRECTLY,
        NEEDS_CLEAN_RESET,
        CONFIRM_DISCARD_EDITS
    }

    fun evaluateStartNewScan(state: ScanUiState): FreshScanDecision {
        if (state.editingDocumentId != null) {
            return if (state.hasUnsavedEditChanges) {
                FreshScanDecision.CONFIRM_DISCARD_EDITS
            } else {
                FreshScanDecision.NEEDS_CLEAN_RESET
            }
        }
        if (state.isPdfAppendMode) {
            return FreshScanDecision.NEEDS_CLEAN_RESET
        }
        return FreshScanDecision.PROCEED_DIRECTLY
    }

    fun clearedBatchState(state: ScanUiState, defaultDocumentName: String): ScanUiState {
        return state.copy(
            pages = emptyList(),
            activePageIndex = 0,
            isPracticeBatch = false,
            editingDocumentId = null,
            hasUnsavedEditChanges = false,
            isPdfAppendMode = false,
            onlineStatusMessage = null,
            save = state.save.copy(
                documentName = defaultDocumentName,
                estimatedSizeLabel = "0 KB",
                savedMessage = null,
                errorMessage = null
            )
        )
    }
}
