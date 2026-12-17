package com.genericdoc.app.pdftools

import com.genericdoc.app.ocr.OcrWord
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs

data class SlideJpegData(
    val widthPx: Int,
    val heightPx: Int,
    val jpegBytes: ByteArray
)

/**
 * Pure-Kotlin lightweight OOXML (.docx, .pptx, .xlsx) writers using ZipOutputStream.
 * Zero Apache POI dependency; fully deterministic and unit-testable on JVM.
 */
object OfficeXmlWriters {

    fun buildDocxBytes(pagesParagraphs: List<List<String>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            putTextEntry(
                zip,
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>"""
            )
            putTextEntry(
                zip,
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""
            )

            val body = StringBuilder()
            val nonEmptyPages = if (pagesParagraphs.isEmpty()) listOf(listOf("")) else pagesParagraphs
            nonEmptyPages.forEachIndexed { pageIndex, paragraphs ->
                val safeParas = if (paragraphs.isEmpty()) listOf("") else paragraphs
                safeParas.forEach { para ->
                    body.append("<w:p><w:r><w:t xml:space=\"preserve\">")
                        .append(escapeXml(para))
                        .append("</w:t></w:r></w:p>")
                }
                if (pageIndex < nonEmptyPages.lastIndex) {
                    body.append("<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>")
                }
            }

            putTextEntry(
                zip,
                "word/document.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:body>
    $body
    <w:sectPr><w:pgSz w:w="11906" w:h="16838"/></w:sectPr>
  </w:body>
</w:document>"""
            )
        }
        return out.toByteArray()
    }

    fun buildPptxBytes(slides: List<SlideJpegData>): ByteArray {
        val safeSlides = if (slides.isEmpty()) emptyList() else slides
        val out = ByteArrayOutputStream()
        // Standard 16:9 or A4-ish portrait; adapt slide size to first slide aspect
        val first = safeSlides.firstOrNull()
        val slideCx: Long
        val slideCy: Long
        if (first != null && first.widthPx > first.heightPx) {
            slideCx = 12192000L // 13.33 in
            slideCy = 6858000L  // 7.5 in
        } else {
            slideCx = 7556500L  // ~8.26 in (A4 width)
            slideCy = 10693400L // ~11.69 in (A4 height)
        }

        ZipOutputStream(out).use { zip ->
            val slideOverrides = safeSlides.indices.joinToString("\n") { i ->
                """  <Override PartName="/ppt/slides/slide${i + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>"""
            }

            putTextEntry(
                zip,
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Default Extension="jpg" ContentType="image/jpeg"/>
  <Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>
  <Override PartName="/ppt/slideMasters/slideMaster1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml"/>
  <Override PartName="/ppt/slideLayouts/slideLayout1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml"/>
$slideOverrides
</Types>"""
            )

            putTextEntry(
                zip,
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/>
</Relationships>"""
            )

            val sldIdsXml = safeSlides.indices.joinToString("\n") { i ->
                """    <p:sldId id="${256 + i}" r:id="rId${i + 2}"/>"""
            }
            putTextEntry(
                zip,
                "ppt/presentation.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:presentation xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rId1"/></p:sldMasterIdLst>
  <p:sldIdLst>
$sldIdsXml
  </p:sldIdLst>
  <p:sldSz cx="$slideCx" cy="$slideCy"/>
  <p:notesSz cx="6858000" cy="9144000"/>
</p:presentation>"""
            )

            val presRels = buildString {
                append("""  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="slideMasters/slideMaster1.xml"/>""")
                safeSlides.indices.forEach { i ->
                    append("\n")
                    append("""  <Relationship Id="rId${i + 2}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide${i + 1}.xml"/>""")
                }
            }
            putTextEntry(
                zip,
                "ppt/_rels/presentation.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
$presRels
</Relationships>"""
            )

            putTextEntry(
                zip,
                "ppt/slideMasters/slideMaster1.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldMaster xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld>
  <p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/>
  <p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rId1"/></p:sldLayoutIdLst>
</p:sldMaster>"""
            )

            putTextEntry(
                zip,
                "ppt/slideMasters/_rels/slideMaster1.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>
</Relationships>"""
            )

            putTextEntry(
                zip,
                "ppt/slideLayouts/slideLayout1.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldLayout xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" type="blank">
  <p:cSld name="Blank"><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld>
</p:sldLayout>"""
            )

            putTextEntry(
                zip,
                "ppt/slideLayouts/_rels/slideLayout1.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="../slideMasters/slideMaster1.xml"/>
</Relationships>"""
            )

            safeSlides.forEachIndexed { i, slide ->
                val num = i + 1
                putTextEntry(
                    zip,
                    "ppt/slides/slide$num.xml",
                    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:cSld>
    <p:spTree>
      <p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>
      <p:grpSpPr/>
      <p:pic>
        <p:nvPicPr><p:cNvPr id="2" name="Page$num"/><p:cNvPicPr/><p:nvPr/></p:nvPicPr>
        <p:blipFill><a:blip r:embed="rId2"/><a:stretch><a:fillRect/></a:stretch></p:blipFill>
        <p:spPr>
          <a:xfrm><a:off x="0" y="0"/><a:ext cx="$slideCx" cy="$slideCy"/></a:xfrm>
          <a:prstGeom prst="rect"><a:avLst/></a:prstGeom>
        </p:spPr>
      </p:pic>
    </p:spTree>
  </p:cSld>
</p:sld>"""
                )

                putTextEntry(
                    zip,
                    "ppt/slides/_rels/slide$num.xml.rels",
                    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/image$num.jpg"/>
</Relationships>"""
                )

                zip.putNextEntry(ZipEntry("ppt/media/image$num.jpg"))
                zip.write(slide.jpegBytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /**
     * Groups OCR/text words into spreadsheet rows & columns by vertical alignment and wide horizontal gaps.
     */
    fun ocrWordsToTableRows(words: List<OcrWord>): List<List<String>> {
        val cleanWords = words.filter { it.text.isNotBlank() }
        if (cleanWords.isEmpty()) return emptyList()

        val medianHeight = cleanWords.map { (it.bottom - it.top).coerceAtLeast(6f) }
            .sorted()
            .let { it[it.size / 2] }
        val rowThreshold = medianHeight * 0.65f

        val sortedByY = cleanWords.sortedBy { (it.top + it.bottom) * 0.5f }
        val lineGroups = mutableListOf<MutableList<OcrWord>>()
        for (w in sortedByY) {
            val cy = (w.top + w.bottom) * 0.5f
            val targetLine = lineGroups.lastOrNull()?.let { prevLine ->
                val avgY = prevLine.map { (it.top + it.bottom) * 0.5f }.average().toFloat()
                abs(cy - avgY) <= rowThreshold
            } ?: false
            if (targetLine) {
                lineGroups.last().add(w)
            } else {
                lineGroups.add(mutableListOf(w))
            }
        }

        // Gap > ~1.8 * wordHeight splits into a new column
        val colGapThreshold = medianHeight * 1.8f

        return lineGroups.map { line ->
            val sortedX = line.sortedBy { it.left }
            val cells = mutableListOf<String>()
            val currentCell = StringBuilder()
            var prevRight: Float? = null

            for (w in sortedX) {
                val gap = prevRight?.let { w.left - it } ?: 0f
                if (prevRight != null && gap > colGapThreshold) {
                    cells.add(currentCell.toString().trim())
                    currentCell.clear()
                } else if (currentCell.isNotEmpty()) {
                    currentCell.append(' ')
                }
                currentCell.append(w.text.trim())
                prevRight = maxOf(prevRight ?: w.right, w.right)
            }
            if (currentCell.isNotEmpty()) {
                cells.add(currentCell.toString().trim())
            }
            cells
        }.filter { it.isNotEmpty() }
    }

    /**
     * Splits raw text lines into cells when wide whitespace gaps (2+ spaces or tabs) exist.
     */
    fun rawLinesToTableRows(lines: List<String>): List<List<String>> {
        return lines.mapNotNull { raw ->
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return@mapNotNull null
            val cells = trimmed.split(Regex("\\t+| {2,}")).map { it.trim() }.filter { it.isNotEmpty() }
            cells.ifEmpty { null }
        }
    }

    fun buildXlsxBytes(rows: List<List<String>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            putTextEntry(
                zip,
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
</Types>"""
            )
            putTextEntry(
                zip,
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""
            )
            putTextEntry(
                zip,
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets><sheet name="GenericDoc" sheetId="1" r:id="rId1"/></sheets>
</workbook>"""
            )
            putTextEntry(
                zip,
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
</Relationships>"""
            )

            val sheetRows = StringBuilder()
            val safeRows = if (rows.isEmpty()) listOf(listOf("")) else rows
            safeRows.forEachIndexed { rIdx, rowCells ->
                val rNum = rIdx + 1
                sheetRows.append("<row r=\"$rNum\">")
                rowCells.forEachIndexed { cIdx, cellVal ->
                    val colRef = columnLetters(cIdx) + rNum
                    sheetRows.append("<c r=\"$colRef\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                        .append(escapeXml(cellVal))
                        .append("</t></is></c>")
                }
                sheetRows.append("</row>")
            }

            putTextEntry(
                zip,
                "xl/worksheets/sheet1.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <sheetData>$sheetRows</sheetData>
</worksheet>"""
            )
        }
        return out.toByteArray()
    }

    private fun columnLetters(zeroBasedCol: Int): String {
        var n = zeroBasedCol
        val sb = StringBuilder()
        while (n >= 0) {
            sb.append(('A' + (n % 26)))
            n = n / 26 - 1
        }
        return sb.reverse().toString()
    }

    private fun putTextEntry(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(StandardCharsets.UTF_8))
        zip.closeEntry()
    }

    internal fun escapeXml(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                '\n', '\r', '\t' -> sb.append(ch)
                else -> {
                    if (ch.code >= 0x20 && ch.code != 0xFFFE && ch.code != 0xFFFF) {
                        sb.append(ch)
                    }
                }
            }
        }
        return sb.toString()
    }
}
