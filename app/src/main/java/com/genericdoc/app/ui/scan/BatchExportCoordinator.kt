package com.genericdoc.app.ui.scan

import android.app.Application
import android.graphics.Bitmap
import android.util.Log
import com.genericdoc.app.R
import com.genericdoc.app.data.local.DocumentRepository
import com.genericdoc.app.data.local.SavedPageFileInput
import com.genericdoc.app.data.prefs.SettingsRepository
import com.genericdoc.app.export.DocumentExporter
import com.genericdoc.app.export.ExportFormat
import com.genericdoc.app.export.ExportSizeEstimator
import com.genericdoc.app.export.PdfPageInput
import com.genericdoc.app.export.PdfPageSize
import com.genericdoc.app.export.defaultDocumentName
import com.genericdoc.app.logging.AppLog
import com.genericdoc.app.ocr.OcrBatchSession
import com.genericdoc.app.ocr.OcrEngine
import com.genericdoc.app.ocr.OcrPageResult
import com.genericdoc.app.vision.BitmapLifecycle
import com.genericdoc.app.vision.BitmapOverlayRenderer
import com.genericdoc.app.vision.PdfCompression
import com.genericdoc.app.vision.ScanEnhancer
import com.genericdoc.app.vision.VisionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal class BatchExportCoordinator(
    private val app: Application,
    private val scope: CoroutineScope,
    private val settingsRepository: SettingsRepository,
    private val documentRepository: DocumentRepository,
    private val ocrCoordinator: PageOcrCoordinator,
    private val draftCoordinator: DraftBatchCoordinator,
    private val uiState: MutableStateFlow<ScanUiState>,
    private val workingCacheDir: () -> File
) {
    private var sizeEstimateJob: Job? = null

    fun cancelJobs() {
        sizeEstimateJob?.cancel()
        sizeEstimateJob = null
    }

    fun updateDocumentName(name: String) {
        uiState.update {
            it.copy(
                hasUnsavedEditChanges = if (it.editingDocumentId != null && it.save.documentName != name) true else it.hasUnsavedEditChanges,
                save = it.save.copy(documentName = name, savedMessage = null, errorMessage = null)
            )
        }
    }

    fun updateExportFormat(format: ExportFormat) {
        uiState.update { it.copy(save = it.save.copy(format = format, savedMessage = null, errorMessage = null)) }
        refreshEstimatedFileSize()
    }

    fun updatePageSize(size: PdfPageSize) {
        uiState.update { it.copy(save = it.save.copy(pageSize = size, savedMessage = null, errorMessage = null)) }
    }

    fun updateExportCompression(compression: PdfCompression) {
        uiState.update { it.copy(save = it.save.copy(compression = compression, savedMessage = null, errorMessage = null)) }
        scope.launch { settingsRepository.setPdfCompression(compression) }
        refreshEstimatedFileSize()
    }

    fun updateIncludeOcr(enabled: Boolean) {
        uiState.update { it.copy(save = it.save.copy(includeOcr = enabled, savedMessage = null, errorMessage = null)) }
        refreshEstimatedFileSize()
    }

    fun refreshEstimatedFileSize() {
        val snapshot = uiState.value
        val paths = snapshot.pages.map { it.filteredPath ?: it.warpedPath ?: it.originalPath }
        if (paths.isEmpty()) {
            uiState.update { it.copy(save = it.save.copy(estimatedSizeLabel = "0 KB", isEstimatingSize = false)) }
            return
        }
        sizeEstimateJob?.cancel()
        uiState.update { it.copy(save = it.save.copy(isEstimatingSize = true)) }
        val wordEstimate = snapshot.pages.sumOf { it.ocrResult?.words?.size ?: 60 }

        sizeEstimateJob = scope.launch(Dispatchers.IO) {
            try {
                val bytes = DocumentExporter.estimateExportSizeBytesFromFiles(
                    imagePaths = paths,
                    format = snapshot.save.format,
                    compression = snapshot.save.compression,
                    includeOcrLayer = snapshot.save.includeOcr,
                    ocrWordCount = wordEstimate
                )
                val label = ExportSizeEstimator.formatBytesReadable(bytes)
                uiState.update { it.copy(save = it.save.copy(estimatedSizeLabel = "~$label", isEstimatingSize = false)) }
            } catch (t: Throwable) {
                Log.e(TAG, "Error calculando tamaño estimado", t)
                AppLog.error("export", "Error calculando tamaño estimado", t)
                uiState.update {
                    it.copy(
                        save = it.save.copy(
                            estimatedSizeLabel = app.getString(R.string.vm_not_enough_dpi),
                            isEstimatingSize = false
                        )
                    )
                }
            }
        }
    }

    fun clearActiveBatch() {
        ocrCoordinator.cancelAllBackgroundOcr()
        val defaultName = defaultDocumentName()
        draftCoordinator.clearDraftAsync()
        uiState.update { ScanBatchOps.clearedBatchState(it, defaultName) }
    }

    fun prepareForFreshScan(confirmDiscard: Boolean): Boolean {
        return when (ScanBatchOps.evaluateStartNewScan(uiState.value)) {
            ScanBatchOps.FreshScanDecision.PROCEED_DIRECTLY -> true
            ScanBatchOps.FreshScanDecision.NEEDS_CLEAN_RESET -> {
                if (uiState.value.editingDocumentId != null) {
                    discardEditingSession()
                } else {
                    clearActiveBatch()
                }
                true
            }
            ScanBatchOps.FreshScanDecision.CONFIRM_DISCARD_EDITS -> {
                if (confirmDiscard) {
                    discardEditingSession()
                    true
                } else {
                    false
                }
            }
        }
    }

    fun startCaptureForPdfAppend() {
        clearActiveBatch()
        uiState.update {
            it.copy(
                isPdfAppendMode = true,
                pendingPdfAppendImagePaths = emptyList(),
                library = it.library.copy(pendingDraft = null)
            )
        }
    }

    fun consumePendingPdfAppendImagePaths() {
        uiState.update { it.copy(pendingPdfAppendImagePaths = emptyList()) }
    }

    fun prepareBatchImagesForPdfAppend(onComplete: () -> Unit) {
        val snapshot = uiState.value
        if (snapshot.pages.isEmpty()) {
            uiState.update { it.copy(uiErrorMessage = app.getString(R.string.vm_export_need_page)) }
            return
        }
        uiState.update { it.copy(isProcessingPage = true) }
        scope.launch(Dispatchers.IO) {
            val outDir = File(app.cacheDir, "pdf_append_${System.currentTimeMillis()}").apply { mkdirs() }
            val resultPaths = mutableListOf<String>()
            try {
                snapshot.pages.forEachIndexed { idx, page ->
                    val outFile = File(outDir, "append_${idx + 1}.jpg")
                    var fullOrig: Bitmap? = null
                    var warped: Bitmap? = null
                    var filtered: Bitmap? = null
                    var finalFull: Bitmap? = null
                    try {
                        fullOrig = VisionEngine.decodeFileFullResSafe(page.originalPath, 3200)
                            ?: throw IllegalStateException(app.getString(R.string.vm_err_open_page, idx + 1))
                        warped = VisionEngine.warpPerspective(
                            bitmap = fullOrig,
                            quad = page.quad,
                            rotationDegrees = page.rotationDegrees,
                            flipHorizontal = page.flipHorizontal,
                            deskewAngleDegrees = page.deskewAngleDegrees
                        )
                        BitmapLifecycle.recycleIfNotIn(fullOrig, warped)

                        filtered = withContext(Dispatchers.Default) {
                            VisionEngine.applyFilter(
                                bitmap = warped,
                                preset = page.filterPreset,
                                brightnessOffset = page.brightnessOffset,
                                contrastScale = page.contrastScale,
                                intensity = page.filterIntensity,
                                sharpness = page.sharpness,
                                maxLongSidePx = ScanEnhancer.EXPORT_MAX_SIDE_PX
                            )
                        }
                        BitmapLifecycle.recycleIfNotIn(warped, fullOrig, filtered)

                        finalFull = BitmapOverlayRenderer.applyOverlays(filtered, page.signatureStrokes, page.watermarkText)
                        BitmapLifecycle.recycleIfNotIn(filtered, fullOrig, warped, finalFull)

                        VisionEngine.saveBitmapJpeg(finalFull, outFile, 90)
                        resultPaths.add(outFile.absolutePath)
                    } finally {
                        val activeUiBitmaps = uiState.value.pages.mapNotNull { it.displayBitmap }.toTypedArray()
                        BitmapLifecycle.recycleIfNotIn(fullOrig, *activeUiBitmaps)
                        BitmapLifecycle.recycleIfNotIn(warped, fullOrig, *activeUiBitmaps)
                        BitmapLifecycle.recycleIfNotIn(filtered, fullOrig, warped, *activeUiBitmaps)
                        BitmapLifecycle.recycleIfNotIn(finalFull, fullOrig, warped, filtered, *activeUiBitmaps)
                    }
                }
                ocrCoordinator.cancelAllBackgroundOcr()
                draftCoordinator.clearDraftAsync()
                uiState.update {
                    it.copy(
                        isProcessingPage = false,
                        pages = emptyList(),
                        activePageIndex = 0,
                        isPracticeBatch = false,
                        editingDocumentId = null,
                        hasUnsavedEditChanges = false,
                        isPdfAppendMode = false,
                        pendingPdfAppendImagePaths = resultPaths
                    )
                }
                withContext(Dispatchers.Main) { onComplete() }
            } catch (t: Throwable) {
                Log.e(TAG, "Error preparando imágenes escaneadas para PDF", t)
                AppLog.error("export", "Error preparando imágenes para PDF", t)
                runCatching { outDir.deleteRecursively() }
                uiState.update {
                    it.copy(
                        isProcessingPage = false,
                        uiErrorMessage = AppLog.friendlyMessage(app, t)
                    )
                }
            }
        }
    }

    fun discardEditingSession() {
        clearActiveBatch()
    }

    fun exportBatch(shareAfter: Boolean, onComplete: () -> Unit) {
        val snapshot = uiState.value
        if (snapshot.pages.isEmpty()) {
            uiState.update { it.copy(save = it.save.copy(errorMessage = app.getString(R.string.vm_export_need_page))) }
            return
        }
        val wasLibraryEmpty = snapshot.library.documents.isEmpty()
        uiState.update {
            it.copy(
                save = it.save.copy(
                    isExporting = true,
                    progressMessage = app.getString(R.string.vm_export_preparing),
                    savedMessage = null,
                    errorMessage = null
                )
            )
        }
        scope.launch(Dispatchers.IO) {
            val result = executeBatchExport(snapshot, shareAfter)
            applyExportOutcome(result, snapshot.save.includeOcr, shareAfter, wasLibraryEmpty, onComplete)
        }
    }

    private suspend fun executeBatchExport(
        snapshot: ScanUiState,
        shareAfter: Boolean
    ): Result<Pair<List<ScannedPage>, String>> {
        val docDir = documentRepository.createDocFolder("doc")
        val exportTempFile = File(
            workingCacheDir(),
            "export_batch_${System.currentTimeMillis()}.${snapshot.save.format.extension}"
        )
        var batchOcrSession: OcrBatchSession? = null
        return try {
            val pageInputsForPdf = mutableListOf<PdfPageInput>()
            val pageInputsForDb = mutableListOf<SavedPageFileInput>()
            val updatedPages = mutableListOf<ScannedPage>()

            snapshot.pages.forEachIndexed { idx, page ->
                val prepared = prepareSingleExportPage(
                    idx = idx,
                    totalPages = snapshot.pages.size,
                    page = page,
                    docDir = docDir,
                    includeOcr = snapshot.save.includeOcr
                ) {
                    batchOcrSession ?: OcrEngine.openBatchSession(app).also { batchOcrSession = it }
                }
                pageInputsForPdf.add(prepared.pdfInput)
                pageInputsForDb.add(prepared.dbInput)
                updatedPages.add(prepared.updatedPage)
            }

            runCatching { batchOcrSession?.close() }
            batchOcrSession = null

            uiState.update { it.copy(save = it.save.copy(progressMessage = app.getString(R.string.vm_export_building))) }
            val (exportedByteCount, engineLabel) = DocumentExporter.buildExportFileFromInputs(
                pages = pageInputsForPdf,
                format = snapshot.save.format,
                pageSize = snapshot.save.pageSize,
                includeOcrLayer = snapshot.save.includeOcr,
                outputFile = exportTempFile,
                compression = snapshot.save.compression,
                includeGenericDocStamp = snapshot.settings.genericDocStampEnabled
            )
            val savedPath = deliverExportFile(snapshot, exportTempFile, exportedByteCount, engineLabel, shareAfter)
            val resolvedTitle = snapshot.save.documentName.ifBlank { app.getString(R.string.vm_default_doc_title) }
            val editingDocId = snapshot.editingDocumentId
            if (editingDocId != null) {
                if (!shareAfter) {
                    documentRepository.updateDocumentFromFiles(
                        docId = editingDocId,
                        docDir = docDir,
                        title = resolvedTitle,
                        format = snapshot.save.format,
                        pageSize = snapshot.save.pageSize,
                        exportedPath = savedPath,
                        pages = pageInputsForDb,
                        exportedSourceFile = exportTempFile
                    )
                } else {
                    runCatching { docDir.deleteRecursively() }
                }
            } else {
                documentRepository.saveScannedDocumentFromFiles(
                    docDir = docDir,
                    title = resolvedTitle,
                    format = snapshot.save.format,
                    pageSize = snapshot.save.pageSize,
                    exportedPath = savedPath,
                    pages = pageInputsForDb,
                    exportedSourceFile = exportTempFile
                )
            }
            Result.success(updatedPages to "$savedPath ($engineLabel)")
        } catch (t: Throwable) {
            Log.e(TAG, "Error exportando documento", t)
            AppLog.error("export", "Error exportando documento", t)
            runCatching { docDir.deleteRecursively() }
            Result.failure(t)
        } finally {
            runCatching { batchOcrSession?.close() }
            runCatching { exportTempFile.delete() }
        }
    }

    private suspend fun prepareSingleExportPage(
        idx: Int,
        totalPages: Int,
        page: ScannedPage,
        docDir: File,
        includeOcr: Boolean,
        sessionProvider: () -> OcrBatchSession
    ): PreparedExportPage {
        val pageStartNs = System.nanoTime()
        var fullOrig: Bitmap? = null
        var warped: Bitmap? = null
        var filtered: Bitmap? = null
        var finalFull: Bitmap? = null
        val savedPageFile = File(docDir, "page_${idx + 1}.jpg")
        val fullW: Int
        val fullH: Int
        val ocr: OcrPageResult?
        try {
            fullOrig = VisionEngine.decodeFileFullResSafe(page.originalPath, 4096)
                ?: throw IllegalStateException(app.getString(R.string.vm_err_open_page, idx + 1))
            warped = VisionEngine.warpPerspective(
                bitmap = fullOrig,
                quad = page.quad,
                rotationDegrees = page.rotationDegrees,
                flipHorizontal = page.flipHorizontal,
                deskewAngleDegrees = page.deskewAngleDegrees
            )
            BitmapLifecycle.recycleIfNotIn(fullOrig, warped)

            filtered = withContext(Dispatchers.Default) {
                VisionEngine.applyFilter(
                    bitmap = warped,
                    preset = page.filterPreset,
                    brightnessOffset = page.brightnessOffset,
                    contrastScale = page.contrastScale,
                    intensity = page.filterIntensity,
                    sharpness = page.sharpness,
                    maxLongSidePx = ScanEnhancer.EXPORT_MAX_SIDE_PX
                )
            }
            BitmapLifecycle.recycleIfNotIn(warped, fullOrig, filtered)

            finalFull = BitmapOverlayRenderer.applyOverlays(filtered, page.signatureStrokes, page.watermarkText)
            BitmapLifecycle.recycleIfNotIn(filtered, fullOrig, warped, finalFull)

            VisionEngine.saveBitmapJpeg(finalFull, savedPageFile, 92)
            fullW = finalFull.width
            fullH = finalFull.height

            ocr = if (includeOcr) {
                uiState.update {
                    it.copy(save = it.save.copy(progressMessage = app.getString(R.string.vm_export_ocr_progress, idx + 1, totalPages)))
                }
                ocrCoordinator.awaitOrRecognize(page, idx, finalFull, fullW, fullH, sessionProvider)
            } else {
                page.ocrResult
            }
        } finally {
            val activeUiBitmaps = uiState.value.pages.mapNotNull { it.displayBitmap }.toTypedArray()
            BitmapLifecycle.recycleIfNotIn(fullOrig, *activeUiBitmaps)
            BitmapLifecycle.recycleIfNotIn(warped, fullOrig, *activeUiBitmaps)
            BitmapLifecycle.recycleIfNotIn(filtered, fullOrig, warped, *activeUiBitmaps)
            BitmapLifecycle.recycleIfNotIn(finalFull, fullOrig, warped, filtered, *activeUiBitmaps)
        }

        val elapsedMs = (System.nanoTime() - pageStartNs) / 1_000_000L
        Log.d(TAG, "Export pagina ${idx + 1}/$totalPages preparada en ${elapsedMs}ms (${fullW}x${fullH})")
        return PreparedExportPage(
            pdfInput = PdfPageInput(
                imageFile = savedPageFile,
                words = ocr?.words.orEmpty(),
                bitmapWidth = fullW,
                bitmapHeight = fullH
            ),
            dbInput = SavedPageFileInput(savedPageFile, ocr?.fullText.orEmpty()),
            updatedPage = page.copy(ocrResult = ocr)
        )
    }

    private suspend fun deliverExportFile(
        snapshot: ScanUiState,
        exportTempFile: File,
        exportedByteCount: Long,
        engineLabel: String,
        shareAfter: Boolean
    ): String {
        return if (shareAfter) {
            val shareUri = DocumentExporter.prepareShareFileFromFile(
                context = app,
                baseName = snapshot.save.documentName,
                format = snapshot.save.format,
                sourceFile = exportTempFile
            )
            withContext(Dispatchers.Main) {
                DocumentExporter.launchShareChooser(
                    context = app,
                    uris = listOf(shareUri),
                    mimeType = snapshot.save.format.mimeType,
                    title = app.getString(R.string.vm_share_doc_chooser)
                )
            }
            app.getString(R.string.vm_export_shared, (exportedByteCount / 1024L).toInt())
        } else {
            DocumentExporter.saveToDeviceFromFile(
                context = app,
                baseName = snapshot.save.documentName,
                format = snapshot.save.format,
                sourceFile = exportTempFile,
                engineSummary = engineLabel
            ).displayPath
        }
    }

    private suspend fun applyExportOutcome(
        result: Result<Pair<List<ScannedPage>, String>>,
        includeOcr: Boolean,
        shareAfter: Boolean,
        wasLibraryEmpty: Boolean,
        onComplete: () -> Unit
    ) {
        result.fold(
            onSuccess = { (updatedPages, msg) ->
                val ocrNotice = updatedPages.firstOrNull()?.ocrResult?.engineMessage?.takeIf { includeOcr }
                uiState.update {
                    it.copy(
                        pages = updatedPages,
                        save = it.save.copy(
                            isExporting = false,
                            progressMessage = "",
                            savedMessage = if (ocrNotice != null) "$msg\n$ocrNotice" else msg
                        ),
                        library = it.library.copy(
                            showFirstSaveCelebration = if (!shareAfter && wasLibraryEmpty) true else it.library.showFirstSaveCelebration
                        )
                    )
                }
                if (!shareAfter) {
                    withContext(Dispatchers.Main) { onComplete() }
                }
            },
            onFailure = { err ->
                uiState.update {
                    it.copy(
                        save = it.save.copy(
                            isExporting = false,
                            progressMessage = "",
                            errorMessage = err.localizedMessage ?: app.getString(R.string.vm_export_failed)
                        )
                    )
                }
            }
        )
    }

    private data class PreparedExportPage(
        val pdfInput: PdfPageInput,
        val dbInput: SavedPageFileInput,
        val updatedPage: ScannedPage
    )

    companion object {
        private const val TAG = "GenericDocVM"
    }
}
