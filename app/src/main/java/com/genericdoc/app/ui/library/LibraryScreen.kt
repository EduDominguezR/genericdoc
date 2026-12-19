package com.genericdoc.app.ui.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.genericdoc.app.R
import com.genericdoc.app.data.local.DocumentListItem
import com.genericdoc.app.data.prefs.AppOperationMode
import com.genericdoc.app.ui.components.PrimaryGradientButton
import com.genericdoc.app.ui.scan.LibraryUiState
import com.genericdoc.app.ui.scan.PendingDraftSummary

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
private fun EmptyLibraryContent(
    pendingDraft: PendingDraftSummary?,
    appMode: AppOperationMode,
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
