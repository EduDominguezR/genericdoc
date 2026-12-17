package com.genericdoc.app.pdftools

import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.IOException
import kotlin.math.min

sealed interface PdfEditPageSource {
    data class ExistingPdfPage(
        val sourcePdfPath: String,
        val zeroBasedPageIndex: Int
    ) : PdfEditPageSource

    data class ImageFilePage(
        val imageFilePath: String
    ) : PdfEditPageSource
}

data class EditablePdfPage(
    val uid: Long,
    val source: PdfEditPageSource,
    val additionalRotationDegrees: Int = 0
)

/**
 * Pure-Kotlin list transformations for PDF page editing (unit-testable on JVM without Android).
 */
object PdfPageEditOps {
    fun normalizeRotation(degrees: Int): Int = ((degrees % 360) + 360) % 360

    fun deleteSelectedPages(
        pages: List<EditablePdfPage>,
        selectedUids: Set<Long>
    ): List<EditablePdfPage>? {
        if (selectedUids.isEmpty() || pages.isEmpty()) return null
        val remaining = pages.filterNot { it.uid in selectedUids }
        if (remaining.isEmpty()) return null
        return remaining
    }

    fun moveSelectedPages(
        pages: List<EditablePdfPage>,
        selectedUids: Set<Long>,
        delta: Int
    ): List<EditablePdfPage> {
        if (selectedUids.isEmpty() || pages.size <= 1 || delta == 0) return pages
        val mutable = pages.toMutableList()
        var moved = false
        if (delta < 0) {
            for (i in 1 until mutable.size) {
                if (mutable[i].uid in selectedUids && mutable[i - 1].uid !in selectedUids) {
                    val tmp = mutable[i - 1]
                    mutable[i - 1] = mutable[i]
                    mutable[i] = tmp
                    moved = true
                }
            }
        } else {
            for (i in (mutable.lastIndex - 1) downTo 0) {
                if (mutable[i].uid in selectedUids && mutable[i + 1].uid !in selectedUids) {
                    val tmp = mutable[i + 1]
                    mutable[i + 1] = mutable[i]
                    mutable[i] = tmp
                    moved = true
                }
            }
        }
        return if (moved) mutable else pages
    }

    fun rotateSelectedPages(
        pages: List<EditablePdfPage>,
        selectedUids: Set<Long>,
        deltaDegrees: Int = 90
    ): List<EditablePdfPage> {
        if (selectedUids.isEmpty()) return pages
        return pages.map { page ->
            if (page.uid in selectedUids) {
                page.copy(additionalRotationDegrees = normalizeRotation(page.additionalRotationDegrees + deltaDegrees))
            } else {
                page
            }
        }
    }

    fun duplicateSelectedPages(
        pages: List<EditablePdfPage>,
        selectedUids: Set<Long>,
        nextUid: () -> Long
    ): List<EditablePdfPage> {
        if (selectedUids.isEmpty()) return pages
        val result = ArrayList<EditablePdfPage>(pages.size + selectedUids.size)
        for (page in pages) {
            result.add(page)
            if (page.uid in selectedUids) {
                result.add(page.copy(uid = nextUid()))
            }
        }
        return result
    }

    suspend inline fun <T> runWithSingleRetry(
        crossinline block: suspend () -> T
    ): T {
        return try {
            block()
        } catch (first: Throwable) {
            if (first is CancellationException) throw first
            block()
        }
    }
}

/**
 * File-based PDF page editing engine built on PDFBox.
 * Never loads entire PDFs into memory via readBytes(); always closes all PDDocuments cleanly.
 */
object PdfPageEditor {
    fun isPdfEncrypted(file: File): Boolean {
        if (!file.exists()) return false
        return try {
            PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                doc.isEncrypted
            }
        } catch (_: InvalidPasswordException) {
            true
        } catch (_: SecurityException) {
            true
        }
    }

    fun countPages(file: File): Int {
        if (!file.exists()) return 0
        return PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
            if (doc.isEncrypted) throw SecurityException("El PDF está cifrado.")
            doc.numberOfPages
        }
    }

    fun applyEditsToFile(
        pages: List<EditablePdfPage>,
        outFile: File,
        imagePageAppender: (PDDocument, File, Int) -> Unit = ::appendImageFileAsA4Page
    ) {
        require(pages.isNotEmpty()) { "El PDF debe conservar al menos una página." }
        outFile.parentFile?.let { if (!it.exists()) it.mkdirs() }

        val openSourceDocs = LinkedHashMap<String, PDDocument>()
        val outDoc = PDDocument(MemoryUsageSetting.setupMixed(8L * 1024L * 1024L))
        try {
            for (item in pages) {
                when (val src = item.source) {
                    is PdfEditPageSource.ExistingPdfPage -> {
                        val srcDoc = openSourceDocs.getOrPut(src.sourcePdfPath) {
                            val f = File(src.sourcePdfPath)
                            require(f.exists()) { "Falta el archivo PDF de origen: ${f.name}" }
                            val loaded = PDDocument.load(f, MemoryUsageSetting.setupTempFileOnly())
                            if (loaded.isEncrypted) {
                                loaded.close()
                                throw SecurityException("El PDF está cifrado.")
                            }
                            loaded
                        }
                        if (src.zeroBasedPageIndex !in 0 until srcDoc.numberOfPages) {
                            throw IllegalArgumentException(
                                "Página fuera de rango (${src.zeroBasedPageIndex + 1}/${srcDoc.numberOfPages})."
                            )
                        }
                        val sourcePage = srcDoc.getPage(src.zeroBasedPageIndex)
                        val imported = outDoc.importPage(sourcePage)
                        val totalRotation = PdfPageEditOps.normalizeRotation(
                            sourcePage.rotation + item.additionalRotationDegrees
                        )
                        imported.rotation = totalRotation
                    }

                    is PdfEditPageSource.ImageFilePage -> {
                        val imgFile = File(src.imageFilePath)
                        require(imgFile.exists()) { "Falta la imagen de origen: ${imgFile.name}" }
                        imagePageAppender(
                            outDoc,
                            imgFile,
                            PdfPageEditOps.normalizeRotation(item.additionalRotationDegrees)
                        )
                    }
                }
            }
            outDoc.save(outFile)
        } finally {
            runCatching { outDoc.close() }
            openSourceDocs.values.forEach { doc -> runCatching { doc.close() } }
        }
    }

    data class FittedPlacement(
        val pageWidthPt: Float,
        val pageHeightPt: Float,
        val leftPt: Float,
        val bottomPt: Float,
        val drawWidthPt: Float,
        val drawHeightPt: Float
    )

    fun computeFittedA4Placement(imgWidthPx: Int, imgHeightPx: Int, marginPt: Float = 16f): FittedPlacement {
        val a4 = PDRectangle.A4
        val availW = (a4.width - marginPt * 2f).coerceAtLeast(1f)
        val availH = (a4.height - marginPt * 2f).coerceAtLeast(1f)
        val imgW = imgWidthPx.coerceAtLeast(1).toFloat()
        val imgH = imgHeightPx.coerceAtLeast(1).toFloat()
        val scale = min(availW / imgW, availH / imgH)
        val drawW = imgW * scale
        val drawH = imgH * scale
        return FittedPlacement(
            pageWidthPt = a4.width,
            pageHeightPt = a4.height,
            leftPt = (a4.width - drawW) / 2f,
            bottomPt = (a4.height - drawH) / 2f,
            drawWidthPt = drawW,
            drawHeightPt = drawH
        )
    }

    fun appendImageFileAsA4Page(
        doc: PDDocument,
        imageFile: File,
        rotationDegrees: Int = 0
    ) {
        val pdImage = PDImageXObject.createFromFileByContent(imageFile, doc)
        val placement = computeFittedA4Placement(pdImage.width, pdImage.height)
        val page = PDPage(PDRectangle(placement.pageWidthPt, placement.pageHeightPt))

        doc.addPage(page)
        PDPageContentStream(doc, page).use { cs ->
            cs.drawImage(
                pdImage,
                placement.leftPt,
                placement.bottomPt,
                placement.drawWidthPt,
                placement.drawHeightPt
            )
        }
        val normalized = PdfPageEditOps.normalizeRotation(rotationDegrees)
        if (normalized != 0) {
            page.rotation = normalized
        }
    }

    /**
     * Atomically replaces [targetFile] using a completed [tempOutFile].
     * Preserves [targetFile] cleanly via a temporary backup if anything fails mid-swap.
     */
    fun atomicReplaceFile(tempOutFile: File, targetFile: File) {
        if (!tempOutFile.exists() || tempOutFile.length() <= 0L) {
            throw IOException("El archivo PDF temporal generado está vacío o no existe.")
        }
        val parent = targetFile.parentFile
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw IOException("No se pudo crear la carpeta destino.")
        }

        val backupFile = if (targetFile.exists()) {
            File(targetFile.parentFile, "${targetFile.name}.bak_${System.nanoTime()}").also { bak ->
                if (!targetFile.renameTo(bak)) {
                    targetFile.copyTo(bak, overwrite = true)
                    if (!targetFile.delete()) {
                        bak.delete()
                        throw IOException("No se pudo preparar el reemplazo del PDF original.")
                    }
                }
            }
        } else {
            null
        }

        try {
            if (!tempOutFile.renameTo(targetFile)) {
                tempOutFile.copyTo(targetFile, overwrite = true)
                tempOutFile.delete()
            }
            if (!targetFile.exists() || targetFile.length() <= 0L) {
                throw IOException("El archivo PDF reemplazado quedó vacío.")
            }
            backupFile?.delete()
        } catch (t: Throwable) {
            runCatching {
                if (backupFile != null && backupFile.exists()) {
                    if (targetFile.exists()) targetFile.delete()
                    if (!backupFile.renameTo(targetFile)) {
                        backupFile.copyTo(targetFile, overwrite = true)
                        backupFile.delete()
                    }
                }
            }
            throw t
        }
    }
}
