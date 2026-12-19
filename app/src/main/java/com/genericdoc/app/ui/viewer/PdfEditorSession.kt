package com.genericdoc.app.ui.viewer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.LruCache
import com.genericdoc.app.pdftools.PdfEditPageSource
import com.genericdoc.app.vision.VisionEngine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * Manages temporary workspace files, pooled [PdfRenderer] handles, and the bounded thumbnail
 * [LruCache] for a single [PdfEditorViewModel] editing session.
 */
internal class PdfEditorSession(private val context: Context) {
    private val rendererMutex = Mutex()
    private val openRenderers = LinkedHashMap<String, Pair<ParcelFileDescriptor, PdfRenderer>>()

    // Bounded LruCache (~12 MB) for grid thumbnails; never calls recycle() during eviction to avoid Canvas crashes
    private val thumbCache = object : LruCache<String, Bitmap>(MAX_THUMB_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(1)
    }

    private var sessionTempDir: File? = null

    fun startFreshSessionDir(docId: Long): File {
        val dir = File(
            context.cacheDir,
            "pdf_editor_tmp_${docId}_${System.currentTimeMillis()}"
        ).apply { mkdirs() }
        sessionTempDir = dir
        return dir
    }

    fun ensureSessionDir(docId: Long, subFolder: String): File {
        val root = sessionTempDir ?: startFreshSessionDir(docId)
        return File(root, subFolder).apply { mkdirs() }
    }

    fun cleanupSessionTempDir() {
        val dir = sessionTempDir ?: return
        sessionTempDir = null
        runCatching { dir.deleteRecursively() }
    }

    fun getCachedThumbnail(source: PdfEditPageSource): Bitmap? {
        val cached = thumbCache.get(thumbnailCacheKey(source))
        return if (cached != null && !cached.isRecycled) cached else null
    }

    fun putCachedThumbnail(source: PdfEditPageSource, bitmap: Bitmap) {
        if (!bitmap.isRecycled) {
            thumbCache.put(thumbnailCacheKey(source), bitmap)
        }
    }

    fun evictThumbnails() {
        thumbCache.evictAll()
    }

    suspend fun renderThumbnail(source: PdfEditPageSource): Bitmap? = when (source) {
        is PdfEditPageSource.ImageFilePage -> {
            VisionEngine.decodeFileSampled(source.imageFilePath, THUMB_TARGET_WIDTH_PX)
        }
        is PdfEditPageSource.ExistingPdfPage -> {
            rendererMutex.withLock {
                runCatching {
                    val renderer = getOrOpenRendererLocked(File(source.sourcePdfPath)) ?: return@withLock null
                    if (source.zeroBasedPageIndex !in 0 until renderer.pageCount) return@withLock null
                    renderer.openPage(source.zeroBasedPageIndex).use { page ->
                        val ratio = page.height.coerceAtLeast(1).toFloat() / page.width.coerceAtLeast(1).toFloat()
                        val w = THUMB_TARGET_WIDTH_PX
                        val h = (w * ratio).toInt().coerceIn(80, 520)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                }.getOrNull()
            }
        }
    }

    suspend fun openPdfRendererPageCount(file: File): Int = rendererMutex.withLock {
        val renderer = getOrOpenRendererLocked(file) ?: return@withLock 0
        renderer.pageCount
    }

    suspend fun closeRendererForPath(path: String) {
        rendererMutex.withLock {
            openRenderers.remove(path)?.let { (pfd, renderer) ->
                runCatching { renderer.close() }
                runCatching { pfd.close() }
            }
        }
    }

    suspend fun closeAllRenderers() {
        rendererMutex.withLock {
            closeAllRenderersUnlocked()
        }
    }

    fun releaseOnCleared() {
        closeAllRenderersUnlocked()
        cleanupSessionTempDir()
        thumbCache.evictAll()
    }

    fun resolveUriDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()?.substringBeforeLast('.')
    }

    private fun getOrOpenRendererLocked(file: File): PdfRenderer? {
        if (!file.exists()) return null
        val path = file.absolutePath
        openRenderers[path]?.let { return it.second }
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        return try {
            val renderer = PdfRenderer(pfd)
            openRenderers[path] = pfd to renderer
            renderer
        } catch (t: Throwable) {
            runCatching { pfd.close() }
            throw t
        }
    }

    private fun closeAllRenderersUnlocked() {
        openRenderers.values.forEach { (pfd, renderer) ->
            runCatching { renderer.close() }
            runCatching { pfd.close() }
        }
        openRenderers.clear()
    }

    private fun thumbnailCacheKey(source: PdfEditPageSource): String = when (source) {
        is PdfEditPageSource.ExistingPdfPage -> "pdf:${source.sourcePdfPath}:${source.zeroBasedPageIndex}"
        is PdfEditPageSource.ImageFilePage -> "img:${source.imageFilePath}"
    }

    companion object {
        private const val THUMB_TARGET_WIDTH_PX = 260
        private const val MAX_THUMB_CACHE_BYTES = 12 * 1024 * 1024
    }
}
