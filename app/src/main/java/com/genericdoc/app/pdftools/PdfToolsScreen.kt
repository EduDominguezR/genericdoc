package com.genericdoc.app.pdftools

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.BrandingWatermark
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Height
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.genericdoc.app.R
import com.genericdoc.app.data.local.DocumentListItem
import com.genericdoc.app.export.ExportSizeEstimator
import com.genericdoc.app.ui.components.CenteredRow
import com.genericdoc.app.ui.components.GenericDocTopBar
import com.genericdoc.app.ui.components.GradientIconBadge
import com.genericdoc.app.ui.components.PrimaryGradientButton
import com.genericdoc.app.ui.components.SurfaceCard
import com.genericdoc.app.ui.theme.EmeraldSuccess

@Composable
fun PdfToolsScreen(
    toolsViewModel: PdfToolsViewModel,
    libraryDocuments: List<DocumentListItem>,
    onBack: () -> Unit
) {
    val state by toolsViewModel.uiState.collectAsStateWithLifecycle()
    var showLibraryPicker by remember { mutableStateOf(false) }

    val singlePdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) toolsViewModel.loadSingleUri(uri)
    }
    val multiPdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) toolsViewModel.addMergeUris(uris)
    }
    val panelCallbacks = remember(toolsViewModel) { buildToolPanelCallbacks(toolsViewModel) }

    val handleBack: () -> Unit = {
        when (resolvePdfToolsBackAction(showLibraryPicker = showLibraryPicker, state = state)) {
            PdfToolsBackAction.CLOSE_LIBRARY_PICKER -> showLibraryPicker = false
            PdfToolsBackAction.RETURN_TO_CATALOG -> toolsViewModel.selectTool(null)
            PdfToolsBackAction.POP_BACK -> {
                toolsViewModel.onExitPdfTools()
                onBack()
            }
        }
    }

    BackHandler(onBack = handleBack)

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding).statusBarsPadding().navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(modifier = Modifier.fillMaxSize().widthIn(max = 620.dp)) {
                GenericDocTopBar(
                    title = state.selectedTool?.let { stringResource(it.titleRes) }
                        ?: stringResource(R.string.pdf_tools_title),
                    onBack = handleBack
                )
                val selectedTool = state.selectedTool
                if (selectedTool == null) {
                    PdfToolsCatalogList(state = state, onSelectTool = { toolsViewModel.selectTool(it) })
                } else {
                    PdfToolWorkspaceContent(
                        selectedTool = selectedTool,
                        state = state,
                        panelCallbacks = panelCallbacks,
                        onOpenLibraryPicker = { showLibraryPicker = true },
                        onOpenDevicePicker = {
                            if (selectedTool.isMultiFile) multiPdfLauncher.launch(arrayOf("application/pdf"))
                            else singlePdfLauncher.launch(arrayOf("application/pdf"))
                        },
                        onCancelProcessing = toolsViewModel::cancelProcessing,
                        onShareOutputs = toolsViewModel::shareOutputs,
                        onExecuteTool = toolsViewModel::executeSelectedTool
                    )
                }
            }
            if (showLibraryPicker) {
                LibraryPdfPickerOverlay(
                    documents = libraryDocuments,
                    onPick = { doc -> showLibraryPicker = false; toolsViewModel.loadLibraryDocument(doc) },
                    onDismiss = { showLibraryPicker = false }
                )
            }
        }
    }
}

private fun buildToolPanelCallbacks(toolsViewModel: PdfToolsViewModel): ToolPanelCallbacks = ToolPanelCallbacks(
    onSetImageFormat = toolsViewModel::setImageFormat,
    onSetImageDpi = toolsViewModel::setImageDpi,
    onMoveMergeFile = toolsViewModel::moveMergeFile,
    onRemoveMergeFile = toolsViewModel::removeMergeFile,
    onUpdatePageRangeInput = toolsViewModel::updatePageRangeInput,
    onTogglePageSelection = toolsViewModel::togglePageSelection,
    onMovePageInOrder = toolsViewModel::movePageInOrder,
    onSetCompression = toolsViewModel::setCompression,
    onSetPassword = toolsViewModel::setPassword,
    onSetPasswordConfirm = toolsViewModel::setPasswordConfirm,
    onSetSignaturePage = toolsViewModel::setSignaturePage,
    onSetSignatureStrokes = toolsViewModel::setSignatureStrokes,
    onSetSignaturePlacement = toolsViewModel::setSignaturePlacement,
    onSetWatermarkUseSignature = toolsViewModel::setWatermarkUseSignature,
    onSetWatermarkText = toolsViewModel::setWatermarkText,
    onSetWatermarkPosition = toolsViewModel::setWatermarkPosition,
    onSetWatermarkOpacity = toolsViewModel::setWatermarkOpacity,
    onSetWatermarkAllPages = toolsViewModel::setWatermarkAllPages
)

@Composable
private fun PdfToolsCatalogList(
    state: PdfToolsUiState,
    onSelectTool: (PdfToolType) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                text = stringResource(R.string.pdf_tools_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp)
            )
            state.primaryPdf?.let { preloaded ->
                SurfaceCard(
                    cornerRadius = 16.dp,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.pdf_tools_loaded_banner, preloaded.displayName, preloaded.pageCount),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
        items(PdfToolType.entries) { tool ->
            PdfToolCard(tool = tool, onClick = { onSelectTool(tool) })
        }
        item { Spacer(Modifier.size(16.dp)) }
    }
}

@Composable
private fun PdfToolWorkspaceContent(
    selectedTool: PdfToolType,
    state: PdfToolsUiState,
    panelCallbacks: ToolPanelCallbacks,
    onOpenLibraryPicker: () -> Unit,
    onOpenDevicePicker: () -> Unit,
    onCancelProcessing: () -> Unit,
    onShareOutputs: (List<GeneratedOutputFile>) -> Unit,
    onExecuteTool: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PdfInputPickerCard(
            selectedTool = selectedTool,
            primaryPdf = state.primaryPdf,
            isLoadingInput = state.isLoadingInput,
            onOpenLibraryPicker = onOpenLibraryPicker,
            onOpenDevicePicker = onOpenDevicePicker
        )
        ToolConfigurationPanel(tool = selectedTool, state = state, callbacks = panelCallbacks)
        if (state.isProcessing) {
            PdfProcessingProgressCard(progressMessage = state.progressMessage, onCancel = onCancelProcessing)
        }
        state.errorMessage?.let { PdfToolErrorCard(message = it, details = state.errorDetails) }
        state.result?.let { PdfToolResultCard(result = it, onShareOutputs = onShareOutputs) }

        val readyToRun = if (selectedTool.isMultiFile) state.mergePdfs.size >= 2 else state.primaryPdf != null
        PrimaryGradientButton(
            text = stringResource(selectedTool.titleRes),
            icon = Icons.Rounded.Build,
            enabled = readyToRun && !state.isLoadingInput,
            isLoading = state.isProcessing,
            onClick = onExecuteTool,
            modifier = Modifier.testTag("pdf_tools_run_button")
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PdfInputPickerCard(
    selectedTool: PdfToolType,
    primaryPdf: LoadedPdfInfo?,
    isLoadingInput: Boolean,
    onOpenLibraryPicker: () -> Unit,
    onOpenDevicePicker: () -> Unit
) {
    SurfaceCard {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = stringResource(if (selectedTool.isMultiFile) R.string.pdf_tools_select_multi else R.string.pdf_tools_source_pdf),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )
            if (!selectedTool.isMultiFile && primaryPdf != null) {
                Text(
                    text = stringResource(
                        R.string.pdf_tools_primary_info,
                        primaryPdf.displayName,
                        primaryPdf.pageCount,
                        ExportSizeEstimator.formatBytesReadable(primaryPdf.fileSizeBytes)
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onOpenLibraryPicker,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("pdf_tools_pick_library")
                ) {
                    Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.pdf_tools_pick_from_library))
                }
                OutlinedButton(
                    onClick = onOpenDevicePicker,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("pdf_tools_pick_saf")
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.pdf_tools_pick_from_device))
                }
            }
            if (isLoadingInput) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun PdfProcessingProgressCard(
    progressMessage: String,
    onCancel: () -> Unit
) {
    SurfaceCard(
        cornerRadius = 18.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(
                text = progressMessage.ifBlank { stringResource(R.string.vm_op_starting) },
                style = MaterialTheme.typography.bodyMedium
            )
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("pdf_tools_cancel_button")
            ) {
                Icon(Icons.Rounded.Cancel, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.pdf_tools_cancel))
            }
        }
    }
}

@Composable
private fun PdfToolErrorCard(message: String, details: String? = null) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(details) { mutableStateOf(false) }

    SurfaceCard(
        cornerRadius = 16.dp,
        containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
            if (!details.isNullOrBlank()) {
                OutlinedButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(details))
                        copied = true
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("pdf_tools_copy_error_details_button")
                ) {
                    Text(
                        text = stringResource(
                            if (copied) R.string.error_details_copied else R.string.action_copy_details
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun PdfToolResultCard(
    result: PdfToolExecutionSummary,
    onShareOutputs: (List<GeneratedOutputFile>) -> Unit
) {
    SurfaceCard(
        cornerRadius = 18.dp,
        containerColor = EmeraldSuccess.copy(alpha = 0.14f)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(result.message, style = MaterialTheme.typography.titleMedium)
            result.outputs.firstOrNull()?.displayPath?.takeIf { it.isNotBlank() }?.let { path ->
                Text(text = path, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (result.isBasicOfficeNotice) {
                Text(
                    text = stringResource(R.string.pdf_tools_basic_notice),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            OutlinedButton(
                onClick = { onShareOutputs(result.outputs) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_share))
            }
        }
    }
}

@Composable
private fun PdfToolCard(
    tool: PdfToolType,
    onClick: () -> Unit
) {
    val toolTitle = stringResource(tool.titleRes)
    SurfaceCard(
        cornerRadius = 20.dp,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .clickable(onClick = onClick)
            .testTag("pdf_tool_${tool.name.lowercase()}")
    ) {
        CenteredRow(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            spacing = 14.dp
        ) {
            GradientIconBadge(
                icon = toolIcon(tool),
                contentDescription = null,
                size = 44.dp,
                iconSize = 22.dp
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(toolTitle, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = stringResource(tool.subtitleRes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun LibraryPdfPickerOverlay(
    documents: List<DocumentListItem>,
    onPick: (DocumentListItem) -> Unit,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth().widthIn(max = 460.dp)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.pdf_tools_pick_from_library),
                    style = MaterialTheme.typography.titleLarge
                )
                if (documents.isEmpty()) {
                    Text(
                        text = stringResource(R.string.pdf_tools_no_saved_docs),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(documents, key = { it.id }) { doc ->
                            SurfaceCard(
                                cornerRadius = 14.dp,
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth().clickable { onPick(doc) }
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(doc.title, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = stringResource(
                                            R.string.pdf_tools_doc_meta,
                                            doc.pageCount,
                                            doc.exportFormat
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.pdf_tools_cancel))
                }
            }
        }
    }
}

private fun toolIcon(tool: PdfToolType): ImageVector = when (tool) {
    PdfToolType.PDF_TO_IMAGES -> Icons.Rounded.Image
    PdfToolType.PDF_TO_LONG_IMAGE -> Icons.Rounded.Height
    PdfToolType.MERGE_PDFS -> Icons.AutoMirrored.Rounded.MergeType
    PdfToolType.EXTRACT_PAGES -> Icons.Rounded.ContentCut
    PdfToolType.REORDER_PAGES -> Icons.Rounded.SwapVert
    PdfToolType.COMPRESS_PDF -> Icons.Rounded.Compress
    PdfToolType.PROTECT_PASSWORD -> Icons.Rounded.Lock
    PdfToolType.SIGN_PDF -> Icons.Rounded.Draw
    PdfToolType.WATERMARK_PDF -> Icons.AutoMirrored.Rounded.BrandingWatermark
    PdfToolType.TO_WORD_DOCX -> Icons.Rounded.Description
    PdfToolType.TO_PPTX -> Icons.Rounded.Slideshow
    PdfToolType.TO_EXCEL_XLSX -> Icons.Rounded.TableChart
}
