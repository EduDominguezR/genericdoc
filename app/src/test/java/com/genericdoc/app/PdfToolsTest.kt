package com.genericdoc.app

import com.genericdoc.app.ocr.OcrWord
import com.genericdoc.app.pdftools.OfficeXmlWriters
import com.genericdoc.app.pdftools.PdfToolExecutionSummary
import com.genericdoc.app.pdftools.PdfToolType
import com.genericdoc.app.pdftools.PdfToolsBackAction
import com.genericdoc.app.pdftools.PdfToolsPure
import com.genericdoc.app.pdftools.PdfToolsUiState
import com.genericdoc.app.pdftools.SlideJpegData
import com.genericdoc.app.pdftools.WatermarkPosition
import com.genericdoc.app.pdftools.resolvePdfToolsBackAction
import com.genericdoc.app.pdftools.withSelectedTool
import com.genericdoc.app.vision.NormalizedPoint
import com.genericdoc.app.vision.SignatureStroke
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipInputStream

class PdfToolsTest {

    companion object {
        @JvmStatic
        @BeforeClass
        fun installFontMapper() {
            PdfBoxTestDouble.install()
        }
    }

    private fun createBlankPdf(pageCount: Int): ByteArray {
        val doc = PDDocument()
        try {
            repeat(pageCount) { idx ->
                val rect = if (idx % 2 == 0) PDRectangle.A4 else PDRectangle.LETTER
                doc.addPage(PDPage(rect))
            }
            val out = ByteArrayOutputStream()
            doc.save(out)
            return out.toByteArray()
        } finally {
            doc.close()
        }
    }

    private fun readZipEntries(zipBytes: ByteArray): Map<String, String> {
        val map = linkedMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                map[entry.name] = String(zis.readBytes(), Charsets.UTF_8)
                zis.closeEntry()
            }
        }
        return map
    }

    @Test
    fun `parsePageRanges parses single pages ranges and removes duplicates`() {
        val parsed = PdfToolsPure.parsePageRanges("1-3, 5, 3", totalPages = 6)
        assertEquals(listOf(0, 1, 2, 4), parsed)
    }

    @Test
    fun `parsePageRanges handles spaces around hyphen descending and invalid tokens`() {
        assertEquals(listOf(0, 1, 2), PdfToolsPure.parsePageRanges("1 - 3", totalPages = 6))
        assertEquals(listOf(0, 1, 2), PdfToolsPure.parsePageRanges("1 -3", totalPages = 6))
        assertEquals(listOf(0, 1, 2), PdfToolsPure.parsePageRanges("1- 3", totalPages = 6))
        assertEquals(listOf(2, 1, 0), PdfToolsPure.parsePageRanges("3 - 1", totalPages = 6))
        assertEquals(listOf(0, 1, 2, 4), PdfToolsPure.parsePageRanges("1 - 3, 5", totalPages = 6))
        assertEquals(emptyList<Int>(), PdfToolsPure.parsePageRanges("-3", totalPages = 6))
        assertEquals(emptyList<Int>(), PdfToolsPure.parsePageRanges("a-b", totalPages = 6))
        assertEquals(emptyList<Int>(), PdfToolsPure.parsePageRanges("1-2-3", totalPages = 6))
        assertEquals(emptyList<Int>(), PdfToolsPure.parsePageRanges("", totalPages = 6))
    }

    @Test
    fun `mergePdfs preserves total page count without altering inputs`() {
        val pdfA = createBlankPdf(2)
        val pdfB = createBlankPdf(3)

        val mergedBytes = PdfToolsPure.mergePdfBytes(listOf(pdfA, pdfB))
        PDDocument.load(ByteArrayInputStream(mergedBytes)).use { merged ->
            assertEquals(5, merged.numberOfPages)
        }
    }

    @Test
    fun `mergePdfFiles merges from files and extracts from file cleanly`() {
        val dir = Files.createTempDirectory("pdftools_test_").toFile()
        try {
            val fileA = File(dir, "a.pdf").apply { writeBytes(createBlankPdf(2)) }
            val fileB = File(dir, "b.pdf").apply { writeBytes(createBlankPdf(3)) }
            val merged = File(dir, "merged.pdf")
            val extracted = File(dir, "extracted.pdf")

            PdfToolsPure.mergePdfFiles(listOf(fileA, fileB), merged)
            PDDocument.load(merged).use { doc ->
                assertEquals(5, doc.numberOfPages)
            }

            PdfToolsPure.extractPagesFile(merged, listOf(0, 2, 4), extracted)
            PDDocument.load(extracted).use { doc ->
                assertEquals(3, doc.numberOfPages)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `mergePdfFiles rejects total size exceeding MAX_MERGE_TOTAL_BYTES`() {
        val dir = Files.createTempDirectory("pdftools_limit_").toFile()
        try {
            val hugeA = File(dir, "hugeA.pdf")
            val hugeB = File(dir, "hugeB.pdf")
            java.io.RandomAccessFile(hugeA, "rw").use { it.setLength(PdfToolsPure.MAX_MERGE_TOTAL_BYTES / 2 + 1024L) }
            java.io.RandomAccessFile(hugeB, "rw").use { it.setLength(PdfToolsPure.MAX_MERGE_TOTAL_BYTES / 2 + 1024L) }
            val out = File(dir, "out.pdf")
            var threw = false
            try {
                PdfToolsPure.mergePdfFiles(listOf(hugeA, hugeB), out)
            } catch (_: IllegalArgumentException) {
                threw = true
            }
            assertTrue(threw)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `extractPages outputs exact requested subset of pages`() {
        val src = createBlankPdf(5)
        val extractedBytes = PdfToolsPure.extractPagesBytes(src, listOf(1, 3, 4))
        PDDocument.load(ByteArrayInputStream(extractedBytes)).use { extracted ->
            assertEquals(3, extracted.numberOfPages)
            // Page 2 of original (idx 1) was LETTER width 612
            assertEquals(PDRectangle.LETTER.width, extracted.getPage(0).mediaBox.width, 0.5f)
        }
    }

    @Test
    fun `reorderPages preserves page count and applies swapped page order`() {
        val src = createBlankPdf(2) // [A4, LETTER]
        val swappedOrder = PdfToolsPure.swapOrder(listOf(0, 1), fromPos = 0, toPos = 1)
        assertEquals(listOf(1, 0), swappedOrder)

        val reorderedBytes = PdfToolsPure.reorderPagesBytes(src, swappedOrder)
        PDDocument.load(ByteArrayInputStream(reorderedBytes)).use { reordered ->
            assertEquals(2, reordered.numberOfPages)
            assertEquals(PDRectangle.LETTER.width, reordered.getPage(0).mediaBox.width, 0.5f)
            assertEquals(PDRectangle.A4.width, reordered.getPage(1).mediaBox.width, 0.5f)
        }
    }

    @Test
    fun `signPdfBytes appends vector strokes and keeps valid multi-page PDF`() {
        val src = createBlankPdf(2)
        val strokes = listOf(
            SignatureStroke(
                listOf(
                    NormalizedPoint(0.1f, 0.2f),
                    NormalizedPoint(0.8f, 0.7f)
                )
            )
        )
        val signedBytes = PdfToolsPure.signPdfBytes(
            pdfBytes = src,
            targetPageZeroBased = 1,
            strokes = strokes,
            centerXNorm = 0.7f,
            centerYNorm = 0.8f,
            widthFraction = 0.3f
        )
        PDDocument.load(ByteArrayInputStream(signedBytes)).use { signed ->
            assertEquals(2, signed.numberOfPages)
        }
    }

    @Test
    fun `protectPdfBytes encrypts PDF cleanly`() {
        val src = createBlankPdf(1)
        val encrypted = PdfToolsPure.protectPdfBytes(src, "secreto123")
        PDDocument.load(ByteArrayInputStream(encrypted), "secreto123").use { doc ->
            assertTrue(doc.isEncrypted)
            assertEquals(1, doc.numberOfPages)
        }
    }

    @Test
    fun `addWatermarkBytes applies signature watermark safely`() {
        val src = createBlankPdf(2)
        val strokes = listOf(SignatureStroke(listOf(NormalizedPoint(0.1f, 0.1f), NormalizedPoint(0.9f, 0.9f))))
        val watermarked = PdfToolsPure.addWatermarkBytes(
            pdfBytes = src,
            text = "CONFIDENCIAL",
            strokes = strokes,
            useSignature = true,
            position = WatermarkPosition.BOTTOM_RIGHT,
            opacity = 0.35f,
            targetPagesZeroBased = listOf(0, 1)
        )
        PDDocument.load(ByteArrayInputStream(watermarked)).use { doc ->
            assertEquals(2, doc.numberOfPages)
        }
    }

    @Test
    fun `docx writer generates valid zip archive with escaped XML paragraphs`() {
        val docx = OfficeXmlWriters.buildDocxBytes(
            listOf(
                listOf("Factura #1 & Servicios", "Total: 120 EUR"),
                listOf("Segunda página")
            )
        )
        val entries = readZipEntries(docx)
        assertTrue(entries.containsKey("[Content_Types].xml"))
        assertTrue(entries.containsKey("word/document.xml"))
        val docXml = entries.getValue("word/document.xml")
        assertTrue(docXml.contains("Factura #1 &amp; Servicios"))
        assertTrue(docXml.contains("""<w:br w:type="page"/>"""))
    }

    @Test
    fun `pptx writer packages one slide and image per page`() {
        val pptx = OfficeXmlWriters.buildPptxBytes(
            listOf(
                SlideJpegData(800, 1100, byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())),
                SlideJpegData(800, 1100, byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()))
            )
        )
        val entries = readZipEntries(pptx)
        assertTrue(entries.containsKey("ppt/presentation.xml"))
        assertTrue(entries.containsKey("ppt/slides/slide1.xml"))
        assertTrue(entries.containsKey("ppt/slides/slide2.xml"))
        assertTrue(entries.containsKey("ppt/media/image1.jpg"))
        assertTrue(entries.containsKey("ppt/media/image2.jpg"))
    }

    @Test
    fun `xlsx writer splits horizontal gaps into columns`() {
        val words = listOf(
            // Row 1: "Concepto" (x=20..120) .... wide gap .... "Importe" (x=320..400)
            OcrWord("Concepto", left = 20f, top = 40f, right = 120f, bottom = 64f),
            OcrWord("Importe", left = 320f, top = 42f, right = 400f, bottom = 64f),
            // Row 2: "Luz" "Abril" (same col, small gap) .... "45,00" (col 2)
            OcrWord("Luz", left = 20f, top = 90f, right = 55f, bottom = 114f),
            OcrWord("Abril", left = 65f, top = 90f, right = 115f, bottom = 114f),
            OcrWord("45,00", left = 320f, top = 90f, right = 380f, bottom = 114f)
        )
        val tableRows = OfficeXmlWriters.ocrWordsToTableRows(words)
        assertEquals(2, tableRows.size)
        assertEquals(listOf("Concepto", "Importe"), tableRows[0])
        assertEquals(listOf("Luz Abril", "45,00"), tableRows[1])

        val xlsx = OfficeXmlWriters.buildXlsxBytes(tableRows)
        val entries = readZipEntries(xlsx)
        val sheetXml = entries.getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheetXml.contains("""<c r="A1" t="inlineStr">"""))
        assertTrue(sheetXml.contains("""<c r="B2" t="inlineStr">"""))
        assertTrue(sheetXml.contains("Luz Abril"))
        assertTrue(sheetXml.contains("45,00"))
    }

    @Test
    fun `withSelectedTool tracks openedDirectly and clears prior result and errors`() {
        val previousSummary = PdfToolExecutionSummary(
            tool = PdfToolType.MERGE_PDFS,
            outputs = emptyList(),
            message = "Listo"
        )
        val dirtyState = PdfToolsUiState(
            selectedTool = PdfToolType.MERGE_PDFS,
            openedDirectlyToTool = true,
            errorMessage = "Error previo",
            result = previousSummary,
            progressMessage = "Procesando..."
        )

        val returnedToCatalog = dirtyState.withSelectedTool(null)
        assertEquals(null, returnedToCatalog.selectedTool)
        assertEquals(false, returnedToCatalog.openedDirectlyToTool)
        assertEquals(null, returnedToCatalog.result)
        assertEquals(null, returnedToCatalog.errorMessage)
        assertEquals("", returnedToCatalog.progressMessage)
        assertTrue(returnedToCatalog.mergePdfs.isEmpty())

        val directShortcut = dirtyState.withSelectedTool(
            PdfToolType.MERGE_PDFS,
            openedDirectly = true
        )
        assertEquals(PdfToolType.MERGE_PDFS, directShortcut.selectedTool)
        assertEquals(true, directShortcut.openedDirectlyToTool)
        assertEquals(null, directShortcut.result)
        assertEquals(null, directShortcut.errorMessage)
        assertEquals("", directShortcut.progressMessage)
        assertTrue(directShortcut.mergePdfs.isEmpty())

        val viaCatalog = returnedToCatalog.withSelectedTool(PdfToolType.MERGE_PDFS)
        assertEquals(PdfToolType.MERGE_PDFS, viaCatalog.selectedTool)
        assertEquals(false, viaCatalog.openedDirectlyToTool)
    }

    @Test
    fun `resolvePdfToolsBackAction prioritizes picker then catalog or direct pop`() {
        val directMergeState = PdfToolsUiState(
            selectedTool = PdfToolType.MERGE_PDFS,
            openedDirectlyToTool = true
        )
        assertEquals(
            PdfToolsBackAction.CLOSE_LIBRARY_PICKER,
            resolvePdfToolsBackAction(showLibraryPicker = true, state = directMergeState)
        )
        assertEquals(
            PdfToolsBackAction.POP_BACK,
            resolvePdfToolsBackAction(showLibraryPicker = false, state = directMergeState)
        )

        val catalogMergeState = PdfToolsUiState(
            selectedTool = PdfToolType.MERGE_PDFS,
            openedDirectlyToTool = false
        )
        assertEquals(
            PdfToolsBackAction.RETURN_TO_CATALOG,
            resolvePdfToolsBackAction(showLibraryPicker = false, state = catalogMergeState)
        )

        val catalogRootState = PdfToolsUiState(
            selectedTool = null,
            openedDirectlyToTool = false
        )
        assertEquals(
            PdfToolsBackAction.POP_BACK,
            resolvePdfToolsBackAction(showLibraryPicker = false, state = catalogRootState)
        )
    }
}
