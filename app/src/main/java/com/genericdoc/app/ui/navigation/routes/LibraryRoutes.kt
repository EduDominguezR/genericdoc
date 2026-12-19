package com.genericdoc.app.ui.navigation.routes

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import com.genericdoc.app.pdftools.PdfToolType
import com.genericdoc.app.pdftools.PdfToolsViewModel
import com.genericdoc.app.ui.library.LibraryScreen
import com.genericdoc.app.ui.navigation.Routes
import com.genericdoc.app.ui.scan.ScanViewModel

internal fun NavGraphBuilder.registerLibraryRoute(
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
            onSelectAppMode = viewModel::setAppMode
        )
    }
}
