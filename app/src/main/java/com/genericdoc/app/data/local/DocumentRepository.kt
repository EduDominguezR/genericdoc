package com.genericdoc.app.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import com.genericdoc.app.export.DocumentExporter
import com.genericdoc.app.export.ExportFormat
import com.genericdoc.app.export.PdfBoxPdfGenerator
import com.genericdoc.app.export.PdfPageInput
import com.genericdoc.app.export.PdfPageSize
import com.genericdoc.app.ui.library.ThumbnailCache
import com.genericdoc.app.ui.viewer.ViewerSourceResolver
import com.genericdoc.app.vision.BitmapLifecycle
import com.genericdoc.app.vision.VisionEngine
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

data class SavedPageFileInput(
    val sourceImageFile: File,
    val ocrText: String
)

data class ShareableDocumentFile(
    val uri: Uri,
    val mimeType: String
)

sealed interface DocumentShareResult {
    data class Ready(val file: ShareableDocumentFile) : DocumentShareResult
    data object LegacyToolPdf : DocumentShareResult
    data object Missing : DocumentShareResult
}

object DocumentSharePure {
    fun mimeTypeForExtension(extension: String): String = when (extension.lowercase(Locale.ROOT)) {
        "pdf" -> "application/pdf"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        else -> "application/octet-stream"
    }

    fun resolveCombinedMimeType(mimeTypes: List<String>): String {
        val distinct = mimeTypes.filter { it.isNotBlank() }.distinct()
        return when {
            distinct.isEmpty() -> "application/pdf"
            distinct.size == 1 -> distinct.first()
            else -> "*/*"
        }
    }
}

class DocumentRepository(
    private val context: Context,
    private val dao: DocumentDao
) {
    private val libraryDir: File
        get() = File(context.filesDir, "library").apply { if (!exists()) mkdirs() }

    fun searchListItems(query: String, limit: Int = DEFAULT_SEARCH_LIMIT): Flow<List<DocumentListItem>> {
        val normalized = SearchNormalizer.normalize(query)
        return if (normalized.isEmpty()) {
            dao.observeDocumentSummaries()
        } else {
            dao.searchDocumentSummaries(
                escapedNormalizedQuery = SearchNormalizer.escapeLike(normalized),
                limit = limit.coerceAtLeast(1)
            )
        }
    }

    suspend fun getDocumentWithPages(id: Long): DocumentWithPages? = dao.getDocumentWithPages(id)

    fun createDocFolder(prefix: String = "doc"): File {
        val now = System.currentTimeMillis()
        return File(libraryDir, "${prefix}_$now").apply { mkdirs() }
    }

    suspend fun saveScannedDocumentFromFiles(
        docDir: File,
        title: String,
        format: ExportFormat,
        pageSize: PdfPageSize,
        exportedPath: String,
        pages: List<SavedPageFileInput>,
        exportedSourceFile: File? = null
    ): Long {
        val now = System.currentTimeMillis()
        if (!docDir.exists()) docDir.mkdirs()

        val imagePaths = mutableListOf<String>()
        pages.forEachIndexed { idx, page ->
            val pageFile = File(docDir, "page_${idx + 1}.jpg")
            if (page.sourceImageFile.absolutePath != pageFile.absolutePath && page.sourceImageFile.exists()) {
                page.sourceImageFile.copyTo(pageFile, overwrite = true)
            }
            imagePaths.add(pageFile.absolutePath)
        }

        val internalSourcePath = if (exportedSourceFile != null && exportedSourceFile.exists()) {
            val targetSource = File(docDir, "document.${format.extension}")
            if (exportedSourceFile.absolutePath != targetSource.absolutePath) {
                exportedSourceFile.copyTo(targetSource, overwrite = true)
            }
            targetSource.absolutePath
        } else {
            ""
        }

        val thumbFile = File(docDir, "thumb.jpg")
        pages.firstOrNull()?.let { first ->
            val thumbBmp = VisionEngine.decodeFileSampled(first.sourceImageFile.absolutePath, 280)
            if (thumbBmp != null) {
                try {
                    check(!thumbBmp.isRecycled) { "Bitmap de miniatura ya liberado." }
                    FileOutputStream(thumbFile).use { out ->
                        thumbBmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
                    }
                } finally {
                    BitmapLifecycle.recycleIfNotIn(thumbBmp)
                }
            }
        }

        val fullOcr = pages.joinToString("\n\n") { it.ocrText.trim() }.trim()
        val docId = dao.insertDocument(
            DocumentEntity(
                title = title,
                createdAt = now,
                updatedAt = now,
                exportFormat = format.storageName,
                pageSize = pageSize.storageName,
                exportedPath = exportedPath,
                thumbnailPath = if (thumbFile.exists()) thumbFile.absolutePath else imagePaths.firstOrNull().orEmpty(),
                ocrFullText = fullOcr,
                normalizedTitle = SearchNormalizer.normalize(title),
                normalizedOcrText = SearchNormalizer.normalize(fullOcr),
                sourceFilePath = internalSourcePath,
                pageCount = pages.size
            )
        )

        val pageEntities = pages.mapIndexed { idx, page ->
            val cleanOcr = page.ocrText.trim()
            PageEntity(
                documentId = docId,
                pageIndex = idx,
                imagePath = imagePaths[idx],
                ocrText = cleanOcr,
                normalizedOcrText = SearchNormalizer.normalize(cleanOcr)
            )
        }
        dao.insertPages(pageEntities)
        return docId
    }

    suspend fun updateDocumentFromFiles(
        docId: Long,
        docDir: File,
        title: String,
        format: ExportFormat,
        pageSize: PdfPageSize,
        exportedPath: String,
        pages: List<SavedPageFileInput>,
        exportedSourceFile: File? = null
    ): Long {
        val existing = dao.getDocumentWithPages(docId)
            ?: throw IllegalStateException("Documento no encontrado ($docId).")
        val now = System.currentTimeMillis()
        if (!docDir.exists()) docDir.mkdirs()

        val imagePaths = mutableListOf<String>()
        pages.forEachIndexed { idx, page ->
            val pageFile = File(docDir, "page_${idx + 1}.jpg")
            if (page.sourceImageFile.absolutePath != pageFile.absolutePath && page.sourceImageFile.exists()) {
                page.sourceImageFile.copyTo(pageFile, overwrite = true)
            }
            imagePaths.add(pageFile.absolutePath)
        }

        val internalSourcePath = if (exportedSourceFile != null && exportedSourceFile.exists()) {
            val targetSource = File(docDir, "document.${format.extension}")
            if (exportedSourceFile.absolutePath != targetSource.absolutePath) {
                exportedSourceFile.copyTo(targetSource, overwrite = true)
            }
            targetSource.absolutePath
        } else {
            ""
        }

        val thumbFile = File(docDir, "thumb.jpg")
        pages.firstOrNull()?.let { first ->
            val thumbBmp = VisionEngine.decodeFileSampled(first.sourceImageFile.absolutePath, 280)
            if (thumbBmp != null) {
                try {
                    check(!thumbBmp.isRecycled) { "Bitmap de miniatura ya liberado." }
                    FileOutputStream(thumbFile).use { out ->
                        thumbBmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
                    }
                } finally {
                    BitmapLifecycle.recycleIfNotIn(thumbBmp)
                }
            }
        }

        val fullOcr = pages.joinToString("\n\n") { it.ocrText.trim() }.trim()
        val updatedEntity = existing.document.copy(
            title = title,
            updatedAt = now,
            exportFormat = format.storageName,
            pageSize = pageSize.storageName,
            exportedPath = exportedPath,
            thumbnailPath = if (thumbFile.exists()) thumbFile.absolutePath else imagePaths.firstOrNull().orEmpty(),
            ocrFullText = fullOcr,
            normalizedTitle = SearchNormalizer.normalize(title),
            normalizedOcrText = SearchNormalizer.normalize(fullOcr),
            sourceFilePath = internalSourcePath,
            pageCount = pages.size
        )
        val pageEntities = pages.mapIndexed { idx, page ->
            val cleanOcr = page.ocrText.trim()
            PageEntity(
                documentId = docId,
                pageIndex = idx,
                imagePath = imagePaths[idx],
                ocrText = cleanOcr,
                normalizedOcrText = SearchNormalizer.normalize(cleanOcr)
            )
        }

        dao.replaceDocumentAndPages(updatedEntity, pageEntities)

        val oldDirs = listOfNotNull(
            existing.pages.firstOrNull()?.imagePath?.let { File(it).parentFile },
            existing.document.sourceFilePath.takeIf { it.isNotBlank() }?.let { File(it).parentFile },
            existing.document.thumbnailPath.takeIf { it.isNotBlank() }?.let { File(it).parentFile }
        ).distinctBy { it.absolutePath }

        oldDirs.forEach { oldDir ->
            if (oldDir.absolutePath != docDir.absolutePath && oldDir.parentFile == libraryDir) {
                runCatching { oldDir.deleteRecursively() }
            }
        }
        ThumbnailCache.evict(existing.document.thumbnailPath)
        return docId
    }

    fun resolveEditablePdfTargetFile(docId: Long, currentSourcePath: String): File {
        if (currentSourcePath.isNotBlank()) {
            val existing = File(currentSourcePath)
            if (existing.parentFile?.parentFile == libraryDir) {
                return existing
            }
        }
        return File(libraryDir, "tool_$docId/document.pdf").apply {
            parentFile?.let { if (!it.exists()) it.mkdirs() }
        }
    }

    suspend fun updatePdfDocumentAfterEdit(
        docId: Long,
        pdfFile: File,
        pageCount: Int
    ) {
        val existing = dao.getDocumentWithPages(docId)?.document ?: return
        val docDir = pdfFile.parentFile ?: File(libraryDir, "tool_$docId").apply { mkdirs() }
        val thumbFile = File(docDir, "thumb.jpg")
        renderPdfFirstPageThumbnail(pdfFile, thumbFile)
        val thumbPath = if (thumbFile.exists()) thumbFile.absolutePath else existing.thumbnailPath
        ThumbnailCache.evict(existing.thumbnailPath)
        ThumbnailCache.evict(thumbPath)
        dao.updatePdfMetadata(
            id = docId,
            pageCount = pageCount.coerceAtLeast(1),
            thumbnailPath = thumbPath,
            sourceFilePath = pdfFile.absolutePath,
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun syncPdfPageCountIfNeeded(
        docId: Long,
        actualPageCount: Int,
        pdfFile: File? = null
    ) {
        if (actualPageCount <= 0) return
        val existing = dao.getDocumentWithPages(docId)?.document ?: return
        val safeCount = actualPageCount.coerceAtLeast(1)
        val needsThumb = pdfFile != null && pdfFile.exists() &&
            (existing.thumbnailPath.isBlank() || !File(existing.thumbnailPath).exists())
        if (existing.pageCount == safeCount && !needsThumb) return

        var thumbPath = existing.thumbnailPath
        if (pdfFile != null && pdfFile.exists()) {
            val docDir = pdfFile.parentFile ?: File(libraryDir, "tool_$docId").apply { mkdirs() }
            val thumbFile = File(docDir, "thumb.jpg")
            renderPdfFirstPageThumbnail(pdfFile, thumbFile)
            if (thumbFile.exists()) {
                ThumbnailCache.evict(existing.thumbnailPath)
                ThumbnailCache.evict(thumbFile.absolutePath)
                thumbPath = thumbFile.absolutePath
            }
        }
        dao.updatePdfMetadata(
            id = docId,
            pageCount = safeCount,
            thumbnailPath = thumbPath,
            sourceFilePath = existing.sourceFilePath.ifBlank { pdfFile?.absolutePath.orEmpty() },
            updatedAt = System.currentTimeMillis()
        )
    }

    private fun renderPdfFirstPageThumbnail(pdfFile: File, thumbOut: File) {
        runCatching {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (renderer.pageCount <= 0) return
                    renderer.openPage(0).use { page ->
                        val w = 280
                        val ratio = w.toFloat() / page.width.coerceAtLeast(1)
                        val h = (page.height * ratio).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        try {
                            bmp.eraseColor(android.graphics.Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            FileOutputStream(thumbOut).use { out ->
                                bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
                            }
                        } finally {
                            BitmapLifecycle.recycleIfNotIn(bmp)
                        }
                    }
                }
            }
        }
    }

    suspend fun renameDocument(id: Long, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return
        dao.updateTitle(id, clean, SearchNormalizer.normalize(clean), System.currentTimeMillis())
    }

    suspend fun deleteDocumentItems(items: List<DocumentListItem>) {
        if (items.isEmpty()) return
        val ids = items.map { it.id }
        val fullDocs = dao.getDocumentsWithPagesByIds(ids)
        dao.deleteByIds(ids)
        fullDocs.forEach { docWithPages ->
            val candidateDirs = listOfNotNull(
                docWithPages.pages.firstOrNull()?.imagePath?.let { File(it).parentFile },
                docWithPages.document.sourceFilePath.takeIf { it.isNotBlank() }?.let { File(it).parentFile },
                docWithPages.document.thumbnailPath.takeIf { it.isNotBlank() }?.let { File(it).parentFile }
            ).distinctBy { it.absolutePath }
            candidateDirs.forEach { dir ->
                if (dir.parentFile == libraryDir) {
                    dir.deleteRecursively()
                }
            }
            ThumbnailCache.evict(docWithPages.document.thumbnailPath)
            if (docWithPages.document.thumbnailPath.isNotBlank()) {
                File(docWithPages.document.thumbnailPath).delete()
            }
        }
        items.forEach { item ->
            ThumbnailCache.evict(item.thumbnailPath)
            if (item.thumbnailPath.isNotBlank()) {
                File(item.thumbnailPath).delete()
            }
        }
    }

    suspend fun buildPdfFileForDocumentId(docId: Long, outFile: File): File? {
        val doc = dao.getDocumentWithPages(docId) ?: return null
        val sourcePath = doc.document.sourceFilePath
        if (sourcePath.isNotBlank()) {
            val sourceFile = File(sourcePath)
            if (sourceFile.exists() && sourceFile.extension.equals("pdf", ignoreCase = true)) {
                outFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
                if (sourceFile.absolutePath != outFile.absolutePath) {
                    sourceFile.copyTo(outFile, overwrite = true)
                }
                return outFile
            }
        }
        val inputs = doc.pages.sortedBy { it.pageIndex }.mapNotNull { page ->
            val file = File(page.imagePath)
            if (file.exists()) PdfPageInput(imageFile = file) else null
        }
        if (inputs.isEmpty()) return null
        return PdfBoxPdfGenerator.buildSearchablePdfToFile(
            pages = inputs,
            pageSize = PdfPageSize.A4,
            includeOcrLayer = false,
            outputFile = outFile,
            stampPlacement = null
        ).file
    }

    suspend fun saveToolResultToLibrary(
        title: String,
        formatLabel: String,
        exportedPath: String,
        thumbnailBitmap: Bitmap?,
        ocrText: String = "",
        sourceFile: File? = null,
        pageCountOverride: Int? = null
    ): Long {
        val now = System.currentTimeMillis()
        val docDir = File(libraryDir, "tool_$now").apply { mkdirs() }
        val thumbFile = File(docDir, "thumb.jpg")
        val pagePaths = mutableListOf<String>()

        var internalSourcePath = ""
        var resolvedPageCount = pageCountOverride ?: 0
        if (sourceFile != null && sourceFile.exists()) {
            val ext = sourceFile.extension.lowercase(Locale.ROOT).ifBlank { "pdf" }
            val dest = File(docDir, "document.$ext")
            if (sourceFile.absolutePath != dest.absolutePath) {
                sourceFile.copyTo(dest, overwrite = true)
            }
            internalSourcePath = dest.absolutePath
            if (resolvedPageCount <= 0) {
                resolvedPageCount = if (ext == "pdf") countPdfPagesSafely(dest) else 1
            }
        }

        if (thumbnailBitmap != null && !thumbnailBitmap.isRecycled) {
            val thumbW = 280
            val ratio = thumbW.toFloat() / thumbnailBitmap.width.coerceAtLeast(1)
            val thumbH = (thumbnailBitmap.height * ratio).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(thumbnailBitmap, thumbW, thumbH, true)
            try {
                check(!scaled.isRecycled) { "Miniatura escalada ya liberada." }
                FileOutputStream(thumbFile).use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
                }
            } finally {
                BitmapLifecycle.recycleIfNotIn(scaled, thumbnailBitmap)
            }

            if (internalSourcePath.isBlank()) {
                check(!thumbnailBitmap.isRecycled) { "Bitmap de herramienta ya liberado." }
                val pageFile = File(docDir, "page_1.jpg")
                FileOutputStream(pageFile).use { out ->
                    thumbnailBitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
                }
                pagePaths.add(pageFile.absolutePath)
                if (resolvedPageCount <= 0) resolvedPageCount = 1
            }
        }

        val finalPageCount = resolvedPageCount.coerceAtLeast(1)
        val cleanOcr = ocrText.trim()
        val docId = dao.insertDocument(
            DocumentEntity(
                title = title,
                createdAt = now,
                updatedAt = now,
                exportFormat = formatLabel,
                pageSize = "PDF",
                exportedPath = exportedPath,
                thumbnailPath = if (thumbFile.exists()) thumbFile.absolutePath else "",
                ocrFullText = cleanOcr,
                normalizedTitle = SearchNormalizer.normalize(title),
                normalizedOcrText = SearchNormalizer.normalize(cleanOcr),
                sourceFilePath = internalSourcePath,
                pageCount = finalPageCount
            )
        )
        if (pagePaths.isNotEmpty()) {
            dao.insertPages(
                listOf(
                    PageEntity(
                        documentId = docId,
                        pageIndex = 0,
                        imagePath = pagePaths.first(),
                        ocrText = cleanOcr,
                        normalizedOcrText = SearchNormalizer.normalize(cleanOcr)
                    )
                )
            )
        }
        return docId
    }

    suspend fun buildShareableResultForDocumentItem(item: DocumentListItem): DocumentShareResult {
        val docWithPages = dao.getDocumentWithPages(item.id) ?: return DocumentShareResult.Missing
        if (ViewerSourceResolver.isLegacyToolPdfWithoutSource(docWithPages.document)) {
            return DocumentShareResult.LegacyToolPdf
        }

        val exportDir = DocumentExporter.exportsCacheDir(context)
        val safeName = DocumentExporter.sanitizeFileName(item.title, fallback = "GenericDoc")
        val sourcePath = docWithPages.document.sourceFilePath
        if (sourcePath.isNotBlank()) {
            val sourceFile = File(sourcePath)
            if (sourceFile.exists()) {
                val ext = sourceFile.extension.lowercase(Locale.ROOT).ifBlank { "pdf" }
                val outFile = File(exportDir, "$safeName.$ext")
                if (sourceFile.absolutePath != outFile.absolutePath) {
                    sourceFile.copyTo(outFile, overwrite = true)
                }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
                return DocumentShareResult.Ready(
                    ShareableDocumentFile(
                        uri = uri,
                        mimeType = DocumentSharePure.mimeTypeForExtension(ext)
                    )
                )
            }
        }

        val fallbackOut = File(exportDir, "$safeName.pdf")
        val built = buildPdfFileForDocumentId(item.id, fallbackOut) ?: return DocumentShareResult.Missing
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", built)
        return DocumentShareResult.Ready(ShareableDocumentFile(uri = uri, mimeType = "application/pdf"))
    }

    suspend fun buildShareableFileForDocumentItem(item: DocumentListItem): ShareableDocumentFile? =
        (buildShareableResultForDocumentItem(item) as? DocumentShareResult.Ready)?.file

    companion object {
        const val DEFAULT_SEARCH_LIMIT = 20

        fun countPdfPagesSafely(pdfFile: File): Int {
            if (!pdfFile.exists()) return 0
            val viaRenderer = runCatching {
                ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer -> renderer.pageCount }
                }
            }.getOrNull()
            if (viaRenderer != null && viaRenderer > 0) return viaRenderer
            return runCatching {
                PDDocument.load(pdfFile).use { doc -> doc.numberOfPages }
            }.getOrDefault(0)
        }
    }
}
