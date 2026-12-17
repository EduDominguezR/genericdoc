package com.genericdoc.app.ui.scan

import android.graphics.Bitmap
import com.genericdoc.app.vision.BitmapLifecycle
import com.genericdoc.app.vision.VisionEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File

internal object DisplayBitmapWindowManager {
    fun updateAndTrimWindow(
        uiState: MutableStateFlow<ScanUiState>,
        transform: (ScanUiState) -> ScanUiState
    ) {
        uiState.update { state ->
            val next = transform(state)
            trimStateToWindow(next).first
        }
    }

    fun trimStateToWindow(state: ScanUiState): Pair<ScanUiState, List<Bitmap>> {
        if (state.pages.isEmpty()) return state to emptyList()
        val activeIdx = state.activePageIndex.coerceIn(0, state.pages.lastIndex)
        val evicted = mutableListOf<Bitmap>()
        var changed = false
        val updatedPages = state.pages.mapIndexed { idx, page ->
            val keep = ScanWindowPolicy.isInDisplayWindow(idx, activeIdx)
            val bmp = page.displayBitmap
            if (!keep && bmp != null) {
                evicted.add(bmp)
                changed = true
                page.copy(displayBitmap = null)
            } else {
                page
            }
        }
        return if (changed) {
            state.copy(pages = updatedPages) to evicted
        } else {
            state to emptyList()
        }
    }

    /**
     * Recycles a newly decoded/rendered bitmap that was NEVER installed into [uiState].
     * Bitmaps already published to [uiState] must not be recycled manually because Compose
     * BitmapPainter, RecordingCanvas, and NavHost exit transitions may still draw them.
     */
    fun recycleUnpublished(bitmap: Bitmap?, uiState: StateFlow<ScanUiState>) {
        if (bitmap == null) return
        val kept = uiState.value.pages.mapNotNull { it.displayBitmap }.toTypedArray()
        BitmapLifecycle.recycleIfNotIn(bitmap, *kept)
    }

    fun reloadWindowBitmaps(uiState: MutableStateFlow<ScanUiState>) {
        val snapshot = uiState.value
        if (snapshot.pages.isEmpty()) return
        val activeIdx = snapshot.activePageIndex.coerceIn(0, snapshot.pages.lastIndex)
        val windowIndices = ScanWindowPolicy.indicesInWindow(activeIdx, snapshot.pages.size)

        for (idx in windowIndices) {
            val page = uiState.value.pages.getOrNull(idx) ?: continue
            val currentBmp = page.displayBitmap
            if (currentBmp != null && !currentBmp.isRecycled) continue

            val filteredFile = page.filteredPath?.let(::File)?.takeIf { it.exists() }
            val useFiltered = filteredFile != null && (page.displayIsFiltered || idx != activeIdx)
            val decodePath = if (useFiltered) filteredFile!!.absolutePath else page.originalPath
            val decoded = VisionEngine.decodeFileSampled(decodePath, VisionEngine.UI_DISPLAY_MAX_SIDE_PX)
                ?: continue

            var installed = false
            uiState.update { state ->
                val curIdx = state.pages.indexOfFirst { it.id == page.id }
                if (curIdx < 0 || !ScanWindowPolicy.isInDisplayWindow(curIdx, state.activePageIndex)) {
                    state
                } else {
                    val cur = state.pages[curIdx]
                    if (cur.displayBitmap != null && !cur.displayBitmap.isRecycled) {
                        state
                    } else {
                        installed = true
                        updatePageAt(
                            state,
                            curIdx,
                            cur.copy(displayBitmap = decoded, displayIsFiltered = useFiltered)
                        )
                    }
                }
            }
            if (!installed) {
                recycleUnpublished(decoded, uiState)
            }
        }
    }
}
