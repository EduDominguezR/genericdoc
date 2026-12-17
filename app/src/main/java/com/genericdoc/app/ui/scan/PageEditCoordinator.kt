package com.genericdoc.app.ui.scan

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.genericdoc.app.R
import com.genericdoc.app.data.prefs.AppOperationMode
import com.genericdoc.app.online.JpegMetadataSanitizer
import com.genericdoc.app.online.OnlineActionResult
import com.genericdoc.app.online.OnlineServices
import com.genericdoc.app.vision.BitmapLifecycle
import com.genericdoc.app.vision.BitmapOverlayRenderer
import com.genericdoc.app.vision.DocumentQuad
import com.genericdoc.app.vision.FilterPreset
import com.genericdoc.app.vision.NormalizedPoint
import com.genericdoc.app.vision.SignatureStroke
import com.genericdoc.app.vision.VisionEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

internal class PageEditCoordinator(
    private val app: Application,
    private val scope: CoroutineScope,
    private val onlineServices: OnlineServices,
    private val ocrCoordinator: PageOcrCoordinator,
    private val draftCoordinator: DraftBatchCoordinator,
    private val uiState: MutableStateFlow<ScanUiState>,
    private val workingCacheDir: () -> File,
    private val refreshEstimatedSize: () -> Unit
) {
    private var onlineEnhanceJob: Job? = null

    fun cancelJobs() {
        onlineEnhanceJob?.cancel()
        onlineEnhanceJob = null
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
            val clamped = NormalizedPoint(point.x.coerceIn(0.02f, 0.98f), point.y.coerceIn(0.02f, 0.98f))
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
        scope.launch(Dispatchers.IO) {
            try {
                val sample = page.displayBitmap?.takeIf { !page.displayIsFiltered && !it.isRecycled }
                    ?: VisionEngine.decodeFileSampled(page.originalPath, VisionEngine.UI_DISPLAY_MAX_SIDE_PX)
                    ?: return@launch
                val detected = VisionEngine.detectDocumentQuad(sample) ?: DocumentQuad.defaultInset()
                uiState.update { state ->
                    val current = state.activePage ?: return@update state
                    updatePageAt(state, state.activePageIndex, ocrCoordinator.invalidatePageOcr(current).copy(quad = detected))
                }
                draftCoordinator.persistDraftSnapshot()
            } catch (t: Throwable) {
                Log.e(TAG, "Error en recorte automático", t)
            }
        }
    }

    fun rotateActivePage() {
        uiState.update { state ->
            val page = state.activePage ?: return@update state
            val nextRot = (page.rotationDegrees + 90) % 360
            updatePageAt(state, state.activePageIndex, ocrCoordinator.invalidatePageOcr(page).copy(rotationDegrees = nextRot))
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
                val (warpedPath, filteredFile) = renderFromOriginalAndCommit(page, index)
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
        if (stateSnapshot.isProcessingPage) return
        val page = stateSnapshot.activePage ?: return
        val index = stateSnapshot.activePageIndex
        ocrCoordinator.cancelBackgroundOcr(page.id)
        uiState.update { it.copy(isProcessingPage = true, uiErrorMessage = null) }

        scope.launch(Dispatchers.IO) {
            try {
                val filteredFile = renderFilterFromBaseAndCommit(page, index, preset)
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

    private fun renderFromOriginalAndCommit(page: ScannedPage, index: Int): Pair<String, File> {
        // Propiedad de bitmaps: sourceBmp, warped, filteredBase y finalBitmap se crean en disco/RAM solo para esta operación;
        // sourceBmp nunca proviene de page.displayBitmap (propiedad de la interfaz).
        var sourceBmp: Bitmap? = null
        var warped: Bitmap? = null
        var displayBmp: Bitmap? = null
        var publishedDisplayBmp: Bitmap? = null
        try {
            sourceBmp = VisionEngine.decodeFileSampled(page.originalPath, 1600)
                ?: throw IllegalStateException("No se encontró el archivo de la página.")
            warped = VisionEngine.warpPerspective(sourceBmp, page.quad, page.rotationDegrees)
            BitmapLifecycle.recycleIfNotIn(sourceBmp, warped)

            val warpedFile = File(workingCacheDir(), "page_${page.id}_warped.jpg")
            VisionEngine.saveBitmapJpeg(warped, warpedFile, 90)
            val filteredFile = File(workingCacheDir(), "page_${page.id}_filtered.jpg")
            displayBmp = applyFilterOverlayAndSave(warped, page, page.filterPreset, filteredFile, keepExtra = sourceBmp)

            publishedDisplayBmp = commitFilteredPage(
                index = index,
                preset = page.filterPreset,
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

    private fun renderFilterFromBaseAndCommit(
        page: ScannedPage,
        index: Int,
        preset: FilterPreset
    ): File {
        var origBmp: Bitmap? = null
        var sourceBmp: Bitmap? = null
        var displayBmp: Bitmap? = null
        var publishedDisplayBmp: Bitmap? = null
        try {
            sourceBmp = page.warpedPath?.let { VisionEngine.decodeFileSampled(it, 1600) } ?: run {
                val orig = VisionEngine.decodeFileSampled(page.originalPath, 1600)
                    ?: throw IllegalStateException("Falta imagen de origen.")
                origBmp = orig
                val warpedOrig = VisionEngine.warpPerspective(orig, page.quad, page.rotationDegrees)
                BitmapLifecycle.recycleIfNotIn(orig, warpedOrig)
                warpedOrig
            }
            val filteredFile = File(workingCacheDir(), "page_${page.id}_filtered.jpg")
            displayBmp = applyFilterOverlayAndSave(sourceBmp, page, preset, filteredFile, keepExtra = origBmp)
            publishedDisplayBmp = commitFilteredPage(
                index = index,
                preset = preset,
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

    private fun applyFilterOverlayAndSave(
        baseBmp: Bitmap,
        page: ScannedPage,
        preset: FilterPreset,
        filteredFile: File,
        keepExtra: Bitmap?
    ): Bitmap {
        var filteredBase: Bitmap? = null
        var finalBitmap: Bitmap? = null
        var displayBmp: Bitmap? = null
        try {
            filteredBase = VisionEngine.applyFilter(baseBmp, preset, page.brightnessOffset, page.contrastScale)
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

    fun enhanceActivePageOnline() {
        val stateSnapshot = uiState.value
        if (!onlineServices.isOnlineFlavorSupported) {
            uiState.update { it.copy(onlineStatusMessage = app.getString(R.string.vm_offline_blocked)) }
            return
        }
        if (stateSnapshot.settings.appMode != AppOperationMode.ONLINE) {
            uiState.update { it.copy(onlineStatusMessage = app.getString(R.string.vm_online_mode_required)) }
            return
        }
        if (!stateSnapshot.settings.onlineEnabled) {
            uiState.update { it.copy(onlineStatusMessage = app.getString(R.string.vm_online_disabled)) }
            return
        }
        val endpoint = stateSnapshot.settings.customEnhanceUrl.trim()
        if (!endpoint.startsWith("https://")) {
            uiState.update { it.copy(onlineStatusMessage = app.getString(R.string.vm_online_bad_url)) }
            return
        }
        val index = stateSnapshot.activePageIndex
        val page = stateSnapshot.pages.getOrNull(index) ?: return
        val sourcePath = page.filteredPath ?: page.warpedPath ?: page.originalPath
        ocrCoordinator.cancelBackgroundOcr(page.id)

        onlineEnhanceJob?.cancel()
        onlineEnhanceJob = scope.launch(Dispatchers.IO) {
            runOnlineEnhanceJob(page.id, index, sourcePath, endpoint)
        }
    }

    private suspend fun runOnlineEnhanceJob(pageId: Long, index: Int, sourcePath: String, endpoint: String) {
        uiState.update {
            it.copy(isConnectionActive = true, isEnhancingOnline = true, onlineStatusMessage = app.getString(R.string.vm_online_sending))
        }
        try {
            val strippedBytes = encodeSanitizedJpeg(sourcePath)
            when (val result = onlineServices.enhancePageRemote(strippedBytes, endpoint)) {
                is OnlineActionResult.Success -> applyEnhancedResult(pageId, index, result)
                is OnlineActionResult.Failed -> uiState.update { it.copy(onlineStatusMessage = result.reason) }
                is OnlineActionResult.UnavailableInOfflineBuild -> uiState.update { it.copy(onlineStatusMessage = result.reason) }
            }
        } catch (_: CancellationException) {
            uiState.update { it.copy(onlineStatusMessage = app.getString(R.string.vm_online_cancelled)) }
        } catch (t: Throwable) {
            Log.e(TAG, "Error en enhanceActivePageOnline", t)
            uiState.update { it.copy(onlineStatusMessage = app.getString(R.string.vm_online_failed)) }
        } finally {
            uiState.update { it.copy(isEnhancingOnline = false, isConnectionActive = onlineServices.isConnectionActive) }
        }
    }

    private fun encodeSanitizedJpeg(sourcePath: String): ByteArray {
        val localBmp = VisionEngine.decodeFileFullResSafe(sourcePath, 2400)
            ?: throw IllegalStateException(app.getString(R.string.vm_online_no_image))
        val out = ByteArrayOutputStream()
        try {
            check(!localBmp.isRecycled) { "Bitmap liberado antes de enviar en línea." }
            localBmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        } finally {
            BitmapLifecycle.recycleIfNotIn(localBmp)
        }
        return JpegMetadataSanitizer.stripExifMetadata(out.toByteArray())
    }

    private fun applyEnhancedResult(pageId: Long, index: Int, result: OnlineActionResult.Success) {
        val payload = result.payloadBytes
        val enhancedBmp = if (payload != null) BitmapFactory.decodeByteArray(payload, 0, payload.size) else null
        if (enhancedBmp == null) {
            uiState.update { it.copy(onlineStatusMessage = app.getString(R.string.vm_online_bad_image)) }
            return
        }
        val warpedFile = File(workingCacheDir(), "page_${pageId}_warped.jpg")
        val filteredFile = File(workingCacheDir(), "page_${pageId}_filtered.jpg")
        val displayBmp = try {
            VisionEngine.saveBitmapJpeg(enhancedBmp, warpedFile, 92)
            VisionEngine.saveBitmapJpeg(enhancedBmp, filteredFile, 92)
            VisionEngine.downscaleToMaxSide(enhancedBmp, VisionEngine.UI_DISPLAY_MAX_SIDE_PX)
        } catch (t: Throwable) {
            BitmapLifecycle.recycleIfNotIn(enhancedBmp)
            throw t
        }
        BitmapLifecycle.recycleIfNotIn(enhancedBmp, displayBmp)

        var committedRevision = 0L
        var installed = false
        DisplayBitmapWindowManager.updateAndTrimWindow(uiState) { s ->
            val current = s.pages.getOrNull(index) ?: return@updateAndTrimWindow s
            committedRevision = current.editRevision + 1L
            installed = true
            updatePageAt(
                s.copy(onlineStatusMessage = result.message),
                index,
                current.copy(
                    warpedPath = warpedFile.absolutePath,
                    filteredPath = filteredFile.absolutePath,
                    displayBitmap = displayBmp,
                    displayIsFiltered = true,
                    ocrResult = null,
                    editRevision = committedRevision
                )
            )
        }
        if (!installed) {
            DisplayBitmapWindowManager.recycleUnpublished(displayBmp, uiState)
        }
        draftCoordinator.persistDraftSnapshot()
        refreshEstimatedSize()
        if (uiState.value.save.includeOcr && committedRevision > 0L) {
            ocrCoordinator.scheduleBackgroundOcr(pageId, filteredFile, committedRevision)
        }
    }

    fun cancelOnlineEnhance() {
        cancelJobs()
        uiState.update {
            it.copy(
                isEnhancingOnline = false,
                isConnectionActive = false,
                onlineStatusMessage = app.getString(R.string.vm_online_cancelled)
            )
        }
    }

    companion object {
        private const val TAG = "GenericDocVM"
    }
}
