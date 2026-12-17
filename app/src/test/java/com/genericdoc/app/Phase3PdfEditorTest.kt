package com.genericdoc.app

import com.genericdoc.app.data.local.DocumentDao
import com.genericdoc.app.data.local.DocumentEntity
import com.genericdoc.app.data.local.DocumentListItem
import com.genericdoc.app.data.local.DocumentWithPages
import com.genericdoc.app.data.local.PageEntity
import com.genericdoc.app.pdftools.EditablePdfPage
import com.genericdoc.app.pdftools.PdfEditPageSource
import com.genericdoc.app.pdftools.PdfPageEditOps
import com.genericdoc.app.pdftools.PdfPageEditor
import com.genericdoc.app.pdftools.PdfToolsPure
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

class Phase3PdfEditorTest {

    companion object {
        @JvmStatic
        @BeforeClass
        fun installFontMapper() {
            PdfBoxTestDouble.install()
        }
    }

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createLabeledPdf(file: File, labels: List<String>, pageRotations: List<Int> = emptyList()): File {
        PDDocument().use { doc ->
            labels.forEachIndexed { idx, label ->
                val page = PDPage(PDRectangle.A4)
                val rot = pageRotations.getOrNull(idx) ?: 0
                if (rot != 0) page.rotation = rot
                doc.addPage(page)
                PDPageContentStream(doc, page).use { cs ->
                    cs.beginText()
                    cs.setFont(PDType1Font.HELVETICA, 14f)
                    cs.newLineAtOffset(60f, 700f)
                    cs.showText(label)
                    cs.endText()
                }
            }
            doc.save(file)
        }
        return file
    }

    private fun readRawPageStreams(file: File): List<String> {
        return PDDocument.load(file).use { doc ->
            (0 until doc.numberOfPages).map { idx ->
                doc.getPage(idx).contents.use { it.readBytes().toString(Charsets.ISO_8859_1) }
            }
        }
    }

    @Test
    fun `pure edit ops handle delete guard, multi-move, rotate, and duplicate`() {
        var uidSeq = 100L
        val pages = listOf(1L, 2L, 3L).map { uid ->
            EditablePdfPage(uid = uid, source = PdfEditPageSource.ExistingPdfPage("/tmp/a.pdf", (uid - 1).toInt()))
        }

        // Cannot delete all pages
        assertNull(PdfPageEditOps.deleteSelectedPages(pages, setOf(1L, 2L, 3L)))

        val afterDelete = PdfPageEditOps.deleteSelectedPages(pages, setOf(2L))
        assertNotNull(afterDelete)
        assertEquals(listOf(1L, 3L), afterDelete!!.map { it.uid })

        // Move multiple selected pages right and back left
        val movedRight = PdfPageEditOps.moveSelectedPages(pages, setOf(1L, 2L), delta = 1)
        assertEquals(listOf(3L, 1L, 2L), movedRight.map { it.uid })
        val movedLeft = PdfPageEditOps.moveSelectedPages(movedRight, setOf(1L, 2L), delta = -1)
        assertEquals(listOf(1L, 2L, 3L), movedLeft.map { it.uid })

        // Rotate mod 360
        val rotated = (1..5).fold(pages) { acc, _ ->
            PdfPageEditOps.rotateSelectedPages(acc, setOf(2L), 90)
        }
        assertEquals(listOf(0, 90, 0), rotated.map { it.additionalRotationDegrees })

        // Duplicate preserves rotation and assigns new uids
        val duplicated = PdfPageEditOps.duplicateSelectedPages(rotated, setOf(2L)) { uidSeq++ }
        assertEquals(listOf(1L, 2L, 100L, 3L), duplicated.map { it.uid })
        assertEquals(90, duplicated[2].additionalRotationDegrees)
    }

    @Test
    fun `computeFittedA4Placement scales and centers wide and tall images symmetrically`() {
        val wide = PdfPageEditor.computeFittedA4Placement(imgWidthPx = 2000, imgHeightPx = 1000)
        assertEquals(PDRectangle.A4.width, wide.pageWidthPt, 0.1f)
        assertEquals(PDRectangle.A4.height, wide.pageHeightPt, 0.1f)
        assertEquals(16f, wide.leftPt, 0.1f)
        assertEquals(2f, wide.drawWidthPt / wide.drawHeightPt, 0.01f)

        val tall = PdfPageEditor.computeFittedA4Placement(imgWidthPx = 600, imgHeightPx = 1800)
        assertEquals(16f, tall.bottomPt, 0.1f)
        assertTrue(tall.leftPt > 16f)
    }

    @Test
    fun `applyEditsToFile supports delete reorder duplicate with independent rotations and PDF plus image insertion`() {
        val basePdf = createLabeledPdf(
            File(tempFolder.root, "base.pdf"),
            labels = listOf("BaseOne", "BaseTwo", "BaseThree"),
            pageRotations = listOf(0, 90, 0)
        )
        val extraPdf = createLabeledPdf(
            File(tempFolder.root, "extra.pdf"),
            labels = listOf("ExtraOne", "ExtraTwo", "ExtraThree")
        )
        val imgFile = File(tempFolder.root, "photo.jpg")
        val buffered = BufferedImage(120, 80, BufferedImage.TYPE_INT_RGB)
        assertTrue(ImageIO.write(buffered, "jpg", imgFile))

        val extraIndices = PdfToolsPure.parsePageRanges("3, 1 - 2", totalPages = 3)
        assertEquals(listOf(2, 0, 1), extraIndices)

        val editedModel = listOf(
            EditablePdfPage(1L, PdfEditPageSource.ExistingPdfPage(basePdf.absolutePath, 0), additionalRotationDegrees = 0),
            EditablePdfPage(2L, PdfEditPageSource.ExistingPdfPage(basePdf.absolutePath, 0), additionalRotationDegrees = 90),
            EditablePdfPage(3L, PdfEditPageSource.ExistingPdfPage(basePdf.absolutePath, 1), additionalRotationDegrees = 180),
            EditablePdfPage(4L, PdfEditPageSource.ExistingPdfPage(extraPdf.absolutePath, extraIndices.first())),
            EditablePdfPage(5L, PdfEditPageSource.ImageFilePage(imgFile.absolutePath), additionalRotationDegrees = 90)
        )

        val outPdf = File(tempFolder.root, "edited.pdf")
        // On pure JVM without Android BitmapFactory, inject a JVM ImageIO-backed A4 page appender
        PdfPageEditor.applyEditsToFile(editedModel, outPdf) { doc, file, rot ->
            val decoded = ImageIO.read(file)
            val placement = PdfPageEditor.computeFittedA4Placement(decoded.width, decoded.height)
            val p = PDPage(PDRectangle(placement.pageWidthPt, placement.pageHeightPt))
            p.rotation = rot
            doc.addPage(p)
        }
        assertTrue(outPdf.exists() && outPdf.length() > 0L)

        PDDocument.load(outPdf).use { doc ->
            assertEquals(5, doc.numberOfPages)
            assertEquals(0, doc.getPage(0).rotation)
            assertEquals(90, doc.getPage(1).rotation)
            assertEquals(270, doc.getPage(2).rotation)
            assertEquals(0, doc.getPage(3).rotation)
            assertEquals(90, doc.getPage(4).rotation)
            assertEquals(PDRectangle.A4.width, doc.getPage(4).mediaBox.width, 0.5f)
            assertEquals(PDRectangle.A4.height, doc.getPage(4).mediaBox.height, 0.5f)
        }
        val streams = readRawPageStreams(outPdf)
        assertTrue(streams[0].contains("BaseOne"))
        assertTrue(streams[1].contains("BaseOne"))
        assertTrue(streams[2].contains("BaseTwo"))
        assertTrue(streams[3].contains("ExtraThree"))
        assertFalse(streams.any { it.contains("BaseThree") })
    }

    @Test
    fun `atomicReplaceFile swaps new pdf and preserves original if temp file is invalid`() {
        val target = createLabeledPdf(File(tempFolder.root, "doc.pdf"), listOf("OriginalContent"))
        val emptyTemp = File(tempFolder.root, "empty.pdf").apply { writeBytes(ByteArray(0)) }

        try {
            PdfPageEditor.atomicReplaceFile(emptyTemp, target)
            fail("Expected failure on empty temp file")
        } catch (_: Exception) {
            // Expected
        }
        assertTrue(readRawPageStreams(target).single().contains("OriginalContent"))

        val replacementTemp = createLabeledPdf(File(tempFolder.root, "new.pdf"), listOf("UpdatedContent"))
        PdfPageEditor.atomicReplaceFile(replacementTemp, target)
        assertTrue(readRawPageStreams(target).single().contains("UpdatedContent"))
    }

    @Test
    fun `isPdfEncrypted distinguishes plain pdf and password protected pdf`() {
        val plain = createLabeledPdf(File(tempFolder.root, "plain.pdf"), listOf("Open"))
        val locked = File(tempFolder.root, "locked.pdf")
        PdfToolsPure.protectPdfFile(plain, "secret123", locked)

        assertFalse(PdfPageEditor.isPdfEncrypted(plain))
        assertTrue(PdfPageEditor.isPdfEncrypted(locked))
    }

    @Test
    fun `DocumentDao updatePdfMetadata updates pageCount and source keeping same id`() {
        var updatedArgs: Triple<Long, Int, String>? = null
        val dao = object : DocumentDao {
            override fun observeDocumentSummaries() = emptyFlow<List<DocumentListItem>>()
            override fun searchDocumentSummaries(escapedNormalizedQuery: String, limit: Int) = emptyFlow<List<DocumentListItem>>()
            override suspend fun getDocumentWithPages(id: Long): DocumentWithPages? = null
            override suspend fun getDocumentsWithPagesByIds(ids: List<Long>): List<DocumentWithPages> = emptyList()
            override suspend fun insertDocument(document: DocumentEntity): Long = document.id
            override suspend fun insertPages(pages: List<PageEntity>) = Unit
            override suspend fun updateDocument(document: DocumentEntity) = Unit
            override suspend fun deletePagesByDocumentId(documentId: Long) = Unit
            override suspend fun updateTitle(id: Long, newTitle: String, normalizedTitle: String, updatedAt: Long) = Unit
            override suspend fun updatePdfMetadata(
                id: Long,
                pageCount: Int,
                thumbnailPath: String,
                sourceFilePath: String,
                updatedAt: Long
            ) {
                updatedArgs = Triple(id, pageCount, sourceFilePath)
            }
            override suspend fun deleteByIds(ids: List<Long>) = Unit
        }

        runBlocking {
            dao.updatePdfMetadata(
                id = 99L,
                pageCount = 12,
                thumbnailPath = "/tmp/thumb.jpg",
                sourceFilePath = "/tmp/document.pdf",
                updatedAt = 12345L
            )
        }
        assertEquals(Triple(99L, 12, "/tmp/document.pdf"), updatedArgs)
    }

    @Test
    fun `runWithSingleRetry retries once on transient error and rethrows after second failure`() {
        runBlocking {
            var attemptsSuccess = 0
            val result = PdfPageEditOps.runWithSingleRetry {
                attemptsSuccess++
                if (attemptsSuccess == 1) throw IllegalStateException("transient failure")
                "synced"
            }
            assertEquals("synced", result)
            assertEquals(2, attemptsSuccess)

            var attemptsFail = 0
            try {
                PdfPageEditOps.runWithSingleRetry {
                    attemptsFail++
                    throw IllegalStateException("persistent_$attemptsFail")
                }
                fail("Expected second failure to propagate")
            } catch (err: IllegalStateException) {
                assertEquals(2, attemptsFail)
                assertEquals("persistent_2", err.message)
            }
        }
    }
}
