package com.genericdoc.app.ui.scan

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Filter
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.genericdoc.app.R
import com.genericdoc.app.ui.components.CenteredRow
import com.genericdoc.app.ui.components.GenericDocTopBar
import com.genericdoc.app.ui.components.PageChipsRow
import com.genericdoc.app.ui.components.PrimaryGradientButton
import com.genericdoc.app.ui.components.QualityWarningBanner
import com.genericdoc.app.ui.components.SectionBadgeHeader
import com.genericdoc.app.vision.FilterPreset
import com.genericdoc.app.vision.QualityWarning
import com.genericdoc.app.vision.ScanEnhancer
import kotlin.math.roundToInt

@Composable
fun PreviewScreen(
    state: ScanUiState,
    onSelectPage: (Int) -> Unit,
    onSelectFilter: (FilterPreset) -> Unit,
    onIntensityChange: (Int) -> Unit = {},
    onApplyFilterToAll: () -> Unit = {},
    onGenerateFilterThumbnail: suspend (ScannedPage, FilterPreset, Int) -> Bitmap? = { _, _, _ -> null },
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
    var showDeletePageConfirm by remember { mutableStateOf(false) }
    var showDiscardEditConfirm by remember { mutableStateOf(false) }
    var filterThumbnails by remember { mutableStateOf<Map<FilterPreset, Bitmap>>(emptyMap()) }

    LaunchedEffect(state.isPdfAppendMode, hasPdfEditorTarget) {
        if (state.isPdfAppendMode && !hasPdfEditorTarget) {
            onAbortOrphanPdfAppend()
        }
    }

    LaunchedEffect(
        page?.id,
        page?.warpedPath,
        page?.rotationDegrees,
        page?.flipHorizontal,
        page?.deskewAngleDegrees,
        page?.brightnessOffset,
        page?.contrastScale,
        page?.sharpness
    ) {
        val currentPage = page ?: run {
            filterThumbnails = emptyMap()
            return@LaunchedEffect
        }
        val next = LinkedHashMap<FilterPreset, Bitmap>(FilterPreset.entries.size)
        for (preset in FilterPreset.entries) {
            val bmp = onGenerateFilterThumbnail(currentPage, preset, ScanEnhancer.DEFAULT_INTENSITY)
            if (bmp != null && !bmp.isRecycled) {
                next[preset] = bmp
            }
        }
        val old = filterThumbnails
        filterThumbnails = next
        old.values.forEach { oldBmp ->
            if (!oldBmp.isRecycled && next.values.none { it === oldBmp }) {
                runCatching { oldBmp.recycle() }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            filterThumbnails.values.forEach { bmp ->
                if (!bmp.isRecycled) runCatching { bmp.recycle() }
            }
            filterThumbnails = emptyMap()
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

            if (page?.isCutOff == true) {
                QualityWarningBanner(
                    warning = QualityWarning.CUT_OFF,
                    actionLabel = stringResource(R.string.action_retake),
                    actionIcon = Icons.Rounded.CameraAlt,
                    onAction = onScanAnother,
                    modifier = Modifier
                        .widthIn(max = 600.dp)
                        .padding(horizontal = 20.dp, vertical = 4.dp)
                        .testTag("preview_cut_off_banner")
                )
            }

            PreviewImageStage(
                displayBitmap = displayBitmap,
                isBusy = state.isProcessingPage,
                modifier = Modifier.weight(1f)
            )

            PreviewControlsSheet(
                state = state,
                selectedFilter = page?.filterPreset ?: FilterPreset.ENHANCED,
                filterIntensity = page?.filterIntensity ?: ScanEnhancer.DEFAULT_INTENSITY,
                thumbnails = filterThumbnails,
                onSelectFilter = onSelectFilter,
                onIntensityChange = onIntensityChange,
                onApplyFilterToAll = onApplyFilterToAll,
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
            Text(
                text = stringResource(R.string.action_adjust_page),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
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
    filterIntensity: Int,
    thumbnails: Map<FilterPreset, Bitmap>,
    onSelectFilter: (FilterPreset) -> Unit,
    onIntensityChange: (Int) -> Unit,
    onApplyFilterToAll: () -> Unit,
    onScanAnother: () -> Unit,
    onImportGallery: () -> Unit,
    onGoToSave: () -> Unit
) {
    var sliderDraft by remember(state.activePage?.id, selectedFilter, filterIntensity) {
        mutableIntStateOf(filterIntensity)
    }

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionBadgeHeader(
                    icon = Icons.Rounded.Filter,
                    title = stringResource(R.string.preview_filter_title)
                )
                if (state.pages.size > 1) {
                    TextButton(
                        onClick = onApplyFilterToAll,
                        enabled = !state.isProcessingPage,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("preview_apply_filter_all_button")
                    ) {
                        Icon(Icons.Rounded.DoneAll, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.preview_apply_filter_all),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            FilterThumbnailStrip(
                selectedFilter = selectedFilter,
                thumbnails = thumbnails,
                onSelectFilter = onSelectFilter
            )

            if (ScanEnhancer.supportsIntensity(selectedFilter)) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.edit_filter_intensity, sliderDraft),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = sliderDraft.toFloat(),
                        onValueChange = { sliderDraft = it.roundToInt().coerceIn(0, 100) },
                        onValueChangeFinished = { onIntensityChange(sliderDraft) },
                        valueRange = 0f..100f,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("preview_filter_intensity_slider")
                    )
                }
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
                    Text(
                        text = stringResource(R.string.action_scan_more),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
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
                    Text(
                        text = stringResource(R.string.action_import_gallery),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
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
private fun FilterThumbnailStrip(
    selectedFilter: FilterPreset,
    thumbnails: Map<FilterPreset, Bitmap>,
    onSelectFilter: (FilterPreset) -> Unit
) {
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("preview_filter_strip"),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 2.dp)
    ) {
        items(FilterPreset.entries, key = { it.name }) { preset ->
            val isSelected = preset == selectedFilter
            val label = stringResource(preset.labelRes)
            val thumb = thumbnails[preset]?.takeIf { !it.isRecycled }
            val borderColor = if (isSelected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .width(78.dp)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(role = Role.RadioButton) { onSelectFilter(preset) }
                    .semantics { selected = isSelected }
                    .padding(vertical = 2.dp)
                    .testTag("preview_filter_${preset.name.lowercase()}")
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 68.dp, height = 84.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(
                            width = if (isSelected) 2.5.dp else 1.dp,
                            color = borderColor,
                            shape = RoundedCornerShape(12.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (thumb != null) {
                        Image(
                            bitmap = thumb.asImageBitmap(),
                            contentDescription = label,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.AutoFixHigh,
                            contentDescription = label,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
