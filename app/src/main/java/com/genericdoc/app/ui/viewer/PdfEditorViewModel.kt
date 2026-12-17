package com.genericdoc.app.ui.viewer

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Log
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.genericdoc.app.R
import com.genericdoc.app.data.local.AppDatabase
import com.genericdoc.app.data.local.DocumentListItem
import com.genericdoc.app.data.local.DocumentRepository
import com.genericdoc.app.export.DocumentExporter
import com.genericdoc.app.export.ExportFormat
import com.genericdoc.app.pdftools.EditablePdfPage
import com.genericdoc.app.pdftools.PdfEditPageSource
import com.genericdoc.app.pdftools.PdfPageEditOps
import com.genericdoc.app.pdftools.PdfPageEditor
import com.genericdoc.app.pdftools.PdfToolsPure
import com.genericdoc.app.vision.BitmapLifecycle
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
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicLong

class PdfEditorViewModel(application: Application) : AndroidViewModel(application) {
    private val documentRepository = DocumentRepository(
        context = application,
        dao = AppDatabase.getInstance(application).documentDao()
    )

    private val _uiState = MutableStateFlow(PdfEditorUiState())
    val uiState: StateFlow<PdfEditorUiState> = _uiState.asStateFlow()

    private val nextUid = AtomicLong(1L)
    private val rendererMutex = Mutex()
    private val openRenderers = LinkedHashMap<String, Pair<ParcelFileDescriptor, PdfRenderer>>()

    // Bounded LruCache (~12 MB) for grid thumbnails; never calls recycle() during eviction to avoid Canvas crashes
    private val thumbCache = object : LruCache<String, Bitmap>(MAX_THUMB_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(1)
    }

    private var currentDocId: Long = -1L
    private var targetPdfFile: File? = null
    private var sessionTempDir: File? = null
    private var thumbJob: Job? = null

    fun loadDocument(docId: Long) {
        if (currentDocId == docId && _uiState.value.status == PdfEditorStatus.Ready) {
            return
        }
        currentDocId = docId
        thumbJob?.cancel()
        _uiState.update {
            PdfEditorUiState(
                docId = docId,
                status = PdfEditorStatus.Loading
            )
        }

        viewModelScope.launch(Dispatchers.IO) {
            closeAllRenderers()
            cleanupSessionTempDir()
            thumbCache.evictAll()

            val tempDir = File(
                getApplication<Application>().cacheDir,
                "pdf_editor_tmp_${docId}_${System.currentTimeMillis()}"
            ).apply { mkdirs() }
            sessionTempDir = tempDir

            try {
                val docWithPages = documentRepository.getDocumentWithPages(docId)
                val doc = docWithPages?.document
                if (doc == null) {
                    _uiState.update { it.copy(status = PdfEditorStatus.MissingFile) }
                    return@launch
                }

                val decision = ViewerSourceResolver.resolve(doc, docWithPages.pages)
                val sourcePdf = (decision as? ViewerSourceDecision.PdfDocument)?.pdfPath?.let(::File)
                if (sourcePdf == null || !sourcePdf.exists()) {
                    _uiState.update {
                        it.copy(
                            title = doc.title,
                            status = PdfEditorStatus.MissingFile
                        )
                    }
                    return@launch
                }

                val internalTarget = documentRepository.resolveEditablePdfTargetFile(docId, sourcePdf.absolutePath)
                if (sourcePdf.absolutePath != internalTarget.absolutePath) {
                    sourcePdf.copyTo(internalTarget, overwrite = true)
                }
                targetPdfFile = internalTarget

                // Snapshot working copy in cache so unsaved edits never touch saved PDF until Save
                val baseWorkingPdf = File(tempDir, "base_source.pdf")
                internalTarget.copyTo(baseWorkingPdf, overwrite = true)

                if (PdfPageEditor.isPdfEncrypted(baseWorkingPdf)) {
                    _uiState.update {
                        it.copy(
                            title = doc.title,
                            status = PdfEditorStatus.EncryptedPdf
                        )
                    }
                    return@launch
                }

                val totalPages = openPdfRendererPageCount(baseWorkingPdf)
                if (totalPages <= 0) {
                    _uiState.update {
                        it.copy(
                            title = doc.title,
                            status = PdfEditorStatus.MissingFile
                        )
                    }
                    return@launch
                }

                val initialPages = (0 until totalPages).map { pageIdx ->
                    EditablePdfPage(
                        uid = nextUid.getAndIncrement(),
                        source = PdfEditPageSource.ExistingPdfPage(
                            sourcePdfPath = baseWorkingPdf.absolutePath,
                            zeroBasedPageIndex = pageIdx
                        )
                    )
                }

                _uiState.update {
                    it.copy(
                        docId = docId,
                        title = doc.title,
                        status = PdfEditorStatus.Ready,
                        pages = initialPages,
                        selectedUids = emptySet(),
                        hasUnsavedChanges = false
                    )
                }
                refreshThumbnailsForPages(initialPages)
            } catch (sec: SecurityException) {
                Log.w(TAG, "PDF cifrado detectado en editor", sec)
                _uiState.update { it.copy(status = PdfEditorStatus.EncryptedPdf) }
            } catch (t: Throwable) {
                Log.e(TAG, "Error abriendo editor PDF $docId", t)
                _uiState.update {
                    it.copy(
                        status = PdfEditorStatus.Error(
                            t.localizedMessage ?: getApplication<Application>().getString(R.string.viewer_error_title)
                        )
                    )
                }
            }
        }
    }

    fun toggleSelectPage(uid: Long) {
        _uiState.update { state ->
            val next = if (uid in state.selectedUids) state.selectedUids - uid else state.selectedUids + uid
            state.copy(selectedUids = next)
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedUids = emptySet()) }
    }

    fun moveSelectedPages(delta: Int) {
        _uiState.update { state ->
            val reordered = PdfPageEditOps.moveSelectedPages(state.pages, state.selectedUids, delta)
            if (reordered == state.pages) state
            else state.copy(pages = reordered, hasUnsavedChanges = true)
        }
    }

    fun rotateSelectedPages() {
        _uiState.update { state ->
            if (state.selectedUids.isEmpty()) return@update state
            val rotated = PdfPageEditOps.rotateSelectedPages(state.pages, state.selectedUids, 90)
            state.copy(pages = rotated, hasUnsavedChanges = true)
        }
    }

    fun duplicateSelectedPages() {
        val current = _uiState.value
        if (current.selectedUids.isEmpty()) return
        val duplicated = PdfPageEditOps.duplicateSelectedPages(
            pages = current.pages,
            selectedUids = current.selectedUids,
            nextUid = { nextUid.getAndIncrement() }
        )
        _uiState.update { state ->
            state.copy(
                pages = duplicated,
                hasUnsavedChanges = true
            )
        }
        refreshThumbnailsForPages(duplicated)
    }

    fun deleteSelectedPages() {
        val current = _uiState.value
        if (current.selectedUids.isEmpty()) return
        val remaining = PdfPageEditOps.deleteSelectedPages(current.pages, current.selectedUids)
        if (remaining == null) {
            _uiState.update {
                it.copy(actionMessage = getApplication<Application>().getString(R.string.pdf_editor_min_one_page))
            }
            return
        }
        _uiState.update { state ->
            state.copy(
                pages = remaining,
                selectedUids = emptySet(),
                hasUnsavedChanges = true,
                thumbnails = state.thumbnails.filterKeys { uid -> remaining.any { it.uid == uid } }
            )
        }
    }

    fun preparePdfImportFromDeviceUri(uri: Uri) {
        val app = getApplication<Application>()
        _uiState.update {
            it.copy(isBusy = true, busyMessage = app.getString(R.string.pdf_editor_importing))
        }
        viewModelScope.launch(Dispatchers.IO) {
            val importsDir = ensureSessionDir("imports")
            val destFile = File(importsDir, "import_${System.currentTimeMillis()}.pdf")
            try {
                app.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output)
                    }
                } ?: throw IllegalStateException("No se pudo abrir el archivo PDF.")
                val displayName = resolveUriDisplayName(uri) ?: destFile.nameWithoutExtension
                inspectImportPdfFile(destFile, displayName)
            } catch (sec: SecurityException) {
                runCatching { destFile.delete() }
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = "",
                        actionMessage = app.getString(R.string.pdf_editor_encrypted_import)
                    )
                }
            } catch (t: Throwable) {
                runCatching { destFile.delete() }
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = "",
                        actionMessage = t.localizedMessage ?: app.getString(R.string.viewer_error_title)
                    )
                }
            }
        }
    }

    fun preparePdfImportFromLibrary(docItem: DocumentListItem) {
        val app = getApplication<Application>()
        _uiState.update {
            it.copy(isBusy = true, busyMessage = app.getString(R.string.pdf_editor_importing))
        }
        viewModelScope.launch(Dispatchers.IO) {
            val importsDir = ensureSessionDir("imports")
            val destFile = File(importsDir, "lib_${docItem.id}_${System.currentTimeMillis()}.pdf")
            try {
                val built = documentRepository.buildPdfFileForDocumentId(docItem.id, destFile)
                if (built == null || !built.exists()) {
                    throw IllegalStateException(app.getString(R.string.viewer_missing_file_title))
                }
                inspectImportPdfFile(built, docItem.title)
            } catch (sec: SecurityException) {
                runCatching { destFile.delete() }
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = "",
                        actionMessage = app.getString(R.string.pdf_editor_encrypted_import)
                    )
                }
            } catch (t: Throwable) {
                runCatching { destFile.delete() }
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = "",
                        actionMessage = t.localizedMessage ?: app.getString(R.string.viewer_error_title)
                    )
                }
            }
        }
    }

    private suspend fun inspectImportPdfFile(pdfFile: File, displayName: String) {
        val app = getApplication<Application>()
        if (PdfPageEditor.isPdfEncrypted(pdfFile)) {
            runCatching { pdfFile.delete() }
            _uiState.update {
                it.copy(
                    isBusy = false,
                    busyMessage = "",
                    actionMessage = app.getString(R.string.pdf_editor_encrypted_import)
                )
            }
            return
        }
        val count = openPdfRendererPageCount(pdfFile)
        if (count <= 0) {
            runCatching { pdfFile.delete() }
            _uiState.update {
                it.copy(
                    isBusy = false,
                    busyMessage = "",
                    actionMessage = app.getString(R.string.viewer_missing_file_title)
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                isBusy = false,
                busyMessage = "",
                pendingRangeImport = PendingPdfRangeImport(
                    file = pdfFile,
                    displayName = displayName,
                    totalPages = count,
                    rangeInput = if (count == 1) "1" else "1-$count"
                )
            )
        }
    }

    fun updatePendingRangeInput(value: String) {
        _uiState.update { state ->
            val current = state.pendingRangeImport ?: return@update state
            state.copy(pendingRangeImport = current.copy(rangeInput = value, errorMessage = null))
        }
    }

    fun cancelPendingRangeImport() {
        val pending = _uiState.value.pendingRangeImport
        _uiState.update { it.copy(pendingRangeImport = null) }
        if (pending != null) {
            viewModelScope.launch(Dispatchers.IO) {
                closeRendererForPath(pending.file.absolutePath)
                runCatching { pending.file.delete() }
            }
        }
    }

    fun confirmPendingRangeImport() {
        val state = _uiState.value
        val pending = state.pendingRangeImport ?: return
        val indices = PdfToolsPure.parsePageRanges(pending.rangeInput, pending.totalPages)
        if (indices.isEmpty()) {
            val err = getApplication<Application>().getString(R.string.pdf_editor_range_error, pending.totalPages)
            _uiState.update { s ->
                s.copy(pendingRangeImport = s.pendingRangeImport?.copy(errorMessage = err))
            }
            return
        }
        val newPages = indices.map { zeroIdx ->
            EditablePdfPage(
                uid = nextUid.getAndIncrement(),
                source = PdfEditPageSource.ExistingPdfPage(
                    sourcePdfPath = pending.file.absolutePath,
                    zeroBasedPageIndex = zeroIdx
                )
            )
        }
        val updated = state.pages + newPages
        _uiState.update {
            it.copy(
                pages = updated,
                pendingRangeImport = null,
                hasUnsavedChanges = true
            )
        }
        refreshThumbnailsForPages(updated)
    }

    fun importGalleryUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val app = getApplication<Application>()
        _uiState.update {
            it.copy(isBusy = true, busyMessage = app.getString(R.string.pdf_editor_importing))
        }
        viewModelScope.launch(Dispatchers.IO) {
            val imgDir = ensureSessionDir("images")
            val added = mutableListOf<EditablePdfPage>()
            try {
                uris.forEachIndexed { idx, uri ->
                    val rawFile = File(imgDir, "raw_${System.currentTimeMillis()}_$idx.tmp")
                    try {
                        app.contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(rawFile).use { output -> input.copyTo(output) }
                        } ?: return@forEachIndexed
                        val decoded = VisionEngine.decodeFileSampled(rawFile.absolutePath, 2400) ?: return@forEachIndexed
                        val uid = nextUid.getAndIncrement()
                        val normalizedOut = File(imgDir, "img_$uid.jpg")
                        try {
                            VisionEngine.saveBitmapJpeg(decoded, normalizedOut, 90)
                            added.add(
                                EditablePdfPage(
                                    uid = uid,
                                    source = PdfEditPageSource.ImageFilePage(normalizedOut.absolutePath)
                                )
                            )
                        } finally {
                            BitmapLifecycle.recycleIfNotIn(decoded)
                        }
                    } finally {
                        runCatching { rawFile.delete() }
                    }
                }

                if (added.isNotEmpty()) {
                    var fullList: List<EditablePdfPage> = emptyList()
                    _uiState.update { state ->
                        fullList = state.pages + added
                        state.copy(
                            pages = fullList,
                            isBusy = false,
                            busyMessage = "",
                            hasUnsavedChanges = true
                        )
                    }
                    refreshThumbnailsForPages(fullList)
                } else {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = "",
                            actionMessage = app.getString(R.string.viewer_missing_file_title)
                        )
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Error importando imágenes al editor PDF", t)
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = "",
                        actionMessage = t.localizedMessage ?: app.getString(R.string.viewer_error_title)
                    )
                }
            }
        }
    }

    fun appendScannedImageFiles(paths: List<String>) {
        if (paths.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val scanDir = ensureSessionDir("scans")
            val added = mutableListOf<EditablePdfPage>()
            val sourceDirs = HashSet<File>()
            paths.forEach { srcPath ->
                val srcFile = File(srcPath)
                if (srcFile.exists()) {
                    srcFile.parentFile?.let { sourceDirs.add(it) }
                    val uid = nextUid.getAndIncrement()
                    val destFile = File(scanDir, "scan_$uid.jpg")
                    srcFile.copyTo(destFile, overwrite = true)
                    added.add(
                        EditablePdfPage(
                            uid = uid,
                            source = PdfEditPageSource.ImageFilePage(destFile.absolutePath)
                        )
                    )
                }
            }
            sourceDirs.forEach { dir ->
                if (dir.name.startsWith("pdf_append_")) {
                    runCatching { dir.deleteRecursively() }
                }
            }
            if (added.isNotEmpty()) {
                var fullList: List<EditablePdfPage> = emptyList()
                _uiState.update { state ->
                    fullList = state.pages + added
                    state.copy(
                        pages = fullList,
                        hasUnsavedChanges = true
                    )
                }
                refreshThumbnailsForPages(fullList)
            }
        }
    }

    fun saveChanges(onSaved: () -> Unit) {
        val state = _uiState.value
        val target = targetPdfFile
        if (state.pages.isEmpty() || target == null || state.isBusy) return

        val app = getApplication<Application>()
        _uiState.update {
            it.copy(isBusy = true, busyMessage = app.getString(R.string.pdf_editor_saving))
        }

        viewModelScope.launch(Dispatchers.IO) {
            val outTemp = File(ensureSessionDir("out"), "edited_${System.currentTimeMillis()}.pdf")
            try {
                PdfPageEditor.applyEditsToFile(state.pages, outTemp)
                closeAllRenderers()
                PdfPageEditor.atomicReplaceFile(outTemp, target)
            } catch (t: Throwable) {
                Log.e(TAG, "Error guardando PDF editado", t)
                runCatching { outTemp.delete() }
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = "",
                        actionMessage = t.localizedMessage ?: app.getString(R.string.vm_export_failed)
                    )
                }
                return@launch
            }

            _uiState.update { it.copy(hasPendingViewerRefresh = true) }

            val metadataOutcome = runCatching {
                PdfPageEditOps.runWithSingleRetry {
                    documentRepository.updatePdfDocumentAfterEdit(
                        docId = state.docId,
                        pdfFile = target,
                        pageCount = state.pages.size
                    )
                }
            }

            metadataOutcome.fold(
                onSuccess = {
                    cleanupSessionTempDir()
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = "",
                            hasUnsavedChanges = false,
                            hasPendingViewerRefresh = false
                        )
                    }
                    withContext(Dispatchers.Main) { onSaved() }
                },
                onFailure = { metaErr ->
                    Log.e(TAG, "Error actualizando metadatos tras reintento al guardar PDF", metaErr)
                    val detail = metaErr.localizedMessage ?: metaErr.javaClass.simpleName
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = "",
                            hasUnsavedChanges = false,
                            hasPendingViewerRefresh = true,
                            actionMessage = app.getString(R.string.pdf_editor_metadata_sync_error, detail)
                        )
                    }
                }
            )
        }
    }

    fun saveCopyToDownloads() {
        val state = _uiState.value
        if (state.pages.isEmpty() || state.isBusy) return
        val app = getApplication<Application>()
        _uiState.update {
            it.copy(isBusy = true, busyMessage = app.getString(R.string.pdf_editor_saving))
        }
        viewModelScope.launch(Dispatchers.IO) {
            val tempCopy = File(ensureSessionDir("out"), "downloads_copy_${System.currentTimeMillis()}.pdf")
            try {
                PdfPageEditor.applyEditsToFile(state.pages, tempCopy)
                val outcome = DocumentExporter.saveToDeviceFromFile(
                    context = app,
                    baseName = state.title.ifBlank { app.getString(R.string.vm_default_doc_title) },
                    format = ExportFormat.PDF,
                    sourceFile = tempCopy,
                    engineSummary = "PDF"
                )
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = "",
                        actionMessage = app.getString(R.string.pdf_editor_downloads_saved, outcome.displayPath)
                    )
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Error exportando copia a Descargas", t)
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = "",
                        actionMessage = t.localizedMessage ?: app.getString(R.string.vm_export_failed)
                    )
                }
            } finally {
                runCatching { tempCopy.delete() }
            }
        }
    }

    fun discardAndCleanup(onDone: () -> Unit) {
        thumbJob?.cancel()
        viewModelScope.launch(Dispatchers.IO) {
            closeAllRenderers()
            cleanupSessionTempDir()
            thumbCache.evictAll()
            _uiState.update {
                it.copy(
                    hasUnsavedChanges = false,
                    pendingRangeImport = null,
                    selectedUids = emptySet()
                )
            }
            withContext(Dispatchers.Main) { onDone() }
        }
    }

    fun clearActionMessage() {
        _uiState.update { it.copy(actionMessage = null) }
    }

    private fun refreshThumbnailsForPages(pages: List<EditablePdfPage>) {
        thumbJob?.cancel()
        thumbJob = viewModelScope.launch(Dispatchers.IO) {
            val resolved = LinkedHashMap<Long, Bitmap>()
            for (page in pages) {
                currentCoroutineContext().ensureActive()
                val key = thumbnailCacheKey(page.source)
                val cached = thumbCache.get(key)
                if (cached != null && !cached.isRecycled) {
                    resolved[page.uid] = cached
                    continue
                }
                val rendered = renderThumbnail(page.source)
                if (rendered != null && !rendered.isRecycled) {
                    thumbCache.put(key, rendered)
                    resolved[page.uid] = rendered
                    _uiState.update { current ->
                        current.copy(thumbnails = current.thumbnails + (page.uid to rendered))
                    }
                }
            }
            _uiState.update { current ->
                current.copy(thumbnails = resolved)
            }
        }
    }

    private fun thumbnailCacheKey(source: PdfEditPageSource): String = when (source) {
        is PdfEditPageSource.ExistingPdfPage -> "pdf:${source.sourcePdfPath}:${source.zeroBasedPageIndex}"
        is PdfEditPageSource.ImageFilePage -> "img:${source.imageFilePath}"
    }

    private suspend fun renderThumbnail(source: PdfEditPageSource): Bitmap? = when (source) {
        is PdfEditPageSource.ImageFilePage -> {
            VisionEngine.decodeFileSampled(source.imageFilePath, THUMB_TARGET_WIDTH_PX)
        }
        is PdfEditPageSource.ExistingPdfPage -> {
            rendererMutex.withLock {
                runCatching {
                    val renderer = getOrOpenRendererLocked(File(source.sourcePdfPath)) ?: return@withLock null
                    if (source.zeroBasedPageIndex !in 0 until renderer.pageCount) return@withLock null
                    renderer.openPage(source.zeroBasedPageIndex).use { page ->
                        val ratio = page.height.coerceAtLeast(1).toFloat() / page.width.coerceAtLeast(1).toFloat()
                        val w = THUMB_TARGET_WIDTH_PX
                        val h = (w * ratio).toInt().coerceIn(80, 520)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                }.getOrNull()
            }
        }
    }

    private suspend fun openPdfRendererPageCount(file: File): Int = rendererMutex.withLock {
        val renderer = getOrOpenRendererLocked(file) ?: return@withLock 0
        renderer.pageCount
    }

    private fun getOrOpenRendererLocked(file: File): PdfRenderer? {
        if (!file.exists()) return null
        val path = file.absolutePath
        openRenderers[path]?.let { return it.second }
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        return try {
            val renderer = PdfRenderer(pfd)
            openRenderers[path] = pfd to renderer
            renderer
        } catch (t: Throwable) {
            runCatching { pfd.close() }
            throw t
        }
    }

    private suspend fun closeRendererForPath(path: String) {
        rendererMutex.withLock {
            openRenderers.remove(path)?.let { (pfd, renderer) ->
                runCatching { renderer.close() }
                runCatching { pfd.close() }
            }
        }
    }

    private suspend fun closeAllRenderers() {
        rendererMutex.withLock {
            openRenderers.values.forEach { (pfd, renderer) ->
                runCatching { renderer.close() }
                runCatching { pfd.close() }
            }
            openRenderers.clear()
        }
    }

    private fun ensureSessionDir(subFolder: String): File {
        val root = sessionTempDir ?: File(
            getApplication<Application>().cacheDir,
            "pdf_editor_tmp_${currentDocId}_${System.currentTimeMillis()}"
        ).also { sessionTempDir = it }
        return File(root, subFolder).apply { mkdirs() }
    }

    private fun cleanupSessionTempDir() {
        val dir = sessionTempDir ?: return
        sessionTempDir = null
        runCatching { dir.deleteRecursively() }
    }

    private fun resolveUriDisplayName(uri: Uri): String? {
        val resolver = getApplication<Application>().contentResolver
        return runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()?.substringBeforeLast('.')
    }

    override fun onCleared() {
        thumbJob?.cancel()
        openRenderers.values.forEach { (pfd, renderer) ->
            runCatching { renderer.close() }
            runCatching { pfd.close() }
        }
        openRenderers.clear()
        sessionTempDir?.let { dir -> runCatching { dir.deleteRecursively() } }
        sessionTempDir = null
        thumbCache.evictAll()
        super.onCleared()
    }

    companion object {
        private const val TAG = "PdfEditorVM"
        private const val THUMB_TARGET_WIDTH_PX = 260
        private const val MAX_THUMB_CACHE_BYTES = 12 * 1024 * 1024
    }
}
