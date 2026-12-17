package com.genericdoc.app

import com.genericdoc.app.crash.CrashHandler
import com.genericdoc.app.ocr.AssetTessdataSource
import com.genericdoc.app.ocr.OcrEngine
import com.genericdoc.app.ocr.OcrWord
import com.genericdoc.app.ocr.TessdataManager
import com.genericdoc.app.ocr.TesseractSession
import com.genericdoc.app.online.JpegMetadataSanitizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream

class OcrAndCrashTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeAssetSource(
        private val files: Map<String, ByteArray>
    ) : AssetTessdataSource {
        var openCalls = 0
            private set

        override fun listTrainedDataAssets(): List<String> = files.keys.toList()

        override fun openAsset(fileName: String): InputStream {
            openCalls++
            return ByteArrayInputStream(files.getValue(fileName))
        }
    }

    @Test
    fun `ensureCopied copies eng and spa once and skips on subsequent runs`() {
        val dir = tempFolder.newFolder("tessdata_once")
        val validPayload = ByteArray(2048) { 0x42 }
        val source = FakeAssetSource(
            mapOf(
                "eng.traineddata" to validPayload,
                "spa.traineddata" to validPayload
            )
        )

        val first = TessdataManager.ensureCopied(source, dir, minValidBytes = 1024L)
        assertEquals(2, first.copiedFiles.size)
        assertTrue(first.hasAllRequiredLanguages)
        assertEquals(2, source.openCalls)

        val second = TessdataManager.ensureCopied(source, dir, minValidBytes = 1024L)
        assertTrue(second.copiedFiles.isEmpty())
        assertEquals(2, second.skippedExistingFiles.size)
        assertEquals(2, source.openCalls)
    }

    @Test
    fun `ensureCopied detects missing required language and corrupt file`() {
        val dir = tempFolder.newFolder("tessdata_missing")
        val source = FakeAssetSource(
            mapOf(
                "eng.traineddata" to ByteArray(2048) { 1 },
                "spa.traineddata" to ByteArray(64) { 2 } // too small / corrupt
            )
        )

        val report = TessdataManager.ensureCopied(source, dir, minValidBytes = 1024L)
        assertFalse(report.hasAllRequiredLanguages)
        assertTrue(report.corruptFiles.contains("spa.traineddata"))
        assertTrue(report.missingRequiredLanguages.contains("spa"))
        assertFalse(File(dir, "spa.traineddata").exists())
        assertTrue(report.errors.isNotEmpty())
    }

    @Test
    fun `ensureCopied ignores extra languages and only copies eng and spa`() {
        val dir = tempFolder.newFolder("tessdata_only_es_en")
        val validPayload = ByteArray(2048) { 0x42 }
        val source = FakeAssetSource(
            mapOf(
                "eng.traineddata" to validPayload,
                "spa.traineddata" to validPayload,
                "fra.traineddata" to validPayload,
                "deu.traineddata" to validPayload
            )
        )

        val report = TessdataManager.ensureCopied(source, dir, minValidBytes = 1024L)
        assertTrue(report.hasAllRequiredLanguages)
        assertEquals(listOf("eng", "spa"), TessdataManager.listInstalledLanguages(dir))
        assertFalse(File(dir, "fra.traineddata").exists())
        assertFalse(File(dir, "deu.traineddata").exists())
    }

    @Test
    fun `recognizeWithSession handles init returning false cleanly and calls recycle`() {
        var recycled = false
        val session = object : TesseractSession {
            override fun init(dataPath: String, language: String): Boolean = false
            override fun setImage(bitmap: android.graphics.Bitmap) = Unit
            override fun extractText(): String = ""
            override fun extractWords(): List<OcrWord> = emptyList()
            override fun recycle() {
                recycled = true
            }
        }

        val res = OcrEngine.recognizeWithSession(
            sessionFactory = { session },
            dataPath = "/tmp/files",
            installedLanguages = listOf("eng", "spa"),
            bitmap = null
        )

        assertFalse(res.initSucceeded)
        assertTrue(res.words.isEmpty())
        assertEquals("spa+eng", res.languageUsed)
        assertTrue(recycled)
    }

    @Test
    fun `recognizeWithSession catches UnsatisfiedLinkError and still recycles`() {
        var recycled = false
        val failingSession = object : TesseractSession {
            override fun init(dataPath: String, language: String): Boolean {
                throw UnsatisfiedLinkError("libtesseract.so missing in test JVM")
            }
            override fun setImage(bitmap: android.graphics.Bitmap) = Unit
            override fun extractText(): String = ""
            override fun extractWords(): List<OcrWord> = emptyList()
            override fun recycle() {
                recycled = true
            }
        }

        val res = OcrEngine.recognizeWithSession(
            sessionFactory = { failingSession },
            dataPath = "/tmp/files",
            installedLanguages = listOf("eng", "spa"),
            bitmap = null
        )

        assertFalse(res.initSucceeded)
        assertTrue(
            res.engineMessage.contains("OCR unavailable") ||
                res.engineMessage.contains("OCR no disponible")
        )
        assertTrue(res.engineMessage.contains("UnsatisfiedLinkError"))
        assertTrue(recycled)
    }

    @Test
    fun `crash handler writes reads and clears local crash log`() {
        val dir = tempFolder.newFolder("crash_dir")
        assertNull(CrashHandler.readPendingCrashLog(dir))

        CrashHandler.writeCrashReport(dir, "main", IllegalStateException("Fallo simulado"))
        val read = CrashHandler.readPendingCrashLog(dir)
        assertTrue(read != null && read.contains("Fallo simulado") && read.contains("IllegalStateException"))

        CrashHandler.clearCrashLog(dir)
        assertNull(CrashHandler.readPendingCrashLog(dir))
    }

    @Test
    fun `jpeg sanitizer strips APP1 EXIF marker while keeping image markers`() {
        // Minimal SOI + APP1(EXIF) + DQT + SOS + EOI
        val jpegWithExif = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), // SOI
            0xFF.toByte(), 0xE1.toByte(), 0x00, 0x06, 0x45, 0x78, 0x69, 0x66, // APP1 EXIF
            0xFF.toByte(), 0xDB.toByte(), 0x00, 0x04, 0x01, 0x02, // DQT
            0xFF.toByte(), 0xDA.toByte(), 0x00, 0x02, // SOS
            0xFF.toByte(), 0xD9.toByte() // EOI
        )
        assertTrue(JpegMetadataSanitizer.hasExifApp1(jpegWithExif))

        val stripped = JpegMetadataSanitizer.stripExifMetadata(jpegWithExif)
        assertFalse(JpegMetadataSanitizer.hasExifApp1(stripped))
        assertEquals(0xFF.toByte(), stripped[0])
        assertEquals(0xD8.toByte(), stripped[1])
    }

    @Test
    fun `batch session initializes once across multiple calls and recycles once on close`() {
        var factoryCalls = 0
        var initCalls = 0
        var recycleCalls = 0
        val session = object : TesseractSession {
            override fun init(dataPath: String, language: String): Boolean {
                initCalls++
                return true
            }
            override fun setImage(bitmap: android.graphics.Bitmap) = Unit
            override fun extractText(): String = ""
            override fun extractWords(): List<OcrWord> = emptyList()
            override fun recycle() {
                recycleCalls++
            }
        }

        val batch = OcrEngine.openBatchSessionWithFactory(
            sessionFactory = {
                factoryCalls++
                session
            },
            dataPath = "/tmp/files",
            installedLanguages = listOf("eng", "spa")
        )

        batch.use {
            val first = it.recognize(bitmap = null)
            val second = it.recognize(bitmap = null)
            assertTrue(first.initSucceeded)
            assertTrue(second.initSucceeded)
            assertEquals(1, factoryCalls)
            assertEquals(1, initCalls)
            assertEquals(0, recycleCalls)
        }
        assertEquals(1, recycleCalls)
    }

    @Test
    fun `rescaleWords scales coordinates accurately from downscaled OCR image to full page`() {
        val raw = listOf(
            OcrWord(text = "Contrato", left = 100f, top = 200f, right = 500f, bottom = 260f)
        )
        val rescaled = OcrEngine.rescaleWords(
            words = raw,
            fromWidth = 1250,
            fromHeight = 2500,
            toWidth = 2500,
            toHeight = 5000
        )
        assertEquals(1, rescaled.size)
        assertEquals(200f, rescaled[0].left, 0.01f)
        assertEquals(400f, rescaled[0].top, 0.01f)
        assertEquals(1000f, rescaled[0].right, 0.01f)
        assertEquals(520f, rescaled[0].bottom, 0.01f)
    }
}
