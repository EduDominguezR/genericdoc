package com.genericdoc.app.ui.viewer

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.genericdoc.app.R
import com.genericdoc.app.data.local.DocumentListItem
import com.genericdoc.app.pdftools.EditablePdfPage
import com.genericdoc.app.ui.components.CenteredRow
import com.genericdoc.app.ui.components.PrimaryGradientButton
import com.genericdoc.app.ui.components.SurfaceCard

@Composable
internal fun PdfEditorTopBar(
    title: String,
    canSave: Boolean,
    onBack: () -> Unit,
    onSaveDownloads: () -> Unit,
    onSaveChanges: () -> Unit
) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
        CenteredRow(
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
            spacing = 4.dp
        ) {
            IconButton(onClick = onBack, modifier = Modifier.minimumInteractiveComponentSize().testTag("pdf_editor_back_button")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.pdf_editor_title), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                Text(title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onSaveDownloads, enabled = canSave, modifier = Modifier.minimumInteractiveComponentSize().testTag("pdf_editor_save_downloads_button")) {
                Icon(Icons.Rounded.Download, contentDescription = stringResource(R.string.pdf_editor_save_downloads))
            }
            TextButton(onClick = onSaveChanges, enabled = canSave, modifier = Modifier.minimumInteractiveComponentSize().testTag("pdf_editor_save_button")) {
                Text(stringResource(R.string.action_save), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
internal fun PdfEditorContent(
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

    Column(modifier = Modifier.fillMaxSize().widthIn(max = 720.dp)) {
        if (state.isBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            if (state.busyMessage.isNotBlank()) {
                Text(state.busyMessage, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
        }
        SurfaceCard(
            cornerRadius = 12.dp,
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = if (selectedCount > 0) stringResource(R.string.pdf_editor_selected_count, selectedCount) else stringResource(R.string.pdf_editor_downloads_notice),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
        CenteredRow(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), spacing = 2.dp) {
            IconButton(onClick = onMoveLeft, enabled = canEditSelection, modifier = Modifier.minimumInteractiveComponentSize().testTag("pdf_editor_move_left_button")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_move_left_cd))
            }
            IconButton(onClick = onMoveRight, enabled = canEditSelection, modifier = Modifier.minimumInteractiveComponentSize().testTag("pdf_editor_move_right_button")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = stringResource(R.string.action_move_right_cd))
            }
            IconButton(onClick = onRotate, enabled = canEditSelection, modifier = Modifier.minimumInteractiveComponentSize().testTag("pdf_editor_rotate_button")) {
                Icon(Icons.AutoMirrored.Rounded.RotateRight, contentDescription = stringResource(R.string.action_rotate))
            }
            IconButton(onClick = onDuplicate, enabled = canEditSelection, modifier = Modifier.minimumInteractiveComponentSize().testTag("pdf_editor_duplicate_button")) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = stringResource(R.string.pdf_editor_duplicate))
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onRequestDelete, enabled = canDeleteSelection, modifier = Modifier.minimumInteractiveComponentSize().testTag("pdf_editor_delete_button")) {
                Icon(
                    Icons.Rounded.DeleteOutline,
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
            itemsIndexed(items = state.pages, key = { _, page -> page.uid }) { index, page ->
                PdfEditorPageTile(index, page, page.uid in state.selectedUids, state.thumbnails[page.uid]) {
                    onToggleSelect(page.uid)
                }
            }
        }
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                PrimaryGradientButton(
                    text = stringResource(R.string.pdf_editor_add_pages),
                    icon = Icons.Rounded.Add,
                    enabled = !state.isBusy,
                    onClick = { onShowAddMenuChange(true) },
                    modifier = Modifier.testTag("pdf_editor_add_pages_button")
                )
                DropdownMenu(expanded = showAddMenu, onDismissRequest = { onShowAddMenuChange(false) }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.pdf_editor_add_from_pdf)) }, leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, contentDescription = null) }, onClick = onAddFromPdf)
                    DropdownMenuItem(text = { Text(stringResource(R.string.pdf_editor_add_from_images)) }, leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, contentDescription = null) }, onClick = onAddFromImages)
                    DropdownMenuItem(text = { Text(stringResource(R.string.pdf_editor_add_from_scan)) }, leadingIcon = { Icon(Icons.Rounded.AddAPhoto, contentDescription = null) }, onClick = onAddFromScan)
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
    thumbnail: Bitmap?,
    onToggleSelect: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = if (isSelected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        tonalElevation = if (isSelected) 4.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = androidx.compose.ui.semantics.Role.Checkbox, onClick = onToggleSelect)
            .semantics { selected = isSelected }
            .testTag("pdf_editor_page_card_$index")
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Box(
                modifier = Modifier.fillMaxWidth().aspectRatio(0.75f).clip(RoundedCornerShape(10.dp)).clipToBounds().background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                val bmp = thumbnail?.takeIf { !it.isRecycled }
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = stringResource(if (isSelected) R.string.pdf_editor_page_selected_cd else R.string.pdf_editor_page_unselected_cd, index + 1),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().graphicsLayer { rotationZ = page.additionalRotationDegrees.toFloat() }
                    )
                } else {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                }
                if (isSelected) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp))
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
internal fun PdfEditorLibraryPickerDialog(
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
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(documents, key = { it.id }) { doc ->
                        SurfaceCard(
                            cornerRadius = 12.dp,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth().clickable { onPick(doc) }
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(doc.title, style = MaterialTheme.typography.titleSmall)
                                Text(stringResource(R.string.pdf_tools_doc_meta, doc.pageCount, doc.exportFormat), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.pdf_tools_cancel)) } }
    )
}

@Composable
internal fun PdfEditorMessageState(
    icon: ImageVector,
    title: String,
    body: String,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = title, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.action_close))
        }
    }
}
