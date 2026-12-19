package com.genericdoc.app.ui.scan

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.genericdoc.app.R
import com.genericdoc.app.data.local.AppDatabase
import com.genericdoc.app.data.local.DocumentListItem
import com.genericdoc.app.data.local.DocumentRepository
import com.genericdoc.app.data.local.DraftBatchStore
import com.genericdoc.app.data.prefs.AppOperationMode
import com.genericdoc.app.data.prefs.SettingsRepository
import com.genericdoc.app.export.ExportFormat
import com.genericdoc.app.export.PdfPageSize
import com.genericdoc.app.export.defaultDocumentName
import com.genericdoc.app.ocr.OcrEngine
import com.genericdoc.app.ocr.TessdataManager
import com.genericdoc.app.online.OnlineServices
import com.genericdoc.app.online.OnlineServicesProvider
import com.genericdoc.app.online.UpdateService
import com.genericdoc.app.ui.theme.ThemeMode
import com.genericdoc.app.vision.CaptureQuality
import com.genericdoc.app.vision.FilterPreset
import com.genericdoc.app.vision.FrameAnalysisResult
import com.genericdoc.app.vision.NormalizedPoint
import com.genericdoc.app.vision.PdfCompression
import com.genericdoc.app.vision.SignatureStroke
import com.genericdoc.app.vision.VisionEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicLong

class ScanViewModel(application: Application) : AndroidViewModel(application) {
    private val settingsRepository = SettingsRepository(application)
    private val onlineServices: OnlineServices = OnlineServicesProvider.create(application)
    private val updateService: UpdateService = OnlineServicesProvider.createUpdateService(application)
    private val documentRepository = DocumentRepository(
        context = application,
        dao = AppDatabase.getInstance(application).documentDao()
    )
    private val draftBatchStore = DraftBatchStore(
        filesDir = application.filesDir,
        cacheDir = application.cacheDir
    )

    private val _cameraLiveState = MutableStateFlow(CameraLiveState())
    val cameraLiveState: StateFlow<CameraLiveState> = _cameraLiveState.asStateFlow()

    private val _uiState = MutableStateFlow(
        ScanUiState(
            isConnectionActive = onlineServices.isConnectionActive
        )
    )
    val uiState: StateFlow<ScanUiState> = _uiState.asStateFlow()

    val themeModeFlow: StateFlow<ThemeMode> = settingsRepository.settingsFlow
        .map { it.themeMode }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)

    val tutorialAutoCheckFlow: StateFlow<Pair<Boolean, Boolean>> = _uiState
        .map { it.settingsLoaded to it.settings.tutorialCompleted }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, false to false)

    private val nextPageId = AtomicLong(1L)

    private val ocrCoordinator: PageOcrCoordinator = PageOcrCoordinator(
        app = application,
        scope = viewModelScope,
        uiState = _uiState,
        refreshEstimatedSize = { exportCoordinator.refreshEstimatedFileSize() }
    )
    private val draftCoordinator: DraftBatchCoordinator = DraftBatchCoordinator(
        scope = viewModelScope,
        draftBatchStore = draftBatchStore,
        workingCacheDir = ::workingCacheDir,
        uiState = _uiState,
        onReservePageId = { minNext -> nextPageId.updateAndGet { current -> maxOf(current, minNext) } },
        cancelAllBackgroundOcr = { ocrCoordinator.cancelAllBackgroundOcr() },
        scheduleBackgroundOcr = { id, file, rev -> ocrCoordinator.scheduleBackgroundOcr(id, file, rev) },
        refreshEstimatedSize = { exportCoordinator.refreshEstimatedFileSize() }
    )
    private val settingsCoordinator: ScanSettingsCoordinator = ScanSettingsCoordinator(
        scope = viewModelScope,
        settingsRepository = settingsRepository,
        uiState = _uiState,
        onSettingsApplied = { exportCoordinator.refreshEstimatedFileSize() }
    )
    private val captureCoordinator: CaptureCoordinator = CaptureCoordinator(
        app = application,
        scope = viewModelScope,
        draftBatchStore = draftBatchStore,
        settingsRepository = settingsRepository,
        uiState = _uiState,
        allocatePageId = { nextPageId.getAndIncrement() },
        cancelAllBackgroundOcr = { ocrCoordinator.cancelAllBackgroundOcr() },
        persistDraftSnapshot = { draftCoordinator.persistDraftSnapshot() },
        refreshEstimatedSize = { exportCoordinator.refreshEstimatedFileSize() }
    )
    private val editCoordinator: PageEditCoordinator = PageEditCoordinator(
        app = application,
        scope = viewModelScope,
        onlineServices = onlineServices,
        ocrCoordinator = ocrCoordinator,
        draftCoordinator = draftCoordinator,
        uiState = _uiState,
        workingCacheDir = ::workingCacheDir,
        refreshEstimatedSize = { exportCoordinator.refreshEstimatedFileSize() }
    )
    private val exportCoordinator: BatchExportCoordinator = BatchExportCoordinator(
        app = application,
        scope = viewModelScope,
        settingsRepository = settingsRepository,
        documentRepository = documentRepository,
        ocrCoordinator = ocrCoordinator,
        draftCoordinator = draftCoordinator,
        uiState = _uiState,
        workingCacheDir = ::workingCacheDir
    )
    private val libraryCoordinator = LibraryCoordinator(
        app = application,
        scope = viewModelScope,
        documentRepository = documentRepository,
        uiState = _uiState
    )
    private val spikeRunner = SpikeDiagnosticsRunner(
        app = application,
        scope = viewModelScope,
        uiState = _uiState
    )
    private val updateCoordinator = UpdateCoordinator(
        app = application,
        scope = viewModelScope,
        updateService = updateService,
        isOtherOnlineActive = { onlineServices.isConnectionActive },
        uiState = _uiState,
        onRecordUpdateCheck = { ts -> settingsCoordinator.setLastUpdateCheckAt(ts) }
    )

    init {
        settingsCoordinator.observeSettings()
        libraryCoordinator.observeDocuments()
        initializeLocalEngines()
    }

    private fun initializeLocalEngines() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val context = getApplication<Application>()
                val cvOk = VisionEngine.ensureInitialized()
                val copyReport = OcrEngine.ensureTessdataReady(context)
                val langs = TessdataManager.listInstalledLanguages(copyReport.tessdataDir)
                val defaultName = defaultDocumentName()
                val initWarn = copyReport.errors.joinToString(" ").ifBlank { null }
                val draftSummary = draftCoordinator.loadInitialDraftSummary()

                _uiState.update { state ->
                    state.copy(
                        openCvReady = cvOk,
                        ocrInitWarning = initWarn,
                        save = state.save.copy(documentName = defaultName, availableLanguages = langs),
                        library = state.library.copy(pendingDraft = draftSummary)
                    )
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Error inicializando motores locales", t)
                val msg = t.localizedMessage ?: t.javaClass.simpleName
                _uiState.update {
                    it.copy(ocrInitWarning = getApplication<Application>().getString(R.string.vm_init_engines_error, msg))
                }
            }
        }
    }

    override fun onCleared() {
        ocrCoordinator.cancelAllBackgroundOcr()
        exportCoordinator.cancelJobs()
        editCoordinator.cancelJobs()
        updateCoordinator.cancelJobs()
        super.onCleared()
    }

    fun dismissUiError() { _uiState.update { it.copy(uiErrorMessage = null) } }
    fun dismissOnlineStatus() { _uiState.update { it.copy(onlineStatusMessage = null) } }
    fun dismissFirstSaveCelebration() {
        _uiState.update { it.copy(library = it.library.copy(showFirstSaveCelebration = false)) }
    }

    fun setThemeMode(mode: ThemeMode) = settingsCoordinator.setThemeMode(mode)
    fun setDefaultPageSize(size: PdfPageSize) = settingsCoordinator.setDefaultPageSize(size)
    fun setDefaultFormat(format: ExportFormat) = settingsCoordinator.setDefaultFormat(format)
    fun setDefaultIncludeOcr(enabled: Boolean) = settingsCoordinator.setDefaultIncludeOcr(enabled)
    fun setCaptureQuality(quality: CaptureQuality) = settingsCoordinator.setCaptureQuality(quality)
    fun setPdfCompression(compression: PdfCompression) = settingsCoordinator.setPdfCompression(compression)
    fun chooseInitialAppMode(mode: AppOperationMode) {
        settingsCoordinator.setAppModeDialogShown(true)
        setAppMode(mode)
    }

    fun setAppMode(mode: AppOperationMode) {
        settingsCoordinator.setAppMode(mode)
        if (mode == AppOperationMode.OFFLINE) {
            editCoordinator.cancelOnlineEnhance()
            updateCoordinator.cancelJobs()
            _uiState.update {
                it.copy(
                    isConnectionActive = false,
                    isEnhancingOnline = false,
                    onlineStatusMessage = null,
                    update = it.update.copy(
                        isChecking = false,
                        isDownloading = false,
                        availableUpdate = null,
                        statusMessage = null
                    )
                )
            }
        }
    }
    fun setOnlineEnabled(enabled: Boolean) = settingsCoordinator.setOnlineEnabled(enabled)
    fun setCustomEnhanceUrl(url: String) = settingsCoordinator.setCustomEnhanceUrl(url)
    fun completeTutorial() = settingsCoordinator.completeTutorial()
    fun dismissContextualTip(screen: String) = settingsCoordinator.dismissContextualTip(screen)
    fun setGenericDocStampEnabled(enabled: Boolean) = settingsCoordinator.setGenericDocStampEnabled(enabled)
    fun setAutoCaptureEnabled(enabled: Boolean) = settingsCoordinator.setAutoCaptureEnabled(enabled)
    fun setAutoCheckUpdatesEnabled(enabled: Boolean) = settingsCoordinator.setAutoCheckUpdatesEnabled(enabled)
    fun recordActualCameraResolution(width: Int, height: Int) = settingsCoordinator.recordActualCameraResolution(width, height)

    fun maybeCheckUpdatesOnStartup() = updateCoordinator.maybeCheckUpdatesOnStartup()
    fun checkForUpdates(manual: Boolean = true) = updateCoordinator.checkForUpdates(manual)
    fun downloadAvailableUpdate() = updateCoordinator.downloadAvailableUpdate()
    fun cancelUpdateCheck() = updateCoordinator.cancelUpdateCheck()
    fun cancelUpdateDownload() = updateCoordinator.cancelUpdateDownload()
    fun installPendingUpdateApk() = updateCoordinator.installPendingUpdateApk()
    fun openUnknownSourcesSettings() = updateCoordinator.openUnknownSourcesSettings()
    fun onAppResumedForUpdateInstall() = updateCoordinator.resumePendingInstallIfAllowed()
    fun dismissUpdateDialog() = updateCoordinator.dismissUpdateDialog()
    fun openUpdateExternalUrl(url: String) = updateCoordinator.openUpdateExternalUrl(url)

    fun resumePendingDraft(onReady: (goToPreview: Boolean) -> Unit) = draftCoordinator.resumePendingDraft(onReady)
    fun discardPendingDraft() = draftCoordinator.discardPendingDraft()
    fun hasPendingDraftForEditConflict(): Boolean = _uiState.value.library.pendingDraft != null
    fun startEditingSavedDocument(
        docId: Long,
        onReady: () -> Unit,
        onError: () -> Unit = {
            _uiState.update { it.copy(uiErrorMessage = getApplication<Application>().getString(R.string.vm_err_edit_no_pages)) }
        }
    ) = draftCoordinator.loadSavedDocumentForEditing(
        docId = docId,
        documentRepository = documentRepository,
        allocatePageId = { nextPageId.getAndIncrement() },
        onReady = onReady,
        onError = onError
    )

    fun startPracticeWithSampleDoc(onReady: () -> Unit) = captureCoordinator.startPracticeWithSampleDoc(onReady)
    fun addCapturedUris(uris: List<Uri>, onAdded: () -> Unit = {}) = captureCoordinator.addCapturedUris(uris, onAdded)
    fun addCapturedUri(uri: Uri, onAdded: () -> Unit = {}) = captureCoordinator.addCapturedUri(uri, onAdded)
    fun addCapturedPage(bitmap: Bitmap, onAdded: () -> Unit = {}) = captureCoordinator.addCapturedPage(bitmap, onAdded)

    fun updateLiveAnalysis(result: FrameAnalysisResult) {
        _cameraLiveState.value = CameraLiveState(quad = result.quad, warning = result.warning)
    }

    fun ensureOriginalDisplayForActivePage() = editCoordinator.ensureOriginalDisplayForActivePage()
    fun selectActivePage(index: Int) = editCoordinator.selectActivePage(index)
    fun moveActivePage(delta: Int) = editCoordinator.moveActivePage(delta)
    fun deleteActivePage() = editCoordinator.deleteActivePage()
    fun rotateActivePageAndRenderPreview() = editCoordinator.rotateActivePageAndRenderPreview()
    fun updateCorner(cornerIndex: Int, point: NormalizedPoint) = editCoordinator.updateCorner(cornerIndex, point)
    fun runAutoCropOnActivePage() = editCoordinator.runAutoCropOnActivePage()
    fun rotateActivePage() = editCoordinator.rotateActivePage()
    fun setBrightness(offset: Float) = editCoordinator.setBrightness(offset)
    fun setContrast(scale: Float) = editCoordinator.setContrast(scale)
    fun setSignatureOnActivePage(strokes: List<SignatureStroke>) = editCoordinator.setSignatureOnActivePage(strokes)
    fun setWatermarkOnActivePage(text: String) = editCoordinator.setWatermarkOnActivePage(text)
    fun applyEditAndRenderPreview(onComplete: () -> Unit) = editCoordinator.applyEditAndRenderPreview(onComplete)
    fun setFilterPreset(preset: FilterPreset) = editCoordinator.setFilterPreset(preset)
    fun enhanceActivePageOnline() = editCoordinator.enhanceActivePageOnline()
    fun cancelOnlineEnhance() = editCoordinator.cancelOnlineEnhance()

    fun runPhase0Spike() = spikeRunner.runPhase0Spike()

    fun updateDocumentName(name: String) = exportCoordinator.updateDocumentName(name)
    fun updateExportFormat(format: ExportFormat) = exportCoordinator.updateExportFormat(format)
    fun updatePageSize(size: PdfPageSize) = exportCoordinator.updatePageSize(size)
    fun updateExportCompression(compression: PdfCompression) = exportCoordinator.updateExportCompression(compression)
    fun updateIncludeOcr(enabled: Boolean) = exportCoordinator.updateIncludeOcr(enabled)
    fun refreshEstimatedFileSize() = exportCoordinator.refreshEstimatedFileSize()
    fun saveDocumentToPhone(onSavedToLibrary: () -> Unit = {}) = exportCoordinator.exportBatch(false, onSavedToLibrary)
    fun shareDocument() = exportCoordinator.exportBatch(true) {}
    fun clearActiveBatch() = exportCoordinator.clearActiveBatch()
    fun discardEditingSession() = exportCoordinator.discardEditingSession()
    fun prepareForFreshScan(confirmDiscard: Boolean = false): Boolean =
        exportCoordinator.prepareForFreshScan(confirmDiscard)
    fun startCaptureForPdfAppend() = exportCoordinator.startCaptureForPdfAppend()
    fun finalizePagesForPdfAppend(onComplete: () -> Unit) = exportCoordinator.prepareBatchImagesForPdfAppend(onComplete)
    fun consumePendingPdfAppendImagePaths() = exportCoordinator.consumePendingPdfAppendImagePaths()

    fun updateLibrarySearch(query: String) = libraryCoordinator.updateLibrarySearch(query)
    fun loadMoreLibraryResults() = libraryCoordinator.loadMoreLibraryResults()
    fun toggleSelectDocument(docId: Long) = libraryCoordinator.toggleSelectDocument(docId)
    fun clearSelection() = libraryCoordinator.clearSelection()
    fun clearLibraryStatusMessage() = libraryCoordinator.clearStatusMessage()
    fun renameLibraryDocument(docId: Long, newTitle: String) = libraryCoordinator.renameLibraryDocument(docId, newTitle)
    fun deleteLibraryDocuments(docs: List<DocumentListItem>) = libraryCoordinator.deleteLibraryDocuments(docs)
    fun shareLibraryDocuments(docs: List<DocumentListItem>) = libraryCoordinator.shareLibraryDocuments(docs)

    private fun workingCacheDir(): File =
        File(getApplication<Application>().cacheDir, "draft_working").apply { if (!exists()) mkdirs() }

    companion object {
        private const val TAG = "GenericDocVM"
    }
}
