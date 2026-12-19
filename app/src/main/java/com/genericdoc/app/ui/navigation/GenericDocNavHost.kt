package com.genericdoc.app.ui.navigation

import android.net.Uri
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.genericdoc.app.BuildConfig
import com.genericdoc.app.R
import com.genericdoc.app.pdftools.PdfToolsViewModel
import com.genericdoc.app.ui.navigation.routes.registerLibraryRoute
import com.genericdoc.app.ui.navigation.routes.registerScanRoutes
import com.genericdoc.app.ui.navigation.routes.registerSettingsRoute
import com.genericdoc.app.ui.navigation.routes.registerToolsRoutes
import com.genericdoc.app.ui.navigation.routes.registerViewerRoutes
import com.genericdoc.app.ui.scan.ScanViewModel
import com.genericdoc.app.ui.spike.DebugSpikeProvider
import com.genericdoc.app.ui.tutorial.TutorialLogic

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

    fun viewerRoute(docId: Long, query: String = ""): String =
        "viewer/$docId?query=${Uri.encode(query)}"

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
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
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
        pendingIncomingPdfUri = pendingIncomingPdfUri,
        onClearIncomingPdfUri = onClearIncomingPdfUri,
        pendingOpenSpike = pendingOpenSpike,
        onClearOpenSpike = onClearOpenSpike
    )
    ObserveResumeForPendingInstall(onResume = viewModel::onAppResumedForUpdateInstall)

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
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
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
            modifier = Modifier.fillMaxSize().padding(innerPadding)
        ) {
            registerLibraryRoute(navController, viewModel, pdfToolsViewModel) { requestStartNewScan(false) }
            registerSettingsRoute(navController, viewModel)
            registerScanRoutes(navController, viewModel)
            registerViewerRoutes(navController, viewModel)
            registerToolsRoutes(navController, viewModel, pdfToolsViewModel)
        }
    }

    if (showDiscardEditForFreshScanDialog) {
        DiscardEditForFreshScanDialog(
            onConfirmDiscard = {
                showDiscardEditForFreshScanDialog = false
                viewModel.prepareForFreshScan(confirmDiscard = true)
                launchFreshScanDestination(pendingFreshScanFromBottomBar)
            },
            onKeepEditing = { showDiscardEditForFreshScanDialog = false }
        )
    }

    val updateState = scanState.update
    if (updateState.showNoConnectionDialog) {
        UpdateNoConnectionDialog(
            message = updateState.statusMessage?.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.update_no_connection_body),
            onOpenWifiSettings = viewModel::openWifiSettings,
            onDismiss = viewModel::dismissNoConnectionDialog
        )
    }
    if (updateState.showMeteredCheckConfirm) {
        UpdateMeteredCheckConfirmDialog(
            onContinue = viewModel::confirmMeteredCheck,
            onCancel = viewModel::dismissMeteredCheck
        )
    }
    updateState.availableUpdate?.let { update ->
        UpdateAvailableDialog(
            update = update,
            updateState = updateState,
            onDownloadApk = viewModel::downloadAvailableUpdate,
            onCancelDownload = viewModel::cancelUpdateDownload,
            onInstallPendingApk = viewModel::installPendingUpdateApk,
            onOpenInstallSettings = viewModel::openUnknownSourcesSettings,
            onOpenUrl = viewModel::openUpdateExternalUrl,
            onDismiss = viewModel::dismissUpdateDialog
        )
    }
    if (updateState.showMeteredDownloadConfirm) {
        UpdateMeteredDownloadConfirmDialog(
            sizeBytes = updateState.meteredDownloadSizeBytes,
            onDownloadNow = viewModel::confirmMeteredDownload,
            onWaitForWifi = viewModel::dismissMeteredDownload
        )
    }
    if (updateState.showMidDownloadMeteredPrompt) {
        UpdateMidDownloadMeteredDialog(
            sizeBytes = updateState.meteredDownloadSizeBytes,
            onContinueMetered = viewModel::confirmMidDownloadMetered,
            onWaitForWifi = viewModel::dismissMidDownloadMetered
        )
    }
}

@Composable
private fun ObserveResumeForPendingInstall(onResume: () -> Unit) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) onResume()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

@Composable
private fun LaunchNavigationEffects(
    navController: NavHostController,
    currentRoute: String?,
    viewModel: ScanViewModel,
    pdfToolsViewModel: PdfToolsViewModel,
    tutorialLaunchState: Pair<Boolean, Boolean>,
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
                if (latest.editingDocumentId != null) viewModel.discardEditingSession()
                else if (latest.isPdfAppendMode) viewModel.clearActiveBatch()
            }
            if (prev == Routes.PDF_EDITOR &&
                currentRoute !in setOf(Routes.PDF_EDITOR, Routes.CAMERA, Routes.EDIT, Routes.PREVIEW)
            ) {
                if (latest.isPdfAppendMode) viewModel.clearActiveBatch()
                viewModel.consumePendingPdfAppendImagePaths()
            }
        }
        if (currentRoute == Routes.LIBRARY || currentRoute == Routes.SETTINGS) {
            val latest = viewModel.uiState.value
            if (latest.editingDocumentId != null) viewModel.discardEditingSession()
            else if (latest.isPdfAppendMode) viewModel.clearActiveBatch()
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
            if (pendingIncomingPdfUri == null && !pendingOpenSpike &&
                TutorialLogic.shouldShowTutorialOnLaunch(tutorialCompleted)
            ) {
                navController.navigate(Routes.TUTORIAL) { launchSingleTop = true }
            }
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
