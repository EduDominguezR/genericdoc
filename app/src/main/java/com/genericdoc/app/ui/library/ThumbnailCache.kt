package com.genericdoc.app.ui.library

import android.graphics.Bitmap
import android.util.LruCache
import com.genericdoc.app.vision.VisionEngine
import java.io.File

object ThumbnailCache {
    private const val MAX_CACHE_BYTES = 4 * 1024 * 1024 // 4 MB

    private val cache = object : LruCache<String, Bitmap>(MAX_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return value.allocationByteCount.coerceAtLeast(1)
        }
    }

    fun load(path: String, targetMaxPx: Int): Bitmap? {
        if (path.isBlank()) return null
        val file = File(path)
        if (!file.exists()) return null
        val clampedPx = targetMaxPx.coerceIn(64, 512)
        val key = "$path:${file.lastModified()}:$clampedPx"
        val cached = cache.get(key)
        if (cached != null && !cached.isRecycled) {
            return cached
        }
        val decoded = VisionEngine.decodeFileSampled(path, clampedPx) ?: return null
        if (!decoded.isRecycled) {
            cache.put(key, decoded)
        }
        return decoded
    }

    fun evict(path: String) {
        if (path.isBlank()) return
        val prefix = "$path:"
        val keys = cache.snapshot().keys.filter { it.startsWith(prefix) }
        keys.forEach { cache.remove(it) }
    }

    fun clear() {
        cache.evictAll()
    }
}
