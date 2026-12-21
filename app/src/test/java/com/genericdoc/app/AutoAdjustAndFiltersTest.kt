package com.genericdoc.app

import com.genericdoc.app.vision.AutoAdjust
import com.genericdoc.app.vision.DocumentQuad
import com.genericdoc.app.vision.FilterPreset
import com.genericdoc.app.vision.ImageContentStats
import com.genericdoc.app.vision.NormalizedPoint
import com.genericdoc.app.vision.ScanEnhancer
import com.genericdoc.app.vision.VisionThresholds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoAdjustAndFiltersTest {

    @Test
    fun existingFilterPresetOrder_isPreserved() {
        assertEquals(FilterPreset.ORIGINAL, FilterPreset.entries[0])
        assertEquals(FilterPreset.ENHANCED, FilterPreset.entries[1])
        assertEquals(FilterPreset.GRAYSCALE, FilterPreset.entries[2])
        assertEquals(FilterPreset.BLACK_AND_WHITE, FilterPreset.entries[3])
        assertEquals(FilterPreset.ENHANCED_PLUS, FilterPreset.entries[4])
        assertEquals(FilterPreset.SHADOW_FREE, FilterPreset.entries[5])
        assertEquals(FilterPreset.RECEIPT, FilterPreset.entries[6])
        assertEquals(FilterPreset.PENCIL_WHITEBOARD, FilterPreset.entries[7])
        assertEquals(FilterPreset.VIVID_COLOR, FilterPreset.entries[8])
    }

    @Test
    fun filterPresetFromName_unknownFallsBackToOriginal() {
        assertEquals(FilterPreset.ENHANCED_PLUS, FilterPreset.fromName("ENHANCED_PLUS"))
        assertEquals(FilterPreset.SHADOW_FREE, FilterPreset.fromName("SHADOW_FREE"))
        assertEquals(FilterPreset.RECEIPT, FilterPreset.fromName("RECEIPT"))
        assertEquals(FilterPreset.PENCIL_WHITEBOARD, FilterPreset.fromName("PENCIL_WHITEBOARD"))
        assertEquals(FilterPreset.VIVID_COLOR, FilterPreset.fromName("VIVID_COLOR"))

        assertEquals(FilterPreset.ORIGINAL, FilterPreset.fromName("UNKNOWN_LEGACY_FILTER"))
        assertEquals(FilterPreset.ORIGINAL, FilterPreset.fromName(""))
        assertEquals(FilterPreset.ORIGINAL, FilterPreset.fromName(null))
    }

    @Test
    fun chooseRecommendedFilter_picksExpectedPresetByContentStats() {
        val richColor = ImageContentStats(
            meanLuma = 150.0,
            meanSaturation = 65.0,
            colorSpread = 45.0,
            darkInkRatio = 0.08
        )
        assertEquals(FilterPreset.VIVID_COLOR, AutoAdjust.chooseRecommendedFilter(richColor, FilterPreset.ENHANCED))

        val bwText = ImageContentStats(
            meanLuma = 190.0,
            meanSaturation = 10.0,
            colorSpread = 12.0,
            darkInkRatio = 0.14
        )
        assertEquals(FilterPreset.BLACK_AND_WHITE, AutoAdjust.chooseRecommendedFilter(bwText, FilterPreset.BLACK_AND_WHITE))
        assertEquals(FilterPreset.ENHANCED, AutoAdjust.chooseRecommendedFilter(bwText, FilterPreset.ENHANCED))

        val lightBgText = ImageContentStats(
            meanLuma = 175.0,
            meanSaturation = 28.0,
            colorSpread = 20.0,
            darkInkRatio = 0.10
        )
        assertEquals(FilterPreset.ENHANCED, AutoAdjust.chooseRecommendedFilter(lightBgText, FilterPreset.ORIGINAL))

        val darkAmbiguous = ImageContentStats(
            meanLuma = 60.0,
            meanSaturation = 15.0,
            colorSpread = 10.0,
            darkInkRatio = 0.01
        )
        assertEquals(FilterPreset.ORIGINAL, AutoAdjust.chooseRecommendedFilter(darkAmbiguous, FilterPreset.ENHANCED))
    }

    @Test
    fun safeFallbackQuad_hasGentleMarginInsideUnitSquare() {
        val quad = AutoAdjust.safeFallbackQuad()
        val inset = VisionThresholds.FALLBACK_MARGIN_INSET
        assertEquals(inset, quad.topLeft.x, 1e-5f)
        assertEquals(inset, quad.topLeft.y, 1e-5f)
        assertEquals(1f - inset, quad.bottomRight.x, 1e-5f)
        assertEquals(1f - inset, quad.bottomRight.y, 1e-5f)
        assertTrue(quad.asList().all { it.x in 0f..1f && it.y in 0f..1f })
    }

    @Test
    fun isQuadCutOff_detectsTouchingAndNearEdgeCorners() {
        val interior = DocumentQuad(
            topLeft = NormalizedPoint(0.10f, 0.12f),
            topRight = NormalizedPoint(0.90f, 0.12f),
            bottomRight = NormalizedPoint(0.90f, 0.88f),
            bottomLeft = NormalizedPoint(0.10f, 0.88f)
        )
        assertFalse(AutoAdjust.isQuadCutOff(interior))

        val leftEdge = interior.copy(topLeft = NormalizedPoint(0.01f, 0.15f))
        val rightEdge = interior.copy(topRight = NormalizedPoint(0.99f, 0.15f))
        val topEdge = interior.copy(topLeft = NormalizedPoint(0.15f, 0.0f))
        val bottomEdge = interior.copy(bottomRight = NormalizedPoint(0.85f, 1.0f))

        assertTrue(AutoAdjust.isQuadCutOff(leftEdge))
        assertTrue(AutoAdjust.isQuadCutOff(rightEdge))
        assertTrue(AutoAdjust.isQuadCutOff(topEdge))
        assertTrue(AutoAdjust.isQuadCutOff(bottomEdge))
    }

    @Test
    fun clampAspectRatio_keepsNormalAndClampsExtremes() {
        val (a4W, a4H) = AutoAdjust.clampAspectRatio(1000.0, 1414.0)
        assertEquals(1000, a4W)
        assertEquals(1414, a4H)

        val (tallW, tallH) = AutoAdjust.clampAspectRatio(100.0, 1000.0)
        val tallRatio = tallW.toDouble() / tallH.toDouble()
        assertTrue(tallRatio >= VisionThresholds.MIN_ASPECT_RATIO - 0.01)

        val (wideW, wideH) = AutoAdjust.clampAspectRatio(2000.0, 200.0)
        val wideRatio = wideW.toDouble() / wideH.toDouble()
        assertTrue(wideRatio <= VisionThresholds.MAX_ASPECT_RATIO + 0.01)
    }

    @Test
    fun normalizeDeskewAngle_handlesSmallLargeAndOpenCvRanges() {
        assertEquals(0.0, AutoAdjust.normalizeDeskewAngle(0.1), 1e-6)
        assertEquals(0.0, AutoAdjust.normalizeDeskewAngle(-0.2), 1e-6)
        assertEquals(-3.5, AutoAdjust.normalizeDeskewAngle(3.5), 1e-6)
        assertEquals(4.0, AutoAdjust.normalizeDeskewAngle(-4.0), 1e-6)
        // -87° en convención minAreaRect equivale a +3° -> corrección -3°
        assertEquals(-3.0, AutoAdjust.normalizeDeskewAngle(-87.0), 1e-6)
        assertEquals(0.0, AutoAdjust.normalizeDeskewAngle(30.0), 1e-6)
        assertEquals(0.0, AutoAdjust.normalizeDeskewAngle(Double.NaN), 1e-6)
        assertEquals(0.0, AutoAdjust.normalizeDeskewAngle(Double.POSITIVE_INFINITY), 1e-6)
    }

    @Test
    fun chooseSafeOrientationCorrection_isConservativeOnAmbiguity() {
        assertEquals(0, AutoAdjust.chooseSafeOrientationCorrection(100.0, 120.0))
        assertEquals(0, AutoAdjust.chooseSafeOrientationCorrection(200.0, 100.0))
        assertEquals(90, AutoAdjust.chooseSafeOrientationCorrection(100.0, 220.0))
    }

    @Test
    fun newFilterParamCalculations_scaleMonotonicallyAndKeepOddKernelSizes() {
        assertTrue(ScanEnhancer.supportsIntensity(FilterPreset.ENHANCED_PLUS))
        assertTrue(ScanEnhancer.supportsIntensity(FilterPreset.SHADOW_FREE))
        assertTrue(ScanEnhancer.supportsIntensity(FilterPreset.RECEIPT))
        assertTrue(ScanEnhancer.supportsIntensity(FilterPreset.PENCIL_WHITEBOARD))
        assertTrue(ScanEnhancer.supportsIntensity(FilterPreset.VIVID_COLOR))

        val epLow = ScanEnhancer.computeEnhancedPlusParams(0)
        val epHigh = ScanEnhancer.computeEnhancedPlusParams(100)
        assertTrue(epHigh.shadowStrength > epLow.shadowStrength)
        assertTrue(epHigh.claheClipLimit > epLow.claheClipLimit)
        assertTrue(epHigh.unsharpAmount > epLow.unsharpAmount)
        assertTrue(epHigh.whiteClipGain > epLow.whiteClipGain)

        val sfLow = ScanEnhancer.computeShadowFreeParams(0)
        val sfHigh = ScanEnhancer.computeShadowFreeParams(100)
        assertTrue(sfHigh.shadowStrength > sfLow.shadowStrength)

        val recLow = ScanEnhancer.computeReceiptParams(0, 1200, 1800)
        val recHigh = ScanEnhancer.computeReceiptParams(100, 1200, 1800)
        assertTrue(recHigh.shadowStrength > recLow.shadowStrength)
        assertTrue(recHigh.contrastGain > recLow.contrastGain)
        assertTrue(recHigh.adaptiveC > recLow.adaptiveC)
        assertTrue(recHigh.softBlendWeight > recLow.softBlendWeight)
        assertEquals(1, recHigh.blockSize % 2)
        assertTrue(recHigh.blockSize in VisionThresholds.RECEIPT_MIN_BLOCK_SIZE..VisionThresholds.RECEIPT_MAX_BLOCK_SIZE)

        val penLow = ScanEnhancer.computePencilWhiteboardParams(0)
        val penHigh = ScanEnhancer.computePencilWhiteboardParams(100)
        assertTrue(penHigh.shadowStrength > penLow.shadowStrength)
        assertTrue(penHigh.claheClipLimit > penLow.claheClipLimit)
        assertTrue(penHigh.unsharpAmount > penLow.unsharpAmount)
        assertTrue(penHigh.contrastGain > penLow.contrastGain)

        val vivLow = ScanEnhancer.computeVividColorParams(0)
        val vivHigh = ScanEnhancer.computeVividColorParams(100)
        assertTrue(vivHigh.whiteBalanceStrength > vivLow.whiteBalanceStrength)
        assertTrue(vivHigh.saturationScale > vivLow.saturationScale)
        assertTrue(vivHigh.contrastGain > vivLow.contrastGain)
        assertTrue(vivHigh.unsharpAmount > vivLow.unsharpAmount)
    }
}
