package com.genericdoc.app.vision

import android.graphics.Bitmap

/**
 * Pure-Kotlin abstraction over a recyclable image handle so bitmap lifecycle rules
 * can be unit-tested on the JVM without Android framework stubs.
 */
interface RecyclableHandle {
    val isRecycled: Boolean
    fun recycle()
}

object BitmapLifecycle {
    /**
     * Recycles [candidate] only if it is non-null, not already recycled, and not the same
     * object reference (`===`) as any handle in [keep].
     */
    fun <T : RecyclableHandle> recycleHandleIfNotIn(
        candidate: T?,
        vararg keep: T?
    ): Boolean {
        if (candidate == null || candidate.isRecycled) return false
        if (keep.any { it === candidate }) return false
        candidate.recycle()
        return true
    }

    /**
     * Recycles [bitmap] only if it is non-null, not already recycled, and not the same
     * object reference (`===`) as any bitmap in [keep].
     */
    fun recycleIfNotIn(bitmap: Bitmap?, vararg keep: Bitmap?): Boolean {
        if (bitmap == null || bitmap.isRecycled) return false
        if (keep.any { it === bitmap }) return false
        bitmap.recycle()
        return true
    }
}
