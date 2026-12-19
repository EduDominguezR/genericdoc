package com.genericdoc.app

import com.genericdoc.app.data.prefs.AppOperationMode
import com.genericdoc.app.export.DocumentExporter
import com.genericdoc.app.export.ExportSizeEstimator
import com.genericdoc.app.export.defaultDocumentName
import com.genericdoc.app.net.NetworkGate
import com.genericdoc.app.online.HttpOnlineServices
import com.genericdoc.app.online.OnlineActionResult
import com.genericdoc.app.vision.CaptureQuality
import com.genericdoc.app.vision.CaptureResolutionHelper
import com.genericdoc.app.vision.PdfCompression
import com.genericdoc.app.vision.ScaledDimensions
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportAndResolutionTest {

    private val cameraSizes = listOf(
        ScaledDimensions(1920, 1080),
        ScaledDimensions(3264, 2448),
        ScaledDimensions(4000, 3000),
        ScaledDimensions(4624, 3468)
    )

    @Test
    fun `selectBestSize picks sensor max for MAX quality`() {
        val chosen = CaptureResolutionHelper.selectBestSize(cameraSizes, CaptureQuality.MAX)
        assertEquals(ScaledDimensions(4624, 3468), chosen)
    }

    @Test
    fun `selectBestSize picks closest resolution meeting 12 MP target`() {
        val chosen = CaptureResolutionHelper.selectBestSize(cameraSizes, CaptureQuality.MP_12)
        assertEquals(ScaledDimensions(4000, 3000), chosen)
    }

    @Test
    fun `selectBestSize picks closest resolution meeting 8 MP target`() {
        val chosen = CaptureResolutionHelper.selectBestSize(cameraSizes, CaptureQuality.MP_8)
        assertEquals(ScaledDimensions(3264, 2448), chosen)
    }

    @Test
    fun `selectBestSize falls back to highest available when sensor is below target`() {
        val smallSensor = listOf(
            ScaledDimensions(1280, 720),
            ScaledDimensions(2560, 1920)
        )
        val chosen = CaptureResolutionHelper.selectBestSize(smallSensor, CaptureQuality.MP_12)
        assertEquals(ScaledDimensions(2560, 1920), chosen)
    }

    @Test
    fun `computeScaledDimensions downscales long side preserving aspect ratio`() {
        val scaled = CaptureResolutionHelper.computeScaledDimensions(
            width = 4000,
            height = 3000,
            maxLongSidePx = PdfCompression.BALANCED.maxLongSidePx
        )
        assertEquals(2000, scaled.width)
        assertEquals(1500, scaled.height)
    }

    @Test
    fun `computeScaledDimensions does not upscale images already within limit`() {
        val scaled = CaptureResolutionHelper.computeScaledDimensions(
            width = 1200,
            height = 900,
            maxLongSidePx = PdfCompression.HIGH_QUALITY.maxLongSidePx
        )
        assertEquals(ScaledDimensions(1200, 900), scaled)
    }

    @Test
    fun `computeInSampleSize computes power of two for large captures`() {
        val sample = CaptureResolutionHelper.computeInSampleSize(
            rawWidth = 8000,
            rawHeight = 6000,
            maxLongSidePx = 1000
        )
        assertEquals(4, sample)
    }

    @Test
    fun `estimatePdfBytes reflects page bytes and searchable OCR layer overhead`() {
        val pageSizes = listOf(120_000, 150_000)
        val withoutOcr = ExportSizeEstimator.estimatePdfBytes(pageSizes, includeOcrLayer = false, ocrWordCount = 200)
        val withOcr = ExportSizeEstimator.estimatePdfBytes(pageSizes, includeOcrLayer = true, ocrWordCount = 200)
        assertTrue(withOcr > withoutOcr)
        assertEquals(1024L + 120_000L + 520L + 150_000L + 520L, withoutOcr)
        assertEquals("0 KB", ExportSizeEstimator.formatBytesReadable(0L))
        assertEquals("1 KB", ExportSizeEstimator.formatBytesReadable(512L))
        assertTrue(ExportSizeEstimator.formatBytesReadable(1_500_000L).endsWith("MB"))
    }

    @Test
    fun `http online services block network actions cleanly when NetworkGate is OFFLINE`() = runBlocking {
        NetworkGate.resetForTest()
        NetworkGate.setMode(AppOperationMode.OFFLINE)
        val service = HttpOnlineServices()
        assertFalse(service.isConnectionActive)
        val enhance = service.enhancePageRemote(byteArrayOf(1, 2, 3), "https://example.org/enhance")
        assertTrue(enhance is OnlineActionResult.Failed)
        assertFalse(service.isConnectionActive)
    }

    @Test
    fun `live analysis uses 640px cap and library search defaults to 20 item page size`() {
        assertEquals(640, com.genericdoc.app.vision.VisionThresholds.LIVE_ANALYSIS_MAX_SIDE_PX)
        assertEquals(20, com.genericdoc.app.data.local.DocumentRepository.DEFAULT_SEARCH_LIMIT)
    }

    @Test
    fun `sanitizeFileName normalizes unsafe characters and applies fallback when empty`() {
        assertEquals("Factura_2026_01.pdf", DocumentExporter.sanitizeFileName("  Factura 2026/01.pdf  "))
        assertEquals("GenericDoc", DocumentExporter.sanitizeFileName("   ", fallback = "GenericDoc"))
        assertEquals("mi_doc", DocumentExporter.sanitizeFileName("mi/doc:1*", fallback = "fallback").take(6))
        assertEquals("mi_doc_1_", DocumentExporter.sanitizeFileName("mi/doc:1*", fallback = "fallback"))
    }

    @Test
    fun `defaultDocumentName matches Doc_yyyyMMdd_HHmm format`() {
        val sample = java.util.Date(1700000000000L)
        val name = defaultDocumentName(sample)
        assertTrue(Regex("^Doc_\\d{8}_\\d{4}$").matches(name))
    }
}
