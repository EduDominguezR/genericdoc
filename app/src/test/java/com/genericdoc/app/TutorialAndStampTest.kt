package com.genericdoc.app

import com.genericdoc.app.export.PdfStampAnalyzer
import com.genericdoc.app.export.PixelDarknessSampler
import com.genericdoc.app.export.QrMatrixEncoder
import com.genericdoc.app.export.StampCorner
import com.genericdoc.app.export.PdfPageSize
import com.genericdoc.app.ocr.OcrWord
import com.genericdoc.app.ui.tutorial.TutorialLogic
import com.genericdoc.app.ui.tutorial.VoiceDescriptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TutorialAndStampTest {

    @Test
    fun `tutorial shows on first launch and hides once completed or skipped`() {
        assertTrue(TutorialLogic.shouldShowTutorialOnLaunch(tutorialCompleted = false))
        assertFalse(TutorialLogic.shouldShowTutorialOnLaunch(tutorialCompleted = true))
    }

    @Test
    fun `listen button hides silently unless an installed offline voice exists for current language`() {
        val networkOnly = listOf(VoiceDescriptor(language = "es", requiresNetwork = true))
        val notInstalled = listOf(VoiceDescriptor(language = "es", requiresNetwork = false, notInstalled = true))
        val otherLang = listOf(VoiceDescriptor(language = "fr", requiresNetwork = false))
        val validOffline = listOf(VoiceDescriptor(language = "es", requiresNetwork = false, notInstalled = false))

        assertFalse(TutorialLogic.hasOfflineVoiceDescriptor(networkOnly, "es"))
        assertFalse(TutorialLogic.hasOfflineVoiceDescriptor(notInstalled, "es"))
        assertFalse(TutorialLogic.hasOfflineVoiceDescriptor(otherLang, "es"))
        assertTrue(TutorialLogic.hasOfflineVoiceDescriptor(validOffline, "es"))

        assertFalse(TutorialLogic.shouldShowListenButton(ttsInitialized = true, hasOfflineVoice = false))
        assertFalse(TutorialLogic.shouldShowListenButton(ttsInitialized = false, hasOfflineVoice = true))
        assertTrue(TutorialLogic.shouldShowListenButton(ttsInitialized = true, hasOfflineVoice = true))
    }

    @Test
    fun `qr encoder decodes exact STAMP_URL and 80 plus byte payloads via ZXing`() {
        val payloads = listOf(
            QrMatrixEncoder.STAMP_URL,
            "https://codeberg.org/genericdoc/genericdoc-android/releases/tag/v1.0.0-offline-fdroid"
        )
        assertTrue(payloads[1].toByteArray(Charsets.UTF_8).size >= 80)

        for (payload in payloads) {
            val matrix = QrMatrixEncoder.encode(payload)
            assertEquals(matrix.size, matrix[0].size)
            assertTrue(matrix[0][0])
            assertFalse(matrix[1][1])
            assertTrue(matrix[6][6])

            val decoded = decodeMatrixWithZxing(matrix, QrMatrixEncoder.QUIET_ZONE_MODULES)
            assertEquals(payload, decoded)
        }

        assertNull(QrMatrixEncoder.encodeOrNull(""))
    }

    private fun decodeMatrixWithZxing(matrix: Array<BooleanArray>, quietZone: Int): String {
        val scale = 4
        val modSize = matrix.size
        val fullMods = modSize + quietZone * 2
        val dim = fullMods * scale
        val pixels = ByteArray(dim * dim) { 0xFF.toByte() }
        for (r in 0 until modSize) {
            for (c in 0 until modSize) {
                if (matrix[r][c]) {
                    val py0 = (r + quietZone) * scale
                    val px0 = (c + quietZone) * scale
                    for (dy in 0 until scale) {
                        val rowOff = (py0 + dy) * dim
                        for (dx in 0 until scale) {
                            pixels[rowOff + px0 + dx] = 0
                        }
                    }
                }
            }
        }
        val source = object : com.google.zxing.LuminanceSource(dim, dim) {
            override fun getRow(y: Int, row: ByteArray?): ByteArray {
                val out = if (row != null && row.size >= dim) row else ByteArray(dim)
                System.arraycopy(pixels, y * dim, out, 0, dim)
                return out
            }

            override fun getMatrix(): ByteArray = pixels
        }
        val bitmap = com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(source))
        return com.google.zxing.qrcode.QRCodeReader().decode(bitmap).text
    }

    @Test
    fun `stamp size never exceeds 6cm and scales down proportionally on A5`() {
        val a4Max = PdfStampAnalyzer.maxStampSizePt(PdfPageSize.A4)
        val a5Max = PdfStampAnalyzer.maxStampSizePt(PdfPageSize.A5)
        val sixCmPt = 6.0f * PdfStampAnalyzer.PT_PER_CM

        assertTrue(a4Max <= sixCmPt + 0.01f)
        assertTrue(a5Max < a4Max)
    }

    @Test
    fun `stamp analyzer selects emptiest corner without OCR overlap or dark pixels`() {
        val fakeSampler = object : PixelDarknessSampler {
            override fun darkPixelRatio(leftNorm: Float, topNorm: Float, rightNorm: Float, bottomNorm: Float): Float {
                // Bottom-right and bottom-left have dark signatures; top-right is completely blank
                return if (bottomNorm > 0.65f) 0.22f else 0.005f
            }
        }
        val words = listOf(
            // Word overlapping top-left corner
            OcrWord("Encabezado", left = 20f, top = 20f, right = 350f, bottom = 240f)
        )

        val placement = PdfStampAnalyzer.findPlacement(
            pageSize = PdfPageSize.A4,
            bitmapWidth = 1000,
            bitmapHeight = 1400,
            words = words,
            pixelSampler = fakeSampler
        )

        assertNotNull(placement)
        assertEquals(StampCorner.TOP_RIGHT, placement!!.corner)
        assertTrue(placement.sizePt <= 6.0f * PdfStampAnalyzer.PT_PER_CM + 0.01f)
    }

    @Test
    fun `stamp analyzer skips stamp completely when all corners contain content`() {
        val fullPageSampler = object : PixelDarknessSampler {
            override fun darkPixelRatio(leftNorm: Float, topNorm: Float, rightNorm: Float, bottomNorm: Float): Float {
                return 0.18f // dense content everywhere
            }
        }

        val placement = PdfStampAnalyzer.findPlacement(
            pageSize = PdfPageSize.A4,
            bitmapWidth = 1000,
            bitmapHeight = 1400,
            words = emptyList(),
            pixelSampler = fullPageSampler
        )

        assertNull(placement)
    }
}
