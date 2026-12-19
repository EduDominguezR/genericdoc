package com.genericdoc.app

import com.genericdoc.app.vision.FilterPreset
import com.genericdoc.app.vision.ScanEnhancer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanEnhancerTest {

    @Test
    fun `clampIntensity keeps values inside 0 to 100`() {
        assertEquals(0, ScanEnhancer.clampIntensity(-25))
        assertEquals(0, ScanEnhancer.clampIntensity(0))
        assertEquals(57, ScanEnhancer.clampIntensity(57))
        assertEquals(100, ScanEnhancer.clampIntensity(100))
        assertEquals(100, ScanEnhancer.clampIntensity(180))
    }

    @Test
    fun `supportsIntensity is false only for ORIGINAL`() {
        assertFalse(ScanEnhancer.supportsIntensity(FilterPreset.ORIGINAL))
        assertTrue(ScanEnhancer.supportsIntensity(FilterPreset.ENHANCED))
        assertTrue(ScanEnhancer.supportsIntensity(FilterPreset.GRAYSCALE))
        assertTrue(ScanEnhancer.supportsIntensity(FilterPreset.BLACK_AND_WHITE))
    }

    @Test
    fun `ensureOddInRange always returns odd integer inside range`() {
        for (value in 0..70) {
            val res = ScanEnhancer.ensureOddInRange(value, 31, 51)
            assertTrue("Expected odd for $value, got $res", res % 2 == 1)
            assertTrue("Expected in 31..51 for $value, got $res", res in 31..51)
        }
    }

    @Test
    fun `computeSafeDimensions downscales preserving aspect ratio without upscaling`() {
        assertEquals(1200 to 900, ScanEnhancer.computeSafeDimensions(4000, 3000, 1200))
        assertEquals(900 to 1200, ScanEnhancer.computeSafeDimensions(3000, 4000, 1200))
        assertEquals(800 to 600, ScanEnhancer.computeSafeDimensions(800, 600, 1200))
        assertEquals(1 to 1, ScanEnhancer.computeSafeDimensions(0, 500, 1200))
    }

    @Test
    fun `computeBackgroundKernelSize stays odd and bounded`() {
        val small = ScanEnhancer.computeBackgroundKernelSize(60, 80)
        val medium = ScanEnhancer.computeBackgroundKernelSize(300, 400)
        val large = ScanEnhancer.computeBackgroundKernelSize(1200, 1600)
        assertTrue(small % 2 == 1 && small in 7..31)
        assertTrue(medium % 2 == 1 && medium in 7..31)
        assertTrue(large % 2 == 1 && large in 7..31)
        assertTrue(medium >= small)
    }

    @Test
    fun `computeMagicColorParams scales monotonically with intensity`() {
        val low = ScanEnhancer.computeMagicColorParams(0)
        val mid = ScanEnhancer.computeMagicColorParams(50)
        val high = ScanEnhancer.computeMagicColorParams(100)
        assertTrue(low.shadowStrength < mid.shadowStrength && mid.shadowStrength < high.shadowStrength)
        assertTrue(low.claheClipLimit < mid.claheClipLimit && mid.claheClipLimit < high.claheClipLimit)
        assertTrue(low.unsharpAmount < mid.unsharpAmount && mid.unsharpAmount < high.unsharpAmount)
        assertTrue(low.whiteBalanceStrength < mid.whiteBalanceStrength && mid.whiteBalanceStrength < high.whiteBalanceStrength)
    }

    @Test
    fun `computeCleanGrayParams scales monotonically with intensity`() {
        val low = ScanEnhancer.computeCleanGrayParams(0)
        val high = ScanEnhancer.computeCleanGrayParams(100)
        assertTrue(low.shadowStrength < high.shadowStrength)
        assertTrue(low.contrastGain < high.contrastGain)
        assertTrue(low.brightnessBoost < high.brightnessBoost)
    }

    @Test
    fun `computeBwParams always returns odd blockSize in 31 to 51`() {
        val sizes = listOf(200 to 300, 600 to 800, 1200 to 1600, 3000 to 4000)
        for ((w, h) in sizes) {
            val low = ScanEnhancer.computeBwParams(0, w, h)
            val high = ScanEnhancer.computeBwParams(100, w, h)
            assertTrue(low.blockSize in 31..51 && low.blockSize % 2 == 1)
            assertTrue(high.blockSize in 31..51 && high.blockSize % 2 == 1)
            assertTrue(low.adaptiveC < high.adaptiveC)
            assertTrue(low.shadowStrength < high.shadowStrength)
        }
    }

    @Test
    fun `computeWhiteBalanceGains neutralizes warm cast and clamps extremes`() {
        val (gR, gG, gB) = ScanEnhancer.computeWhiteBalanceGains(meanR = 200.0, meanG = 160.0, meanB = 100.0, strength = 1.0)
        assertTrue(gR < 1.0)
        assertTrue(gB > 1.0)
        assertEquals(gG, 1.0, 0.15)

        val (noR, noG, noB) = ScanEnhancer.computeWhiteBalanceGains(meanR = 200.0, meanG = 160.0, meanB = 100.0, strength = 0.0)
        assertEquals(1.0, noR, 0.0001)
        assertEquals(1.0, noG, 0.0001)
        assertEquals(1.0, noB, 0.0001)

        val (clampedR, _, clampedB) = ScanEnhancer.computeWhiteBalanceGains(meanR = 250.0, meanG = 100.0, meanB = 1.0, strength = 1.0)
        assertTrue(clampedR >= 0.75)
        assertTrue(clampedB <= 1.35)
    }
}
