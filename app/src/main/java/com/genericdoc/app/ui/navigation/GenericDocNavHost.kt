package com.genericdoc.app.ui.navigation

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.genericdoc.app.BuildConfig
import com.genericdoc.app.R
import com.genericdoc.app.online.UpdateCheckOutcome
import com.genericdoc.app.pdftools.PdfToolType
import com.genericdoc.app.pdftools.PdfToolsScreen
import com.genericdoc.app.pdftools.PdfToolsViewModel
import com.genericdoc.app.ui.library.LibraryScreen
import com.genericdoc.app.ui.scan.CameraScreen
import com.genericdoc.app.ui.scan.EditScreen
import com.genericdoc.app.ui.scan.PreviewScreen
import com.genericdoc.app.ui.scan.SaveShareScreen
import com.genericdoc.app.ui.scan.ScanViewModel
import com.genericdoc.app.ui.scan.UpdateUiState
import com.genericdoc.app.ui.settings.SettingsScreen
import com.genericdoc.app.ui.spike.DebugSpikeProvider
import com.genericdoc.app.ui.theme.ThemeMode
import com.genericdoc.app.ui.tutorial.TutorialLogic
import com.genericdoc.app.ui.tutorial.TutorialScreen
import androidx.activity.compose.BackHandler
import com.genericdoc.app.ui.viewer.DocumentEditKind
import com.genericdoc.app.ui.viewer.DocumentViewerScreen
import com.genericdoc.app.ui.viewer.DocumentViewerViewModel
import com.genericdoc.app.ui.viewer.PdfEditorScreen
import com.genericdoc.app.ui.viewer.PdfEditorViewModel

object Routes {
    const val LIBRARY = "library"
    const val CAMERA = "camera"
    const val EDIT = "edit"
    const val PREVIEW = "preview"
    const val SAVE_SHARE = "save_share"
    const val SETTINGS = "settings"
    const val TUTORIAL = "tutorial"
    const val PDF_TOOLS = "pdf_tools"
    const val VIEWER = "viewer/{docId}?query={query}"
    const val PDF_EDITOR = "pdf_editor/{docId}"
    const val SPIKE = "spike"

    fun viewerRoute(docId: Long, query: String = ""): String {
        val encoded = Uri.encode(query)
        return "viewer/$docId?query=$encoded"
    }

    fun pdfEditorRoute(docId: Long): String = "pdf_editor/$docId"
}

private enum class TopDestination(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector,
    val tag: String
) {
    DOCUMENTS(Routes.LIBRARY, R.string.nav_documents, Icons.Rounded.Folder, "nav_documents"),
    SCAN(Routes.CAMERA, R.string.nav_scan, Icons.Rounded.DocumentScanner, "nav_scan"),
    SETTINGS(Routes.SETTINGS, R.string.nav_settings, Icons.Rounded.Settings, "nav_settings")
}

@Composable
fun GenericDocNavHost(
    viewModel: ScanViewModel,
    pdfToolsViewModel: PdfToolsViewModel,
    pendingIncomingPdfUri: Uri?,
    onClearIncomingPdfUri: () -> Unit,
    pendingOpenSpike: Boolean,
    onClearOpenSpike: () -> Unit
) {
    val tutorialLaunchState by viewModel.tutorialAutoCheckFlow.collectAsStateWithLifecycle()
    val scanState by viewModel.uiState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val showBottomBar = currentRoute in TopDestination.entries.map { it.route } &&
        scanState.editingDocumentId == null &&
        !scanState.isPdfAppendMode
    var showDiscardEditForFreshScanDialog by rememberSaveable { mutableStateOf(false) }
    var pendingFreshScanFromBottomBar by rememberSaveable { mutableStateOf(false) }

    val launchFreshScanDestination: (Boolean) -> Unit = { fromBottomBar ->
        if (fromBottomBar) {
            navController.navigate(TopDestination.SCAN.route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        } else {
            navController.navigate(Routes.CAMERA) { launchSingleTop = true }
        }
    }

    val requestStartNewScan: (Boolean) -> Unit = { fromBottomBar ->
        if (viewModel.prepareForFreshScan(confirmDiscard = false)) {
            launchFreshScanDestination(fromBottomBar)
        } else {
            pendingFreshScanFromBottomBar = fromBottomBar
            showDiscardEditForFreshScanDialog = true
        }
    }

    LaunchNavigationEffects(
        navController = navController,
        currentRoute = currentRoute,
        viewModel = viewModel,
        pdfToolsViewModel = pdfToolsViewModel,
        tutorialLaunchState = tutorialLaunchState,
        isOnlineModeEffective = scanState.isOnlineModeEffective,
        pendingIncomingPdfUri = pendingIncomingPdfUri,
        onClearIncomingPdfUri = onClearIncomingPdfUri,
        pendingOpenSpike = pendingOpenSpike,
        onClearOpenSpike = onClearOpenSpike
    )

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                GenericDocBottomBar(
                    currentRoute = currentRoute,
                    onNavigate = { dest ->
                        if (dest == TopDestination.SCAN) {
                            requestStartNewScan(true)
                        } else {
                            navController.navigate(dest.route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.LIBRARY,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            registerPrimaryRoutes(
                navController = navController,
                viewModel = viewModel,
                pdfToolsViewModel = pdfToolsViewModel,
                onRequestStartScan = { requestStartNewScan(false) }
            )
            registerCameraAndEditRoutes(navController, viewModel)
            registerPreviewAndSaveRoutes(navController, viewModel)
            registerUtilityRoutes(navController, viewModel, pdfToolsViewModel)
        }
    }

    if (showDiscardEditForFreshScanDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardEditForFreshScanDialog = false },
            title = { Text(stringResource(R.string.scan_start_discard_edit_title)) },
            text = { Text(stringResource(R.string.scan_start_discard_edit_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showDiscardEditForFreshScanDialog = false
                        viewModel.prepareForFreshScan(confirmDiscard = true)
                        launchFreshScanDestination(pendingFreshScanFromBottomBar)
                    }
                ) {
                    Text(stringResource(R.string.action_discard))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardEditForFreshScanDialog = false }) {
                    Text(stringResource(R.string.action_keep_editing))
                }
            }
        )
    }
    if (scanState.isOnlineModeEffective) {
        scanState.update.availableUpdate?.let { update ->
            UpdateAvailableDialog(
                update = update,
                updateState = scanState.update,
                onDownloadApk = viewModel::downloadAvailableUpdate,
                onCancelDownload = viewModel::cancelUpdateDownload,
                onShareApk = viewModel::shareDownloadedUpdateApk,
                onOpenUrl = viewModel::openUpdateExternalUrl,
                onDismiss = viewModel::dismissUpdateDialog
            )
        }
    }
}

@Composable
private fun UpdateAvailableDialog(
    update: UpdateCheckOutcome.UpdateAvailable,
    updateState: UpdateUiState,
    onDownloadApk: () -> Unit,
    onCancelDownload: () -> Unit,
    onShareApk: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(R.string.update_available_title, update.release.tagName))
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (update.release.notes.isNotBlank()) {
                    Text(
                        text = update.release.notes,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                if (update.compatibleApkAvailable && update.asset != null) {
                    Text(
                        text = stringResource(R.string.update_available_file, update.asset.name),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    update.expectedSha256?.let { sha ->
                        Text(
                            text = stringResource(R.string.update_available_sha256, sha),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (updateState.isDownloading) {
                        val progress = updateState.downloadProgress
                        if (progress != null) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("update_download_progress")
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("update_download_progress")
                            )
                        }
                    }
                    updateState.statusMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                } else {
                    Text(
                        text = stringResource(R.string.update_no_compatible_apk),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            when {
                updateState.isDownloading -> {
                    OutlinedButton(
                        onClick = onCancelDownload,
                        modifier = Modifier.testTag("update_download_cancel_button")
                    ) {
                        Text(stringResource(R.string.pdf_tools_cancel))
                    }
                }
                updateState.downloadedApkPath != null -> {
                    Button(
                        onClick = onShareApk,
                        modifier = Modifier.testTag("update_share_apk_button")
                    ) {
                        Text(stringResource(R.string.update_share_apk_action))
                    }
                }
                update.compatibleApkAvailable && update.asset != null -> {
                    Button(
                        onClick = onDownloadApk,
                        modifier = Modifier.testTag("update_download_button")
                    ) {
                        Text(stringResource(R.string.update_download_action))
                    }
                }
                else -> {
                    Button(
                        onClick = { onOpenUrl(update.release.htmlUrl) },
                        modifier = Modifier.testTag("update_open_releases_button")
                    ) {
                        Text(stringResource(R.string.update_open_releases_action))
                    }
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("update_dismiss_button")
            ) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
private fun LaunchNavigationEffects(
    navController: NavHostController,
    currentRoute: String?,
    viewModel: ScanViewModel,
    pdfToolsViewModel: PdfToolsViewModel,
    tutorialLaunchState: Pair<Boolean, Boolean>,
    isOnlineModeEffective: Boolean,
    pendingIncomingPdfUri: Uri?,
    onClearIncomingPdfUri: () -> Unit,
    pendingOpenSpike: Boolean,
    onClearOpenSpike: () -> Unit
) {
    var autoTutorialChecked by rememberSaveable { mutableStateOf(false) }
    var previousRoute by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(currentRoute) {
        val prev = previousRoute
        val scanFlowRoutes = setOf(Routes.CAMERA, Routes.EDIT, Routes.PREVIEW, Routes.SAVE_SHARE)
        if (prev != null && prev != currentRoute) {
            val latest = viewModel.uiState.value
            if (prev in scanFlowRoutes && currentRoute !in scanFlowRoutes) {
                if (latest.editingDocumentId != null) {
                    viewModel.discardEditingSession()
                } else if (latest.isPdfAppendMode) {
                    viewModel.clearActiveBatch()
                }
            }
            if (prev == Routes.PDF_EDITOR &&
                currentRoute !in setOf(Routes.PDF_EDITOR, Routes.CAMERA, Routes.EDIT, Routes.PREVIEW)
            ) {
                if (latest.isPdfAppendMode) {
                    viewModel.clearActiveBatch()
                }
                viewModel.consumePendingPdfAppendImagePaths()
            }
        }
        if (currentRoute == Routes.LIBRARY || currentRoute == Routes.SETTINGS) {
            val latest = viewModel.uiState.value
            if (latest.editingDocumentId != null) {
                viewModel.discardEditingSession()
            } else if (latest.isPdfAppendMode) {
                viewModel.clearActiveBatch()
            }
        }
        previousRoute = currentRoute
    }

    LaunchedEffect(pendingOpenSpike) {
        if (pendingOpenSpike && BuildConfig.DEBUG && DebugSpikeProvider.isSpikeEnabled) {
            onClearOpenSpike()
            navController.navigate(Routes.SPIKE) { launchSingleTop = true }
        }
    }
    LaunchedEffect(pendingIncomingPdfUri) {
        if (pendingIncomingPdfUri != null) {
            val uri = pendingIncomingPdfUri
            onClearIncomingPdfUri()
            pdfToolsViewModel.selectTool(null)
            pdfToolsViewModel.loadExternalPdfUri(uri)
            navController.navigate(Routes.PDF_TOOLS) { launchSingleTop = true }
        }
    }
    LaunchedEffect(tutorialLaunchState) {
        val (settingsLoaded, tutorialCompleted) = tutorialLaunchState
        if (settingsLoaded && !autoTutorialChecked) {
            autoTutorialChecked = true
            if (pendingIncomingPdfUri == null &&
                !pendingOpenSpike &&
                TutorialLogic.shouldShowTutorialOnLaunch(tutorialCompleted)
            ) {
                navController.navigate(Routes.TUTORIAL) { launchSingleTop = true }
            }
        }
    }
    LaunchedEffect(tutorialLaunchState.first, isOnlineModeEffective) {
        if (tutorialLaunchState.first && isOnlineModeEffective) {
            viewModel.maybeCheckUpdatesOnStartup()
        }
    }
}

private fun NavGraphBuilder.registerPrimaryRoutes(
    navController: NavHostController,
    viewModel: ScanViewModel,
    pdfToolsViewModel: PdfToolsViewModel,
    onRequestStartScan: () -> Unit
) {
    composable(Routes.LIBRARY) {
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        LibraryScreen(
            state = state.library,
            onSearchChange = viewModel::updateLibrarySearch,
            onLoadMoreResults = viewModel::loadMoreLibraryResults,
            onOpenDocument = { docId, query ->
                navController.navigate(Routes.viewerRoute(docId, query)) { launchSingleTop = true }
            },
            onToggleSelect = viewModel::toggleSelectDocument,
            onClearSelection = viewModel::clearSelection,
            onRenameDocument = viewModel::renameLibraryDocument,
            onDeleteDocuments = viewModel::deleteLibraryDocuments,
            onShareDocuments = viewModel::shareLibraryDocuments,
            onStartScan = onRequestStartScan,
            onOpenTools = {
                pdfToolsViewModel.selectTool(null)
                pdfToolsViewModel.clearResultAndError()
                navController.navigate(Routes.PDF_TOOLS) { launchSingleTop = true }
            },
            onOpenMergeTool = {
                pdfToolsViewModel.selectTool(PdfToolType.MERGE_PDFS, openedDirectly = true)
                navController.navigate(Routes.PDF_TOOLS) { launchSingleTop = true }
            },
            onOpenTutorial = { navController.navigate(Routes.TUTORIAL) { launchSingleTop = true } },
            onResumeDraft = {
                viewModel.resumePendingDraft { goToPreview ->
                    navController.navigate(if (goToPreview) Routes.PREVIEW else Routes.EDIT) {
                        launchSingleTop = true
                    }
                }
            },
            onDiscardDraft = viewModel::discardPendingDraft,
            onDismissCelebration = viewModel::dismissFirstSaveCelebration,
            onClearStatusMessage = viewModel::clearLibraryStatusMessage,
            appMode = state.settings.appMode,
            onlineFlavorSupported = state.onlineFlavorSupported,
            onSelectAppMode = viewModel::setAppMode
        )
    }

    composable(Routes.SETTINGS) {
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        SettingsScreen(
            state = state,
            onSelectTheme = viewModel::setThemeMode,
            onSelectCaptureQuality = viewModel::setCaptureQuality,
            onToggleAutoCapture = viewModel::setAutoCaptureEnabled,
            onSelectPdfCompression = viewModel::setPdfCompression,
            onSelectDefaultPageSize = viewModel::setDefaultPageSize,
            onSelectDefaultFormat = viewModel::setDefaultFormat,
            onToggleDefaultOcr = viewModel::setDefaultIncludeOcr,
            onToggleOnlineEnabled = viewModel::setOnlineEnabled,
            onCustomEnhanceUrlChange = viewModel::setCustomEnhanceUrl,
            onToggleGenericDocStamp = viewModel::setGenericDocStampEnabled,
            onOpenTutorial = { navController.navigate(Routes.TUTORIAL) { launchSingleTop = true } },
            onSelectAppMode = viewModel::setAppMode,
            onToggleAutoCheckUpdates = viewModel::setAutoCheckUpdatesEnabled,
            onCheckUpdatesNow = { viewModel.checkForUpdates(manual = true) },
            onCancelUpdateCheck = viewModel::cancelUpdateCheck
        )
    }
}

private fun NavGraphBuilder.registerCameraAndEditRoutes(
    navController: NavHostController,
    viewModel: ScanViewModel
) {
    composable(Routes.CAMERA) {
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        BackHandler(enabled = state.isPdfAppendMode) {
            viewModel.clearActiveBatch()
            navController.popBackStack()
        }
        CameraScreen(
            state = state,
            liveStateFlow = viewModel.cameraLiveState,
            onLiveAnalysisResult = viewModel::updateLiveAnalysis,
            onCaptureBitmap = { bmp -> viewModel.addCapturedPage(bmp) { navController.navigate(Routes.EDIT) } },
            onCaptureUri = { uri -> viewModel.addCapturedUri(uri) { navController.navigate(Routes.EDIT) } },
            onActualResolutionMeasured = viewModel::recordActualCameraResolution,
            onContinueToEdit = { if (state.pages.isNotEmpty()) navController.navigate(Routes.EDIT) },
            onOpenHelp = { navController.navigate(Routes.TUTORIAL) { launchSingleTop = true } },
            onDismissTip = { viewModel.dismissContextualTip("camera") },
            onCycleTheme = {
                val next = when (state.themeMode) {
                    ThemeMode.SYSTEM -> ThemeMode.LIGHT
                    ThemeMode.LIGHT -> ThemeMode.DARK
                    ThemeMode.DARK -> ThemeMode.SYSTEM
                }
                viewModel.setThemeMode(next)
            }
        )
    }

    composable(Routes.EDIT) {
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        EditScreen(
            state = state,
            onSelectPage = viewModel::selectActivePage,
            onDragCorner = viewModel::updateCorner,
            onAutoCrop = viewModel::runAutoCropOnActivePage,
            onRotate = viewModel::rotateActivePage,
            onBrightnessChange = viewModel::setBrightness,
            onContrastChange = viewModel::setContrast,
            onApplySignature = viewModel::setSignatureOnActivePage,
            onApplyWatermark = viewModel::setWatermarkOnActivePage,
            onEnsureOriginalDisplay = viewModel::ensureOriginalDisplayForActivePage,
            onDone = {
                viewModel.applyEditAndRenderPreview {
                    if (!navController.popBackStack(Routes.PREVIEW, inclusive = false)) {
                        navController.navigate(Routes.PREVIEW)
                    }
                }
            },
            onDismissTip = { viewModel.dismissContextualTip("edit") },
            onDismissError = viewModel::dismissUiError,
            onBack = { navController.popBackStack() }
        )
    }
}

private fun NavGraphBuilder.registerPreviewAndSaveRoutes(
    navController: NavHostController,
    viewModel: ScanViewModel
) {
    composable(Routes.PREVIEW) { backStackEntry ->
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        val hasPdfEditorTarget = androidx.compose.runtime.remember(backStackEntry) {
            runCatching {
                navController.getBackStackEntry(Routes.PDF_EDITOR)
                true
            }.getOrDefault(false)
        }
        val abortOrphanPdfAppend: () -> Unit = {
            viewModel.clearActiveBatch()
            navController.navigate(Routes.LIBRARY) {
                popUpTo(navController.graph.findStartDestination().id) { inclusive = false }
                launchSingleTop = true
            }
        }
        PreviewScreen(
            state = state,
            onSelectPage = viewModel::selectActivePage,
            onSelectFilter = viewModel::setFilterPreset,
            onEnhanceOnlineConfirm = viewModel::enhanceActivePageOnline,
            onCancelOnlineEnhance = viewModel::cancelOnlineEnhance,
            onDismissOnlineStatus = viewModel::dismissOnlineStatus,
            onScanAnother = {
                if (!navController.popBackStack(Routes.CAMERA, inclusive = false)) {
                    navController.navigate(Routes.CAMERA) { launchSingleTop = true }
                }
            },
            onGoToSave = {
                if (state.isPdfAppendMode) {
                    if (!hasPdfEditorTarget) {
                        abortOrphanPdfAppend()
                    } else {
                        viewModel.finalizePagesForPdfAppend {
                            if (!navController.popBackStack(Routes.PDF_EDITOR, inclusive = false)) {
                                abortOrphanPdfAppend()
                            }
                        }
                    }
                } else {
                    viewModel.refreshEstimatedFileSize()
                    navController.navigate(Routes.SAVE_SHARE)
                }
            },
            onBack = { navController.popBackStack() },
            onMovePage = viewModel::moveActivePage,
            onDeleteActivePage = viewModel::deleteActivePage,
            onRotateActivePage = viewModel::rotateActivePageAndRenderPreview,
            onAdjustActivePage = { navController.navigate(Routes.EDIT) },
            onImportGallery = { uris ->
                viewModel.addCapturedUris(uris) { navController.navigate(Routes.EDIT) }
            },
            onDiscardEditing = {
                viewModel.discardEditingSession()
                navController.popBackStack()
            },
            hasPdfEditorTarget = hasPdfEditorTarget,
            onAbortOrphanPdfAppend = abortOrphanPdfAppend
        )
    }

    composable(Routes.SAVE_SHARE) {
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        SaveShareScreen(
            state = state,
            onNameChange = viewModel::updateDocumentName,
            onFormatChange = viewModel::updateExportFormat,
            onPageSizeChange = viewModel::updatePageSize,
            onCompressionChange = viewModel::updateExportCompression,
            onOcrToggle = viewModel::updateIncludeOcr,
            onSaveToPhone = {
                val editedId = state.editingDocumentId
                viewModel.saveDocumentToPhone {
                    viewModel.clearActiveBatch()
                    if (editedId != null) {
                        navController.navigate(Routes.viewerRoute(editedId)) {
                            popUpTo(Routes.LIBRARY) { inclusive = false }
                            launchSingleTop = true
                        }
                    } else {
                        navController.navigate(Routes.LIBRARY) {
                            popUpTo(navController.graph.findStartDestination().id) { inclusive = false }
                            launchSingleTop = true
                        }
                    }
                }
            },
            onShare = viewModel::shareDocument,
            onDismissTip = { viewModel.dismissContextualTip("save") },
            onBack = { navController.popBackStack() }
        )
    }
}

private fun NavGraphBuilder.registerUtilityRoutes(
    navController: NavHostController,
    viewModel: ScanViewModel,
    pdfToolsViewModel: PdfToolsViewModel
) {
    composable(Routes.TUTORIAL) {
        TutorialScreen(
            onSkipOrFinish = {
                viewModel.completeTutorial()
                if (!navController.popBackStack()) {
                    navController.navigate(Routes.LIBRARY) { launchSingleTop = true }
                }
            },
            onPracticeSample = {
                viewModel.startPracticeWithSampleDoc {
                    navController.navigate(Routes.EDIT) {
                        popUpTo(Routes.TUTORIAL) { inclusive = true }
                    }
                }
            }
        )
    }

    composable(Routes.PDF_TOOLS) {
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        PdfToolsScreen(
            toolsViewModel = pdfToolsViewModel,
            libraryDocuments = state.library.documents,
            onBack = { navController.popBackStack() }
        )
    }

    composable(
        route = Routes.VIEWER,
        arguments = listOf(
            navArgument("docId") { type = NavType.LongType },
            navArgument("query") {
                type = NavType.StringType
                defaultValue = ""
            }
        )
    ) { backStackEntry ->
        val docId = backStackEntry.arguments?.getLong("docId") ?: 0L
        val query = backStackEntry.arguments?.getString("query").orEmpty()
        val viewerViewModel: DocumentViewerViewModel = viewModel(viewModelStoreOwner = backStackEntry)
        var pendingEditScannedDocId by rememberSaveable { mutableStateOf<Long?>(null) }

        val launchScannedEdit: (Long) -> Unit = { targetId ->
            viewModel.startEditingSavedDocument(
                docId = targetId,
                onReady = { navController.navigate(Routes.PREVIEW) { launchSingleTop = true } },
                onError = {
                    viewerViewModel.showActionMessage(navController.context.getString(R.string.vm_err_edit_no_pages))
                }
            )
        }

        val refreshToken by backStackEntry.savedStateHandle
            .getStateFlow("pdf_edited_refresh", 0L)
            .collectAsStateWithLifecycle()

        DocumentViewerScreen(
            docId = docId,
            initialQuery = query,
            viewModel = viewerViewModel,
            refreshToken = refreshToken,
            onEditDocument = { targetId, kind ->
                when (kind) {
                    DocumentEditKind.SCANNED -> {
                        if (viewModel.hasPendingDraftForEditConflict()) {
                            pendingEditScannedDocId = targetId
                        } else {
                            launchScannedEdit(targetId)
                        }
                    }
                    DocumentEditKind.PDF -> {
                        navController.navigate(Routes.pdfEditorRoute(targetId)) { launchSingleTop = true }
                    }
                    DocumentEditKind.NONE -> Unit
                }
            },
            onBack = { navController.popBackStack() }
        )

        pendingEditScannedDocId?.let { targetId ->
            AlertDialog(
                onDismissRequest = { pendingEditScannedDocId = null },
                title = { Text(stringResource(R.string.edit_draft_conflict_title)) },
                text = { Text(stringResource(R.string.edit_draft_conflict_body)) },
                confirmButton = {
                    Button(
                        onClick = {
                            pendingEditScannedDocId = null
                            launchScannedEdit(targetId)
                        }
                    ) {
                        Text(stringResource(R.string.edit_draft_conflict_confirm))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingEditScannedDocId = null }) {
                        Text(stringResource(R.string.pdf_tools_cancel))
                    }
                }
            )
        }
    }

    composable(
        route = Routes.PDF_EDITOR,
        arguments = listOf(navArgument("docId") { type = NavType.LongType })
    ) { backStackEntry ->
        val docId = backStackEntry.arguments?.getLong("docId") ?: 0L
        val pdfEditorViewModel: PdfEditorViewModel = viewModel(viewModelStoreOwner = backStackEntry)
        val scanState by viewModel.uiState.collectAsStateWithLifecycle()
        var showDraftConflictForScanAppend by rememberSaveable { mutableStateOf(false) }

        val launchScanAppend: () -> Unit = {
            viewModel.startCaptureForPdfAppend()
            navController.navigate(Routes.CAMERA) { launchSingleTop = true }
        }

        PdfEditorScreen(
            docId = docId,
            viewModel = pdfEditorViewModel,
            libraryDocuments = scanState.library.documents,
            pendingScanAppendImages = scanState.pendingPdfAppendImagePaths,
            onConsumeScanAppendImages = viewModel::consumePendingPdfAppendImagePaths,
            onRequestNewScan = {
                if (viewModel.hasPendingDraftForEditConflict()) {
                    showDraftConflictForScanAppend = true
                } else {
                    launchScanAppend()
                }
            },
            onSaved = {
                navController.previousBackStackEntry?.savedStateHandle?.set(
                    "pdf_edited_refresh",
                    System.currentTimeMillis()
                )
                navController.popBackStack()
            },
            onBack = {
                if (pdfEditorViewModel.uiState.value.hasPendingViewerRefresh) {
                    navController.previousBackStackEntry?.savedStateHandle?.set(
                        "pdf_edited_refresh",
                        System.currentTimeMillis()
                    )
                }
                navController.popBackStack()
            }
        )

        if (showDraftConflictForScanAppend) {
            AlertDialog(
                onDismissRequest = { showDraftConflictForScanAppend = false },
                title = { Text(stringResource(R.string.edit_draft_conflict_title)) },
                text = { Text(stringResource(R.string.edit_draft_conflict_body)) },
                confirmButton = {
                    Button(
                        onClick = {
                            showDraftConflictForScanAppend = false
                            launchScanAppend()
                        }
                    ) {
                        Text(stringResource(R.string.edit_draft_conflict_confirm))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDraftConflictForScanAppend = false }) {
                        Text(stringResource(R.string.pdf_tools_cancel))
                    }
                }
            )
        }
    }

    if (BuildConfig.DEBUG && DebugSpikeProvider.isSpikeEnabled) {
        composable(Routes.SPIKE) {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            DebugSpikeProvider.SpikeDestination(
                spike = state.spike,
                availableLangs = state.save.availableLanguages,
                onRunSpike = viewModel::runPhase0Spike,
                onBack = { navController.popBackStack() }
            )
        }
    }
}

@Composable
private fun GenericDocBottomBar(
    currentRoute: String?,
    onNavigate: (TopDestination) -> Unit
) {
    NavigationBar {
        TopDestination.entries.forEach { dest ->
            val label = stringResource(dest.labelRes)
            NavigationBarItem(
                selected = currentRoute == dest.route,
                onClick = { onNavigate(dest) },
                icon = { Icon(imageVector = dest.icon, contentDescription = label) },
                label = { Text(label) },
                alwaysShowLabel = true,
                modifier = Modifier.testTag(dest.tag)
            )
        }
    }
}
