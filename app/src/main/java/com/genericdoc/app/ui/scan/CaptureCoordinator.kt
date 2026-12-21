package com.genericdoc.app.ui.scan

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import com.genericdoc.app.R
import com.genericdoc.app.data.local.DraftBatchStore
import com.genericdoc.app.data.prefs.SettingsRepository
import com.genericdoc.app.vision.AutoAdjust
import com.genericdoc.app.vision.BitmapLifecycle
import com.genericdoc.app.vision.DocumentQuad
import com.genericdoc.app.vision.VisionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal class CaptureCoordinator(
    private val app: Application,
    private val scope: CoroutineScope,
    private val draftBatchStore: DraftBatchStore,
    private val settingsRepository: SettingsRepository,
    private val uiState: MutableStateFlow<ScanUiState>,
    private val allocatePageId: () -> Long,
    private val cancelAllBackgroundOcr: () -> Unit,
    private val persistDraftSnapshot: () -> Unit,
    private val refreshEstimatedSize: () -> Unit
) {
    fun startPracticeWithSampleDoc(onReady: () -> Unit) {
        cancelAllBackgroundOcr()
        scope.launch(Dispatchers.IO) {
            try {
                val sampleBitmap = app.assets.open("sample_doc.png").use { input ->
                    BitmapFactory.decodeStream(input)
                }
                if (sampleBitmap == null) {
                    uiState.update { it.copy(uiErrorMessage = app.getString(R.string.vm_err_sample_load)) }
                    return@launch
                }
                val id = allocatePageId()
                val file = File(draftBatchStore.draftFolder(), "practice_${id}_orig.jpg")
                val newPage = buildOriginalPage(id, sampleBitmap, file, defaultInset = 0.05f)
                DisplayBitmapWindowManager.updateAndTrimWindow(uiState) { state ->
                    state.copy(
                        pages = listOf(newPage),
                        activePageIndex = 0,
                        isPracticeBatch = true,
                        uiErrorMessage = null
                    )
                }
                settingsRepository.setTutorialCompleted(true)
                refreshEstimatedSize()
                withContext(Dispatchers.Main) { onReady() }
            } catch (t: Throwable) {
                Log.e(TAG, "Error abriendo documento de ejemplo", t)
                uiState.update {
                    it.copy(uiErrorMessage = app.getString(R.string.vm_err_sample_open, t.javaClass.simpleName))
                }
            }
        }
    }

    fun addCapturedUris(uris: List<Uri>, onAdded: () -> Unit = {}) {
        if (uris.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            var addedAny = false
            for (uri in uris) {
                try {
                    val fullBmp = VisionEngine.decodeUriSampled(app, uri, 4096) ?: continue
                    appendCapturedBitmap(fullBmp)
                    addedAny = true
                } catch (t: Throwable) {
                    Log.e(TAG, "Error importando imagen desde galería", t)
                }
            }
            if (!addedAny) {
                uiState.update { it.copy(uiErrorMessage = app.getString(R.string.vm_err_pick_image)) }
            } else {
                persistDraftSnapshot()
                refreshEstimatedSize()
                withContext(Dispatchers.Main) { onAdded() }
            }
        }
    }

    fun addCapturedUri(uri: Uri, onAdded: () -> Unit = {}) {
        scope.launch(Dispatchers.IO) {
            try {
                val fullBmp = VisionEngine.decodeUriSampled(app, uri, 4096)
                if (fullBmp == null) {
                    uiState.update { it.copy(uiErrorMessage = app.getString(R.string.vm_err_pick_image)) }
                    return@launch
                }
                commitCapturedBitmap(fullBmp, onAdded)
            } catch (t: Throwable) {
                Log.e(TAG, "Error importando imagen desde galería", t)
                uiState.update {
                    it.copy(uiErrorMessage = app.getString(R.string.vm_err_load_photo, t.javaClass.simpleName))
                }
            }
        }
    }

    fun addCapturedPage(bitmap: Bitmap, onAdded: () -> Unit = {}) {
        scope.launch(Dispatchers.IO) {
            try {
                commitCapturedBitmap(bitmap, onAdded)
            } catch (t: Throwable) {
                Log.e(TAG, "Error procesando página capturada", t)
                uiState.update {
                    it.copy(uiErrorMessage = app.getString(R.string.vm_err_process_capture, t.javaClass.simpleName))
                }
            }
        }
    }

    private suspend fun commitCapturedBitmap(sourceBitmap: Bitmap, onAdded: () -> Unit) {
        appendCapturedBitmap(sourceBitmap)
        persistDraftSnapshot()
        refreshEstimatedSize()
        withContext(Dispatchers.Main) { onAdded() }
    }

    private fun appendCapturedBitmap(sourceBitmap: Bitmap) {
        val id = allocatePageId()
        val origFile = File(draftBatchStore.draftFolder(), "page_${id}_orig.jpg")
        val rawPage = buildOriginalPage(id, sourceBitmap, origFile, defaultInset = null)
        DisplayBitmapWindowManager.updateAndTrimWindow(uiState) { state ->
            if (state.isPracticeBatch) cancelAllBackgroundOcr()
            val inheritSource = if (!state.isPracticeBatch) state.activePage else null
            val newPage = if (inheritSource != null) {
                rawPage.copy(
                    filterPreset = inheritSource.filterPreset,
                    filterIntensity = inheritSource.filterIntensity
                )
            } else {
                rawPage
            }
            val updated = if (state.isPracticeBatch) listOf(newPage) else state.pages + newPage
            state.copy(
                pages = updated,
                activePageIndex = updated.lastIndex,
                isPracticeBatch = false,
                hasUnsavedEditChanges = if (state.editingDocumentId != null) true else state.hasUnsavedEditChanges,
                uiErrorMessage = null
            )
        }
    }

    private fun buildOriginalPage(
        id: Long,
        sourceBitmap: Bitmap,
        origFile: File,
        defaultInset: Float?
    ): ScannedPage {
        val displayBmp = try {
            VisionEngine.saveBitmapJpeg(sourceBitmap, origFile, 92)
            VisionEngine.downscaleToMaxSide(sourceBitmap, VisionEngine.UI_DISPLAY_MAX_SIDE_PX)
        } catch (t: Throwable) {
            BitmapLifecycle.recycleIfNotIn(sourceBitmap)
            throw t
        }
        BitmapLifecycle.recycleIfNotIn(sourceBitmap, displayBmp)
        val fallbackQuad = if (defaultInset != null) {
            DocumentQuad.defaultInset(defaultInset)
        } else {
            DocumentQuad.defaultInset()
        }
        val settings = uiState.value.settings
        if (settings.autoAdjustEnabled) {
            val result = AutoAdjust.analyze(
                bitmap = displayBmp,
                defaultPreset = settings.defaultFilterPreset
            )
            return ScannedPage(
                id = id,
                originalPath = origFile.absolutePath,
                displayBitmap = displayBmp,
                displayIsFiltered = false,
                quad = result.quad,
                rotationDegrees = result.autoRotationDegrees,
                deskewAngleDegrees = result.deskewAngleDegrees,
                isCutOff = result.isCutOff,
                filterPreset = result.recommendedFilter
            )
        }
        val detected = VisionEngine.detectDocumentQuad(displayBmp) ?: fallbackQuad
        return ScannedPage(
            id = id,
            originalPath = origFile.absolutePath,
            displayBitmap = displayBmp,
            displayIsFiltered = false,
            quad = detected,
            filterPreset = settings.defaultFilterPreset
        )
    }

    companion object {
        private const val TAG = "GenericDocVM"
    }
}
