package com.genericdoc.app.ui.navigation.routes

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.genericdoc.app.R
import com.genericdoc.app.ui.navigation.Routes
import com.genericdoc.app.ui.scan.ScanViewModel
import com.genericdoc.app.ui.viewer.DocumentEditKind
import com.genericdoc.app.ui.viewer.DocumentViewerScreen
import com.genericdoc.app.ui.viewer.DocumentViewerViewModel
import com.genericdoc.app.ui.viewer.PdfEditorScreen
import com.genericdoc.app.ui.viewer.PdfEditorViewModel

internal fun NavGraphBuilder.registerViewerRoutes(
    navController: NavHostController,
    viewModel: ScanViewModel
) {
    composable(
        route = Routes.VIEWER,
        arguments = listOf(
            navArgument("docId") { type = NavType.LongType },
            navArgument("query") { type = NavType.StringType; defaultValue = "" }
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
                        if (viewModel.hasPendingDraftForEditConflict()) pendingEditScannedDocId = targetId
                        else launchScannedEdit(targetId)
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
            DraftConflictDialog(
                onConfirm = { pendingEditScannedDocId = null; launchScannedEdit(targetId) },
                onDismiss = { pendingEditScannedDocId = null }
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
                if (viewModel.hasPendingDraftForEditConflict()) showDraftConflictForScanAppend = true
                else launchScanAppend()
            },
            onSaved = {
                navController.previousBackStackEntry?.savedStateHandle?.set("pdf_edited_refresh", System.currentTimeMillis())
                navController.popBackStack()
            },
            onBack = {
                if (pdfEditorViewModel.uiState.value.hasPendingViewerRefresh) {
                    navController.previousBackStackEntry?.savedStateHandle?.set("pdf_edited_refresh", System.currentTimeMillis())
                }
                navController.popBackStack()
            }
        )

        if (showDraftConflictForScanAppend) {
            DraftConflictDialog(
                onConfirm = { showDraftConflictForScanAppend = false; launchScanAppend() },
                onDismiss = { showDraftConflictForScanAppend = false }
            )
        }
    }
}

@Composable
private fun DraftConflictDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.edit_draft_conflict_title)) },
        text = { Text(stringResource(R.string.edit_draft_conflict_body)) },
        confirmButton = {
            Button(onClick = onConfirm) { Text(stringResource(R.string.edit_draft_conflict_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.pdf_tools_cancel)) }
        }
    )
}
