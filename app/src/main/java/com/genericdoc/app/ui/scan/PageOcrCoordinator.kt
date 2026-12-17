package com.genericdoc.app.ui.scan

import android.app.Application
import android.graphics.Bitmap
import android.util.Log
import com.genericdoc.app.ocr.OcrBatchSession
import com.genericdoc.app.ocr.OcrEngine
import com.genericdoc.app.ocr.OcrPageResult
import com.genericdoc.app.vision.BitmapLifecycle
import com.genericdoc.app.vision.VisionEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

internal class PageOcrCoordinator(
    private val app: Application,
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<ScanUiState>,
    private val refreshEstimatedSize: () -> Unit
) {
    private val ocrJobs = ConcurrentHashMap<Long, Job>()

    fun scheduleBackgroundOcr(pageId: Long, imageFile: File, expectedRevision: Long) {
        cancelBackgroundOcr(pageId)
        val job = scope.launch(Dispatchers.IO) {
            var bmp: Bitmap? = null
            try {
                if (!imageFile.exists()) return@launch
                val currentRevision = uiState.value.pages.firstOrNull { it.id == pageId }?.editRevision
                if (currentRevision != expectedRevision) return@launch

                bmp = VisionEngine.decodeFileFullResSafe(imageFile.absolutePath, OcrEngine.OCR_MAX_LONG_SIDE_PX)
                    ?: return@launch
                if (!isActive) return@launch

                val startNs = System.nanoTime()
                val ocrResult = OcrEngine.openBatchSession(app).use { session ->
                    session.recognize(bitmap = bmp, origWidth = bmp.width, origHeight = bmp.height)
                }
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                Log.d(TAG, "OCR en segundo plano pagina=$pageId completado en ${elapsedMs}ms (${ocrResult.words.size} palabras)")

                if (!isActive) return@launch
                commitBackgroundOcrResult(pageId, expectedRevision, ocrResult)
            } catch (_: CancellationException) {
                // Cancelado por nueva edición o descarte
            } catch (t: Throwable) {
                Log.w(TAG, "OCR en segundo plano omitido para pagina=$pageId", t)
            } finally {
                BitmapLifecycle.recycleIfNotIn(bmp)
            }
        }
        ocrJobs[pageId] = job
        job.invokeOnCompletion { ocrJobs.remove(pageId, job) }
    }

    fun invalidatePageOcr(page: ScannedPage): ScannedPage {
        cancelBackgroundOcr(page.id)
        return page.copy(ocrResult = null, editRevision = page.editRevision + 1L)
    }

    fun cancelBackgroundOcr(pageId: Long) {
        ocrJobs.remove(pageId)?.cancel()
    }

    fun cancelAllBackgroundOcr() {
        val entries = ocrJobs.entries.toList()
        ocrJobs.clear()
        entries.forEach { it.value.cancel() }
    }

    suspend fun awaitOrRecognize(
        page: ScannedPage,
        pageIndex: Int,
        fullBitmap: Bitmap,
        fullW: Int,
        fullH: Int,
        sessionProvider: () -> OcrBatchSession
    ): OcrPageResult {
        var cached = findCachedOcr(page.id, page.editRevision) ?: page.ocrResult
        if (cached == null) {
            val inFlightJob = ocrJobs[page.id]
            if (inFlightJob != null && inFlightJob.isActive) {
                inFlightJob.join()
                cached = findCachedOcr(page.id, page.editRevision)
            }
        }
        return if (cached != null) {
            alignCachedOcrToTargetSize(cached, fullW, fullH).also {
                Log.d(TAG, "Export pagina ${pageIndex + 1}: reutilizando OCR cacheado (${it.words.size} palabras)")
            }
        } else {
            sessionProvider().recognize(fullBitmap, fullW, fullH)
        }
    }

    private fun commitBackgroundOcrResult(
        pageId: Long,
        expectedRevision: Long,
        ocrResult: OcrPageResult
    ) {
        uiState.update { state ->
            val idx = state.pages.indexOfFirst { it.id == pageId }
            if (idx < 0) return@update state
            val current = state.pages[idx]
            if (current.editRevision != expectedRevision) return@update state
            updatePageAt(state, idx, current.copy(ocrResult = ocrResult))
        }
        refreshEstimatedSize()
    }

    private fun findCachedOcr(pageId: Long, editRevision: Long): OcrPageResult? {
        return uiState.value.pages.firstOrNull {
            it.id == pageId && it.editRevision == editRevision
        }?.ocrResult
    }

    private fun alignCachedOcrToTargetSize(
        cached: OcrPageResult,
        targetWidth: Int,
        targetHeight: Int
    ): OcrPageResult {
        if (cached.sourceWidth <= 0 || cached.sourceHeight <= 0 ||
            (cached.sourceWidth == targetWidth && cached.sourceHeight == targetHeight)
        ) {
            return cached
        }
        val rescaled = OcrEngine.rescaleWords(
            words = cached.words,
            fromWidth = cached.sourceWidth,
            fromHeight = cached.sourceHeight,
            toWidth = targetWidth,
            toHeight = targetHeight
        )
        return cached.copy(
            words = rescaled,
            sourceWidth = targetWidth,
            sourceHeight = targetHeight
        )
    }

    companion object {
        private const val TAG = "GenericDocVM"
    }
}

internal fun updatePageAt(
    state: ScanUiState,
    index: Int,
    updatedPage: ScannedPage
): ScanUiState {
    if (index !in state.pages.indices) return state
    val mutable = state.pages.toMutableList()
    mutable[index] = updatedPage
    return state.copy(pages = mutable)
}
