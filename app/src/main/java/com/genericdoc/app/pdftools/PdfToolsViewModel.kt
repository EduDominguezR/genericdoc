package com.genericdoc.app.pdftools

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.genericdoc.app.R
import com.genericdoc.app.data.local.AppDatabase
import com.genericdoc.app.data.local.DocumentListItem
import com.genericdoc.app.data.local.DocumentRepository
import com.genericdoc.app.export.DocumentExporter
import com.genericdoc.app.export.ExportSizeEstimator
import com.genericdoc.app.vision.PdfCompression
import com.genericdoc.app.vision.SignatureStroke
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

class PdfToolsViewModel(application: Application) : AndroidViewModel(application) {
    private val documentRepository = DocumentRepository(
        context = application,
        dao = AppDatabase.getInstance(application).documentDao()
    )

    private val _uiState = MutableStateFlow(PdfToolsUiState())
    val uiState: StateFlow<PdfToolsUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null

    fun selectTool(tool: PdfToolType?, openedDirectly: Boolean = false) {
        _uiState.update { it.withSelectedTool(tool, openedDirectly) }
    }

    fun clearResultAndError() {
        _uiState.update { it.copy(errorMessage = null, result = null, progressMessage = "") }
    }

    fun loadExternalPdfUri(uri: Uri) {
        loadSingleUri(uri)
    }

    fun loadSingleUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isLoadingInput = true, errorMessage = null, result = null) }
            try {
                val context = getApplication<Application>()
                val name = resolveDisplayName(context, uri)
                val info = PdfToolsEngine.inspectPdfFromUri(context, uri, name)
                val allIndices = (0 until info.pageCount).toList()
                _uiState.update {
                    it.copy(
                        isLoadingInput = false,
                        primaryPdf = info,
                        selectedPages = setOf(0),
                        pageRangeInput = if (info.pageCount > 1) "1-${info.pageCount}" else "1",
                        reorderedIndices = allIndices,
                        signaturePageIndex = 0
                    )
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Error abriendo PDF", t)
                val detail = t.localizedMessage ?: t.javaClass.simpleName
                _uiState.update {
                    it.copy(
                        isLoadingInput = false,
                        errorMessage = getApplication<Application>().getString(R.string.vm_error_open_pdf, detail)
                    )
                }
            }
        }
    }

    fun loadLibraryDocument(doc: DocumentListItem) {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isLoadingInput = true, errorMessage = null, result = null) }
            val context = getApplication<Application>()
            try {
                val tmpDir = File(context.cacheDir, "pdftools_inputs").apply { mkdirs() }
                val safe = DocumentExporter.sanitizeFileName(doc.title, fallback = "doc")
                val file = File(tmpDir, "${safe}_${doc.id}.pdf")
                documentRepository.buildPdfFileForDocumentId(doc.id, file)
                    ?: throw IllegalStateException(context.getString(R.string.vm_err_no_valid_pages))
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val info = PdfToolsEngine.inspectPdfFromUri(context, uri, "${doc.title}.pdf")
                if (_uiState.value.selectedTool == PdfToolType.MERGE_PDFS) {
                    _uiState.update { state ->
                        state.copy(
                            isLoadingInput = false,
                            mergePdfs = state.mergePdfs + info
                        )
                    }
                } else {
                    _uiState.update { state ->
                        state.copy(
                            isLoadingInput = false,
                            primaryPdf = info,
                            selectedPages = setOf(0),
                            pageRangeInput = if (info.pageCount > 1) "1-${info.pageCount}" else "1",
                            reorderedIndices = (0 until info.pageCount).toList(),
                            signaturePageIndex = 0
                        )
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Error cargando documento de biblioteca", t)
                val detail = t.localizedMessage ?: t.javaClass.simpleName
                _uiState.update {
                    it.copy(
                        isLoadingInput = false,
                        errorMessage = context.getString(R.string.vm_error_load_doc, detail)
                    )
                }
            }
        }
    }

    fun addMergeUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isLoadingInput = true, errorMessage = null, result = null) }
            try {
                val context = getApplication<Application>()
                val loaded = uris.map { uri ->
                    val name = resolveDisplayName(context, uri)
                    PdfToolsEngine.inspectPdfFromUri(context, uri, name)
                }
                _uiState.update {
                    it.copy(isLoadingInput = false, mergePdfs = it.mergePdfs + loaded)
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Error cargando múltiples PDF", t)
                val detail = t.localizedMessage ?: t.javaClass.simpleName
                _uiState.update {
                    it.copy(
                        isLoadingInput = false,
                        errorMessage = getApplication<Application>().getString(R.string.vm_error_load_multi_pdf, detail)
                    )
                }
            }
        }
    }

    fun moveMergeFile(index: Int, delta: Int) {
        _uiState.update { state ->
            val target = index + delta
            if (index !in state.mergePdfs.indices || target !in state.mergePdfs.indices) return@update state
            val list = state.mergePdfs.toMutableList()
            val item = list.removeAt(index)
            list.add(target, item)
            state.copy(mergePdfs = list)
        }
    }

    fun removeMergeFile(index: Int) {
        _uiState.update { state ->
            if (index !in state.mergePdfs.indices) return@update state
            val list = state.mergePdfs.toMutableList()
            list.removeAt(index)
            state.copy(mergePdfs = list)
        }
    }

    fun setImageFormat(format: ToolImageFormat) {
        _uiState.update { it.copy(imageFormat = format) }
    }

    fun setImageDpi(dpi: ToolImageDpi) {
        _uiState.update { it.copy(imageDpi = dpi) }
    }

    fun togglePageSelection(pageIndex: Int) {
        _uiState.update { state ->
            val next = state.selectedPages.toMutableSet()
            if (next.contains(pageIndex)) next.remove(pageIndex) else next.add(pageIndex)
            state.copy(selectedPages = next)
        }
    }

    fun updatePageRangeInput(input: String) {
        val total = _uiState.value.primaryPdf?.pageCount ?: 0
        val parsed = PdfToolsPure.parsePageRanges(input, total)
        _uiState.update {
            it.copy(
                pageRangeInput = input,
                selectedPages = if (parsed.isNotEmpty()) parsed.toSet() else it.selectedPages
            )
        }
    }

    fun movePageInOrder(position: Int, delta: Int) {
        _uiState.update { state ->
            val next = PdfToolsPure.swapOrder(state.reorderedIndices, position, position + delta)
            state.copy(reorderedIndices = next)
        }
    }

    fun setCompression(compression: PdfCompression) {
        _uiState.update { it.copy(compression = compression) }
    }

    fun setPassword(password: String) {
        _uiState.update { it.copy(password = password) }
    }

    fun setPasswordConfirm(confirm: String) {
        _uiState.update { it.copy(passwordConfirm = confirm) }
    }

    fun setSignatureStrokes(strokes: List<SignatureStroke>) {
        _uiState.update { it.copy(signatureStrokes = strokes) }
    }

    fun setSignaturePage(pageIdx: Int) {
        _uiState.update { it.copy(signaturePageIndex = pageIdx) }
    }

    fun setSignaturePlacement(centerX: Float, centerY: Float, widthFrac: Float) {
        _uiState.update {
            it.copy(
                signatureCenterX = centerX.coerceIn(0.12f, 0.88f),
                signatureCenterY = centerY.coerceIn(0.12f, 0.88f),
                signatureWidthFraction = widthFrac.coerceIn(0.15f, 0.65f)
            )
        }
    }

    fun setWatermarkText(text: String) {
        _uiState.update { it.copy(watermarkText = text) }
    }

    fun setWatermarkUseSignature(useSig: Boolean) {
        _uiState.update { it.copy(watermarkUseSignature = useSig) }
    }

    fun setWatermarkPosition(pos: WatermarkPosition) {
        _uiState.update { it.copy(watermarkPosition = pos) }
    }

    fun setWatermarkOpacity(opacity: Float) {
        _uiState.update { it.copy(watermarkOpacity = opacity.coerceIn(0.10f, 0.85f)) }
    }

    fun setWatermarkAllPages(allPages: Boolean) {
        _uiState.update { it.copy(watermarkAllPages = allPages) }
    }

    fun cancelProcessing() {
        activeJob?.cancel()
        activeJob = null
        _uiState.update {
            it.copy(
                isProcessing = false,
                progressMessage = "",
                errorMessage = getApplication<Application>().getString(R.string.vm_op_cancelled)
            )
        }
    }

    fun executeSelectedTool() {
        val snapshot = _uiState.value
        val tool = snapshot.selectedTool ?: return
        val context = getApplication<Application>()

        activeJob?.cancel()
        activeJob = viewModelScope.launch(Dispatchers.IO) {
            _uiState.update {
                it.copy(
                    isProcessing = true,
                    progressMessage = context.getString(R.string.vm_op_starting),
                    errorMessage = null,
                    result = null
                )
            }
            val onProgress: (String) -> Unit = { msg ->
                _uiState.update { it.copy(progressMessage = msg) }
            }

            try {
                val summary = dispatchToolExecution(tool, snapshot, context, onProgress)
                _uiState.update {
                    it.copy(isProcessing = false, progressMessage = "", result = summary)
                }
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        progressMessage = "",
                        errorMessage = context.getString(R.string.vm_op_cancelled)
                    )
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Error ejecutando herramienta $tool", t)
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        progressMessage = "",
                        errorMessage = t.localizedMessage ?: context.getString(R.string.vm_err_generic_op, t.javaClass.simpleName)
                    )
                }
            }
        }
    }

    private suspend fun dispatchToolExecution(
        tool: PdfToolType,
        snapshot: PdfToolsUiState,
        context: Context,
        onProgress: (String) -> Unit
    ): PdfToolExecutionSummary = when (tool) {
        PdfToolType.MERGE_PDFS -> runMergeTool(snapshot, context, onProgress)
        PdfToolType.PDF_TO_IMAGES -> runPdfToImagesTool(snapshot, context, onProgress)
        PdfToolType.PDF_TO_LONG_IMAGE -> runPdfToLongImageTool(snapshot, context, onProgress)
        PdfToolType.EXTRACT_PAGES -> runExtractPagesTool(snapshot, context, onProgress)
        PdfToolType.REORDER_PAGES -> runReorderPagesTool(snapshot, context, onProgress)
        PdfToolType.COMPRESS_PDF -> runCompressPdfTool(snapshot, context, onProgress)
        PdfToolType.PROTECT_PASSWORD -> runProtectPasswordTool(snapshot, context, onProgress)
        PdfToolType.SIGN_PDF -> runSignPdfTool(snapshot, context, onProgress)
        PdfToolType.WATERMARK_PDF -> runWatermarkPdfTool(snapshot, context, onProgress)
        PdfToolType.TO_WORD_DOCX,
        PdfToolType.TO_PPTX,
        PdfToolType.TO_EXCEL_XLSX -> runOfficeExportTool(tool, snapshot, context, onProgress)
    }

    private suspend fun runMergeTool(
        snapshot: PdfToolsUiState,
        context: Context,
        onProgress: (String) -> Unit
    ): PdfToolExecutionSummary {
        require(snapshot.mergePdfs.size >= 2) { context.getString(R.string.vm_err_merge_two) }
        onProgress(context.getString(R.string.vm_prog_merging, snapshot.mergePdfs.size))
        val tempInputs = mutableListOf<File>()
        try {
            snapshot.mergePdfs.forEach { info ->
                tempInputs.add(PdfToolsEngine.copyUriToTempFile(context, info.uri))
            }
            val name = "GenericDoc_Unido_${System.currentTimeMillis() % 10000}.pdf"
            val outFile = createExportTargetFile(context, name)
            PdfToolsPure.mergePdfFiles(tempInputs, outFile)
            val saved = registerAndPersistExportFile(context, outFile, name, "application/pdf")
            documentRepository.saveToolResultToLibrary(
                title = name.removeSuffix(".pdf"),
                formatLabel = "PDF",
                exportedPath = saved.displayPath,
                thumbnailBitmap = snapshot.mergePdfs.firstOrNull()?.thumbnails?.firstOrNull(),
                sourceFile = outFile
            )
            return PdfToolExecutionSummary(
                tool = PdfToolType.MERGE_PDFS,
                outputs = listOf(saved),
                message = context.getString(R.string.vm_done_merged, ExportSizeEstimator.formatBytesReadable(saved.sizeBytes)),
                savedToLibrary = true
            )
        } finally {
            tempInputs.forEach { runCatching { it.delete() } }
        }
    }

    private suspend fun runPdfToImagesTool(
        snapshot: PdfToolsUiState,
        context: Context,
        onProgress: (String) -> Unit
    ): PdfToolExecutionSummary {
        val src = requireNotNull(snapshot.primaryPdf) { context.getString(R.string.vm_err_pick_pdf) }
        val tmpInput = PdfToolsEngine.copyUriToTempFile(context, src.uri)
        try {
            val exportDir = DocumentExporter.exportsCacheDir(context)
            val generated = PdfToolsEngine.pdfToImagesFromFile(
                srcFile = tmpInput,
                outputDir = exportDir,
                baseName = baseName(src.displayName),
                format = snapshot.imageFormat,
                dpi = snapshot.imageDpi,
                onProgress = onProgress
            )
            val saved = generated.map { (fileName, mimeType, file) ->
                registerAndPersistExportFile(context, file, fileName, mimeType)
            }
            return PdfToolExecutionSummary(
                tool = PdfToolType.PDF_TO_IMAGES,
                outputs = saved,
                message = context.getString(R.string.vm_done_images, saved.size, context.getString(snapshot.imageFormat.labelRes))
            )
        } finally {
            runCatching { tmpInput.delete() }
        }
    }

    private suspend fun runPdfToLongImageTool(
        snapshot: PdfToolsUiState,
        context: Context,
        onProgress: (String) -> Unit
    ): PdfToolExecutionSummary {
        val src = requireNotNull(snapshot.primaryPdf) { context.getString(R.string.vm_err_pick_pdf) }
        val tmpInput = PdfToolsEngine.copyUriToTempFile(context, src.uri)
        try {
            val exportDir = DocumentExporter.exportsCacheDir(context)
            val generated = PdfToolsEngine.pdfToLongImagesFromFile(
                srcFile = tmpInput,
                outputDir = exportDir,
                baseName = baseName(src.displayName),
                format = snapshot.imageFormat,
                onProgress = onProgress
            )
            val saved = generated.map { (fileName, mimeType, file) ->
                registerAndPersistExportFile(context, file, fileName, mimeType)
            }
            return PdfToolExecutionSummary(
                tool = PdfToolType.PDF_TO_LONG_IMAGE,
                outputs = saved,
                message = context.getString(R.string.vm_done_long_image, saved.size)
            )
        } finally {
            runCatching { tmpInput.delete() }
        }
    }

    private suspend fun runExtractPagesTool(
        snapshot: PdfToolsUiState,
        context: Context,
        onProgress: (String) -> Unit
    ): PdfToolExecutionSummary {
        val src = requireNotNull(snapshot.primaryPdf) { context.getString(R.string.vm_err_pick_pdf) }
        val indices = if (snapshot.pageRangeInput.isNotBlank()) {
            PdfToolsPure.parsePageRanges(snapshot.pageRangeInput, src.pageCount).ifEmpty { snapshot.selectedPages.sorted() }
        } else {
            snapshot.selectedPages.sorted()
        }
        require(indices.isNotEmpty()) { context.getString(R.string.vm_err_pick_page) }
        onProgress(context.getString(R.string.vm_prog_extracting, indices.size))
        return withTempPdfInput(context, src.uri) { tmpInput ->
            val name = "${baseName(src.displayName)}_extract.pdf"
            val outFile = createExportTargetFile(context, name)
            PdfToolsPure.extractPagesFile(tmpInput, indices, outFile)
            val saved = registerAndPersistExportFile(context, outFile, name, "application/pdf")
            documentRepository.saveToolResultToLibrary(
                title = name.removeSuffix(".pdf"),
                formatLabel = "PDF",
                exportedPath = saved.displayPath,
                thumbnailBitmap = indices.firstOrNull()?.let { src.thumbnails.getOrNull(it) },
                sourceFile = outFile,
                pageCountOverride = indices.size
            )
            PdfToolExecutionSummary(
                tool = PdfToolType.EXTRACT_PAGES,
                outputs = listOf(saved),
                message = context.getString(R.string.vm_done_extracted, indices.size),
                savedToLibrary = true
            )
        }
    }

    private suspend fun runReorderPagesTool(
        snapshot: PdfToolsUiState,
        context: Context,
        onProgress: (String) -> Unit
    ): PdfToolExecutionSummary {
        val src = requireNotNull(snapshot.primaryPdf) { context.getString(R.string.vm_err_pick_pdf) }
        val order = snapshot.reorderedIndices.ifEmpty { (0 until src.pageCount).toList() }
        onProgress(context.getString(R.string.vm_prog_reordering, order.size))
        return withTempPdfInput(context, src.uri) { tmpInput ->
            val name = "${baseName(src.displayName)}_reordenado.pdf"
            val outFile = createExportTargetFile(context, name)
            PdfToolsPure.reorderPagesFile(tmpInput, order, outFile)
            val saved = registerAndPersistExportFile(context, outFile, name, "application/pdf")
            documentRepository.saveToolResultToLibrary(
                title = name.removeSuffix(".pdf"),
                formatLabel = "PDF",
                exportedPath = saved.displayPath,
                thumbnailBitmap = order.firstOrNull()?.let { src.thumbnails.getOrNull(it) },
                sourceFile = outFile,
                pageCountOverride = order.size
            )
            PdfToolExecutionSummary(
                tool = PdfToolType.REORDER_PAGES,
                outputs = listOf(saved),
                message = context.getString(R.string.vm_done_reordered),
                savedToLibrary = true
            )
        }
    }

    private suspend fun runCompressPdfTool(
        snapshot: PdfToolsUiState,
        context: Context,
        onProgress: (String) -> Unit
    ): PdfToolExecutionSummary {
        val src = requireNotNull(snapshot.primaryPdf) { context.getString(R.string.vm_err_pick_pdf) }
        return withTempPdfInput(context, src.uri) { tmpInput ->
            val beforeBytes = tmpInput.length()
            val name = "${baseName(src.displayName)}_comprimido.pdf"
            val outFile = createExportTargetFile(context, name)
            PdfToolsEngine.compressPdfFromFile(tmpInput, outFile, snapshot.compression, onProgress)
            val saved = registerAndPersistExportFile(context, outFile, name, "application/pdf")
            documentRepository.saveToolResultToLibrary(
                title = name.removeSuffix(".pdf"),
                formatLabel = "PDF",
                exportedPath = saved.displayPath,
                thumbnailBitmap = src.thumbnails.firstOrNull(),
                sourceFile = outFile,
                pageCountOverride = src.pageCount
            )
            val beforeLabel = ExportSizeEstimator.formatBytesReadable(beforeBytes)
            val afterLabel = ExportSizeEstimator.formatBytesReadable(saved.sizeBytes)
            PdfToolExecutionSummary(
                tool = PdfToolType.COMPRESS_PDF,
                outputs = listOf(saved),
                message = context.getString(R.string.vm_done_compressed, beforeLabel, afterLabel),
                beforeSizeBytes = beforeBytes,
                afterSizeBytes = saved.sizeBytes,
                savedToLibrary = true
            )
        }
    }

    private suspend fun runProtectPasswordTool(
        snapshot: PdfToolsUiState,
        context: Context,
        onProgress: (String) -> Unit
    ): PdfToolExecutionSummary {
        val src = requireNotNull(snapshot.primaryPdf) { context.getString(R.string.vm_err_pick_pdf) }
        require(snapshot.password.isNotBlank()) { context.getString(R.string.vm_err_password_blank) }
        require(snapshot.password == snapshot.passwordConfirm) { context.getString(R.string.vm_err_password_mismatch) }
        onProgress(context.getString(R.string.vm_prog_encrypting))
        return withTempPdfInput(context, src.uri) { tmpInput ->
            val name = "${baseName(src.displayName)}_protegido.pdf"
            val outFile = createExportTargetFile(context, name)
            PdfToolsPure.protectPdfFile(tmpInput, snapshot.password, outFile)
            val saved = registerAndPersistExportFile(context, outFile, name, "application/pdf")
            documentRepository.saveToolResultToLibrary(
                title = name.removeSuffix(".pdf"),
                formatLabel = "PDF (AES)",
                exportedPath = saved.displayPath,
                thumbnailBitmap = src.thumbnails.firstOrNull(),
                sourceFile = outFile,
                pageCountOverride = src.pageCount
            )
            PdfToolExecutionSummary(
                tool = PdfToolType.PROTECT_PASSWORD,
                outputs = listOf(saved),
                message = context.getString(R.string.vm_done_protected),
                savedToLibrary = true
            )
        }
    }

    private suspend fun runSignPdfTool(
        snapshot: PdfToolsUiState,
        context: Context,
        onProgress: (String) -> Unit
    ): PdfToolExecutionSummary {
        val src = requireNotNull(snapshot.primaryPdf) { context.getString(R.string.vm_err_pick_pdf) }
        require(snapshot.signatureStrokes.isNotEmpty()) { context.getString(R.string.vm_err_draw_signature) }
        onProgress(context.getString(R.string.vm_prog_signing, snapshot.signaturePageIndex + 1))
        return withTempPdfInput(context, src.uri) { tmpInput ->
            val name = "${baseName(src.displayName)}_firmado.pdf"
            val outFile = createExportTargetFile(context, name)
            PdfToolsPure.signPdfFile(
                srcFile = tmpInput,
                outFile = outFile,
                targetPageZeroBased = snapshot.signaturePageIndex,
                strokes = snapshot.signatureStrokes,
                centerXNorm = snapshot.signatureCenterX,
                centerYNorm = snapshot.signatureCenterY,
                widthFraction = snapshot.signatureWidthFraction
            )
            val saved = registerAndPersistExportFile(context, outFile, name, "application/pdf")
            documentRepository.saveToolResultToLibrary(
                title = name.removeSuffix(".pdf"),
                formatLabel = "PDF",
                exportedPath = saved.displayPath,
                thumbnailBitmap = src.thumbnails.firstOrNull(),
                sourceFile = outFile,
                pageCountOverride = src.pageCount
            )
            PdfToolExecutionSummary(
                tool = PdfToolType.SIGN_PDF,
                outputs = listOf(saved),
                message = context.getString(R.string.vm_done_signed),
                savedToLibrary = true
            )
        }
    }

    private suspend fun runWatermarkPdfTool(
        snapshot: PdfToolsUiState,
        context: Context,
        onProgress: (String) -> Unit
    ): PdfToolExecutionSummary {
        val src = requireNotNull(snapshot.primaryPdf) { context.getString(R.string.vm_err_pick_pdf) }
        onProgress(context.getString(R.string.vm_prog_watermark))
        val pages = if (snapshot.watermarkAllPages) (0 until src.pageCount).toList() else snapshot.selectedPages.sorted().ifEmpty { listOf(0) }
        return withTempPdfInput(context, src.uri) { tmpInput ->
            val name = "${baseName(src.displayName)}_marca.pdf"
            val outFile = createExportTargetFile(context, name)
            PdfToolsPure.addWatermarkFile(
                srcFile = tmpInput,
                outFile = outFile,
                text = snapshot.watermarkText,
                strokes = snapshot.signatureStrokes,
                useSignature = snapshot.watermarkUseSignature,
                position = snapshot.watermarkPosition,
                opacity = snapshot.watermarkOpacity,
                targetPagesZeroBased = pages
            )
            val saved = registerAndPersistExportFile(context, outFile, name, "application/pdf")
            documentRepository.saveToolResultToLibrary(
                title = name.removeSuffix(".pdf"),
                formatLabel = "PDF",
                exportedPath = saved.displayPath,
                thumbnailBitmap = src.thumbnails.firstOrNull(),
                sourceFile = outFile,
                pageCountOverride = src.pageCount
            )
            PdfToolExecutionSummary(
                tool = PdfToolType.WATERMARK_PDF,
                outputs = listOf(saved),
                message = context.getString(R.string.vm_done_watermark, pages.size),
                savedToLibrary = true
            )
        }
    }

    private suspend fun runOfficeExportTool(
        tool: PdfToolType,
        snapshot: PdfToolsUiState,
        context: Context,
        onProgress: (String) -> Unit
    ): PdfToolExecutionSummary {
        val src = requireNotNull(snapshot.primaryPdf) { context.getString(R.string.vm_err_pick_pdf) }
        val base = baseName(src.displayName)
        return withTempPdfInput(context, src.uri) { tmpInput ->
            when (tool) {
                PdfToolType.TO_WORD_DOCX -> {
                    val bytes = PdfToolsEngine.convertPdfToWordFromFile(context, tmpInput, onProgress)
                    val saved = persistOutputBytes(context, "$base.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", bytes)
                    PdfToolExecutionSummary(tool, listOf(saved), context.getString(R.string.vm_done_docx, ExportSizeEstimator.formatBytesReadable(saved.sizeBytes)), isBasicOfficeNotice = true)
                }
                PdfToolType.TO_PPTX -> {
                    val bytes = PdfToolsEngine.convertPdfToPptxFromFile(tmpInput, onProgress)
                    val saved = persistOutputBytes(context, "$base.pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation", bytes)
                    PdfToolExecutionSummary(tool, listOf(saved), context.getString(R.string.vm_done_pptx, src.pageCount), isBasicOfficeNotice = true)
                }
                PdfToolType.TO_EXCEL_XLSX -> {
                    val bytes = PdfToolsEngine.convertPdfToExcelFromFile(context, tmpInput, onProgress)
                    val saved = persistOutputBytes(context, "$base.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", bytes)
                    PdfToolExecutionSummary(tool, listOf(saved), context.getString(R.string.vm_done_xlsx, ExportSizeEstimator.formatBytesReadable(saved.sizeBytes)), isBasicOfficeNotice = true)
                }
                else -> error("Unsupported office tool: $tool")
            }
        }
    }

    private inline fun <T> withTempPdfInput(
        context: Context,
        uri: Uri,
        block: (File) -> T
    ): T {
        val tmpInput = PdfToolsEngine.copyUriToTempFile(context, uri)
        return try {
            block(tmpInput)
        } finally {
            runCatching { tmpInput.delete() }
        }
    }

    private fun createExportTargetFile(context: Context, fileName: String): File {
        return File(DocumentExporter.exportsCacheDir(context), fileName)
    }

    fun shareOutputs(outputs: List<GeneratedOutputFile>) {
        if (outputs.isEmpty()) return
        val context = getApplication<Application>()
        val uris = outputs.mapNotNull { it.shareUri }
        if (uris.isEmpty()) return
        val mime = if (uris.size == 1) outputs.first().mimeType else "*/*"
        DocumentExporter.launchShareChooser(
            context = context,
            uris = uris,
            mimeType = mime,
            title = context.getString(R.string.vm_share_file_chooser)
        )
    }

    private fun persistOutputBytes(
        context: Context,
        fileName: String,
        mimeType: String,
        bytes: ByteArray
    ): GeneratedOutputFile {
        val cacheFile = createExportTargetFile(context, fileName).apply { writeBytes(bytes) }
        return registerAndPersistExportFile(context, cacheFile, fileName, mimeType)
    }

    private fun registerAndPersistExportFile(
        context: Context,
        cacheFile: File,
        fileName: String,
        mimeType: String
    ): GeneratedOutputFile {
        val shareUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            cacheFile
        )

        var displayPath = cacheFile.absolutePath
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val isImage = mimeType.startsWith("image/")
            val collection = if (isImage) {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Downloads.EXTERNAL_CONTENT_URI
            }
            val relPath = if (isImage) {
                Environment.DIRECTORY_PICTURES + "/GenericDoc"
            } else {
                Environment.DIRECTORY_DOWNLOADS + "/GenericDoc"
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val inserted = resolver.insert(collection, values)
            if (inserted != null) {
                resolver.openOutputStream(inserted)?.use { out ->
                    cacheFile.inputStream().use { input -> input.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(inserted, values, null, null)
                displayPath = "$relPath/$fileName"
            }
        }
        return GeneratedOutputFile(
            fileName = fileName,
            mimeType = mimeType,
            displayPath = displayPath,
            shareUri = shareUri,
            sizeBytes = cacheFile.length()
        )
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return c.getString(idx) ?: "documento.pdf"
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "documento.pdf"
    }

    private fun baseName(displayName: String): String {
        return DocumentExporter.sanitizeFileName(displayName.substringBeforeLast('.'), fallback = "GenericDoc")
    }

    companion object {
        private const val TAG = "GenericDocPdfTools"
    }
}
