package com.genericdoc.app.ui.viewer

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Log
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.genericdoc.app.R
import com.genericdoc.app.data.local.AppDatabase
import com.genericdoc.app.data.local.DocumentListItem
import com.genericdoc.app.data.local.DocumentRepository
import com.genericdoc.app.data.local.DocumentShareResult
import com.genericdoc.app.export.DocumentExporter
import com.genericdoc.app.vision.CaptureResolutionHelper
import com.genericdoc.app.vision.VisionEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

class DocumentViewerViewModel(application: Application) : AndroidViewModel(application) {
    private val documentRepository = DocumentRepository(
        context = application,
        dao = AppDatabase.getInstance(application).documentDao()
    )

    private val _uiState = MutableStateFlow(DocumentViewerUiState())
    val uiState: StateFlow<DocumentViewerUiState> = _uiState.asStateFlow()

    private val pageCache = object : LruCache<Int, Bitmap>(MAX_CACHE_BYTES) {
        override fun sizeOf(key: Int, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(1)
    }

    private val rendererMutex = Mutex()
    private var pdfDescriptor: ParcelFileDescriptor? = null
    private var pdfRenderer: PdfRenderer? = null
    private var currentSource: ViewerSourceDecision = ViewerSourceDecision.MissingFiles
    private var currentDocId: Long = -1L
    private var renderJob: Job? = null
    private var lastTargetWidthPx: Int = 1080

    fun loadDocument(
        docId: Long,
        initialQuery: String = "",
        targetWidthPx: Int = 1080,
        forceReload: Boolean = false
    ) {
        if (!forceReload && currentDocId == docId && _uiState.value.status == DocumentViewerStatus.Ready) {
            return
        }
        currentDocId = docId
        lastTargetWidthPx = targetWidthPx.coerceIn(480, 1800)
        renderJob?.cancel()
        _uiState.update {
            it.copy(
                docId = docId,
                isLegacyToolPreview = false,
                status = DocumentViewerStatus.Loading,
                pageBitmaps = emptyMap(),
                pageAspectRatios = emptyMap(),
                actionMessage = null
            )
        }

        viewModelScope.launch(Dispatchers.IO) {
            closePdfRenderer()
            pageCache.evictAll()

            try {
                val docWithPages = documentRepository.getDocumentWithPages(docId)
                if (docWithPages == null) {
                    _uiState.update { it.copy(status = DocumentViewerStatus.MissingFile, pageCount = 0) }
                    return@launch
                }

                val doc = docWithPages.document
                val isLegacyTool = ViewerSourceResolver.isLegacyToolPdfWithoutSource(doc)
                val decision = ViewerSourceResolver.resolve(doc, docWithPages.pages)
                val editKind = if (isLegacyTool) {
                    DocumentEditKind.NONE
                } else {
                    ViewerSourceResolver.resolveEditKind(doc, docWithPages.pages)
                }
                currentSource = decision

                when (decision) {
                    ViewerSourceDecision.MissingFiles -> {
                        _uiState.update {
                            it.copy(
                                title = doc.title,
                                exportFormat = doc.exportFormat,
                                updatedAt = doc.updatedAt,
                                thumbnailPath = doc.thumbnailPath,
                                pageCount = 0,
                                editKind = DocumentEditKind.NONE,
                                isLegacyToolPreview = isLegacyTool,
                                status = DocumentViewerStatus.MissingFile
                            )
                        }
                    }

                    is ViewerSourceDecision.ScannedImages -> {
                        val initialIdx = ViewerSourceResolver.findFirstMatchingPageIndex(
                            decision.ocrTexts,
                            initialQuery
                        ).coerceIn(0, (decision.imagePaths.size - 1).coerceAtLeast(0))
                        _uiState.update {
                            it.copy(
                                title = doc.title,
                                exportFormat = doc.exportFormat,
                                updatedAt = doc.updatedAt,
                                thumbnailPath = doc.thumbnailPath,
                                pageCount = decision.imagePaths.size,
                                initialPageIndex = initialIdx,
                                editKind = editKind,
                                isLegacyToolPreview = isLegacyTool,
                                status = DocumentViewerStatus.Ready
                            )
                        }
                        onVisiblePagesChanged(initialIdx, initialIdx, lastTargetWidthPx)
                    }

                    is ViewerSourceDecision.PdfDocument -> {
                        val pdfFile = File(decision.pdfPath)
                        val openResult = openPdfRenderer(pdfFile)
                        openResult.fold(
                            onSuccess = { count ->
                                if (count <= 0) {
                                    _uiState.update { it.copy(status = DocumentViewerStatus.MissingFile, pageCount = 0) }
                                } else {
                                    if (doc.pageCount != count) {
                                        runCatching {
                                            documentRepository.syncPdfPageCountIfNeeded(doc.id, count, pdfFile)
                                        }.onFailure { err ->
                                            Log.w(TAG, "No se pudo sincronizar pageCount al abrir visor", err)
                                        }
                                    }
                                    _uiState.update {
                                        it.copy(
                                            title = doc.title,
                                            exportFormat = doc.exportFormat,
                                            updatedAt = doc.updatedAt,
                                            thumbnailPath = doc.thumbnailPath,
                                            pageCount = count,
                                            initialPageIndex = 0,
                                            editKind = editKind,
                                            isLegacyToolPreview = false,
                                            status = DocumentViewerStatus.Ready
                                        )
                                    }
                                    onVisiblePagesChanged(0, 0, lastTargetWidthPx)
                                }
                            },
                            onFailure = { err ->
                                val status = if (err is SecurityException) {
                                    DocumentViewerStatus.EncryptedPdf
                                } else {
                                    DocumentViewerStatus.Error(
                                        err.localizedMessage ?: getApplication<Application>().getString(R.string.viewer_error_title)
                                    )
                                }
                                _uiState.update {
                                    it.copy(
                                        title = doc.title,
                                        exportFormat = doc.exportFormat,
                                        updatedAt = doc.updatedAt,
                                        thumbnailPath = doc.thumbnailPath,
                                        editKind = DocumentEditKind.NONE,
                                        isLegacyToolPreview = isLegacyTool,
                                        status = status
                                    )
                                }
                            }
                        )
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Error cargando documento $docId en visor", t)
                _uiState.update {
                    it.copy(
                        status = DocumentViewerStatus.Error(
                            t.localizedMessage ?: getApplication<Application>().getString(R.string.viewer_error_title)
                        )
                    )
                }
            }
        }
    }

    fun onVisiblePagesChanged(firstVisible: Int, lastVisible: Int, targetWidthPx: Int) {
        val state = _uiState.value
        if (state.status != DocumentViewerStatus.Ready || state.pageCount <= 0) return
        val clampedWidth = targetWidthPx.coerceIn(480, 1800)
        lastTargetWidthPx = clampedWidth

        val window = ViewerSourceResolver.visibleWindowIndices(
            firstVisible = firstVisible,
            lastVisible = lastVisible,
            totalPages = state.pageCount,
            radius = 1
        )
        val keepWindow = ViewerSourceResolver.visibleWindowIndices(
            firstVisible = firstVisible,
            lastVisible = lastVisible,
            totalPages = state.pageCount,
            radius = 2
        )

        renderJob?.cancel()
        renderJob = viewModelScope.launch(Dispatchers.IO) {
            val loadedBitmaps = HashMap<Int, Bitmap>()
            val ratios = HashMap<Int, Float>(_uiState.value.pageAspectRatios)

            // Keep already cached entries in keepWindow
            for (idx in keepWindow) {
                val cached = pageCache.get(idx)
                if (cached != null && !cached.isRecycled) {
                    loadedBitmaps[idx] = cached
                }
            }

            // Decode/render strictly missing entries inside visible ± 1
            for (idx in window) {
                currentCoroutineContext().ensureActive()
                val cached = pageCache.get(idx)
                if (cached != null && !cached.isRecycled) {
                    loadedBitmaps[idx] = cached
                    ratios[idx] = cached.width.toFloat() / max(1, cached.height).toFloat()
                    continue
                }
                val bmp = renderOrDecodePage(idx, clampedWidth)
                if (bmp != null && !bmp.isRecycled) {
                    pageCache.put(idx, bmp)
                    loadedBitmaps[idx] = bmp
                    ratios[idx] = bmp.width.toFloat() / max(1, bmp.height).toFloat()
                }
            }

            _uiState.update { current ->
                current.copy(
                    pageBitmaps = loadedBitmaps,
                    pageAspectRatios = ratios
                )
            }
        }
    }

    fun shareCurrentDocument() {
        val state = _uiState.value
        if (state.docId <= 0L) return
        if (state.isLegacyToolPreview) {
            _uiState.update {
                it.copy(actionMessage = getApplication<Application>().getString(R.string.viewer_legacy_share_unavailable))
            }
            return
        }
        val item = DocumentListItem(
            id = state.docId,
            title = state.title,
            updatedAt = state.updatedAt,
            pageCount = state.pageCount,
            thumbnailPath = state.thumbnailPath,
            exportFormat = state.exportFormat
        )
        viewModelScope.launch(Dispatchers.IO) {
            try {
                when (val result = documentRepository.buildShareableResultForDocumentItem(item)) {
                    is DocumentShareResult.Ready -> {
                        withContext(Dispatchers.Main) {
                            DocumentExporter.launchShareChooser(
                                context = getApplication(),
                                uris = listOf(result.file.uri),
                                mimeType = result.file.mimeType,
                                title = getApplication<Application>().getString(R.string.vm_share_doc_chooser)
                            )
                        }
                    }
                    DocumentShareResult.LegacyToolPdf -> {
                        _uiState.update {
                            it.copy(actionMessage = getApplication<Application>().getString(R.string.viewer_legacy_share_unavailable))
                        }
                    }
                    DocumentShareResult.Missing -> {
                        _uiState.update {
                            it.copy(actionMessage = getApplication<Application>().getString(R.string.viewer_missing_file_title))
                        }
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Error compartiendo desde visor", t)
                _uiState.update {
                    it.copy(actionMessage = getApplication<Application>().getString(R.string.vm_share_failed))
                }
            }
        }
    }

    fun showActionMessage(msg: String) {
        _uiState.update { it.copy(actionMessage = msg) }
    }

    fun clearActionMessage() {
        _uiState.update { it.copy(actionMessage = null) }
    }

    private suspend fun openPdfRenderer(file: File): Result<Int> = rendererMutex.withLock {
        runCatching {
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = try {
                PdfRenderer(pfd)
            } catch (t: Throwable) {
                runCatching { pfd.close() }
                throw t
            }
            pdfDescriptor = pfd
            pdfRenderer = renderer
            renderer.pageCount
        }
    }

    private suspend fun closePdfRenderer() = rendererMutex.withLock {
        runCatching { pdfRenderer?.close() }
        runCatching { pdfDescriptor?.close() }
        pdfRenderer = null
        pdfDescriptor = null
    }

    private suspend fun renderOrDecodePage(pageIndex: Int, targetWidthPx: Int): Bitmap? {
        return when (val src = currentSource) {
            is ViewerSourceDecision.ScannedImages -> {
                val path = src.imagePaths.getOrNull(pageIndex) ?: return null
                val longSide = (targetWidthPx * 1.42f).toInt().coerceIn(720, 2200)
                VisionEngine.decodeFileSampled(path, longSide)
            }

            is ViewerSourceDecision.PdfDocument -> rendererMutex.withLock {
                val renderer = pdfRenderer ?: return@withLock null
                if (pageIndex !in 0 until renderer.pageCount) return@withLock null
                renderer.openPage(pageIndex).use { page ->
                    val ratio = targetWidthPx.toFloat() / max(1, page.width)
                    val rawW = max(1, targetWidthPx)
                    val rawH = max(1, (page.height * ratio).toInt())
                    val dims = CaptureResolutionHelper.computeScaledDimensions(rawW, rawH, 2400)
                    Bitmap.createBitmap(dims.width, dims.height, Bitmap.Config.ARGB_8888).also { bmp ->
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            }

            ViewerSourceDecision.MissingFiles -> null
        }
    }

    override fun onCleared() {
        renderJob?.cancel()
        pageCache.evictAll()
        runCatching { pdfRenderer?.close() }
        runCatching { pdfDescriptor?.close() }
        pdfRenderer = null
        pdfDescriptor = null
        super.onCleared()
    }

    companion object {
        private const val TAG = "GenericDocViewer"
        private const val MAX_CACHE_BYTES = 16 * 1024 * 1024
    }
}
