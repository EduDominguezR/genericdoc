package com.genericdoc.app.ui.settings

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Camera
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.genericdoc.app.BuildConfig
import com.genericdoc.app.R
import com.genericdoc.app.logging.AppLog
import com.genericdoc.app.export.ExportFormat
import com.genericdoc.app.export.PdfPageSize
import com.genericdoc.app.export.QrMatrixEncoder
import com.genericdoc.app.ui.components.CenteredRow
import com.genericdoc.app.ui.components.GradientIconBadge
import com.genericdoc.app.ui.components.PrivacyLocalPill
import com.genericdoc.app.ui.components.SegmentedOptionRow
import com.genericdoc.app.ui.components.SurfaceCard
import com.genericdoc.app.ui.scan.ScanUiState
import com.genericdoc.app.ui.theme.ThemeMode
import com.genericdoc.app.vision.CaptureQuality
import com.genericdoc.app.vision.FilterPreset
import com.genericdoc.app.vision.PdfCompression

@Composable
fun SettingsScreen(
    state: ScanUiState,
    onSelectTheme: (ThemeMode) -> Unit,
    onSelectCaptureQuality: (CaptureQuality) -> Unit,
    onToggleAutoCapture: (Boolean) -> Unit,
    onToggleAutoAdjust: (Boolean) -> Unit = {},
    onSelectDefaultFilter: (FilterPreset) -> Unit = {},
    onSelectPdfCompression: (PdfCompression) -> Unit,
    onSelectDefaultPageSize: (PdfPageSize) -> Unit,
    onSelectDefaultFormat: (ExportFormat) -> Unit,
    onToggleDefaultOcr: (Boolean) -> Unit,
    onToggleGenericDocStamp: (Boolean) -> Unit,
    onOpenTutorial: () -> Unit,
    onCheckUpdatesNow: () -> Unit = {},
    onCancelUpdateCheck: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.semantics { heading() }
            )

            SettingsSectionHeader(title = stringResource(R.string.settings_section_appearance))
            ThemeSettingsCard(selectedTheme = state.themeMode, onSelectTheme = onSelectTheme)
            CaptureSettingsCard(
                captureQuality = state.settings.captureQuality,
                lastActualResolution = state.settings.lastActualResolution,
                autoCaptureEnabled = state.settings.autoCaptureEnabled,
                autoAdjustEnabled = state.settings.autoAdjustEnabled,
                defaultFilterPreset = state.settings.defaultFilterPreset,
                onSelectCaptureQuality = onSelectCaptureQuality,
                onToggleAutoCapture = onToggleAutoCapture,
                onToggleAutoAdjust = onToggleAutoAdjust,
                onSelectDefaultFilter = onSelectDefaultFilter
            )

            SettingsSectionHeader(title = stringResource(R.string.settings_section_saving))
            SavingDefaultsCard(
                defaultFormat = state.settings.defaultFormat,
                defaultPageSize = state.settings.defaultPageSize,
                pdfCompression = state.settings.pdfCompression,
                defaultIncludeOcr = state.settings.defaultIncludeOcr,
                onSelectDefaultFormat = onSelectDefaultFormat,
                onSelectDefaultPageSize = onSelectDefaultPageSize,
                onSelectPdfCompression = onSelectPdfCompression,
                onToggleDefaultOcr = onToggleDefaultOcr
            )

            SettingsSectionHeader(title = stringResource(R.string.settings_section_more))
            TutorialShortcutCard(onOpenTutorial = onOpenTutorial)
            AdvancedSettingsCard(
                genericDocStampEnabled = state.settings.genericDocStampEnabled,
                onToggleGenericDocStamp = onToggleGenericDocStamp
            )
            AboutVersionCard(
                state = state,
                onCheckUpdatesNow = onCheckUpdatesNow,
                onCancelUpdateCheck = onCancelUpdateCheck
            )
            ErrorReportCard()
            PrivacyLocalPill()
        }
    }
}

@Composable
private fun ThemeSettingsCard(
    selectedTheme: ThemeMode,
    onSelectTheme: (ThemeMode) -> Unit
) {
    val themeLabels = ThemeMode.entries.associateWith { stringResource(it.labelRes) }
    SettingsCardContainer {
        SettingsRowHeader(
            icon = Icons.Rounded.Palette,
            title = stringResource(R.string.settings_theme),
            value = themeLabels.getValue(selectedTheme)
        )
        SegmentedOptionRow(
            options = ThemeMode.entries,
            selectedOption = selectedTheme,
            labelFor = { themeLabels.getValue(it) },
            onSelect = onSelectTheme
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CaptureSettingsCard(
    captureQuality: CaptureQuality,
    lastActualResolution: String,
    autoCaptureEnabled: Boolean,
    autoAdjustEnabled: Boolean,
    defaultFilterPreset: FilterPreset,
    onSelectCaptureQuality: (CaptureQuality) -> Unit,
    onToggleAutoCapture: (Boolean) -> Unit,
    onToggleAutoAdjust: (Boolean) -> Unit,
    onSelectDefaultFilter: (FilterPreset) -> Unit
) {
    val qualityLabels = CaptureQuality.entries.associateWith { stringResource(it.labelRes) }
    SettingsCardContainer {
        SettingsRowHeader(
            icon = Icons.Rounded.Camera,
            title = stringResource(R.string.settings_capture_quality),
            value = qualityLabels.getValue(captureQuality)
        )
        SegmentedOptionRow(
            options = CaptureQuality.entries,
            selectedOption = captureQuality,
            labelFor = { qualityLabels.getValue(it) },
            onSelect = onSelectCaptureQuality
        )
        val measured = lastActualResolution.ifBlank { stringResource(R.string.settings_open_camera_measure) }
        Text(
            text = stringResource(R.string.settings_actual_resolution, measured),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
        CenteredRow(modifier = Modifier.fillMaxWidth(), spacing = 12.dp) {
            GradientIconBadge(icon = Icons.Rounded.AutoAwesome)
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_auto_capture), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(stringResource(R.string.settings_auto_capture_desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = autoCaptureEnabled,
                onCheckedChange = onToggleAutoCapture,
                modifier = Modifier.testTag("settings_auto_capture_switch")
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
        CenteredRow(modifier = Modifier.fillMaxWidth(), spacing = 12.dp) {
            GradientIconBadge(icon = Icons.Rounded.AutoFixHigh)
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_auto_adjust), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(stringResource(R.string.settings_auto_adjust_desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = autoAdjustEnabled,
                onCheckedChange = onToggleAutoAdjust,
                modifier = Modifier.testTag("settings_auto_adjust_switch")
            )
        }
        Text(
            text = stringResource(R.string.settings_default_filter),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            FilterPreset.entries.forEach { preset ->
                val isSelected = preset == defaultFilterPreset
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectDefaultFilter(preset) },
                    label = { Text(stringResource(preset.labelRes)) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("settings_default_filter_${preset.name.lowercase()}")
                )
            }
        }
    }
}

@Composable
private fun SavingDefaultsCard(
    defaultFormat: ExportFormat,
    defaultPageSize: PdfPageSize,
    pdfCompression: PdfCompression,
    defaultIncludeOcr: Boolean,
    onSelectDefaultFormat: (ExportFormat) -> Unit,
    onSelectDefaultPageSize: (PdfPageSize) -> Unit,
    onSelectPdfCompression: (PdfCompression) -> Unit,
    onToggleDefaultOcr: (Boolean) -> Unit
) {
    val formatLabels = ExportFormat.entries.associateWith { stringResource(it.labelRes) }
    val pageSizeLabels = PdfPageSize.entries.associateWith { stringResource(it.labelRes) }
    val compLabels = PdfCompression.entries.associateWith { stringResource(it.labelRes) }

    SettingsCardContainer(spacingDp = 14) {
        SettingsRowHeader(icon = Icons.Rounded.PictureAsPdf, title = stringResource(R.string.settings_default_format), value = formatLabels.getValue(defaultFormat))
        SegmentedOptionRow(options = ExportFormat.entries, selectedOption = defaultFormat, labelFor = { formatLabels.getValue(it) }, onSelect = onSelectDefaultFormat)
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)

        SettingsRowHeader(icon = Icons.Rounded.Description, title = stringResource(R.string.settings_default_page_size), value = pageSizeLabels.getValue(defaultPageSize))
        SegmentedOptionRow(options = PdfPageSize.entries, selectedOption = defaultPageSize, labelFor = { pageSizeLabels.getValue(it) }, onSelect = onSelectDefaultPageSize)
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)

        SettingsRowHeader(icon = Icons.Rounded.Compress, title = stringResource(R.string.settings_pdf_compression), value = compLabels.getValue(pdfCompression))
        SegmentedOptionRow(options = PdfCompression.entries, selectedOption = pdfCompression, labelFor = { compLabels.getValue(it) }, onSelect = onSelectPdfCompression)
        Text(
            text = stringResource(R.string.settings_pdf_compression_detail, stringResource(pdfCompression.descriptionRes), pdfCompression.maxLongSidePx, pdfCompression.jpegQuality),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        ResolutionInfoBanner()
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
        DefaultOcrRow(defaultIncludeOcr = defaultIncludeOcr, onToggleDefaultOcr = onToggleDefaultOcr)
    }
}

@Composable
private fun ResolutionInfoBanner() {
    SurfaceCard(cornerRadius = 14.dp, containerColor = MaterialTheme.colorScheme.surfaceVariant) {
        Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Rounded.Info, contentDescription = stringResource(R.string.settings_resolution_info_cd), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Text(stringResource(R.string.settings_resolution_info), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun DefaultOcrRow(defaultIncludeOcr: Boolean, onToggleDefaultOcr: (Boolean) -> Unit) {
    CenteredRow(modifier = Modifier.fillMaxWidth(), spacing = 12.dp) {
        GradientIconBadge(icon = Icons.Rounded.TextFields)
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.settings_searchable_ocr), style = MaterialTheme.typography.titleMedium)
            Text(
                text = stringResource(R.string.ocr_langs_included_info),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("settings_ocr_included_info")
            )
        }
        Switch(checked = defaultIncludeOcr, onCheckedChange = onToggleDefaultOcr)
    }
}

@Composable
private fun TutorialShortcutCard(onOpenTutorial: () -> Unit) {
    SurfaceCard(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onOpenTutorial)
            .testTag("settings_view_tutorial_button")
    ) {
        CenteredRow(
            modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(16.dp),
            spacing = 12.dp
        ) {
            GradientIconBadge(icon = Icons.AutoMirrored.Rounded.HelpOutline)
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_view_tutorial), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(stringResource(R.string.settings_view_tutorial_subtitle), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun AdvancedSettingsCard(
    genericDocStampEnabled: Boolean,
    onToggleGenericDocStamp: (Boolean) -> Unit
) {
    var advancedExpanded by remember { mutableStateOf(false) }
    SurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            CenteredRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 58.dp)
                    .clickable { advancedExpanded = !advancedExpanded }
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("settings_advanced_toggle"),
                spacing = 12.dp
            ) {
                GradientIconBadge(icon = Icons.Rounded.Tune)
                Text(stringResource(R.string.settings_advanced_section), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
                Icon(
                    imageVector = if (advancedExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = stringResource(R.string.settings_advanced_section)
                )
            }
            AnimatedVisibility(
                visible = advancedExpanded,
                enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                    expandVertically(spring(dampingRatio = Spring.DampingRatioMediumBouncy)),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.settings_stamp_toggle), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Switch(checked = genericDocStampEnabled, onCheckedChange = onToggleGenericDocStamp, modifier = Modifier.testTag("settings_stamp_switch"))
                    }
                    Text(
                        text = stringResource(R.string.settings_stamp_description, QrMatrixEncoder.STAMP_URL),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun AboutVersionCard(
    state: ScanUiState,
    onCheckUpdatesNow: () -> Unit,
    onCancelUpdateCheck: () -> Unit
) {
    SettingsCardContainer(spacingDp = 10) {
        SettingsRowHeader(
            icon = Icons.Rounded.SystemUpdate,
            title = stringResource(R.string.settings_about_title),
            value = ""
        )
        Text(
            text = stringResource(
                R.string.settings_version_label_format,
                BuildConfig.VERSION_NAME,
                BuildConfig.VERSION_CODE
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("settings_version_label")
        )
        if (state.update.isChecking) {
            OutlinedButton(
                onClick = onCancelUpdateCheck,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("settings_updates_cancel_button")
            ) {
                Text(stringResource(R.string.pdf_tools_cancel))
            }
        }
        Button(
            onClick = onCheckUpdatesNow,
            enabled = !state.update.isChecking,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("settings_updates_check_button")
        ) {
            if (state.update.isChecking) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.settings_updates_checking))
            } else {
                Text(stringResource(R.string.settings_updates_check_now))
            }
        }
        state.update.statusMessage?.takeIf { it.isNotBlank() }?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("settings_updates_status")
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ErrorReportCard() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val copiedMsg = stringResource(R.string.settings_error_report_copied)
    val emptyMsg = stringResource(R.string.settings_error_report_empty)
    val shareTitle = stringResource(R.string.settings_error_report_share_title)
    val clearedMsg = stringResource(R.string.settings_error_report_cleared)
    var hasLogs by remember { mutableStateOf(AppLog.hasLogs(context.filesDir)) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }

    SettingsCardContainer(spacingDp = 10) {
        SettingsRowHeader(
            icon = Icons.Rounded.BugReport,
            title = stringResource(R.string.settings_error_report_title),
            value = ""
        )
        Text(
            text = stringResource(R.string.settings_error_report_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (!hasLogs) {
            Text(
                text = emptyMsg,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("settings_error_report_empty")
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    val report = AppLog.readReport(context.filesDir)
                    if (report.isNotBlank()) {
                        clipboard.setText(AnnotatedString(report))
                        feedbackMessage = copiedMsg
                    } else {
                        feedbackMessage = emptyMsg
                    }
                },
                enabled = hasLogs,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("settings_error_report_copy_button")
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.settings_error_report_copy))
            }
            OutlinedButton(
                onClick = {
                    val report = AppLog.readReport(context.filesDir)
                    if (report.isNotBlank()) {
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, report)
                        }
                        val chooser = Intent.createChooser(sendIntent, shareTitle)
                        runCatching { context.startActivity(chooser) }
                    }
                },
                enabled = hasLogs,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("settings_error_report_share_button")
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.settings_error_report_share))
            }
        }
        OutlinedButton(
            onClick = {
                AppLog.clearLogs(context.filesDir)
                hasLogs = false
                feedbackMessage = clearedMsg
            },
            enabled = hasLogs,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("settings_error_report_clear_button")
        ) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.settings_error_report_clear))
        }
        feedbackMessage?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun SettingsCardContainer(
    spacingDp: Int = 12,
    content: @Composable () -> Unit
) {
    SurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(spacingDp.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 6.dp, start = 4.dp).semantics { heading() }
    )
}

@Composable
private fun SettingsRowHeader(icon: ImageVector, title: String, value: String) {
    CenteredRow(modifier = Modifier.fillMaxWidth(), spacing = 12.dp) {
        GradientIconBadge(icon = icon)
        Text(text = title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        if (value.isNotBlank()) {
            Text(text = value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
        }
    }
}
