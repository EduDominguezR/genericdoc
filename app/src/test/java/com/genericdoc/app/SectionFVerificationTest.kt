package com.genericdoc.app

import androidx.sqlite.db.SupportSQLiteDatabase
import com.genericdoc.app.data.local.AppDatabase
import com.genericdoc.app.data.local.DraftBatchSnapshot
import com.genericdoc.app.data.local.DraftBatchStore
import com.genericdoc.app.data.local.DraftPageSnapshot
import com.genericdoc.app.data.local.SearchNormalizer
import com.genericdoc.app.export.PdfBoxPdfGenerator
import com.genericdoc.app.export.PdfPageSize
import com.genericdoc.app.export.PdfStampAnalyzer
import com.genericdoc.app.export.PixelDarknessSampler
import com.genericdoc.app.ocr.OcrWord
import com.genericdoc.app.vision.DocumentQuad
import com.genericdoc.app.vision.FilterPreset
import com.genericdoc.app.vision.NormalizedPoint
import com.genericdoc.app.vision.SignatureStroke
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.util.Matrix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.reflect.Proxy

class SectionFVerificationTest {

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
        val candidates = listOf(
            File(relativeFromApp),
            File("app", relativeFromApp)
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("No se encontró el archivo de proyecto: $relativeFromApp (cwd=${File(".").absolutePath})")
    }

    private fun extractPageTextOperators(page: PDPage): Pair<String, List<Int>> {
        val parser = PDFStreamParser(page)
        parser.parse()
        val tokens = parser.tokens
        val extracted = StringBuilder()
        val renderingModes = mutableListOf<Int>()
        val font = PDType1Font.HELVETICA

        fun appendCosString(cs: COSString) {
            for (b in cs.bytes) {
                val unicode = font.toUnicode(b.toInt() and 0xFF)
                if (unicode != null) extracted.append(unicode)
            }
        }

        for (i in tokens.indices) {
            val op = tokens[i] as? Operator ?: continue
            when (op.name) {
                "Tr" -> if (i > 0) {
                    (tokens[i - 1] as? COSNumber)?.let { renderingModes.add(it.intValue()) }
                }
                "Tj", "'" -> if (i > 0) {
                    (tokens[i - 1] as? COSString)?.let {
                        appendCosString(it)
                        extracted.append(' ')
                    }
                }
                "TJ" -> if (i > 0) {
                    val arr = tokens[i - 1] as? COSArray
                    if (arr != null) {
                        for (j in 0 until arr.size()) {
                            (arr.get(j) as? COSString)?.let { appendCosString(it) }
                        }
                        extracted.append(' ')
                    }
                }
            }
        }
        return extracted.toString() to renderingModes
    }

    @Test
    fun `pdfbox winansi sanitizer filters emojis and preserves spanish accents safely`() {
        val raw = "Facturación Ñandú €120 — «Recibo» 🚀📄"
        val sanitized = PdfBoxPdfGenerator.sanitizeWinAnsi(raw)
        assertFalse(sanitized.contains("🚀"))
        assertTrue(sanitized.contains("Facturación"))
        assertTrue(sanitized.contains("Ñandú"))

        val encodable = PdfBoxPdfGenerator.filterEncodableForFont(raw, PDType1Font.HELVETICA)
        assertTrue(encodable.isNotEmpty())
        PDType1Font.HELVETICA.encode(encodable)
    }

    @Test
    fun `pdfbox searchable text layer preserves ocr text and excludes vector stamp from text layer`() {
        val doc = PDDocument()
        val pdfBytes = try {
            val page = PDPage(PDRectangle.A4)
            doc.addPage(page)

            val placement = PdfStampAnalyzer.findPlacement(
                pageSize = PdfPageSize.A4,
                bitmapWidth = 1000,
                bitmapHeight = 1400,
                words = emptyList(),
                pixelSampler = object : PixelDarknessSampler {
                    override fun darkPixelRatio(
                        leftNorm: Float,
                        topNorm: Float,
                        rightNorm: Float,
                        bottomNorm: Float
                    ): Float = 0f
                }
            )
            assertNotNull(placement)

            val words = listOf("Contrato", "Administración", "España", "€250", "🚀")
            PDPageContentStream(doc, page).use { cs ->
                cs.saveGraphicsState()
                cs.setRenderingMode(RenderingMode.NEITHER)
                cs.beginText()
                words.forEachIndexed { idx, w ->
                    val clean = PdfBoxPdfGenerator.filterEncodableForFont(w, PDType1Font.HELVETICA)
                    if (clean.isNotEmpty()) {
                        cs.setFont(PDType1Font.HELVETICA, 12f)
                        cs.setTextMatrix(Matrix.getTranslateInstance(72f, 700f - idx * 20f))
                        cs.showText(clean)
                    }
                }
                cs.endText()
                cs.setRenderingMode(RenderingMode.FILL)
                cs.restoreGraphicsState()

                PdfStampAnalyzer.drawOnPdfBox(cs, placement!!)
            }

            val out = ByteArrayOutputStream()
            doc.save(out)
            out.toByteArray()
        } finally {
            doc.close()
        }

        PDDocument.load(ByteArrayInputStream(pdfBytes)).use { loaded ->
            assertEquals(1, loaded.numberOfPages)
            val page = loaded.getPage(0)
            val (extracted, modes) = extractPageTextOperators(page)
            assertTrue(modes.contains(RenderingMode.NEITHER.intValue()))
            assertTrue(extracted.contains("Contrato"))
            assertTrue(extracted.contains("Administración"))
            assertTrue(extracted.contains("España"))
            assertFalse(extracted.contains("GenericDoc", ignoreCase = true))
            assertFalse(extracted.contains("Escaneado", ignoreCase = true))

            // Verify white quiet-zone background and opaque black QR modules are emitted
            val rawStream = page.contents.use { String(it.readBytes(), Charsets.ISO_8859_1) }
            assertTrue(rawStream.contains("1 1 1 rg"))
            assertTrue(rawStream.contains("0 0 0 rg"))
        }
    }

    @Test
    fun `pdfbox places OCR word in exact converted PDF box with fitted font height and horizontal scale`() {
        val origW = 1000
        val origH = 1400
        val word = OcrWord(text = "FACTURA", left = 200f, top = 300f, right = 560f, bottom = 380f)
        val placement = PdfBoxPdfGenerator.computeImagePlacement(origW, origH, PdfPageSize.A4)
        val expectedLayout = PdfBoxPdfGenerator.computeOcrWordLayout(
            word = word,
            origW = origW,
            origH = origH,
            placement = placement,
            font = PDType1Font.HELVETICA
        )
        assertNotNull(expectedLayout)
        expectedLayout!!

        val expectedPdfX = placement.imgLeftPt + 200f * placement.scale
        val expectedBoxW = (560f - 200f) * placement.scale
        val expectedBoxH = (380f - 300f) * placement.scale
        val expectedPdfBottom = placement.imgBottomPt + placement.drawHeightPt - 380f * placement.scale
        val expectedBaselineY = expectedPdfBottom + expectedBoxH * 0.15f
        val expectedFontPt = expectedBoxH * 0.85f

        assertEquals(expectedPdfX, expectedLayout.pdfX, 0.05f)
        assertEquals(expectedBoxW, expectedLayout.boxWidthPt, 0.05f)
        assertEquals(expectedBaselineY, expectedLayout.pdfBaselineY, 0.05f)
        assertEquals(expectedFontPt, expectedLayout.fontSizePt, 0.05f)

        val doc = PDDocument()
        val pdfBytes = try {
            val page = PDPage(PDRectangle(placement.pageWidthPt, placement.pageHeightPt))
            doc.addPage(page)
            PDPageContentStream(doc, page).use { cs ->
                PdfBoxPdfGenerator.writeOcrTextLayer(
                    cs = cs,
                    words = listOf(word),
                    origW = origW,
                    origH = origH,
                    placement = placement,
                    font = PDType1Font.HELVETICA
                )
            }
            ByteArrayOutputStream().also { doc.save(it) }.toByteArray()
        } finally {
            doc.close()
        }

        PDDocument.load(ByteArrayInputStream(pdfBytes)).use { loaded ->
            val parser = PDFStreamParser(loaded.getPage(0))
            parser.parse()
            val tokens = parser.tokens

            var activeFontSize = -1f
            var activeTz = -1f
            var tfAtTj = -1f
            var tzAtTj = -1f
            var tmX = -1f
            var tmY = -1f
            var tjText = ""

            for (i in tokens.indices) {
                val op = tokens[i] as? Operator ?: continue
                when (op.name) {
                    "Tf" -> activeFontSize = (tokens[i - 1] as COSNumber).floatValue()
                    "Tz" -> activeTz = (tokens[i - 1] as COSNumber).floatValue()
                    "Tm" -> {
                        tmX = (tokens[i - 2] as COSNumber).floatValue()
                        tmY = (tokens[i - 1] as COSNumber).floatValue()
                    }
                    "Tj" -> {
                        tjText = String((tokens[i - 1] as COSString).bytes, Charsets.ISO_8859_1)
                        tfAtTj = activeFontSize
                        tzAtTj = activeTz
                    }
                }
            }

            assertEquals("FACTURA", tjText)
            assertEquals(expectedPdfX, tmX, 0.05f)
            assertEquals(expectedBaselineY, tmY, 0.05f)
            assertEquals(expectedFontPt, tfAtTj, 0.05f)
            assertEquals(expectedLayout.horizontalScalePct, tzAtTj, 0.05f)

            val renderedWidthPt = (PDType1Font.HELVETICA.getStringWidth("FACTURA") / 1000f) *
                tfAtTj * (tzAtTj / 100f)
            assertEquals(expectedBoxW, renderedWidthPt, 0.25f)
        }
    }

    @Test
    fun `search normalizer normalizes accents escapes wildcards and computes highlight ranges`() {
        assertEquals("facturacion n° 12", SearchNormalizer.normalize("  Facturación   N°  12 "))
        assertEquals("100\\%\\_ok\\\\x", SearchNormalizer.escapeLike("100%_ok\\x"))

        val original = "Recibo de Teléfono y Energía Eléctrica"
        val ranges = SearchNormalizer.findMatchRanges(original, "telefono")
        assertEquals(1, ranges.size)
        assertEquals("Teléfono", original.substring(ranges[0].start, ranges[0].end))

        val secondRanges = SearchNormalizer.findMatchRanges(original, "electrica")
        assertEquals(1, secondRanges.size)
        assertEquals("Eléctrica", original.substring(secondRanges[0].start, secondRanges[0].end))
    }

    @Test
    fun `room schema v2 and MIGRATION_1_2 include normalized search columns`() {
        assertEquals(1, AppDatabase.MIGRATION_1_2.startVersion)
        assertEquals(2, AppDatabase.MIGRATION_1_2.endVersion)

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

        AppDatabase.MIGRATION_1_2.migrate(dbProxy)
        assertTrue(executedSql.any { it.contains("ALTER TABLE documents ADD COLUMN normalizedTitle") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE documents ADD COLUMN normalizedOcrText") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE pages ADD COLUMN normalizedOcrText") })
        assertTrue(executedSql.any { it.contains("UPDATE documents SET normalizedTitle =") })
        assertTrue(executedSql.any { it.contains("UPDATE pages SET normalizedOcrText =") })

        val schemaV2 = resolveAppFile("schemas/com.genericdoc.app.data.local.AppDatabase/2.json").readText()
        assertTrue(schemaV2.contains("\"version\": 2"))
        assertTrue(schemaV2.contains("normalizedTitle"))
        assertTrue(schemaV2.contains("normalizedOcrText"))
    }

    @Test
    fun `draft batch store persists reloads filters missing files and clears cleanly`() {
        val filesDir = tempFolder.newFolder("files")
        val cacheDir = tempFolder.newFolder("cache")
        val store = DraftBatchStore(filesDir, cacheDir)

        val orig1 = File(filesDir, "p1_orig.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val warp1 = File(filesDir, "p1_warp.jpg").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val filt1 = File(filesDir, "p1_filt.jpg").apply { writeBytes(byteArrayOf(7, 8, 9)) }
        val missingOrig = File(filesDir, "deleted_orig.jpg")

        val snapshot = DraftBatchSnapshot(
            pages = listOf(
                DraftPageSnapshot(
                    id = 101L,
                    originalPath = orig1.absolutePath,
                    warpedPath = warp1.absolutePath,
                    filteredPath = filt1.absolutePath,
                    quad = DocumentQuad(
                        topLeft = NormalizedPoint(0.1f, 0.1f),
                        topRight = NormalizedPoint(0.9f, 0.1f),
                        bottomRight = NormalizedPoint(0.9f, 0.9f),
                        bottomLeft = NormalizedPoint(0.1f, 0.9f)
                    ),
                    rotationDegrees = 90,
                    brightnessOffset = 12f,
                    contrastScale = 1.25f,
                    filterPreset = FilterPreset.BLACK_AND_WHITE,
                    signatureStrokes = listOf(
                        SignatureStroke(listOf(NormalizedPoint(0.2f, 0.2f), NormalizedPoint(0.6f, 0.5f)))
                    ),
                    watermarkText = "Confidencial\tLinea2\n\\Ok",
                    filterIntensity = 65
                ),
                DraftPageSnapshot(
                    id = 102L,
                    originalPath = missingOrig.absolutePath,
                    warpedPath = null,
                    filteredPath = null,
                    quad = DocumentQuad.defaultInset(),
                    rotationDegrees = 0,
                    brightnessOffset = 0f,
                    contrastScale = 1f,
                    filterPreset = FilterPreset.ORIGINAL,
                    signatureStrokes = emptyList(),
                    watermarkText = ""
                )
            ),
            activePageIndex = 1,
            updatedAt = 123456789L
        )

        store.saveDraft(snapshot)
        val restored = store.loadDraft()
        assertNotNull(restored)
        assertEquals(1, restored!!.pages.size)
        assertEquals(0, restored.activePageIndex)
        assertEquals(101L, restored.pages[0].id)
        assertEquals(90, restored.pages[0].rotationDegrees)
        assertEquals(FilterPreset.BLACK_AND_WHITE, restored.pages[0].filterPreset)
        assertEquals(65, restored.pages[0].filterIntensity)
        assertEquals("Confidencial\tLinea2\n\\Ok", restored.pages[0].watermarkText)
        assertEquals(1, restored.pages[0].signatureStrokes.size)

        store.clearDraft()
        assertNull(store.loadDraft())
    }

    @Test
    fun `draft batch store loads legacy 11-column drafts defaulting filterIntensity to 100`() {
        val filesDir = tempFolder.newFolder("files_legacy")
        val cacheDir = tempFolder.newFolder("cache_legacy")
        val store = DraftBatchStore(filesDir, cacheDir)
        val orig = File(filesDir, "p_orig.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }

        val draftDir = store.draftFolder()
        val legacyLine = listOf(
            "77",
            orig.absolutePath,
            "",
            "",
            "0.1,0.1;0.9,0.1;0.9,0.9;0.1,0.9",
            "0",
            "0.0",
            "1.0",
            "ENHANCED",
            "",
            "LegacyMark"
        ).joinToString("\t")
        File(draftDir, "draft_batch.v1").writeText("V1|0|1000|1\n$legacyLine\n", Charsets.UTF_8)

        val restored = store.loadDraft()
        assertNotNull(restored)
        assertEquals(1, restored!!.pages.size)
        assertEquals(77L, restored.pages[0].id)
        assertEquals(FilterPreset.ENHANCED, restored.pages[0].filterPreset)
        assertEquals(100, restored.pages[0].filterIntensity)
        assertEquals("LegacyMark", restored.pages[0].watermarkText)
    }

    @Test
    fun `unified manifest and backup rules forbid backup and enforce https-only network config`() {
        val manifest = resolveAppFile("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("""android:allowBackup="false""""))
        assertTrue(manifest.contains("android.permission.INTERNET"))
        assertTrue(manifest.contains("android.permission.ACCESS_NETWORK_STATE"))
        assertTrue(manifest.contains("android.permission.REQUEST_INSTALL_PACKAGES"))
        assertTrue(manifest.contains("""android:usesCleartextTraffic="false""""))
        assertTrue(manifest.contains("""android:networkSecurityConfig="@xml/network_security_config""""))

        val nsc = resolveAppFile("src/main/res/xml/network_security_config.xml").readText()
        assertTrue(nsc.contains("""cleartextTrafficPermitted="false""""))

        val filePaths = resolveAppFile("src/main/res/xml/file_paths.xml").readText()
        assertTrue(filePaths.contains("exports/"))
        assertTrue(filePaths.contains("updates/"))
        assertFalse(filePaths.contains("docs/"))

        val backupRules = resolveAppFile("src/main/res/xml/backup_rules.xml").readText()
        assertFalse(backupRules.contains("<include"))
        assertTrue(backupRules.contains("""<exclude domain="root""""))
        assertTrue(backupRules.contains("""<exclude domain="database""""))

        val dataRules = resolveAppFile("src/main/res/xml/data_extraction_rules.xml").readText()
        assertFalse(dataRules.contains("<include"))
        assertTrue(dataRules.contains("<cloud-backup>"))
        assertTrue(dataRules.contains("<device-transfer>"))
        assertTrue(dataRules.contains("""<exclude domain="sharedpref""""))
    }
}
