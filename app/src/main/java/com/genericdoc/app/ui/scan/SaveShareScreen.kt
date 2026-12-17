package com.genericdoc.app.ui.scan

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.genericdoc.app.R
import com.genericdoc.app.export.ExportFormat
import com.genericdoc.app.export.PdfPageSize
import com.genericdoc.app.ui.components.CenteredRow
import com.genericdoc.app.ui.components.ContextualTipBanner
import com.genericdoc.app.ui.components.GenericDocTopBar
import com.genericdoc.app.ui.components.PrimaryGradientButton
import com.genericdoc.app.ui.components.PrivacyLocalPill
import com.genericdoc.app.ui.components.SectionBadgeHeader
import com.genericdoc.app.ui.components.SegmentedOptionRow
import com.genericdoc.app.ui.components.SurfaceCard
import com.genericdoc.app.ui.theme.EmeraldSuccess
import com.genericdoc.app.vision.PdfCompression

@Composable
fun SaveShareScreen(
    state: ScanUiState,
    onNameChange: (String) -> Unit,
    onFormatChange: (ExportFormat) -> Unit,
    onPageSizeChange: (PdfPageSize) -> Unit,
    onCompressionChange: (PdfCompression) -> Unit,
    onOcrToggle: (Boolean) -> Unit,
    onSaveToPhone: () -> Unit,
    onShare: () -> Unit,
    onDismissTip: () -> Unit,
    onBack: () -> Unit
) {
    val save = state.save

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .statusBarsPadding()
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            GenericDocTopBar(title = stringResource(R.string.save_title), onBack = onBack)

            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (!state.settings.seenTipSave) {
                    ContextualTipBanner(
                        text = stringResource(R.string.tip_save_once),
                        onDismiss = onDismissTip
                    )
                }

                OutlinedTextField(
                    value = save.documentName,
                    onValueChange = onNameChange,
                    label = { Text(stringResource(R.string.save_doc_name_label)) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("doc_name_input")
                )

                SaveOptionsCard(
                    save = save,
                    pageCount = state.pages.size,
                    ocrInitWarning = state.ocrInitWarning,
                    onFormatChange = onFormatChange,
                    onPageSizeChange = onPageSizeChange,
                    onCompressionChange = onCompressionChange,
                    onOcrToggle = onOcrToggle
                )

                PrivacyLocalPill()
                if (state.editingDocumentId != null) {
                    SurfaceCard(
                        cornerRadius = 16.dp,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = stringResource(R.string.save_edit_downloads_notice),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
                SaveStatusFeedbackSection(save = save)
                SaveActionButtons(
                    isEditing = state.editingDocumentId != null,
                    isExporting = save.isExporting,
                    onSaveToPhone = onSaveToPhone,
                    onShare = onShare
                )
            }
        }
    }
}

@Composable
private fun SaveOptionsCard(
    save: SaveUiState,
    pageCount: Int,
    ocrInitWarning: String?,
    onFormatChange: (ExportFormat) -> Unit,
    onPageSizeChange: (PdfPageSize) -> Unit,
    onCompressionChange: (PdfCompression) -> Unit,
    onOcrToggle: (Boolean) -> Unit
) {
    val formatLabels = ExportFormat.entries.associateWith { stringResource(it.labelRes) }
    val compLabels = PdfCompression.entries.associateWith { stringResource(it.labelRes) }

    SurfaceCard {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SectionBadgeHeader(
                icon = Icons.Rounded.PictureAsPdf,
                title = stringResource(R.string.save_output_format)
            )
            SegmentedOptionRow(
                options = ExportFormat.entries,
                selectedOption = save.format,
                labelFor = { formatLabels.getValue(it) },
                onSelect = onFormatChange
            )

            SectionBadgeHeader(
                icon = Icons.Rounded.Compress,
                title = stringResource(R.string.save_file_compression)
            )
            SegmentedOptionRow(
                options = PdfCompression.entries,
                selectedOption = save.compression,
                labelFor = { compLabels.getValue(it) },
                onSelect = onCompressionChange
            )

            CenteredRow(modifier = Modifier.fillMaxWidth()) {
                Icon(
                    imageVector = Icons.Rounded.DataUsage,
                    contentDescription = stringResource(R.string.save_estimated_size_badge),
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(R.string.save_estimated_size, pageCount, save.estimatedSizeLabel),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (save.format == ExportFormat.PDF) {
                PdfOnlySaveOptionsSection(
                    save = save,
                    ocrInitWarning = ocrInitWarning,
                    onPageSizeChange = onPageSizeChange,
                    onOcrToggle = onOcrToggle
                )
            }
        }
    }
}

@Composable
private fun PdfOnlySaveOptionsSection(
    save: SaveUiState,
    ocrInitWarning: String?,
    onPageSizeChange: (PdfPageSize) -> Unit,
    onOcrToggle: (Boolean) -> Unit
) {
    val pageSizeLabels = PdfPageSize.entries.associateWith { stringResource(it.labelRes) }

    SectionBadgeHeader(
        icon = Icons.Rounded.Description,
        title = stringResource(R.string.save_page_size)
    )
    SegmentedOptionRow(
        options = PdfPageSize.entries,
        selectedOption = save.pageSize,
        labelFor = { pageSizeLabels.getValue(it) },
        onSelect = onPageSizeChange
    )

    SaveOcrToggleRow(
        hasLanguages = save.availableLanguages.isNotEmpty(),
        includeOcr = save.includeOcr,
        onOcrToggle = onOcrToggle
    )

    ocrInitWarning?.let { warn ->
        Text(
            text = warn,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SaveOcrToggleRow(
    hasLanguages: Boolean,
    includeOcr: Boolean,
    onOcrToggle: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.save_searchable_ocr),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = if (hasLanguages) {
                    stringResource(R.string.ocr_langs_included_info)
                } else {
                    stringResource(R.string.save_ocr_unavailable)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = includeOcr,
            onCheckedChange = onOcrToggle,
            modifier = Modifier.testTag("ocr_switch")
        )
    }
}

@Composable
private fun SaveStatusFeedbackSection(save: SaveUiState) {
    if (save.progressMessage.isNotBlank()) {
        Text(
            text = save.progressMessage,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary
        )
    }

    save.savedMessage?.let { msg ->
        SurfaceCard(
            cornerRadius = 16.dp,
            containerColor = EmeraldSuccess.copy(alpha = 0.14f)
        ) {
            Text(
                text = msg,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(14.dp)
            )
        }
    }

    save.errorMessage?.let { err ->
        SurfaceCard(
            cornerRadius = 16.dp,
            containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
        ) {
            Text(
                text = err,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(14.dp)
            )
        }
    }
}

@Composable
private fun SaveActionButtons(
    isEditing: Boolean,
    isExporting: Boolean,
    onSaveToPhone: () -> Unit,
    onShare: () -> Unit
) {
    PrimaryGradientButton(
        text = if (isEditing) stringResource(R.string.action_save_changes) else stringResource(R.string.action_save_phone),
        icon = Icons.Rounded.SaveAlt,
        isLoading = isExporting,
        onClick = onSaveToPhone,
        modifier = Modifier.testTag("save_phone_button")
    )

    OutlinedButton(
        onClick = onShare,
        enabled = !isExporting,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .testTag("share_button")
    ) {
        Icon(Icons.Rounded.Share, contentDescription = null)
        Spacer(Modifier.size(8.dp))
        Text(stringResource(R.string.action_share))
    }
}
