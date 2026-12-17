package com.genericdoc.app.ui.library

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.genericdoc.app.R
import com.genericdoc.app.data.local.DocumentListItem
import com.genericdoc.app.data.local.SearchNormalizer
import com.genericdoc.app.data.prefs.AppOperationMode
import com.genericdoc.app.ui.components.CenteredRow
import com.genericdoc.app.ui.components.GradientIconBadge
import com.genericdoc.app.ui.components.PrimaryGradientButton
import com.genericdoc.app.ui.components.SegmentedOptionRow
import com.genericdoc.app.ui.components.SurfaceCard
import com.genericdoc.app.ui.scan.LibraryUiState
import com.genericdoc.app.ui.scan.PendingDraftSummary
import com.genericdoc.app.ui.theme.CyanAccent
import com.genericdoc.app.ui.theme.EmeraldSuccess
import com.genericdoc.app.ui.theme.IndigoPrimary
import com.genericdoc.app.ui.theme.PrimaryGradientBrush
import com.genericdoc.app.ui.theme.VioletAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

@Composable
fun LibraryScreen(
    state: LibraryUiState,
    onSearchChange: (String) -> Unit,
    onLoadMoreResults: () -> Unit,
    onOpenDocument: (Long, String) -> Unit,
    onToggleSelect: (Long) -> Unit,
    onClearSelection: () -> Unit,
    onRenameDocument: (Long, String) -> Unit,
    onDeleteDocuments: (List<DocumentListItem>) -> Unit,
    onShareDocuments: (List<DocumentListItem>) -> Unit,
    onStartScan: () -> Unit,
    onOpenTools: () -> Unit,
    onOpenMergeTool: () -> Unit,
    onOpenTutorial: () -> Unit,
    onResumeDraft: () -> Unit,
    onDiscardDraft: () -> Unit,
    onDismissCelebration: () -> Unit,
    onClearStatusMessage: () -> Unit = {},
    appMode: AppOperationMode = AppOperationMode.OFFLINE,
    onlineFlavorSupported: Boolean = false,
    onSelectAppMode: (AppOperationMode) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var pendingDeleteDocs by remember { mutableStateOf<List<DocumentListItem>>(emptyList()) }
    var pendingRenameDoc by remember { mutableStateOf<DocumentListItem?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var showAppModeDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            onClearStatusMessage()
        }
    }
    val selectedDocs = remember(state.documents, state.selectedIds) {
        state.documents.filter { state.selectedIds.contains(it.id) }
    }
    val isTrulyEmpty = state.documents.isEmpty() && state.searchQuery.isBlank()

    Box(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        if (isTrulyEmpty) {
            EmptyLibraryContent(
                pendingDraft = state.pendingDraft,
                appMode = appMode,
                onlineFlavorSupported = onlineFlavorSupported,
                onOpenModePicker = { showAppModeDialog = true },
                onResumeDraft = onResumeDraft,
                onDiscardDraft = onDiscardDraft,
                onStartScan = onStartScan,
                onOpenTutorial = onOpenTutorial
            )
        } else {
            LibraryDocumentsList(
                state = state,
                selectedDocs = selectedDocs,
                appMode = appMode,
                onlineFlavorSupported = onlineFlavorSupported,
                onOpenModePicker = { showAppModeDialog = true },
                onSearchChange = onSearchChange,
                onLoadMoreResults = onLoadMoreResults,
                onOpenDocument = onOpenDocument,
                onToggleSelect = onToggleSelect,
                onClearSelection = onClearSelection,
                onRequestDelete = { pendingDeleteDocs = it },
                onRequestRename = { item -> pendingRenameDoc = item; renameInput = item.title },
                onShareDocuments = onShareDocuments,
                onStartScan = onStartScan,
                onOpenTools = onOpenTools,
                onOpenMergeTool = onOpenMergeTool,
                onResumeDraft = onResumeDraft,
                onDiscardDraft = onDiscardDraft,
                onDismissCelebration = onDismissCelebration
            )
        }

        LibraryDialogsOverlay(
            pendingDeleteDocs = pendingDeleteDocs,
            pendingRenameDoc = pendingRenameDoc,
            renameInput = renameInput,
            onRenameInputChange = { renameInput = it },
            onConfirmDelete = { onDeleteDocuments(pendingDeleteDocs); pendingDeleteDocs = emptyList() },
            onCancelDelete = { pendingDeleteDocs = emptyList() },
            onConfirmRename = {
                pendingRenameDoc?.let { onRenameDocument(it.id, renameInput) }
                pendingRenameDoc = null
            },
            onCancelRename = { pendingRenameDoc = null },
            modifier = Modifier.align(Alignment.Center)
        )

        if (showAppModeDialog) {
            AppModePickerDialog(
                appMode = appMode,
                onlineFlavorSupported = onlineFlavorSupported,
                onSelectMode = onSelectAppMode,
                onDismiss = { showAppModeDialog = false }
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
        )
    }
}

@Composable
private fun LibraryDialogsOverlay(
    pendingDeleteDocs: List<DocumentListItem>,
    pendingRenameDoc: DocumentListItem?,
    renameInput: String,
    onRenameInputChange: (String) -> Unit,
    onConfirmDelete: () -> Unit,
    onCancelDelete: () -> Unit,
    onConfirmRename: () -> Unit,
    onCancelRename: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = pendingDeleteDocs.isNotEmpty(),
        enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)),
        exit = fadeOut(spring(stiffness = Spring.StiffnessMediumLow)),
        modifier = modifier
    ) {
        InAppConfirmDeleteOverlay(
            count = pendingDeleteDocs.size,
            onConfirm = onConfirmDelete,
            onCancel = onCancelDelete
        )
    }

    AnimatedVisibility(
        visible = pendingRenameDoc != null,
        enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)),
        exit = fadeOut(spring(stiffness = Spring.StiffnessMediumLow)),
        modifier = modifier
    ) {
        InAppRenameOverlay(
            currentTitle = renameInput,
            onValueChange = onRenameInputChange,
            onConfirm = onConfirmRename,
            onCancel = onCancelRename
        )
    }
}

@Composable
private fun EmptyLibraryContent(
    pendingDraft: PendingDraftSummary?,
    appMode: AppOperationMode,
    onlineFlavorSupported: Boolean,
    onOpenModePicker: () -> Unit,
    onResumeDraft: () -> Unit,
    onDiscardDraft: () -> Unit,
    onStartScan: () -> Unit,
    onOpenTutorial: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 600.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            AppModePillChip(
                appMode = appMode,
                onlineFlavorSupported = onlineFlavorSupported,
                onClick = onOpenModePicker
            )
        }
        AnimatedVisibility(
            visible = pendingDraft != null,
            enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                expandVertically(spring(dampingRatio = Spring.DampingRatioMediumBouncy)),
            exit = fadeOut() + shrinkVertically()
        ) {
            pendingDraft?.let { draft ->
                PendingDraftCard(draft = draft, onResume = onResumeDraft, onDiscard = onDiscardDraft)
            }
        }

        Spacer(modifier = Modifier.weight(1f, fill = true))

        val heroCd = stringResource(R.string.cd_scanner_badge)
        Box(
            modifier = Modifier.size(210.dp).semantics { contentDescription = heroCd },
            contentAlignment = Alignment.Center
        ) {
            EmptyDocumentHeroIllustration(modifier = Modifier.fillMaxSize())
        }

        Text(
            text = stringResource(R.string.library_empty_title),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() }
        )

        Text(
            text = stringResource(R.string.library_empty_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 380.dp)
        )

        PrimaryGradientButton(
            text = stringResource(R.string.library_empty_primary_cta),
            icon = Icons.Rounded.DocumentScanner,
            onClick = onStartScan,
            modifier = Modifier.testTag("library_scan_button")
        )

        OutlinedButton(
            onClick = onOpenTutorial,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("library_tutorial_button")
        ) {
            Icon(Icons.AutoMirrored.Rounded.HelpOutline, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.library_empty_secondary_cta), fontWeight = FontWeight.SemiBold)
        }

        Spacer(modifier = Modifier.weight(1f, fill = true))
    }
}

@Composable
private fun LibraryDocumentsList(
    state: LibraryUiState,
    selectedDocs: List<DocumentListItem>,
    appMode: AppOperationMode,
    onlineFlavorSupported: Boolean,
    onOpenModePicker: () -> Unit,
    onSearchChange: (String) -> Unit,
    onLoadMoreResults: () -> Unit,
    onOpenDocument: (Long, String) -> Unit,
    onToggleSelect: (Long) -> Unit,
    onClearSelection: () -> Unit,
    onRequestDelete: (List<DocumentListItem>) -> Unit,
    onRequestRename: (DocumentListItem) -> Unit,
    onShareDocuments: (List<DocumentListItem>) -> Unit,
    onStartScan: () -> Unit,
    onOpenTools: () -> Unit,
    onOpenMergeTool: () -> Unit,
    onResumeDraft: () -> Unit,
    onDiscardDraft: () -> Unit,
    onDismissCelebration: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().widthIn(max = 620.dp),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "header") {
            LibraryHeaderSection(
                appMode = appMode,
                onlineFlavorSupported = onlineFlavorSupported,
                onOpenModePicker = onOpenModePicker
            )
        }
        item(key = "celebration") {
            AnimatedVisibility(
                visible = state.showFirstSaveCelebration,
                enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                    expandVertically(spring(dampingRatio = Spring.DampingRatioMediumBouncy)),
                exit = fadeOut() + shrinkVertically()
            ) {
                FirstSaveCelebrationBanner(onDismiss = onDismissCelebration)
            }
        }
        item(key = "pending_draft") {
            AnimatedVisibility(
                visible = state.pendingDraft != null,
                enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                    expandVertically(spring(dampingRatio = Spring.DampingRatioMediumBouncy)),
                exit = fadeOut() + shrinkVertically()
            ) {
                state.pendingDraft?.let { draft ->
                    PendingDraftCard(draft = draft, onResume = onResumeDraft, onDiscard = onDiscardDraft)
                }
            }
        }
        item(key = "search_bar") { LibrarySearchField(query = state.searchQuery, onSearchChange = onSearchChange) }
        if (selectedDocs.isNotEmpty()) {
            item(key = "selection_bar") {
                SelectionActionBar(
                    selectedCount = selectedDocs.size,
                    onShare = { onShareDocuments(selectedDocs) },
                    onDelete = { onRequestDelete(selectedDocs) },
                    onClear = onClearSelection
                )
            }
        } else if (state.searchQuery.isBlank()) {
            item(key = "quick_actions") {
                QuickActionsSection(onStartScan = onStartScan, onOpenTools = onOpenTools, onOpenMergeTool = onOpenMergeTool)
            }
        }
        if (state.documents.isEmpty()) {
            item(key = "empty_search") { EmptySearchCard(onClear = { onSearchChange("") }) }
        } else {
            items(state.documents, key = { it.id }) { item ->
                DocumentCard(
                    item = item,
                    query = state.searchQuery,
                    isSelected = state.selectedIds.contains(item.id),
                    isSelectionActive = state.selectedIds.isNotEmpty(),
                    onOpen = { onOpenDocument(item.id, state.searchQuery) },
                    onToggleSelect = { onToggleSelect(item.id) },
                    onShare = { onShareDocuments(listOf(item)) },
                    onRename = { onRequestRename(item) },
                    onRequestDelete = { onRequestDelete(listOf(item)) }
                )
            }
            if (state.hasMoreSearchResults) {
                item(key = "load_more_search") {
                    OutlinedButton(
                        onClick = onLoadMoreResults,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("library_load_more_button")
                    ) {
                        Text(stringResource(R.string.library_load_more))
                    }
                }
            }
        }
        item(key = "bottom_spacer") { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun LibraryHeaderSection(
    appMode: AppOperationMode,
    onlineFlavorSupported: Boolean,
    onOpenModePicker: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = stringResource(R.string.library_greeting),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = stringResource(R.string.library_title),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.semantics { heading() }
            )
        }
        AppModePillChip(
            appMode = appMode,
            onlineFlavorSupported = onlineFlavorSupported,
            onClick = onOpenModePicker
        )
    }
}

@Composable
private fun AppModePillChip(
    appMode: AppOperationMode,
    onlineFlavorSupported: Boolean,
    onClick: () -> Unit
) {
    val isEffectiveOnline = appMode == AppOperationMode.ONLINE && onlineFlavorSupported
    val labelRes = when {
        appMode == AppOperationMode.OFFLINE -> R.string.app_mode_chip_offline
        onlineFlavorSupported -> R.string.app_mode_chip_online
        else -> R.string.app_mode_chip_online_unavailable
    }
    val containerColor = if (isEffectiveOnline) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = if (isEffectiveOnline) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        contentColor = contentColor,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .testTag("library_app_mode_chip")
    ) {
        CenteredRow(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            spacing = 6.dp
        ) {
            Icon(
                imageVector = if (isEffectiveOnline) Icons.Rounded.Wifi else Icons.Rounded.Lock,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = stringResource(labelRes),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun AppModePickerDialog(
    appMode: AppOperationMode,
    onlineFlavorSupported: Boolean,
    onSelectMode: (AppOperationMode) -> Unit,
    onDismiss: () -> Unit
) {
    val modeLabels = AppOperationMode.entries.associateWith { stringResource(it.labelRes) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.app_mode_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SegmentedOptionRow(
                    options = AppOperationMode.entries,
                    selectedOption = appMode,
                    labelFor = { modeLabels.getValue(it) },
                    onSelect = onSelectMode,
                    modifier = Modifier.testTag("library_app_mode_row")
                )
                Text(
                    text = stringResource(
                        if (appMode == AppOperationMode.OFFLINE) {
                            R.string.app_mode_offline_desc
                        } else {
                            R.string.app_mode_online_desc
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (appMode == AppOperationMode.ONLINE && !onlineFlavorSupported) {
                    SurfaceCard(cornerRadius = 14.dp, containerColor = MaterialTheme.colorScheme.surfaceVariant) {
                        Text(
                            text = stringResource(R.string.settings_app_mode_online_fdroid_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.testTag("app_mode_dialog_close")
            ) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
private fun LibrarySearchField(
    query: String,
    onSearchChange: (String) -> Unit
) {
    OutlinedTextField(
        value = query,
        onValueChange = onSearchChange,
        placeholder = { Text(stringResource(R.string.library_search_hint)) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.library_search_cd)) },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onSearchChange("") }, modifier = Modifier.minimumInteractiveComponentSize()) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.library_clear_search_cd))
                }
            }
        } else {
            null
        },
        singleLine = true,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().testTag("library_search_input")
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectionActionBar(
    selectedCount: Int,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onClear: () -> Unit
) {
    SurfaceCard(
        cornerRadius = 20.dp,
        containerColor = MaterialTheme.colorScheme.primaryContainer
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.library_selected_count, selectedCount),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
            OutlinedButton(onClick = onShare, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Rounded.Share, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_share))
            }
            OutlinedButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Rounded.Delete, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_delete))
            }
            OutlinedButton(onClick = onClear, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.pdf_tools_cancel))
            }
        }
    }
}

@Composable
private fun QuickActionsSection(
    onStartScan: () -> Unit,
    onOpenTools: () -> Unit,
    onOpenMergeTool: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ScanHeroCard(onClick = onStartScan, modifier = Modifier.testTag("library_scan_button"))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            QuickActionCompactCard(
                title = stringResource(R.string.action_tools),
                subtitle = stringResource(R.string.library_tools_card_subtitle),
                icon = Icons.Rounded.Build,
                onClick = onOpenTools,
                modifier = Modifier.weight(1f).testTag("library_tools_button")
            )
            QuickActionCompactCard(
                title = stringResource(R.string.library_merge_card_title),
                subtitle = stringResource(R.string.library_merge_card_subtitle),
                icon = Icons.AutoMirrored.Rounded.MergeType,
                onClick = onOpenMergeTool,
                modifier = Modifier.weight(1f).testTag("library_merge_button")
            )
        }
    }
}

@Composable
private fun EmptyDocumentHeroIllustration(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    VioletAccent.copy(alpha = 0.28f),
                    IndigoPrimary.copy(alpha = 0.14f),
                    Color.Transparent
                ),
                center = Offset(w * 0.5f, h * 0.5f),
                radius = w * 0.48f
            ),
            radius = w * 0.48f,
            center = Offset(w * 0.5f, h * 0.5f)
        )

        val sheetLeft = w * 0.24f
        val sheetTop = h * 0.16f
        val sheetW = w * 0.52f
        val sheetH = h * 0.68f
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(sheetLeft, sheetTop),
            size = Size(sheetW, sheetH),
            cornerRadius = CornerRadius(24f, 24f)
        )
        drawRoundRect(
            color = IndigoPrimary.copy(alpha = 0.22f),
            topLeft = Offset(sheetLeft, sheetTop),
            size = Size(sheetW, sheetH),
            cornerRadius = CornerRadius(24f, 24f),
            style = Stroke(width = 3f)
        )

        val lineLeft = w * 0.32f
        val lineRight = w * 0.68f
        for (i in 0..3) {
            val y = h * (0.31f + i * 0.105f)
            val end = if (i == 3) w * 0.55f else lineRight
            drawLine(
                color = IndigoPrimary.copy(alpha = if (i == 0) 0.55f else 0.24f),
                start = Offset(lineLeft, y),
                end = Offset(end, y),
                strokeWidth = if (i == 0) 9f else 7f,
                cap = StrokeCap.Round
            )
        }

        // Viewfinder corner brackets around the page
        val pad = w * 0.14f
        val bLen = w * 0.11f
        val bracketStroke = Stroke(width = 8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val cornersPath = Path().apply {
            moveTo(pad, pad + bLen); lineTo(pad, pad); lineTo(pad + bLen, pad)
            moveTo(w - pad - bLen, pad); lineTo(w - pad, pad); lineTo(w - pad, pad + bLen)
            moveTo(w - pad, h - pad - bLen); lineTo(w - pad, h - pad); lineTo(w - pad - bLen, h - pad)
            moveTo(pad + bLen, h - pad); lineTo(pad, h - pad); lineTo(pad, h - pad - bLen)
        }
        drawPath(
            path = cornersPath,
            brush = Brush.linearGradient(listOf(CyanAccent, VioletAccent)),
            style = bracketStroke
        )
    }
}

@Composable
private fun ScanHeroCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = Color.Transparent,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(PrimaryGradientBrush)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.20f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.DocumentScanner,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(28.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.library_scan_card_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    text = stringResource(R.string.library_scan_card_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.90f)
                )
            }
        }
    }
}

@Composable
private fun QuickActionCompactCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    SurfaceCard(
        cornerRadius = 20.dp,
        modifier = modifier.heightIn(min = 96.dp).clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GradientIconBadge(icon = icon, size = 38.dp, iconSize = 20.dp)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PendingDraftCard(
    draft: PendingDraftSummary,
    onResume: () -> Unit,
    onDiscard: () -> Unit
) {
    SurfaceCard(
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CenteredRow(spacing = 10.dp) {
                GradientIconBadge(icon = Icons.Rounded.History, size = 38.dp, iconSize = 20.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.library_draft_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = stringResource(R.string.library_draft_pages, draft.pageCount),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onDiscard,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("draft_discard_button")
                ) {
                    Text(stringResource(R.string.library_draft_discard))
                }
                Button(
                    onClick = onResume,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("draft_resume_button")
                ) {
                    Text(stringResource(R.string.library_draft_resume))
                }
            }
        }
    }
}

@Composable
private fun FirstSaveCelebrationBanner(onDismiss: () -> Unit) {
    SurfaceCard(
        cornerRadius = 20.dp,
        containerColor = EmeraldSuccess.copy(alpha = 0.16f),
        modifier = Modifier.fillMaxWidth()
    ) {
        CenteredRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            spacing = 10.dp
        ) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = EmeraldSuccess,
                modifier = Modifier.size(26.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.library_first_save_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.library_first_save_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = onDismiss, modifier = Modifier.minimumInteractiveComponentSize()) {
                Text(stringResource(R.string.action_close))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentCard(
    item: DocumentListItem,
    query: String,
    isSelected: Boolean,
    isSelectionActive: Boolean,
    onOpen: () -> Unit,
    onToggleSelect: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val thumbMaxPx = with(LocalDensity.current) { 92.dp.toPx().roundToInt().coerceIn(96, 360) }
    val thumbBitmap by produceState<Bitmap?>(initialValue = null, item.thumbnailPath, thumbMaxPx) {
        value = withContext(Dispatchers.IO) {
            ThumbnailCache.load(item.thumbnailPath, thumbMaxPx)
        }
    }

    SurfaceCard(
        containerColor = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = { if (isSelectionActive) onToggleSelect() else onOpen() },
                onLongClick = onToggleSelect
            )
            .testTag("doc_card_${item.id}")
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top
            ) {
                DocumentThumbnailBox(title = item.title, thumbBitmap = thumbBitmap, isSelected = isSelected)
                DocumentMetadataColumn(item = item, query = query, modifier = Modifier.weight(1f))
            }
            DocumentActionButtons(
                onOpen = onOpen,
                onRename = onRename,
                onShare = onShare,
                onRequestDelete = onRequestDelete
            )
        }
    }
}

@Composable
private fun DocumentThumbnailBox(
    title: String,
    thumbBitmap: Bitmap?,
    isSelected: Boolean
) {
    Box(
        modifier = Modifier
            .size(width = 72.dp, height = 92.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (thumbBitmap != null && !thumbBitmap.isRecycled) {
            Image(
                bitmap = thumbBitmap.asImageBitmap(),
                contentDescription = stringResource(R.string.library_thumb_cd, title),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Description,
                contentDescription = stringResource(R.string.library_doc_cd),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(30.dp)
            )
        }
        if (isSelected) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = stringResource(R.string.library_selected_cd),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(22.dp)
            )
        }
    }
}

@Composable
private fun DocumentMetadataColumn(
    item: DocumentListItem,
    query: String,
    modifier: Modifier = Modifier
) {
    val highlightColor = MaterialTheme.colorScheme.primaryContainer
    val highlightTextColor = MaterialTheme.colorScheme.onPrimaryContainer
    val formattedDate = remember(item.updatedAt) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(item.updatedAt))
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = highlightMatch(item.title, query, highlightColor, highlightTextColor),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = stringResource(R.string.library_doc_meta, formattedDate, item.pageCount, item.exportFormat),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val ocrSnippetSource = item.ocrSnippetSource
        if (!ocrSnippetSource.isNullOrBlank()) {
            val snippet = extractMatchSnippet(ocrSnippetSource, query)
            Text(
                text = highlightMatch(snippet, query, highlightColor, highlightTextColor),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DocumentActionButtons(
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onShare: () -> Unit,
    onRequestDelete: () -> Unit
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        OutlinedButton(
            onClick = onOpen,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("library_document_open")
        ) {
            Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.action_open))
        }
        OutlinedButton(onClick = onRename, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.action_rename))
        }
        OutlinedButton(onClick = onShare, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.action_share))
        }
        OutlinedButton(onClick = onRequestDelete, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.action_delete))
        }
    }
}

@Composable
private fun EmptySearchCard(onClear: () -> Unit) {
    SurfaceCard(
        cornerRadius = 24.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(40.dp)
            )
            Text(
                text = stringResource(R.string.library_empty_search_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.library_empty_search_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            OutlinedButton(
                onClick = onClear,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.library_clear_search_button))
            }
        }
    }
}

@Composable
private fun InAppConfirmDeleteOverlay(
    count: Int,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            modifier = Modifier.widthIn(max = 420.dp)
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = stringResource(R.string.library_confirm_delete_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.library_confirm_delete_body, count),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 50.dp)
                    ) {
                        Text(stringResource(R.string.pdf_tools_cancel))
                    }
                    Button(
                        onClick = onConfirm,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 50.dp)
                    ) {
                        Text(stringResource(R.string.action_delete))
                    }
                }
            }
        }
    }
}

@Composable
private fun InAppRenameOverlay(
    currentTitle: String,
    onValueChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            modifier = Modifier.widthIn(max = 420.dp)
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = stringResource(R.string.library_rename_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                OutlinedTextField(
                    value = currentTitle,
                    onValueChange = onValueChange,
                    label = { Text(stringResource(R.string.library_rename_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 50.dp)
                    ) {
                        Text(stringResource(R.string.pdf_tools_cancel))
                    }
                    Button(
                        onClick = onConfirm,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 50.dp)
                    ) {
                        Text(stringResource(R.string.action_save))
                    }
                }
            }
        }
    }
}

private fun extractMatchSnippet(fullText: String, query: String): String {
    val clean = fullText.replace('\n', ' ').trim()
    val ranges = SearchNormalizer.findMatchRanges(clean, query)
    val first = ranges.firstOrNull() ?: return clean
    val start = (first.start - 32).coerceAtLeast(0)
    val end = (first.end + 64).coerceAtMost(clean.length)
    return (if (start > 0) "..." else "") + clean.substring(start, end) + (if (end < clean.length) "..." else "")
}

private fun highlightMatch(
    text: String,
    query: String,
    highlightBg: Color,
    highlightFg: Color
): AnnotatedString {
    val ranges = SearchNormalizer.findMatchRanges(text, query)
    if (ranges.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        ranges.forEach { range ->
            addStyle(
                style = SpanStyle(
                    background = highlightBg,
                    color = highlightFg,
                    fontWeight = FontWeight.Bold
                ),
                start = range.start,
                end = range.end
            )
        }
    }
}
