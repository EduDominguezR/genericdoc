package com.genericdoc.app

import androidx.sqlite.db.SupportSQLiteDatabase
import com.genericdoc.app.data.local.AppDatabase
import com.genericdoc.app.data.local.DocumentEntity
import com.genericdoc.app.data.local.DocumentSharePure
import com.genericdoc.app.data.local.PageEntity
import com.genericdoc.app.ui.viewer.DocumentEditKind
import com.genericdoc.app.ui.viewer.ViewerSourceDecision
import com.genericdoc.app.ui.viewer.ViewerSourceResolver
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.lang.reflect.Proxy

class Phase1SavedDocsTest {

    companion object {
        @JvmStatic
        @BeforeClass
        fun installFontMapper() {
            PdfBoxTestDouble.install()
        }
    }

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun resolveAppFile(relativeFromApp: String): File {
        val candidates = listOf(File(relativeFromApp), File("app", relativeFromApp))
        return candidates.firstOrNull { it.exists() }
            ?: error("No se encontró $relativeFromApp desde ${File(".").absolutePath}")
    }

    @Test
    fun `room MIGRATION_2_3 adds sourceFilePath and pageCount and backfills page counts`() {
        assertEquals(2, AppDatabase.MIGRATION_2_3.startVersion)
        assertEquals(3, AppDatabase.MIGRATION_2_3.endVersion)

        val executedSql = mutableListOf<String>()
        val dbProxy = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                executedSql.add(args[0] as String)
            }
            when (method.returnType) {
                Boolean::class.javaPrimitiveType -> false
                Int::class.javaPrimitiveType -> 0
                Long::class.javaPrimitiveType -> 0L
                else -> null
            }
        } as SupportSQLiteDatabase

        AppDatabase.MIGRATION_2_3.migrate(dbProxy)

        assertTrue(executedSql.any { it.contains("ALTER TABLE documents ADD COLUMN sourceFilePath") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE documents ADD COLUMN pageCount") })
        assertTrue(executedSql.any {
            it.contains("UPDATE documents SET pageCount = (SELECT COUNT(*) FROM pages WHERE documentId = documents.id)")
        })

        val schemaV2 = resolveAppFile("schemas/com.genericdoc.app.data.local.AppDatabase/2.json").readText()
        val schemaV3 = resolveAppFile("schemas/com.genericdoc.app.data.local.AppDatabase/3.json").readText()
        assertTrue(schemaV2.contains("\"version\": 2"))
        assertTrue(schemaV3.contains("\"version\": 3"))
        assertTrue(schemaV3.contains("sourceFilePath"))
        assertTrue(schemaV3.contains("pageCount"))
    }

    @Test
    fun `viewer source resolver prefers real scanned jpgs and treats tool pdf as PdfDocument`() {
        val docDir = tempFolder.newFolder("doc_scan")
        val page1 = File(docDir, "page_1.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val page2 = File(docDir, "page_2.jpg").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val exportedPdf = File(docDir, "document.pdf").apply { writeBytes(byteArrayOf(7, 8, 9)) }

        val scannedDoc = DocumentEntity(
            id = 10L,
            title = "Contrato",
            createdAt = 100L,
            updatedAt = 200L,
            exportFormat = "PDF",
            pageSize = "A4",
            exportedPath = "Download/GenericDoc/Contrato.pdf",
            thumbnailPath = page1.absolutePath,
            ocrFullText = "Texto pagina uno\n\nTexto clausula final",
            sourceFilePath = exportedPdf.absolutePath,
            pageCount = 2
        )
        val scannedPages = listOf(
            PageEntity(1L, 10L, 0, page1.absolutePath, "Texto pagina uno"),
            PageEntity(2L, 10L, 1, page2.absolutePath, "Texto clausula final")
        )

        val scanDecision = ViewerSourceResolver.resolve(scannedDoc, scannedPages)
        assertTrue(scanDecision is ViewerSourceDecision.ScannedImages)
        assertEquals(listOf(page1.absolutePath, page2.absolutePath), (scanDecision as ViewerSourceDecision.ScannedImages).imagePaths)
        assertEquals(DocumentEditKind.SCANNED, ViewerSourceResolver.resolveEditKind(scannedDoc, scannedPages))

        val toolDir = tempFolder.newFolder("tool_merge")
        val mergedPdf = File(toolDir, "document.pdf").apply { writeBytes(byteArrayOf(10, 11)) }
        val toolDoc = DocumentEntity(
            id = 11L,
            title = "Unido",
            createdAt = 300L,
            updatedAt = 400L,
            exportFormat = "PDF",
            pageSize = "PDF",
            exportedPath = "Download/GenericDoc/Unido.pdf",
            thumbnailPath = "",
            ocrFullText = "",
            sourceFilePath = mergedPdf.absolutePath,
            pageCount = 7
        )
        val toolDecision = ViewerSourceResolver.resolve(toolDoc, emptyList())
        assertTrue(toolDecision is ViewerSourceDecision.PdfDocument)
        assertEquals(mergedPdf.absolutePath, (toolDecision as ViewerSourceDecision.PdfDocument).pdfPath)
        assertEquals(DocumentEditKind.PDF, ViewerSourceResolver.resolveEditKind(toolDoc, emptyList()))
    }

    @Test
    fun `viewer source resolver handles legacy docs and missing files safely`() {
        val legacyDir = tempFolder.newFolder("legacy")
        val legacyPage = File(legacyDir, "page_1.jpg").apply { writeBytes(byteArrayOf(1)) }
        val legacyDoc = DocumentEntity(
            id = 12L,
            title = "Viejo",
            createdAt = 1L,
            updatedAt = 2L,
            exportFormat = "PDF",
            pageSize = "A4",
            exportedPath = "Download/GenericDoc/Viejo.pdf",
            thumbnailPath = legacyPage.absolutePath,
            ocrFullText = "",
            sourceFilePath = "",
            pageCount = 1
        )
        val decision = ViewerSourceResolver.resolve(
            legacyDoc,
            listOf(PageEntity(5L, 12L, 0, legacyPage.absolutePath, ""))
        )
        assertTrue(decision is ViewerSourceDecision.ScannedImages)
        assertEquals(DocumentEditKind.SCANNED, ViewerSourceResolver.resolveEditKind(legacyDoc, listOf(PageEntity(5L, 12L, 0, legacyPage.absolutePath, ""))))

        val missingDoc = legacyDoc.copy(sourceFilePath = File(legacyDir, "deleted.pdf").absolutePath)
        val missingDecision = ViewerSourceResolver.resolve(missingDoc, emptyList())
        assertEquals(ViewerSourceDecision.MissingFiles, missingDecision)
        assertEquals(DocumentEditKind.NONE, ViewerSourceResolver.resolveEditKind(missingDoc, emptyList()))
    }

    @Test
    fun `viewer search jump finds first matching ocr page accent insensitively`() {
        val ocrPages = listOf(
            "Resumen ejecutivo sin coincidencias",
            "Factura de Energía Eléctrica Enero",
            "Otro recibo de energía eléctrica"
        )
        assertEquals(1, ViewerSourceResolver.findFirstMatchingPageIndex(ocrPages, "electrica"))
        assertEquals(0, ViewerSourceResolver.findFirstMatchingPageIndex(ocrPages, "inexistente"))
        assertEquals(0, ViewerSourceResolver.findFirstMatchingPageIndex(ocrPages, "   "))
    }

    @Test
    fun `viewer visible window stays strictly bounded around visible pages`() {
        assertEquals(0..1, ViewerSourceResolver.visibleWindowIndices(0, 0, totalPages = 50, radius = 1))
        assertEquals(4..8, ViewerSourceResolver.visibleWindowIndices(5, 7, totalPages = 50, radius = 1))
        assertEquals(48..49, ViewerSourceResolver.visibleWindowIndices(49, 49, totalPages = 50, radius = 1))
        assertTrue(ViewerSourceResolver.visibleWindowIndices(0, 0, totalPages = 0, radius = 1).isEmpty())
    }

    @Test
    fun `share mime helper detects individual and mixed mime types`() {
        assertEquals("application/pdf", DocumentSharePure.mimeTypeForExtension("pdf"))
        assertEquals("image/jpeg", DocumentSharePure.mimeTypeForExtension("jpg"))
        assertEquals("image/png", DocumentSharePure.mimeTypeForExtension("png"))
        assertEquals(
            "image/jpeg",
            DocumentSharePure.resolveCombinedMimeType(listOf("image/jpeg", "image/jpeg"))
        )
        assertEquals(
            "*/*",
            DocumentSharePure.resolveCombinedMimeType(listOf("application/pdf", "image/jpeg"))
        )
    }

    @Test
    fun `pdf page count calculation matches generated PDFBox page count`() {
        val pdf5 = File(tempFolder.root, "five_pages.pdf")
        PDDocument().use { doc ->
            repeat(5) { doc.addPage(PDPage()) }
            doc.save(pdf5)
        }
        val counted = PDDocument.load(pdf5).use { it.numberOfPages }
        assertEquals(5, counted)
    }

    @Test
    fun `strings xml es and en define the exact same keys`() {
        val keyRegex = Regex("""<string\s+name="([^"]+)"""")
        val esKeys = keyRegex.findAll(resolveAppFile("src/main/res/values/strings.xml").readText())
            .map { it.groupValues[1] }.toSet()
        val enKeys = keyRegex.findAll(resolveAppFile("src/main/res/values-en/strings.xml").readText())
            .map { it.groupValues[1] }.toSet()
        assertEquals(esKeys, enKeys)
    }

    @Test
    fun `legacy tool pdf without sourceFilePath is classified separately from new tool pdf and normal scans`() {
        val dir = tempFolder.newFolder("classify")
        val previewThumb = File(dir, "thumb.jpg").apply { writeBytes(byteArrayOf(1, 2)) }
        val previewPage = File(dir, "page_1.jpg").apply { writeBytes(byteArrayOf(3, 4)) }
        val realPdf = File(dir, "document.pdf").apply { writeBytes(byteArrayOf(5, 6)) }

        val legacyToolDoc = DocumentEntity(
            id = 51L,
            title = "Combinado viejo",
            createdAt = 10L,
            updatedAt = 20L,
            exportFormat = "PDF",
            pageSize = "PDF",
            exportedPath = "Download/GenericDoc/Combinado_viejo.pdf",
            thumbnailPath = previewThumb.absolutePath,
            ocrFullText = "",
            sourceFilePath = "",
            pageCount = 1
        )
        assertTrue(ViewerSourceResolver.isLegacyToolPdfWithoutSource(legacyToolDoc))
        assertEquals(
            DocumentEditKind.NONE,
            ViewerSourceResolver.resolveEditKind(legacyToolDoc, emptyList())
        )
        val thumbOnlyPreview = ViewerSourceResolver.resolve(legacyToolDoc, emptyList())
        assertTrue(thumbOnlyPreview is ViewerSourceDecision.ScannedImages)
        assertEquals(
            listOf(previewThumb.absolutePath),
            (thumbOnlyPreview as ViewerSourceDecision.ScannedImages).imagePaths
        )

        val newToolDoc = legacyToolDoc.copy(
            id = 52L,
            title = "Combinado nuevo",
            sourceFilePath = realPdf.absolutePath,
            pageCount = 4
        )
        assertFalse(ViewerSourceResolver.isLegacyToolPdfWithoutSource(newToolDoc))
        assertTrue(ViewerSourceResolver.resolve(newToolDoc, emptyList()) is ViewerSourceDecision.PdfDocument)
        assertEquals(DocumentEditKind.PDF, ViewerSourceResolver.resolveEditKind(newToolDoc, emptyList()))

        val scannedDoc = legacyToolDoc.copy(
            id = 53L,
            title = "Escaneo normal",
            pageSize = "A4",
            sourceFilePath = ""
        )
        val scannedPages = listOf(PageEntity(1L, 53L, 0, previewPage.absolutePath, ""))
        assertFalse(ViewerSourceResolver.isLegacyToolPdfWithoutSource(scannedDoc))
        assertTrue(ViewerSourceResolver.resolve(scannedDoc, scannedPages) is ViewerSourceDecision.ScannedImages)
        assertEquals(DocumentEditKind.SCANNED, ViewerSourceResolver.resolveEditKind(scannedDoc, scannedPages))
    }
}
