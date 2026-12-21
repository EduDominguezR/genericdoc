package com.genericdoc.app.ui.scan

import android.app.Application
import android.graphics.Bitmap
import android.util.Log
import com.genericdoc.app.R
import com.genericdoc.app.vision.AutoAdjust
import com.genericdoc.app.vision.BitmapLifecycle
import com.genericdoc.app.vision.BitmapOverlayRenderer
import com.genericdoc.app.vision.DocumentQuad
import com.genericdoc.app.vision.FilterPreset
import com.genericdoc.app.vision.NormalizedPoint
import com.genericdoc.app.vision.ScanEnhancer
import com.genericdoc.app.vision.SignatureStroke
import com.genericdoc.app.vision.VisionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal class PageEditCoordinator(
    private val app: Application,
    private val scope: CoroutineScope,
    private val ocrCoordinator: PageOcrCoordinator,
    private val draftCoordinator: DraftBatchCoordinator,
    private val uiState: MutableStateFlow<ScanUiState>,
    private val workingCacheDir: () -> File,
    private val refreshEstimatedSize: () -> Unit,
    private val defaultFilterPreset: () -> FilterPreset = { FilterPreset.ENHANCED }
) {
    private var filterJob: Job? = null
    private var applyAllJob: Job? = null

    fun cancelJobs() {
        filterJob?.cancel()
        filterJob = null
        applyAllJob?.cancel()
        applyAllJob = null
    }

    fun ensureOriginalDisplayForActivePage() {
        val page = uiState.value.activePage ?: return
        if (!page.displayIsFiltered && page.displayBitmap != null && !page.displayBitmap.isRecycled) return
        val pageId = page.id
        scope.launch(Dispatchers.IO) {
            val bmp = VisionEngine.decodeFileSampled(page.originalPath, VisionEngine.UI_DISPLAY_MAX_SIDE_PX)
                ?: return@launch
            var installed = false
            uiState.update { state ->
                val idx = state.pages.indexOfFirst { it.id == pageId }
                if (idx < 0 || !ScanWindowPolicy.isInDisplayWindow(idx, state.activePageIndex)) {
                    state
                } else {
                    installed = true
                    updatePageAt(
                        state,
                        idx,
                        state.pages[idx].copy(displayBitmap = bmp, displayIsFiltered = false)
                    )
                }
            }
            if (!installed) {
                DisplayBitmapWindowManager.recycleUnpublished(bmp, uiState)
            }
        }
    }

    fun selectActivePage(index: Int) {
        DisplayBitmapWindowManager.updateAndTrimWindow(uiState) { state ->
            if (index in state.pages.indices) state.copy(activePageIndex = index) else state
        }
        scope.launch(Dispatchers.IO) {
            DisplayBitmapWindowManager.reloadWindowBitmaps(uiState)
        }
    }

    fun moveActivePage(delta: Int) {
        var moved = false
        DisplayBitmapWindowManager.updateAndTrimWindow(uiState) { state ->
            val (nextPages, nextActive) = ScanBatchOps.movePage(state.pages, state.activePageIndex, delta)
            if (nextPages == state.pages) return@updateAndTrimWindow state
            moved = true
            state.copy(
                pages = nextPages,
                activePageIndex = nextActive,
                hasUnsavedEditChanges = if (state.editingDocumentId != null) true else state.hasUnsavedEditChanges
            )
        }
        if (moved) {
            draftCoordinator.persistDraftSnapshotAsync()
            scope.launch(Dispatchers.IO) {
                DisplayBitmapWindowManager.reloadWindowBitmaps(uiState)
            }
        }
    }

    fun deleteActivePage() {
        var removedId: Long? = null
        DisplayBitmapWindowManager.updateAndTrimWindow(uiState) { state ->
            val deleted = ScanBatchOps.deletePage(state.pages, state.activePageIndex, state.activePageIndex)
                ?: return@updateAndTrimWindow state
            removedId = state.pages.getOrNull(state.activePageIndex)?.id
            val (nextPages, nextActive) = deleted
            state.copy(
                pages = nextPages,
                activePageIndex = nextActive,
                hasUnsavedEditChanges = if (state.editingDocumentId != null) true else state.hasUnsavedEditChanges
            )
        }
        removedId?.let { id ->
            ocrCoordinator.cancelBackgroundOcr(id)
            draftCoordinator.persistDraftSnapshotAsync()
            refreshEstimatedSize()
            scope.launch(Dispatchers.IO) {
                DisplayBitmapWindowManager.reloadWindowBitmaps(uiState)
            }
        }
    }

    fun rotateActivePageAndRenderPreview() {
        rotateActivePage()
        applyEditAndRenderPreview {}
    }

    fun updateCorner(cornerIndex: Int, point: NormalizedPoint) {
        uiState.update { state ->
            val page = state.activePage ?: return@update state
            val clamped = NormalizedPoint(point.x.coerceIn(0f, 1f), point.y.coerceIn(0f, 1f))
            val updatedQuad = when (cornerIndex) {
                0 -> page.quad.copy(topLeft = clamped)
                1 -> page.quad.copy(topRight = clamped)
                2 -> page.quad.copy(bottomRight = clamped)
                else -> page.quad.copy(bottomLeft = clamped)
            }
            updatePageAt(state, state.activePageIndex, ocrCoordinator.invalidatePageOcr(page).copy(quad = updatedQuad))
        }
        draftCoordinator.persistDraftSnapshotAsync()
    }

    fun runAutoCropOnActivePage() {
        val page = uiState.value.activePage ?: return
        scope.launch(Dispatchers.Default) {
            var decoded: Bitmap? = null
            try {
                val existing = page.displayBitmap?.takeIf { !page.displayIsFiltered && !it.isRecycled }
                val sample = existing ?: withContext(Dispatchers.IO) {
                    VisionEngine.decodeFileSampled(page.originalPath, VisionEngine.UI_DISPLAY_MAX_SIDE_PX)
                }?.also { decoded = it } ?: return@launch
                val detected = VisionEngine.detectDocumentQuad(sample) ?: DocumentQuad.defaultInset()
                uiState.update { state ->
                    val current = state.activePage ?: return@update state
                    updatePageAt(
                        state,
                        state.activePageIndex,
                        ocrCoordinator.invalidatePageOcr(current).copy(
                            quad = detected,
                            isCutOff = AutoAdjust.isQuadCutOff(detected)
                        )
                    )
                }
                withContext(Dispatchers.IO) { draftCoordinator.persistDraftSnapshot() }
            } catch (t: Throwable) {
                Log.e(TAG, "Error en recorte automático", t)
            } finally {
                decoded?.let { BitmapLifecycle.recycleIfNotIn(it) }
            }
        }
    }

    fun runAutoAdjustOnActivePage() {
        val page = uiState.value.activePage ?: return
        val pageId = page.id
        uiState.update { it.copy(isProcessingPage = true, uiErrorMessage = null) }
        scope.launch(Dispatchers.Default) {
            var decoded: Bitmap? = null
            try {
                val existing = page.displayBitmap?.takeIf { !page.displayIsFiltered && !it.isRecycled }
                val sample = existing ?: withContext(Dispatchers.IO) {
                    VisionEngine.decodeFileSampled(page.originalPath, VisionEngine.UI_DISPLAY_MAX_SIDE_PX)
                }?.also { decoded = it } ?: run {
                    uiState.update { it.copy(isProcessingPage = false) }
                    return@launch
                }
                val result = AutoAdjust.analyze(sample, defaultFilterPreset())
                uiState.update { state ->
                    val idx = state.pages.indexOfFirst { it.id == pageId }
                    if (idx < 0) return@update state.copy(isProcessingPage = false)
                    val current = state.pages[idx]
                    updatePageAt(
                        state.copy(isProcessingPage = false),
                        idx,
                        ocrCoordinator.invalidatePageOcr(current).copy(
                            quad = result.quad,
                            rotationDegrees = (result.autoRotationDegrees % 360 + 360) % 360,
                            deskewAngleDegrees = result.deskewAngleDegrees,
                            isCutOff = result.isCutOff,
                            filterPreset = result.recommendedFilter,
                            filterIntensity = ScanEnhancer.DEFAULT_INTENSITY,
                            warpedPath = null,
                            filteredPath = null
                        )
                    )
                }
                withContext(Dispatchers.IO) { draftCoordinator.persistDraftSnapshot() }
            } catch (t: Throwable) {
                Log.e(TAG, "Error en ajuste automático", t)
                uiState.update {
                    it.copy(
                        isProcessingPage = false,
                        uiErrorMessage = app.getString(R.string.vm_err_process_page, t.localizedMessage ?: t.javaClass.simpleName)
                    )
                }
            } finally {
                decoded?.let { BitmapLifecycle.recycleIfNotIn(it) }
            }
        }
    }

    fun restoreOriginalOnActivePage() {
        val page = uiState.value.activePage ?: return
        val pageId = page.id
        ocrCoordinator.cancelBackgroundOcr(pageId)
        filterJob?.cancel()
        uiState.update { state ->
            val idx = state.pages.indexOfFirst { it.id == pageId }
            if (idx < 0) return@update state
            val current = state.pages[idx]
            updatePageAt(
                state.copy(
                    hasUnsavedEditChanges = if (state.editingDocumentId != null) true else state.hasUnsavedEditChanges
                ),
                idx,
                ocrCoordinator.invalidatePageOcr(current).copy(
                    quad = ScanBatchOps.fullImageQuad(),
                    rotationDegrees = 0,
                    flipHorizontal = false,
                    deskewAngleDegrees = 0.0,
                    isCutOff = false,
                    brightnessOffset = 0f,
                    contrastScale = 1f,
                    sharpness = 0f,
                    filterPreset = FilterPreset.ORIGINAL,
                    filterIntensity = ScanEnhancer.DEFAULT_INTENSITY,
                    signatureStrokes = emptyList(),
                    watermarkText = "",
                    warpedPath = null,
                    filteredPath = null,
                    displayIsFiltered = false
                )
            )
        }
        draftCoordinator.persistDraftSnapshotAsync()
        ensureOriginalDisplayForActivePage()
        refreshEstimatedSize()
    }

    fun rotateActivePage() {
        uiState.update { state ->
            val page = state.activePage ?: return@update state
            val nextRot = (page.rotationDegrees + 90) % 360
            updatePageAt(state, state.activePageIndex, ocrCoordinator.invalidatePageOcr(page).copy(rotationDegrees = nextRot))
        }
        draftCoordinator.persistDraftSnapshotAsync()
    }

    fun rotateActivePageLeft() {
        uiState.update { state ->
            val page = state.activePage ?: return@update state
            val nextRot = (page.rotationDegrees + 270) % 360
            updatePageAt(state, state.activePageIndex, ocrCoordinator.invalidatePageOcr(page).copy(rotationDegrees = nextRot))
        }
        draftCoordinator.persistDraftSnapshotAsync()
    }

    fun flipActivePageHorizontal() {
        uiState.update { state ->
            val page = state.activePage ?: return@update state
            updatePageAt(
                state,
                state.activePageIndex,
                ocrCoordinator.invalidatePageOcr(page).copy(flipHorizontal = !page.flipHorizontal)
            )
        }
        draftCoordinator.persistDraftSnapshotAsync()
    }

    fun setBrightness(offset: Float) {
        uiState.update { state ->
            val page = state.activePage ?: return@update state
            updatePageAt(
                state,
                state.activePageIndex,
                ocrCoordinator.invalidatePageOcr(page).copy(brightnessOffset = offset.coerceIn(-0.6f, 0.6f))
            )
        }
        draftCoordinator.persistDraftSnapshotAsync()
    }

    fun setContrast(scale: Float) {
        uiState.update { state ->
            val page = state.activePage ?: return@update state
            updatePageAt(
                state,
                state.activePageIndex,
                ocrCoordinator.invalidatePageOcr(page).copy(contrastScale = scale.coerceIn(0.6f, 2.0f))
            )
        }
        draftCoordinator.persistDraftSnapshotAsync()
    }

    fun setSharpness(sharpness: Float) {
        uiState.update { state ->
            val page = state.activePage ?: return@update state
            updatePageAt(
                state,
                state.activePageIndex,
                ocrCoordinator.invalidatePageOcr(page).copy(sharpness = sharpness.coerceIn(0f, 1f))
            )
        }
        draftCoordinator.persistDraftSnapshotAsync()
    }

    fun setSignatureOnActivePage(strokes: List<SignatureStroke>) {
        uiState.update { state ->
            val page = state.activePage ?: return@update state
            updatePageAt(state, state.activePageIndex, ocrCoordinator.invalidatePageOcr(page).copy(signatureStrokes = strokes))
        }
        draftCoordinator.persistDraftSnapshotAsync()
    }

    fun setWatermarkOnActivePage(text: String) {
        uiState.update { state ->
            val page = state.activePage ?: return@update state
            updatePageAt(state, state.activePageIndex, ocrCoordinator.invalidatePageOcr(page).copy(watermarkText = text))
        }
        draftCoordinator.persistDraftSnapshotAsync()
    }

    fun applyEditAndRenderPreview(onComplete: () -> Unit) {
        val stateSnapshot = uiState.value
        if (stateSnapshot.isProcessingPage) return
        val page = stateSnapshot.activePage
        if (page == null) {
            Log.e(TAG, "applyEditAndRenderPreview: no hay página activa para procesar")
            uiState.update { it.copy(uiErrorMessage = app.getString(R.string.edit_no_pages)) }
            return
        }
        val index = stateSnapshot.activePageIndex
        ocrCoordinator.cancelBackgroundOcr(page.id)
        uiState.update { it.copy(isProcessingPage = true, uiErrorMessage = null) }

        scope.launch(Dispatchers.IO) {
            try {
                val (_, filteredFile) = renderFromOriginalAndCommit(page, index)
                draftCoordinator.persistDraftSnapshot()
                refreshEstimatedSize()
                val committedRev = uiState.value.pages.getOrNull(index)?.editRevision ?: 0L
                if (uiState.value.save.includeOcr && committedRev > 0L) {
                    ocrCoordinator.scheduleBackgroundOcr(page.id, filteredFile, committedRev)
                }
                withContext(Dispatchers.Main) { onComplete() }
            } catch (t: Throwable) {
                Log.e(TAG, "Error renderizando vista previa (pagina=${page.id}, rot=${page.rotationDegrees}, filtro=${page.filterPreset})", t)
                uiState.update {
                    it.copy(
                        isProcessingPage = false,
                        uiErrorMessage = app.getString(R.string.vm_err_process_page, t.localizedMessage ?: t.javaClass.simpleName)
                    )
                }
            }
        }
    }

    fun setFilterPreset(preset: FilterPreset) {
        val stateSnapshot = uiState.value
        val page = stateSnapshot.activePage ?: return
        applyPresetAndIntensityToActive(preset, page.filterIntensity)
    }

    fun setFilterIntensity(intensity: Int) {
        val stateSnapshot = uiState.value
        val page = stateSnapshot.activePage ?: return
        val safe = ScanEnhancer.clampIntensity(intensity)
        if (page.filterIntensity == safe) return
        uiState.update { state ->
            val current = state.pages.getOrNull(state.activePageIndex) ?: return@update state
            updatePageAt(state, state.activePageIndex, current.copy(filterIntensity = safe))
        }
        applyPresetAndIntensityToActive(page.filterPreset, safe)
    }

    private fun applyPresetAndIntensityToActive(preset: FilterPreset, intensity: Int) {
        val stateSnapshot = uiState.value
        val page = stateSnapshot.activePage ?: return
        val index = stateSnapshot.activePageIndex
        ocrCoordinator.cancelBackgroundOcr(page.id)
        filterJob?.cancel()
        uiState.update { it.copy(isProcessingPage = true, uiErrorMessage = null) }

        filterJob = scope.launch(Dispatchers.IO) {
            try {
                val filteredFile = renderFilterFromBaseAndCommit(page, index, preset, intensity)
                draftCoordinator.persistDraftSnapshot()
                refreshEstimatedSize()
                val committedRev = uiState.value.pages.getOrNull(index)?.editRevision ?: 0L
                if (uiState.value.save.includeOcr && committedRev > 0L) {
                    ocrCoordinator.scheduleBackgroundOcr(page.id, filteredFile, committedRev)
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Error aplicando filtro $preset (pagina=${page.id})", t)
                uiState.update {
                    it.copy(
                        isProcessingPage = false,
                        uiErrorMessage = app.getString(R.string.vm_err_apply_filter, t.localizedMessage ?: t.javaClass.simpleName)
                    )
                }
            }
        }
    }

    fun applyFilterToAllPages() {
        val snapshot = uiState.value
        val active = snapshot.activePage ?: return
        if (snapshot.pages.size <= 1) return
        val preset = active.filterPreset
        val intensity = active.filterIntensity

        applyAllJob?.cancel()
        uiState.update { state ->
            val updatedPages = state.pages.map { p ->
                if (p.id == active.id) p
                else p.copy(filterPreset = preset, filterIntensity = intensity, ocrResult = null)
            }
            state.copy(
                pages = updatedPages,
                isProcessingPage = true,
                hasUnsavedEditChanges = if (state.editingDocumentId != null) true else state.hasUnsavedEditChanges
            )
        }

        applyAllJob = scope.launch(Dispatchers.IO) {
            try {
                val pagesSnapshot = uiState.value.pages
                for ((idx, page) in pagesSnapshot.withIndex()) {
                    if (page.id == active.id) continue
                    ocrCoordinator.cancelBackgroundOcr(page.id)
                    val filteredFile = renderFilterToDiskOnly(page, preset, intensity)
                    val inWindow = ScanWindowPolicy.isInDisplayWindow(idx, uiState.value.activePageIndex)
                    val windowBmp = if (inWindow) {
                        VisionEngine.decodeFileSampled(filteredFile.absolutePath, VisionEngine.UI_DISPLAY_MAX_SIDE_PX)
                    } else {
                        null
                    }
                    DisplayBitmapWindowManager.updateAndTrimWindow(uiState) { state ->
                        val currentIdx = state.pages.indexOfFirst { it.id == page.id }
                        if (currentIdx < 0) return@updateAndTrimWindow state
                        val current = state.pages[currentIdx]
                        updatePageAt(
                            state,
                            currentIdx,
                            current.copy(
                                filterPreset = preset,
                                filterIntensity = intensity,
                                filteredPath = filteredFile.absolutePath,
                                displayBitmap = windowBmp ?: current.displayBitmap,
                                displayIsFiltered = true,
                                ocrResult = null,
                                editRevision = current.editRevision + 1L
                            )
                        )
                    }
                    val committedRev = uiState.value.pages.firstOrNull { it.id == page.id }?.editRevision ?: 0L
                    if (uiState.value.save.includeOcr && committedRev > 0L) {
                        ocrCoordinator.scheduleBackgroundOcr(page.id, filteredFile, committedRev)
                    }
                }
                draftCoordinator.persistDraftSnapshot()
                refreshEstimatedSize()
            } catch (t: Throwable) {
                Log.e(TAG, "Error aplicando filtro a todas las páginas", t)
                uiState.update {
                    it.copy(
                        uiErrorMessage = app.getString(R.string.vm_err_apply_filter, t.localizedMessage ?: t.javaClass.simpleName)
                    )
                }
            } finally {
                uiState.update { it.copy(isProcessingPage = false) }
            }
        }
    }

    suspend fun generateFilterThumbnail(
        page: ScannedPage,
        preset: FilterPreset,
        intensity: Int
    ): Bitmap? = withContext(Dispatchers.Default) {
        val baseBmp = withContext(Dispatchers.IO) {
            val basePath = page.warpedPath ?: page.originalPath
            VisionEngine.decodeFileSampled(basePath, ScanEnhancer.THUMBNAIL_MAX_SIDE_PX)
        } ?: return@withContext null
        var enhanced: Bitmap? = null
        try {
            enhanced = ScanEnhancer.enhance(
                bitmap = baseBmp,
                preset = preset,
                intensity = intensity,
                brightnessOffset = page.brightnessOffset,
                contrastScale = page.contrastScale,
                sharpness = page.sharpness,
                maxLongSidePx = ScanEnhancer.THUMBNAIL_MAX_SIDE_PX
            )
            enhanced
        } finally {
            if (enhanced != null && enhanced !== baseBmp) {
                BitmapLifecycle.recycleIfNotIn(baseBmp, enhanced)
            }
        }
    }

    private suspend fun renderFromOriginalAndCommit(page: ScannedPage, index: Int): Pair<String, File> {
        var sourceBmp: Bitmap? = null
        var warped: Bitmap? = null
        var displayBmp: Bitmap? = null
        var publishedDisplayBmp: Bitmap? = null
        try {
            sourceBmp = VisionEngine.decodeFileSampled(page.originalPath, ScanEnhancer.PREVIEW_MAX_SIDE_PX)
                ?: throw IllegalStateException("No se encontró el archivo de la página.")
            warped = withContext(Dispatchers.Default) {
                VisionEngine.warpPerspective(
                    bitmap = sourceBmp,
                    quad = page.quad,
                    rotationDegrees = page.rotationDegrees,
                    flipHorizontal = page.flipHorizontal,
                    deskewAngleDegrees = page.deskewAngleDegrees
                )
            }
            BitmapLifecycle.recycleIfNotIn(sourceBmp, warped)

            val warpedFile = File(workingCacheDir(), "page_${page.id}_warped.jpg")
            VisionEngine.saveBitmapJpeg(warped, warpedFile, 90)
            val filteredFile = File(workingCacheDir(), "page_${page.id}_filtered.jpg")
            displayBmp = applyFilterOverlayAndSave(
                baseBmp = warped,
                page = page,
                preset = page.filterPreset,
                intensity = page.filterIntensity,
                filteredFile = filteredFile,
                keepExtra = sourceBmp
            )

            publishedDisplayBmp = commitFilteredPage(
                index = index,
                preset = page.filterPreset,
                intensity = page.filterIntensity,
                warpedPath = warpedFile.absolutePath,
                filteredPath = filteredFile.absolutePath,
                displayBmp = displayBmp
            )
            return warpedFile.absolutePath to filteredFile
        } finally {
            val activeUiBitmaps = uiState.value.pages.mapNotNull { it.displayBitmap }.toTypedArray()
            BitmapLifecycle.recycleIfNotIn(sourceBmp, publishedDisplayBmp, *activeUiBitmaps)
            BitmapLifecycle.recycleIfNotIn(warped, sourceBmp, publishedDisplayBmp, *activeUiBitmaps)
            if (publishedDisplayBmp == null) {
                BitmapLifecycle.recycleIfNotIn(displayBmp, sourceBmp, *activeUiBitmaps)
            }
        }
    }

    private suspend fun renderFilterFromBaseAndCommit(
        page: ScannedPage,
        index: Int,
        preset: FilterPreset,
        intensity: Int
    ): File {
        var origBmp: Bitmap? = null
        var sourceBmp: Bitmap? = null
        var displayBmp: Bitmap? = null
        var publishedDisplayBmp: Bitmap? = null
        try {
            sourceBmp = page.warpedPath?.let {
                VisionEngine.decodeFileSampled(it, ScanEnhancer.PREVIEW_MAX_SIDE_PX)
            } ?: run {
                val orig = VisionEngine.decodeFileSampled(page.originalPath, ScanEnhancer.PREVIEW_MAX_SIDE_PX)
                    ?: throw IllegalStateException("Falta imagen de origen.")
                origBmp = orig
                val warpedOrig = withContext(Dispatchers.Default) {
                    VisionEngine.warpPerspective(
                        bitmap = orig,
                        quad = page.quad,
                        rotationDegrees = page.rotationDegrees,
                        flipHorizontal = page.flipHorizontal,
                        deskewAngleDegrees = page.deskewAngleDegrees
                    )
                }
                BitmapLifecycle.recycleIfNotIn(orig, warpedOrig)
                warpedOrig
            }
            val filteredFile = File(workingCacheDir(), "page_${page.id}_filtered.jpg")
            displayBmp = applyFilterOverlayAndSave(sourceBmp, page, preset, intensity, filteredFile, keepExtra = origBmp)
            publishedDisplayBmp = commitFilteredPage(
                index = index,
                preset = preset,
                intensity = intensity,
                warpedPath = page.warpedPath,
                filteredPath = filteredFile.absolutePath,
                displayBmp = displayBmp
            )
            return filteredFile
        } finally {
            val activeUiBitmaps = uiState.value.pages.mapNotNull { it.displayBitmap }.toTypedArray()
            BitmapLifecycle.recycleIfNotIn(origBmp, publishedDisplayBmp, *activeUiBitmaps)
            BitmapLifecycle.recycleIfNotIn(sourceBmp, origBmp, publishedDisplayBmp, *activeUiBitmaps)
            if (publishedDisplayBmp == null) {
                BitmapLifecycle.recycleIfNotIn(displayBmp, origBmp, *activeUiBitmaps)
            }
        }
    }

    private suspend fun renderFilterToDiskOnly(
        page: ScannedPage,
        preset: FilterPreset,
        intensity: Int
    ): File {
        var origBmp: Bitmap? = null
        var sourceBmp: Bitmap? = null
        var filteredBase: Bitmap? = null
        var finalBitmap: Bitmap? = null
        val filteredFile = File(workingCacheDir(), "page_${page.id}_filtered.jpg")
        try {
            sourceBmp = page.warpedPath?.let {
                VisionEngine.decodeFileSampled(it, ScanEnhancer.PREVIEW_MAX_SIDE_PX)
            } ?: run {
                val orig = VisionEngine.decodeFileSampled(page.originalPath, ScanEnhancer.PREVIEW_MAX_SIDE_PX)
                    ?: throw IllegalStateException("Falta imagen de origen.")
                origBmp = orig
                val warpedOrig = withContext(Dispatchers.Default) {
                    VisionEngine.warpPerspective(
                        bitmap = orig,
                        quad = page.quad,
                        rotationDegrees = page.rotationDegrees,
                        flipHorizontal = page.flipHorizontal,
                        deskewAngleDegrees = page.deskewAngleDegrees
                    )
                }
                BitmapLifecycle.recycleIfNotIn(orig, warpedOrig)
                warpedOrig
            }
            filteredBase = withContext(Dispatchers.Default) {
                ScanEnhancer.enhance(
                    bitmap = sourceBmp,
                    preset = preset,
                    intensity = intensity,
                    brightnessOffset = page.brightnessOffset,
                    contrastScale = page.contrastScale,
                    sharpness = page.sharpness,
                    maxLongSidePx = ScanEnhancer.PREVIEW_MAX_SIDE_PX
                )
            }
            finalBitmap = BitmapOverlayRenderer.applyOverlays(filteredBase, page.signatureStrokes, page.watermarkText)
            VisionEngine.saveBitmapJpeg(finalBitmap, filteredFile, 90)
            return filteredFile
        } finally {
            val activeUiBitmaps = uiState.value.pages.mapNotNull { it.displayBitmap }.toTypedArray()
            BitmapLifecycle.recycleIfNotIn(origBmp, *activeUiBitmaps)
            BitmapLifecycle.recycleIfNotIn(sourceBmp, origBmp, *activeUiBitmaps)
            BitmapLifecycle.recycleIfNotIn(filteredBase, origBmp, sourceBmp, *activeUiBitmaps)
            BitmapLifecycle.recycleIfNotIn(finalBitmap, origBmp, sourceBmp, filteredBase, *activeUiBitmaps)
        }
    }

    private suspend fun applyFilterOverlayAndSave(
        baseBmp: Bitmap,
        page: ScannedPage,
        preset: FilterPreset,
        intensity: Int,
        filteredFile: File,
        keepExtra: Bitmap?
    ): Bitmap {
        var filteredBase: Bitmap? = null
        var finalBitmap: Bitmap? = null
        var displayBmp: Bitmap? = null
        try {
            filteredBase = withContext(Dispatchers.Default) {
                ScanEnhancer.enhance(
                    bitmap = baseBmp,
                    preset = preset,
                    intensity = intensity,
                    brightnessOffset = page.brightnessOffset,
                    contrastScale = page.contrastScale,
                    sharpness = page.sharpness,
                    maxLongSidePx = ScanEnhancer.PREVIEW_MAX_SIDE_PX
                )
            }
            BitmapLifecycle.recycleIfNotIn(baseBmp, keepExtra, filteredBase)

            finalBitmap = BitmapOverlayRenderer.applyOverlays(filteredBase, page.signatureStrokes, page.watermarkText)
            BitmapLifecycle.recycleIfNotIn(filteredBase, keepExtra, baseBmp, finalBitmap)

            VisionEngine.saveBitmapJpeg(finalBitmap, filteredFile, 90)
            displayBmp = VisionEngine.downscaleToMaxSide(finalBitmap, VisionEngine.UI_DISPLAY_MAX_SIDE_PX)
            BitmapLifecycle.recycleIfNotIn(finalBitmap, keepExtra, baseBmp, filteredBase, displayBmp)
            return displayBmp
        } finally {
            val activeUiBitmaps = uiState.value.pages.mapNotNull { it.displayBitmap }.toTypedArray()
            BitmapLifecycle.recycleIfNotIn(filteredBase, baseBmp, keepExtra, displayBmp, *activeUiBitmaps)
            BitmapLifecycle.recycleIfNotIn(finalBitmap, baseBmp, keepExtra, filteredBase, displayBmp, *activeUiBitmaps)
        }
    }

    private fun commitFilteredPage(
        index: Int,
        preset: FilterPreset,
        intensity: Int,
        warpedPath: String?,
        filteredPath: String,
        displayBmp: Bitmap
    ): Bitmap? {
        var published: Bitmap? = null
        DisplayBitmapWindowManager.updateAndTrimWindow(uiState) { state ->
            val current = state.pages.getOrNull(index) ?: return@updateAndTrimWindow state.copy(isProcessingPage = false)
            published = displayBmp
            val updatedState = state.copy(
                isProcessingPage = false,
                uiErrorMessage = null,
                hasUnsavedEditChanges = if (state.editingDocumentId != null) true else state.hasUnsavedEditChanges
            )
            updatePageAt(
                updatedState,
                index,
                current.copy(
                    filterPreset = preset,
                    filterIntensity = intensity,
                    warpedPath = warpedPath,
                    filteredPath = filteredPath,
                    displayBitmap = displayBmp,
                    displayIsFiltered = true,
                    ocrResult = null,
                    editRevision = current.editRevision + 1L
                )
            )
        }
        return published
    }

    companion object {
        private const val TAG = "GenericDocVM"
    }
}
