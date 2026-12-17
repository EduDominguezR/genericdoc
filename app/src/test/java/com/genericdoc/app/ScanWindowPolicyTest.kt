package com.genericdoc.app

import com.genericdoc.app.ui.scan.ScanWindowPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanWindowPolicyTest {

    @Test
    fun `window retains only active page and immediate neighbors`() {
        assertEquals(setOf(0, 1), ScanWindowPolicy.indicesInWindow(activePageIndex = 0, pageCount = 6))
        assertEquals(setOf(1, 2, 3), ScanWindowPolicy.indicesInWindow(activePageIndex = 2, pageCount = 6))
        assertEquals(setOf(4, 5), ScanWindowPolicy.indicesInWindow(activePageIndex = 5, pageCount = 6))
        val evicted = (0 until 6).filterNot { ScanWindowPolicy.isInDisplayWindow(it, activePageIndex = 2) }.toSet()
        assertEquals(setOf(0, 4, 5), evicted)
    }

    @Test
    fun `isInDisplayWindow validates bounds and neighbor distance`() {
        assertTrue(ScanWindowPolicy.isInDisplayWindow(index = 3, activePageIndex = 4))
        assertTrue(ScanWindowPolicy.isInDisplayWindow(index = 4, activePageIndex = 4))
        assertTrue(ScanWindowPolicy.isInDisplayWindow(index = 5, activePageIndex = 4))
        assertFalse(ScanWindowPolicy.isInDisplayWindow(index = 2, activePageIndex = 4))
        assertFalse(ScanWindowPolicy.isInDisplayWindow(index = 6, activePageIndex = 4))
        assertFalse(ScanWindowPolicy.isInDisplayWindow(index = -1, activePageIndex = 0))
    }
}
