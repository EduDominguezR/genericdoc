package com.genericdoc.app.pdftools

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.genericdoc.app.R
import com.genericdoc.app.data.local.AppDatabase
import com.genericdoc.app.data.local.DocumentListItem
import com.genericdoc.app.data.local.DocumentRepository
import com.genericdoc.app.export.DocumentExporter
import com.genericdoc.app.logging.AppLog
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
        if (tool == null || openedDirectly) {
            cleanupUnusedInputCache()
        }
    }

    fun onExitPdfTools() {
        val context = getApplication<Application>()
        _uiState.update { state ->
            state.copy(
                primaryPdf = state.primaryPdf?.takeUnless { isInputCacheUri(it.uri) },
                mergePdfs = state.mergePdfs.filterNot { isInputCacheUri(it.uri) }
            )
        }
        cleanupInputCache(context.cacheDir)
    }

    override fun onCleared() {
        cleanupInputCache(getApplication<Application>().cacheDir)
        super.onCleared()
    }

    private fun cleanupUnusedInputCache() {
        val state = _uiState.value
        val activeNames = buildSet {
            state.primaryPdf?.uri?.lastPathSegment?.let(::add)
            state.mergePdfs.forEach { info ->
                info.uri.lastPathSegment?.let(::add)
            }
        }
        cleanupInputCache(getApplication<Application>().cacheDir, keepFileNames = activeNames)
    }

    private fun isInputCacheUri(uri: Uri): Boolean =
        uri.path?.contains("/$PDFTOOLS_INPUTS_SUBDIR/") == true

    fun clearResultAndError() {
        _uiState.update { it.copy(errorMessage = null, errorDetails = null, result = null, progressMessage = "") }
    }

    fun loadExternalPdfUri(uri: Uri) {
        loadSingleUri(uri)
    }

    fun loadSingleUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isLoadingInput = true, errorMessage = null, errorDetails = null, result = null) }
            try {
                val context = getApplication<Application>()
                val name = PdfToolsRunner.resolveDisplayName(context, uri)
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
                AppLog.error("pdf_tools", "Error abriendo PDF externo", t)
                val context = getApplication<Application>()
                _uiState.update {
                    it.copy(
                        isLoadingInput = false,
                        errorMessage = AppLog.friendlyMessage(context, t),
                        errorDetails = AppLog.formatTechnicalDetail(t)
                    )
                }
            }
        }
    }

    fun loadLibraryDocument(doc: DocumentListItem) {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isLoadingInput = true, errorMessage = null, errorDetails = null, result = null) }
            val context = getApplication<Application>()
            var tempFile: File? = null
            try {
                val tmpDir = inputsCacheDir(context.cacheDir).apply { mkdirs() }
                val safe = DocumentExporter.sanitizeFileName(doc.title, fallback = "doc")
                val file = File(tmpDir, "${safe}_${doc.id}.pdf")
                tempFile = file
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
                runCatching { tempFile?.delete() }
                Log.e(TAG, "Error cargando documento de biblioteca", t)
                AppLog.error("pdf_tools", "Error cargando documento de biblioteca", t)
                _uiState.update {
                    it.copy(
                        isLoadingInput = false,
                        errorMessage = AppLog.friendlyMessage(context, t),
                        errorDetails = AppLog.formatTechnicalDetail(t)
                    )
                }
            }
        }
    }

    fun addMergeUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isLoadingInput = true, errorMessage = null, errorDetails = null, result = null) }
            try {
                val context = getApplication<Application>()
                val loaded = uris.map { uri ->
                    val name = PdfToolsRunner.resolveDisplayName(context, uri)
                    PdfToolsEngine.inspectPdfFromUri(context, uri, name)
                }
                _uiState.update {
                    it.copy(isLoadingInput = false, mergePdfs = it.mergePdfs + loaded)
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Error cargando múltiples PDF", t)
                AppLog.error("pdf_tools", "Error cargando múltiples PDF", t)
                val context = getApplication<Application>()
                _uiState.update {
                    it.copy(
                        isLoadingInput = false,
                        errorMessage = AppLog.friendlyMessage(context, t),
                        errorDetails = AppLog.formatTechnicalDetail(t)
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
                    errorDetails = null,
                    result = null
                )
            }
            val onProgress: (String) -> Unit = { msg ->
                _uiState.update { it.copy(progressMessage = msg) }
            }

            try {
                val summary = PdfToolsRunner.dispatchToolExecution(
                    tool = tool,
                    snapshot = snapshot,
                    context = context,
                    documentRepository = documentRepository,
                    onProgress = onProgress
                )
                _uiState.update {
                    it.copy(isProcessing = false, progressMessage = "", result = summary)
                }
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        progressMessage = "",
                        errorMessage = context.getString(R.string.vm_op_cancelled),
                        errorDetails = null
                    )
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Error ejecutando herramienta $tool", t)
                AppLog.error("pdf_tools", "Error ejecutando herramienta ${tool.name}", t)
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        progressMessage = "",
                        errorMessage = AppLog.friendlyMessage(context, t),
                        errorDetails = AppLog.formatTechnicalDetail(t)
                    )
                }
            }
        }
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

    companion object {
        private const val TAG = "GenericDocPdfTools"
        const val PDFTOOLS_INPUTS_SUBDIR = "pdftools_inputs"

        fun inputsCacheDir(cacheDir: File): File = File(cacheDir, PDFTOOLS_INPUTS_SUBDIR)

        fun cleanupInputCache(cacheDir: File, keepFileNames: Set<String> = emptySet()) {
            val dir = inputsCacheDir(cacheDir)
            if (!dir.exists() || !dir.isDirectory) return
            dir.listFiles()?.forEach { file ->
                if (file.isFile && file.name !in keepFileNames) {
                    runCatching { file.delete() }
                }
            }
        }
    }
}
