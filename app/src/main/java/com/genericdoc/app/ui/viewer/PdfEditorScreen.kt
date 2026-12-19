package com.genericdoc.app.ui.viewer

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.genericdoc.app.R
import com.genericdoc.app.data.local.DocumentListItem

@Composable
fun PdfEditorScreen(
    docId: Long,
    viewModel: PdfEditorViewModel,
    libraryDocuments: List<DocumentListItem>,
    pendingScanAppendImages: List<String>,
    onConsumeScanAppendImages: () -> Unit,
    onRequestNewScan: () -> Unit,
    onSaved: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    var showAddMenu by remember { mutableStateOf(false) }
    var showPdfSourceChooser by remember { mutableStateOf(false) }
    var showLibraryPicker by remember { mutableStateOf(false) }

    val devicePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) viewModel.preparePdfImportFromDeviceUri(uri) }
    val galleryImagesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
    ) { uris -> if (uris.isNotEmpty()) viewModel.importGalleryUris(uris) }

    LaunchedEffect(docId) { viewModel.loadDocument(docId) }
    LaunchedEffect(pendingScanAppendImages) {
        if (pendingScanAppendImages.isNotEmpty()) {
            viewModel.appendScannedImageFiles(pendingScanAppendImages)
            onConsumeScanAppendImages()
        }
    }
    LaunchedEffect(state.actionMessage) {
        val msg = state.actionMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearActionMessage()
        }
    }

    val handleBack: () -> Unit = {
        when {
            showLibraryPicker -> showLibraryPicker = false
            showPdfSourceChooser -> showPdfSourceChooser = false
            state.pendingRangeImport != null -> viewModel.cancelPendingRangeImport()
            state.hasUnsavedChanges -> showDiscardConfirm = true
            else -> viewModel.discardAndCleanup(onBack)
        }
    }
    BackHandler(onBack = handleBack)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            PdfEditorTopBar(
                title = state.title.ifBlank { stringResource(R.string.pdf_editor_title) },
                canSave = state.status == PdfEditorStatus.Ready && !state.isBusy && state.pages.isNotEmpty(),
                onBack = handleBack,
                onSaveDownloads = viewModel::saveCopyToDownloads,
                onSaveChanges = { viewModel.saveChanges(onSaved) }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(innerPadding).navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            when (val status = state.status) {
                PdfEditorStatus.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                PdfEditorStatus.MissingFile -> PdfEditorMessageState(
                    icon = Icons.Rounded.Description,
                    title = stringResource(R.string.viewer_missing_file_title),
                    body = stringResource(R.string.viewer_missing_file_body),
                    onBack = { viewModel.discardAndCleanup(onBack) }
                )
                PdfEditorStatus.EncryptedPdf -> PdfEditorMessageState(
                    icon = Icons.Rounded.Lock,
                    title = stringResource(R.string.viewer_encrypted_title),
                    body = stringResource(R.string.viewer_encrypted_body),
                    onBack = { viewModel.discardAndCleanup(onBack) }
                )
                is PdfEditorStatus.Error -> PdfEditorMessageState(
                    icon = Icons.Rounded.Description,
                    title = stringResource(R.string.viewer_error_title),
                    body = status.message,
                    onBack = { viewModel.discardAndCleanup(onBack) }
                )
                PdfEditorStatus.Ready -> PdfEditorContent(
                    state = state,
                    showAddMenu = showAddMenu,
                    onShowAddMenuChange = { showAddMenu = it },
                    onToggleSelect = viewModel::toggleSelectPage,
                    onMoveLeft = { viewModel.moveSelectedPages(-1) },
                    onMoveRight = { viewModel.moveSelectedPages(1) },
                    onRotate = viewModel::rotateSelectedPages,
                    onDuplicate = viewModel::duplicateSelectedPages,
                    onRequestDelete = { showDeleteConfirm = true },
                    onAddFromPdf = { showAddMenu = false; showPdfSourceChooser = true },
                    onAddFromImages = {
                        showAddMenu = false
                        galleryImagesLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onAddFromScan = { showAddMenu = false; onRequestNewScan() }
                )
            }
        }
    }

    PdfEditorDialogs(
        state = state,
        libraryDocuments = libraryDocuments,
        showPdfSourceChooser = showPdfSourceChooser,
        showLibraryPicker = showLibraryPicker,
        showDeleteConfirm = showDeleteConfirm,
        showDiscardConfirm = showDiscardConfirm,
        onDismissPdfSource = { showPdfSourceChooser = false },
        onPickDevicePdf = { showPdfSourceChooser = false; devicePdfLauncher.launch(arrayOf("application/pdf")) },
        onOpenLibraryPicker = { showPdfSourceChooser = false; showLibraryPicker = true },
        onDismissLibraryPicker = { showLibraryPicker = false },
        onPickLibraryDoc = { doc -> showLibraryPicker = false; viewModel.preparePdfImportFromLibrary(doc) },
        onUpdateRangeInput = viewModel::updatePendingRangeInput,
        onConfirmRange = viewModel::confirmPendingRangeImport,
        onCancelRange = viewModel::cancelPendingRangeImport,
        onConfirmDelete = { showDeleteConfirm = false; viewModel.deleteSelectedPages() },
        onDismissDelete = { showDeleteConfirm = false },
        onConfirmDiscard = { showDiscardConfirm = false; viewModel.discardAndCleanup(onBack) },
        onDismissDiscard = { showDiscardConfirm = false }
    )
}

@Composable
private fun PdfEditorDialogs(
    state: PdfEditorUiState,
    libraryDocuments: List<DocumentListItem>,
    showPdfSourceChooser: Boolean,
    showLibraryPicker: Boolean,
    showDeleteConfirm: Boolean,
    showDiscardConfirm: Boolean,
    onDismissPdfSource: () -> Unit,
    onPickDevicePdf: () -> Unit,
    onOpenLibraryPicker: () -> Unit,
    onDismissLibraryPicker: () -> Unit,
    onPickLibraryDoc: (DocumentListItem) -> Unit,
    onUpdateRangeInput: (String) -> Unit,
    onConfirmRange: () -> Unit,
    onCancelRange: () -> Unit,
    onConfirmDelete: () -> Unit,
    onDismissDelete: () -> Unit,
    onConfirmDiscard: () -> Unit,
    onDismissDiscard: () -> Unit
) {
    if (showPdfSourceChooser) {
        AlertDialog(
            onDismissRequest = onDismissPdfSource,
            title = { Text(stringResource(R.string.pdf_editor_pick_pdf_source_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onPickDevicePdf, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.pdf_editor_pick_device_pdf))
                    }
                    OutlinedButton(onClick = onOpenLibraryPicker, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.pdf_editor_pick_library_pdf))
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = onDismissPdfSource) { Text(stringResource(R.string.pdf_tools_cancel)) } }
        )
    }
    if (showLibraryPicker) {
        PdfEditorLibraryPickerDialog(documents = libraryDocuments, onPick = onPickLibraryDoc, onDismiss = onDismissLibraryPicker)
    }
    state.pendingRangeImport?.let { pending ->
        AlertDialog(
            onDismissRequest = onCancelRange,
            title = { Text(stringResource(R.string.pdf_editor_range_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.pdf_editor_range_body, pending.displayName, pending.totalPages))
                    OutlinedTextField(
                        value = pending.rangeInput,
                        onValueChange = onUpdateRangeInput,
                        label = { Text(stringResource(R.string.pdf_tools_pages_range_label)) },
                        singleLine = true,
                        isError = pending.errorMessage != null,
                        modifier = Modifier.fillMaxWidth().testTag("pdf_editor_range_input")
                    )
                    pending.errorMessage?.let { err ->
                        Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = { Button(onClick = onConfirmRange) { Text(stringResource(R.string.pdf_editor_import)) } },
            dismissButton = { TextButton(onClick = onCancelRange) { Text(stringResource(R.string.pdf_tools_cancel)) } }
        )
    }
    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = onDismissDelete,
            title = { Text(stringResource(R.string.pdf_editor_delete_selected_title)) },
            text = { Text(stringResource(R.string.pdf_editor_delete_selected_body, state.selectedUids.size)) },
            confirmButton = {
                Button(
                    onClick = onConfirmDelete,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = Color.White)
                ) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton(onClick = onDismissDelete) { Text(stringResource(R.string.pdf_tools_cancel)) } }
        )
    }
    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = onDismissDiscard,
            title = { Text(stringResource(R.string.edit_discard_changes_title)) },
            text = { Text(stringResource(R.string.edit_discard_changes_body)) },
            confirmButton = {
                Button(
                    onClick = onConfirmDiscard,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = Color.White)
                ) { Text(stringResource(R.string.action_discard)) }
            },
            dismissButton = { TextButton(onClick = onDismissDiscard) { Text(stringResource(R.string.action_keep_editing)) } }
        )
    }
}
