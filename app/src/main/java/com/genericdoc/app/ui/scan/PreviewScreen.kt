package com.genericdoc.app.ui.scan

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Filter
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.genericdoc.app.R
import com.genericdoc.app.ui.components.CenteredRow
import com.genericdoc.app.ui.components.GenericDocTopBar
import com.genericdoc.app.ui.components.PageChipsRow
import com.genericdoc.app.ui.components.PrimaryGradientButton
import com.genericdoc.app.ui.components.SectionBadgeHeader
import com.genericdoc.app.ui.components.SegmentedOptionRow
import com.genericdoc.app.ui.components.SurfaceCard
import com.genericdoc.app.ui.theme.AmberWarning
import com.genericdoc.app.vision.FilterPreset

@Composable
fun PreviewScreen(
    state: ScanUiState,
    onSelectPage: (Int) -> Unit,
    onSelectFilter: (FilterPreset) -> Unit,
    onEnhanceOnlineConfirm: () -> Unit,
    onCancelOnlineEnhance: () -> Unit,
    onDismissOnlineStatus: () -> Unit,
    onScanAnother: () -> Unit,
    onGoToSave: () -> Unit,
    onBack: () -> Unit,
    onMovePage: (Int) -> Unit = {},
    onDeleteActivePage: () -> Unit = {},
    onRotateActivePage: () -> Unit = {},
    onAdjustActivePage: () -> Unit = {},
    onImportGallery: (List<Uri>) -> Unit = {},
    onDiscardEditing: () -> Unit = onBack,
    hasPdfEditorTarget: Boolean = true,
    onAbortOrphanPdfAppend: () -> Unit = {}
) {
    val page = state.activePage
    val displayBitmap = page?.displayBitmap?.takeIf { !it.isRecycled }
    var showOnlineSendConfirm by remember(page?.id) { mutableStateOf(false) }
    var showDeletePageConfirm by remember { mutableStateOf(false) }
    var showDiscardEditConfirm by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(state.isPdfAppendMode, hasPdfEditorTarget) {
        if (state.isPdfAppendMode && !hasPdfEditorTarget) {
            onAbortOrphanPdfAppend()
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
    ) { uris ->
        if (uris.isNotEmpty()) {
            onImportGallery(uris)
        }
    }

    val handleBack: () -> Unit = {
        if (state.editingDocumentId != null) {
            if (state.hasUnsavedEditChanges) {
                showDiscardEditConfirm = true
            } else {
                onDiscardEditing()
            }
        } else {
            onBack()
        }
    }

    BackHandler(enabled = state.editingDocumentId != null) {
        handleBack()
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .statusBarsPadding()
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            GenericDocTopBar(
                title = stringResource(R.string.preview_title_pages, state.pages.size),
                onBack = handleBack
            )

            if (state.isConnectionActive) {
                PreviewConnectionBanner(
                    isEnhancingOnline = state.isEnhancingOnline,
                    onCancelOnlineEnhance = onCancelOnlineEnhance
                )
            }

            if (state.pages.size > 1) {
                PageChipsRow(
                    pageCount = state.pages.size,
                    activePageIndex = state.activePageIndex,
                    onSelectPage = onSelectPage
                )
            }

            if (state.pages.isNotEmpty()) {
                PreviewPageActionsRow(
                    activeIndex = state.activePageIndex,
                    pageCount = state.pages.size,
                    isBusy = state.isProcessingPage,
                    onMoveLeft = { onMovePage(-1) },
                    onMoveRight = { onMovePage(1) },
                    onRotate = onRotateActivePage,
                    onAdjust = onAdjustActivePage,
                    onRequestDelete = { showDeletePageConfirm = true }
                )
            }

            PreviewImageStage(
                displayBitmap = displayBitmap,
                isBusy = state.isProcessingPage || state.isEnhancingOnline,
                modifier = Modifier.weight(1f)
            )

            PreviewControlsSheet(
                state = state,
                selectedFilter = page?.filterPreset ?: FilterPreset.ENHANCED,
                displayBitmap = displayBitmap,
                showOnlineSendConfirm = showOnlineSendConfirm,
                onShowOnlineConfirmChange = { showOnlineSendConfirm = it },
                onSelectFilter = onSelectFilter,
                onEnhanceOnlineConfirm = onEnhanceOnlineConfirm,
                onDismissOnlineStatus = onDismissOnlineStatus,
                onScanAnother = onScanAnother,
                onImportGallery = {
                    galleryLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onGoToSave = onGoToSave
            )
        }
    }

    if (showDeletePageConfirm) {
        AlertDialog(
            onDismissRequest = { showDeletePageConfirm = false },
            title = { Text(stringResource(R.string.edit_delete_page_title)) },
            text = { Text(stringResource(R.string.edit_delete_page_body, state.activePageIndex + 1)) },
            confirmButton = {
                Button(
                    onClick = {
                        showDeletePageConfirm = false
                        onDeleteActivePage()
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
                TextButton(onClick = { showDeletePageConfirm = false }) {
                    Text(stringResource(R.string.pdf_tools_cancel))
                }
            }
        )
    }

    if (showDiscardEditConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardEditConfirm = false },
            title = { Text(stringResource(R.string.edit_discard_changes_title)) },
            text = { Text(stringResource(R.string.edit_discard_changes_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showDiscardEditConfirm = false
                        onDiscardEditing()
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
                TextButton(onClick = { showDiscardEditConfirm = false }) {
                    Text(stringResource(R.string.action_keep_editing))
                }
            }
        )
    }
}

@Composable
private fun PreviewPageActionsRow(
    activeIndex: Int,
    pageCount: Int,
    isBusy: Boolean,
    onMoveLeft: () -> Unit,
    onMoveRight: () -> Unit,
    onRotate: () -> Unit,
    onAdjust: () -> Unit,
    onRequestDelete: () -> Unit
) {
    CenteredRow(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 600.dp)
            .padding(horizontal = 16.dp, vertical = 2.dp),
        spacing = 4.dp
    ) {
        IconButton(
            onClick = onMoveLeft,
            enabled = !isBusy && activeIndex > 0,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("preview_move_left_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.action_move_left_cd)
            )
        }
        IconButton(
            onClick = onMoveRight,
            enabled = !isBusy && activeIndex < pageCount - 1,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("preview_move_right_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = stringResource(R.string.action_move_right_cd)
            )
        }
        IconButton(
            onClick = onRotate,
            enabled = !isBusy,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("preview_rotate_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.RotateRight,
                contentDescription = stringResource(R.string.action_rotate)
            )
        }
        OutlinedButton(
            onClick = onAdjust,
            enabled = !isBusy,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("preview_adjust_page_button")
        ) {
            Icon(Icons.Rounded.Crop, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.action_adjust_page), maxLines = 1)
        }
        IconButton(
            onClick = onRequestDelete,
            enabled = !isBusy && pageCount > 1,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("preview_delete_page_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = stringResource(R.string.action_delete_page_cd),
                tint = if (pageCount > 1 && !isBusy) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                }
            )
        }
    }
}

@Composable
private fun PreviewConnectionBanner(
    isEnhancingOnline: Boolean,
    onCancelOnlineEnhance: () -> Unit
) {
    SurfaceCard(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 600.dp)
            .padding(horizontal = 20.dp, vertical = 4.dp),
        cornerRadius = 14.dp,
        containerColor = AmberWarning
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            CenteredRow {
                Icon(
                    imageVector = Icons.Rounded.Wifi,
                    contentDescription = stringResource(R.string.settings_connection_active),
                    tint = Color(0xFF1A1A1A),
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.settings_connection_active),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFF1A1A1A)
                )
            }
            if (isEnhancingOnline) {
                TextButton(
                    onClick = onCancelOnlineEnhance,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Rounded.Cancel, contentDescription = null, tint = Color(0xFF1A1A1A))
                    Spacer(Modifier.size(4.dp))
                    Text(stringResource(R.string.pdf_tools_cancel), color = Color(0xFF1A1A1A))
                }
            }
        }
    }
}

@Composable
private fun PreviewImageStage(
    displayBitmap: Bitmap?,
    isBusy: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 600.dp)
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (displayBitmap != null && !displayBitmap.isRecycled) {
            Image(
                bitmap = displayBitmap.asImageBitmap(),
                contentDescription = stringResource(R.string.cd_preview_image),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }
        if (isBusy) {
            CircularProgressIndicator()
        }
    }
}

@Composable
private fun PreviewControlsSheet(
    state: ScanUiState,
    selectedFilter: FilterPreset,
    displayBitmap: Bitmap?,
    showOnlineSendConfirm: Boolean,
    onShowOnlineConfirmChange: (Boolean) -> Unit,
    onSelectFilter: (FilterPreset) -> Unit,
    onEnhanceOnlineConfirm: () -> Unit,
    onDismissOnlineStatus: () -> Unit,
    onScanAnother: () -> Unit,
    onImportGallery: () -> Unit,
    onGoToSave: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 600.dp),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SectionBadgeHeader(
                icon = Icons.Rounded.Filter,
                title = stringResource(R.string.preview_filter_title)
            )

            val filterLabels = FilterPreset.entries.associateWith { stringResource(it.labelRes) }
            SegmentedOptionRow(
                options = FilterPreset.entries,
                selectedOption = selectedFilter,
                labelFor = { filterLabels.getValue(it) },
                onSelect = onSelectFilter
            )

            if (state.isOnlineModeEffective && state.settings.onlineEnabled) {
                OnlineEnhanceSection(
                    endpoint = state.settings.customEnhanceUrl.trim(),
                    displayBitmap = displayBitmap,
                    isEnhancingOnline = state.isEnhancingOnline,
                    showConfirm = showOnlineSendConfirm,
                    onShowConfirmChange = onShowOnlineConfirmChange,
                    onConfirmSend = onEnhanceOnlineConfirm
                )
            }

            state.onlineStatusMessage?.let { msg ->
                OnlineStatusBanner(message = msg, onDismiss = onDismissOnlineStatus)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onScanAnother,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.AddAPhoto, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.action_scan_more), maxLines = 1)
                }
                OutlinedButton(
                    onClick = onImportGallery,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("preview_import_gallery_button")
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.action_import_gallery), maxLines = 1)
                }
            }

            PrimaryGradientButton(
                text = stringResource(
                    if (state.isPdfAppendMode) R.string.action_add_to_pdf else R.string.action_save_pdf
                ),
                icon = Icons.Rounded.PictureAsPdf,
                onClick = onGoToSave,
                enabled = !state.isProcessingPage,
                modifier = Modifier.testTag("preview_save_button")
            )
        }
    }
}

@Composable
private fun OnlineEnhanceSection(
    endpoint: String,
    displayBitmap: Bitmap?,
    isEnhancingOnline: Boolean,
    showConfirm: Boolean,
    onShowConfirmChange: (Boolean) -> Unit,
    onConfirmSend: () -> Unit
) {
    if (showConfirm && displayBitmap != null && !displayBitmap.isRecycled) {
        SurfaceCard(
            cornerRadius = 16.dp,
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (endpoint.startsWith("https://")) {
                        stringResource(
                            R.string.preview_online_confirm_body,
                            displayBitmap.width,
                            displayBitmap.height,
                            endpoint
                        )
                    } else {
                        stringResource(R.string.preview_online_missing_url)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onShowConfirmChange(false) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(R.string.pdf_tools_cancel))
                    }
                    if (endpoint.startsWith("https://")) {
                        OutlinedButton(
                            onClick = {
                                onShowConfirmChange(false)
                                onConfirmSend()
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) {
                            Text(stringResource(R.string.preview_online_send_page))
                        }
                    }
                }
            }
        }
    } else {
        OutlinedButton(
            onClick = { onShowConfirmChange(true) },
            enabled = !isEnhancingOnline,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("enhance_online_button")
        ) {
            Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.preview_online_enhance_button))
        }
    }
}

@Composable
private fun OnlineStatusBanner(
    message: String,
    onDismiss: () -> Unit
) {
    SurfaceCard(
        cornerRadius = 14.dp,
        containerColor = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    }
}
