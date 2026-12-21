package com.genericdoc.app.ui.scan

import com.genericdoc.app.data.local.DocumentRepository
import com.genericdoc.app.data.local.DraftBatchSnapshot
import com.genericdoc.app.data.local.DraftBatchStore
import com.genericdoc.app.data.local.DraftPageSnapshot
import com.genericdoc.app.export.ExportFormat
import com.genericdoc.app.export.PdfPageSize
import com.genericdoc.app.vision.FilterPreset
import com.genericdoc.app.vision.VisionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal class DraftBatchCoordinator(
    private val scope: CoroutineScope,
    private val draftBatchStore: DraftBatchStore,
    private val workingCacheDir: () -> File,
    private val uiState: MutableStateFlow<ScanUiState>,
    private val onReservePageId: (Long) -> Unit,
    private val cancelAllBackgroundOcr: () -> Unit,
    private val scheduleBackgroundOcr: (Long, File, Long) -> Unit,
    private val refreshEstimatedSize: () -> Unit
) {
    fun loadInitialDraftSummary(): PendingDraftSummary? {
        val draft = draftBatchStore.loadDraft() ?: return null
        val maxId = draft.pages.maxOfOrNull { it.id } ?: 0L
        onReservePageId(maxId + 1L)
        return PendingDraftSummary(pageCount = draft.pages.size, updatedAt = draft.updatedAt)
    }

    fun resumePendingDraft(onReady: (goToPreview: Boolean) -> Unit) {
        cancelAllBackgroundOcr()
        scope.launch(Dispatchers.IO) {
            val draft = draftBatchStore.loadDraft()
            if (draft == null || draft.pages.isEmpty()) {
                uiState.update { it.copy(library = it.library.copy(pendingDraft = null)) }
                return@launch
            }
            val maxId = draft.pages.maxOfOrNull { it.id } ?: 0L
            onReservePageId(maxId + 1L)

            val safeActiveIndex = draft.activePageIndex.coerceIn(0, draft.pages.lastIndex)
            val restoredPages = draft.pages.mapIndexed { idx, p ->
                restoreDraftPage(p, decodeBitmap = ScanWindowPolicy.isInDisplayWindow(idx, safeActiveIndex))
            }
            val goPreview = restoredPages.getOrNull(safeActiveIndex)?.filteredPath != null
            DisplayBitmapWindowManager.updateAndTrimWindow(uiState) { state ->
                state.copy(
                    pages = restoredPages,
                    activePageIndex = safeActiveIndex,
                    isPracticeBatch = false,
                    editingDocumentId = null,
                    hasUnsavedEditChanges = false,
                    library = state.library.copy(pendingDraft = null)
                )
            }
            refreshEstimatedSize()
            if (uiState.value.save.includeOcr) {
                restoredPages.forEach { page ->
                    val filteredFile = page.filteredPath?.let(::File)?.takeIf { it.exists() }
                    if (filteredFile != null) {
                        scheduleBackgroundOcr(page.id, filteredFile, page.editRevision)
                    }
                }
            }
            withContext(Dispatchers.Main) { onReady(goPreview) }
        }
    }

    fun loadSavedDocumentForEditing(
        docId: Long,
        documentRepository: DocumentRepository,
        allocatePageId: () -> Long,
        onReady: () -> Unit,
        onError: () -> Unit
    ) {
        cancelAllBackgroundOcr()
        scope.launch(Dispatchers.IO) {
            try {
                val docWithPages = documentRepository.getDocumentWithPages(docId)
                val sortedPages = docWithPages?.pages
                    ?.sortedBy { it.pageIndex }
                    ?.filter { it.imagePath.isNotBlank() && File(it.imagePath).exists() }
                    .orEmpty()
                if (docWithPages == null || sortedPages.isEmpty()) {
                    withContext(Dispatchers.Main) { onError() }
                    return@launch
                }

                draftBatchStore.clearDraft(deleteFiles = true)
                val workDir = workingCacheDir().apply { mkdirs() }
                val restoredPages = sortedPages.mapIndexed { idx, pageEntity ->
                    val id = allocatePageId()
                    val workingCopy = File(workDir, "edit_${docId}_page_${id}.jpg")
                    File(pageEntity.imagePath).copyTo(workingCopy, overwrite = true)
                    val displayBmp = if (ScanWindowPolicy.isInDisplayWindow(idx, 0)) {
                        VisionEngine.decodeFileSampled(workingCopy.absolutePath, VisionEngine.UI_DISPLAY_MAX_SIDE_PX)
                    } else {
                        null
                    }
                    ScannedPage(
                        id = id,
                        originalPath = workingCopy.absolutePath,
                        warpedPath = workingCopy.absolutePath,
                        filteredPath = workingCopy.absolutePath,
                        displayBitmap = displayBmp,
                        displayIsFiltered = true,
                        quad = ScanBatchOps.fullImageQuad(),
                        rotationDegrees = 0,
                        brightnessOffset = 0f,
                        contrastScale = 1f,
                        filterPreset = FilterPreset.ORIGINAL,
                        filterIntensity = 100,
                        ocrResult = null
                    )
                }

                val doc = docWithPages.document
                val resolvedFormat = ExportFormat.entries.firstOrNull {
                    it.storageName.equals(doc.exportFormat, ignoreCase = true)
                }
                val resolvedPageSize = PdfPageSize.entries.firstOrNull {
                    it.storageName.equals(doc.pageSize, ignoreCase = true)
                }

                DisplayBitmapWindowManager.updateAndTrimWindow(uiState) { state ->
                    state.copy(
                        pages = restoredPages,
                        activePageIndex = 0,
                        isPracticeBatch = false,
                        editingDocumentId = docId,
                        hasUnsavedEditChanges = false,
                        uiErrorMessage = null,
                        library = state.library.copy(pendingDraft = null),
                        save = state.save.copy(
                            documentName = doc.title,
                            format = resolvedFormat ?: state.save.format,
                            pageSize = resolvedPageSize ?: state.save.pageSize,
                            savedMessage = null,
                            errorMessage = null
                        )
                    )
                }
                refreshEstimatedSize()
                if (uiState.value.save.includeOcr) {
                    restoredPages.forEach { page ->
                        val file = File(page.originalPath)
                        if (file.exists()) {
                            scheduleBackgroundOcr(page.id, file, page.editRevision)
                        }
                    }
                }
                withContext(Dispatchers.Main) { onReady() }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) { onError() }
            }
        }
    }

    fun discardPendingDraft() {
        cancelAllBackgroundOcr()
        scope.launch(Dispatchers.IO) {
            draftBatchStore.clearDraft(deleteFiles = true)
            uiState.update { it.copy(library = it.library.copy(pendingDraft = null)) }
        }
    }

    fun clearDraftAsync() {
        scope.launch(Dispatchers.IO) {
            draftBatchStore.clearDraft(deleteFiles = true)
        }
    }

    fun persistDraftSnapshotAsync() {
        scope.launch(Dispatchers.IO) { persistDraftSnapshot() }
    }

    fun persistDraftSnapshot() {
        val snapshot = uiState.value
        if (snapshot.isPracticeBatch || snapshot.pages.isEmpty() || snapshot.editingDocumentId != null || snapshot.isPdfAppendMode) return
        draftBatchStore.saveDraft(
            DraftBatchSnapshot(
                pages = snapshot.pages.map { p ->
                    DraftPageSnapshot(
                        id = p.id,
                        originalPath = p.originalPath,
                        warpedPath = p.warpedPath,
                        filteredPath = p.filteredPath,
                        quad = p.quad,
                        rotationDegrees = p.rotationDegrees,
                        brightnessOffset = p.brightnessOffset,
                        contrastScale = p.contrastScale,
                        filterPreset = p.filterPreset,
                        signatureStrokes = p.signatureStrokes,
                        watermarkText = p.watermarkText,
                        filterIntensity = p.filterIntensity,
                        flipHorizontal = p.flipHorizontal,
                        sharpness = p.sharpness,
                        deskewAngleDegrees = p.deskewAngleDegrees,
                        isCutOff = p.isCutOff
                    )
                },
                activePageIndex = snapshot.activePageIndex,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    private fun restoreDraftPage(p: DraftPageSnapshot, decodeBitmap: Boolean): ScannedPage {
        val displayBmp = if (decodeBitmap) {
            val filteredBmp = p.filteredPath?.let { path ->
                VisionEngine.decodeFileSampled(path, VisionEngine.UI_DISPLAY_MAX_SIDE_PX)
            }
            filteredBmp ?: VisionEngine.decodeFileSampled(
                p.originalPath,
                VisionEngine.UI_DISPLAY_MAX_SIDE_PX
            )
        } else {
            null
        }
        return ScannedPage(
            id = p.id,
            originalPath = p.originalPath,
            warpedPath = p.warpedPath,
            filteredPath = p.filteredPath,
            displayBitmap = displayBmp,
            displayIsFiltered = p.filteredPath != null,
            quad = p.quad,
            rotationDegrees = p.rotationDegrees,
            brightnessOffset = p.brightnessOffset,
            contrastScale = p.contrastScale,
            sharpness = p.sharpness,
            flipHorizontal = p.flipHorizontal,
            deskewAngleDegrees = p.deskewAngleDegrees,
            isCutOff = p.isCutOff,
            filterPreset = p.filterPreset,
            filterIntensity = p.filterIntensity,
            signatureStrokes = p.signatureStrokes,
            watermarkText = p.watermarkText
        )
    }
}
