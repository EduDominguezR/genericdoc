package com.genericdoc.app.ui.navigation.routes

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import com.genericdoc.app.ui.navigation.Routes
import com.genericdoc.app.ui.scan.CameraScreen
import com.genericdoc.app.ui.scan.EditScreen
import com.genericdoc.app.ui.scan.PreviewScreen
import com.genericdoc.app.ui.scan.SaveShareScreen
import com.genericdoc.app.ui.scan.ScanViewModel
import com.genericdoc.app.ui.theme.ThemeMode

internal fun NavGraphBuilder.registerScanRoutes(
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
            },
            onToggleAutoAdjust = { viewModel.setAutoAdjustEnabled(!state.settings.autoAdjustEnabled) }
        )
    }

    composable(Routes.EDIT) {
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        EditScreen(
            state = state,
            onSelectPage = viewModel::selectActivePage,
            onDragCorner = viewModel::updateCorner,
            onAutoCrop = viewModel::runAutoCropOnActivePage,
            onAutoAdjust = viewModel::runAutoAdjustOnActivePage,
            onRestoreOriginal = viewModel::restoreOriginalOnActivePage,
            onRotate = viewModel::rotateActivePage,
            onRotateLeft = viewModel::rotateActivePageLeft,
            onFlipHorizontal = viewModel::flipActivePageHorizontal,
            onBrightnessChange = viewModel::setBrightness,
            onContrastChange = viewModel::setContrast,
            onSharpnessChange = viewModel::setSharpness,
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

    composable(Routes.PREVIEW) { backStackEntry ->
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        val hasPdfEditorTarget = remember(backStackEntry) {
            runCatching { navController.getBackStackEntry(Routes.PDF_EDITOR); true }.getOrDefault(false)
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
            onIntensityChange = viewModel::setFilterIntensity,
            onApplyFilterToAll = viewModel::applyFilterToAllPages,
            onGenerateFilterThumbnail = viewModel::generateFilterThumbnail,
            onScanAnother = {
                if (!navController.popBackStack(Routes.CAMERA, inclusive = false)) {
                    navController.navigate(Routes.CAMERA) { launchSingleTop = true }
                }
            },
            onGoToSave = {
                if (state.isPdfAppendMode) {
                    if (!hasPdfEditorTarget) abortOrphanPdfAppend()
                    else viewModel.finalizePagesForPdfAppend {
                        if (!navController.popBackStack(Routes.PDF_EDITOR, inclusive = false)) {
                            abortOrphanPdfAppend()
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
