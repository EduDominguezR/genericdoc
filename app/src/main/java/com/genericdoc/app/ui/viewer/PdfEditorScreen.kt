package com.genericdoc.app.ui.viewer

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.genericdoc.app.R
import com.genericdoc.app.data.local.DocumentListItem
import com.genericdoc.app.pdftools.EditablePdfPage
import com.genericdoc.app.ui.components.CenteredRow
import com.genericdoc.app.ui.components.PrimaryGradientButton
import com.genericdoc.app.ui.components.SurfaceCard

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
    ) { uri ->
        if (uri != null) viewModel.preparePdfImportFromDeviceUri(uri)
    }
    val galleryImagesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.importGalleryUris(uris)
    }

    LaunchedEffect(docId) {
        viewModel.loadDocument(docId)
    }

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
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            when (val status = state.status) {
                PdfEditorStatus.Loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }

                PdfEditorStatus.MissingFile -> {
                    PdfEditorMessageState(
                        icon = Icons.Rounded.Description,
                        title = stringResource(R.string.viewer_missing_file_title),
                        body = stringResource(R.string.viewer_missing_file_body),
                        onBack = { viewModel.discardAndCleanup(onBack) }
                    )
                }

                PdfEditorStatus.EncryptedPdf -> {
                    PdfEditorMessageState(
                        icon = Icons.Rounded.Lock,
                        title = stringResource(R.string.viewer_encrypted_title),
                        body = stringResource(R.string.viewer_encrypted_body),
                        onBack = { viewModel.discardAndCleanup(onBack) }
                    )
                }

                is PdfEditorStatus.Error -> {
                    PdfEditorMessageState(
                        icon = Icons.Rounded.Description,
                        title = stringResource(R.string.viewer_error_title),
                        body = status.message,
                        onBack = { viewModel.discardAndCleanup(onBack) }
                    )
                }

                PdfEditorStatus.Ready -> {
                    PdfEditorContent(
                        state = state,
                        showAddMenu = showAddMenu,
                        onShowAddMenuChange = { showAddMenu = it },
                        onToggleSelect = viewModel::toggleSelectPage,
                        onMoveLeft = { viewModel.moveSelectedPages(-1) },
                        onMoveRight = { viewModel.moveSelectedPages(1) },
                        onRotate = viewModel::rotateSelectedPages,
                        onDuplicate = viewModel::duplicateSelectedPages,
                        onRequestDelete = { showDeleteConfirm = true },
                        onAddFromPdf = {
                            showAddMenu = false
                            showPdfSourceChooser = true
                        },
                        onAddFromImages = {
                            showAddMenu = false
                            galleryImagesLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onAddFromScan = {
                            showAddMenu = false
                            onRequestNewScan()
                        }
                    )
                }
            }
        }
    }

    if (showPdfSourceChooser) {
        AlertDialog(
            onDismissRequest = { showPdfSourceChooser = false },
            title = { Text(stringResource(R.string.pdf_editor_pick_pdf_source_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = {
                            showPdfSourceChooser = false
                            devicePdfLauncher.launch(arrayOf("application/pdf"))
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.pdf_editor_pick_device_pdf))
                    }
                    OutlinedButton(
                        onClick = {
                            showPdfSourceChooser = false
                            showLibraryPicker = true
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.pdf_editor_pick_library_pdf))
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showPdfSourceChooser = false }) {
                    Text(stringResource(R.string.pdf_tools_cancel))
                }
            }
        )
    }

    if (showLibraryPicker) {
        PdfEditorLibraryPickerDialog(
            documents = libraryDocuments,
            onPick = { doc ->
                showLibraryPicker = false
                viewModel.preparePdfImportFromLibrary(doc)
            },
            onDismiss = { showLibraryPicker = false }
        )
    }

    state.pendingRangeImport?.let { pending ->
        AlertDialog(
            onDismissRequest = viewModel::cancelPendingRangeImport,
            title = { Text(stringResource(R.string.pdf_editor_range_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        stringResource(
                            R.string.pdf_editor_range_body,
                            pending.displayName,
                            pending.totalPages
                        )
                    )
                    OutlinedTextField(
                        value = pending.rangeInput,
                        onValueChange = viewModel::updatePendingRangeInput,
                        label = { Text(stringResource(R.string.pdf_tools_pages_range_label)) },
                        singleLine = true,
                        isError = pending.errorMessage != null,
                        modifier = Modifier.fillMaxWidth().testTag("pdf_editor_range_input")
                    )
                    pending.errorMessage?.let { err ->
                        Text(
                            text = err,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = viewModel::confirmPendingRangeImport) {
                    Text(stringResource(R.string.pdf_editor_import))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelPendingRangeImport) {
                    Text(stringResource(R.string.pdf_tools_cancel))
                }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.pdf_editor_delete_selected_title)) },
            text = {
                Text(stringResource(R.string.pdf_editor_delete_selected_body, state.selectedUids.size))
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        viewModel.deleteSelectedPages()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = Color.White
                    )
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(R.string.pdf_tools_cancel))
                }
            }
        )
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            title = { Text(stringResource(R.string.edit_discard_changes_title)) },
            text = { Text(stringResource(R.string.edit_discard_changes_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showDiscardConfirm = false
                        viewModel.discardAndCleanup(onBack)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = Color.White
                    )
                ) {
                    Text(stringResource(R.string.action_discard))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirm = false }) {
                    Text(stringResource(R.string.action_keep_editing))
                }
            }
        )
    }
}

@Composable
private fun PdfEditorTopBar(
    title: String,
    canSave: Boolean,
    onBack: () -> Unit,
    onSaveDownloads: () -> Unit,
    onSaveChanges: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        CenteredRow(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            spacing = 4.dp
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("pdf_editor_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.pdf_editor_title),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onSaveDownloads,
                enabled = canSave,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("pdf_editor_save_downloads_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = stringResource(R.string.pdf_editor_save_downloads)
                )
            }
            TextButton(
                onClick = onSaveChanges,
                enabled = canSave,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("pdf_editor_save_button")
            ) {
                Text(stringResource(R.string.action_save), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun PdfEditorContent(
    state: PdfEditorUiState,
    showAddMenu: Boolean,
    onShowAddMenuChange: (Boolean) -> Unit,
    onToggleSelect: (Long) -> Unit,
    onMoveLeft: () -> Unit,
    onMoveRight: () -> Unit,
    onRotate: () -> Unit,
    onDuplicate: () -> Unit,
    onRequestDelete: () -> Unit,
    onAddFromPdf: () -> Unit,
    onAddFromImages: () -> Unit,
    onAddFromScan: () -> Unit
) {
    val selectedCount = state.selectedUids.size
    val canEditSelection = selectedCount > 0 && !state.isBusy
    val canDeleteSelection = canEditSelection && state.pages.size - selectedCount >= 1

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 720.dp)
    ) {
        if (state.isBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            if (state.busyMessage.isNotBlank()) {
                Text(
                    text = state.busyMessage,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
        }

        SurfaceCard(
            cornerRadius = 12.dp,
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = if (selectedCount > 0) {
                    stringResource(R.string.pdf_editor_selected_count, selectedCount)
                } else {
                    stringResource(R.string.pdf_editor_downloads_notice)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }

        CenteredRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 2.dp),
            spacing = 2.dp
        ) {
            IconButton(
                onClick = onMoveLeft,
                enabled = canEditSelection,
                modifier = Modifier.minimumInteractiveComponentSize().testTag("pdf_editor_move_left_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_move_left_cd))
            }
            IconButton(
                onClick = onMoveRight,
                enabled = canEditSelection,
                modifier = Modifier.minimumInteractiveComponentSize().testTag("pdf_editor_move_right_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = stringResource(R.string.action_move_right_cd))
            }
            IconButton(
                onClick = onRotate,
                enabled = canEditSelection,
                modifier = Modifier.minimumInteractiveComponentSize().testTag("pdf_editor_rotate_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.RotateRight, contentDescription = stringResource(R.string.action_rotate))
            }
            IconButton(
                onClick = onDuplicate,
                enabled = canEditSelection,
                modifier = Modifier.minimumInteractiveComponentSize().testTag("pdf_editor_duplicate_button")
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = stringResource(R.string.pdf_editor_duplicate))
            }
            Spacer(Modifier.weight(1f))
            IconButton(
                onClick = onRequestDelete,
                enabled = canDeleteSelection,
                modifier = Modifier.minimumInteractiveComponentSize().testTag("pdf_editor_delete_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.action_delete_page),
                    tint = if (canDeleteSelection) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                )
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 148.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            itemsIndexed(
                items = state.pages,
                key = { _, page -> page.uid }
            ) { index, page ->
                PdfEditorPageTile(
                    index = index,
                    page = page,
                    isSelected = page.uid in state.selectedUids,
                    thumbnail = state.thumbnails[page.uid],
                    onToggleSelect = { onToggleSelect(page.uid) }
                )
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                PrimaryGradientButton(
                    text = stringResource(R.string.pdf_editor_add_pages),
                    icon = Icons.Rounded.Add,
                    enabled = !state.isBusy,
                    onClick = { onShowAddMenuChange(true) },
                    modifier = Modifier.testTag("pdf_editor_add_pages_button")
                )
                DropdownMenu(
                    expanded = showAddMenu,
                    onDismissRequest = { onShowAddMenuChange(false) }
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.pdf_editor_add_from_pdf)) },
                        leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, contentDescription = null) },
                        onClick = onAddFromPdf
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.pdf_editor_add_from_images)) },
                        leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, contentDescription = null) },
                        onClick = onAddFromImages
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.pdf_editor_add_from_scan)) },
                        leadingIcon = { Icon(Icons.Rounded.AddAPhoto, contentDescription = null) },
                        onClick = onAddFromScan
                    )
                }
            }
        }
    }
}

@Composable
private fun PdfEditorPageTile(
    index: Int,
    page: EditablePdfPage,
    isSelected: Boolean,
    thumbnail: android.graphics.Bitmap?,
    onToggleSelect: () -> Unit
) {
    val border = if (isSelected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = border,
        tonalElevation = if (isSelected) 4.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggleSelect)
            .testTag("pdf_editor_page_card_$index")
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.75f)
                    .clip(RoundedCornerShape(10.dp))
                    .clipToBounds()
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                val bmp = thumbnail?.takeIf { !it.isRecycled }
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = stringResource(
                            if (isSelected) R.string.pdf_editor_page_selected_cd else R.string.pdf_editor_page_unselected_cd,
                            index + 1
                        ),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                rotationZ = page.additionalRotationDegrees.toFloat()
                            }
                    )
                } else {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                }

                if (isSelected) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(24.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.pdf_editor_page_number, index + 1),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun PdfEditorLibraryPickerDialog(
    documents: List<DocumentListItem>,
    onPick: (DocumentListItem) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pdf_tools_pick_from_library)) },
        text = {
            if (documents.isEmpty()) {
                Text(stringResource(R.string.pdf_tools_no_saved_docs))
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(documents, key = { it.id }) { doc ->
                        SurfaceCard(
                            cornerRadius = 12.dp,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth().clickable { onPick(doc) }
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(doc.title, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = stringResource(
                                        R.string.pdf_tools_doc_meta,
                                        doc.pageCount,
                                        doc.exportFormat
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.pdf_tools_cancel))
            }
        }
    )
}

@Composable
private fun PdfEditorMessageState(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(48.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(text = title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.action_close))
        }
    }
}
