package com.genericdoc.app.ui.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.genericdoc.app.R
import com.genericdoc.app.data.prefs.AppOperationMode
import com.genericdoc.app.ui.components.CenteredRow
import com.genericdoc.app.ui.components.GradientIconBadge
import com.genericdoc.app.ui.components.SurfaceCard
import com.genericdoc.app.ui.scan.PendingDraftSummary
import com.genericdoc.app.ui.theme.CyanAccent
import com.genericdoc.app.ui.theme.EmeraldSuccess
import com.genericdoc.app.ui.theme.IndigoPrimary
import com.genericdoc.app.ui.theme.PrimaryGradientBrush
import com.genericdoc.app.ui.theme.VioletAccent

@Composable
internal fun LibraryHeaderSection(
    appMode: AppOperationMode,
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
        AppModePillChip(appMode = appMode, onClick = onOpenModePicker)
    }
}

@Composable
internal fun AppModePillChip(
    appMode: AppOperationMode,
    onClick: () -> Unit
) {
    val isEffectiveOnline = appMode == AppOperationMode.ONLINE
    val labelRes = if (isEffectiveOnline) R.string.app_mode_chip_online else R.string.app_mode_chip_offline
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
internal fun LibrarySearchField(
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
internal fun SelectionActionBar(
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
internal fun QuickActionsSection(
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
internal fun EmptyDocumentHeroIllustration(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(VioletAccent.copy(alpha = 0.28f), IndigoPrimary.copy(alpha = 0.14f), Color.Transparent),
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
        drawRoundRect(Color.White, Offset(sheetLeft, sheetTop), Size(sheetW, sheetH), CornerRadius(24f, 24f))
        drawRoundRect(IndigoPrimary.copy(alpha = 0.22f), Offset(sheetLeft, sheetTop), Size(sheetW, sheetH), CornerRadius(24f, 24f), Stroke(width = 3f))
        for (i in 0..3) {
            val y = h * (0.31f + i * 0.105f)
            val end = if (i == 3) w * 0.55f else w * 0.68f
            drawLine(
                color = IndigoPrimary.copy(alpha = if (i == 0) 0.55f else 0.24f),
                start = Offset(w * 0.32f, y),
                end = Offset(end, y),
                strokeWidth = if (i == 0) 9f else 7f,
                cap = StrokeCap.Round
            )
        }
        val pad = w * 0.14f
        val bLen = w * 0.11f
        val cornersPath = Path().apply {
            moveTo(pad, pad + bLen); lineTo(pad, pad); lineTo(pad + bLen, pad)
            moveTo(w - pad - bLen, pad); lineTo(w - pad, pad); lineTo(w - pad, pad + bLen)
            moveTo(w - pad, h - pad - bLen); lineTo(w - pad, h - pad); lineTo(w - pad - bLen, h - pad)
            moveTo(pad + bLen, h - pad); lineTo(pad, h - pad); lineTo(pad, h - pad - bLen)
        }
        drawPath(
            path = cornersPath,
            brush = Brush.linearGradient(listOf(CyanAccent, VioletAccent)),
            style = Stroke(width = 8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
private fun ScanHeroCard(onClick: () -> Unit, modifier: Modifier = Modifier) {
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
                Icon(Icons.Rounded.DocumentScanner, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.library_scan_card_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White)
                Text(stringResource(R.string.library_scan_card_subtitle), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.90f))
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
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GradientIconBadge(icon = icon, size = 38.dp, iconSize = 20.dp)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun PendingDraftCard(
    draft: PendingDraftSummary,
    onResume: () -> Unit,
    onDiscard: () -> Unit
) {
    SurfaceCard(containerColor = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CenteredRow(spacing = 10.dp) {
                GradientIconBadge(icon = Icons.Rounded.History, size = 38.dp, iconSize = 20.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.library_draft_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text(stringResource(R.string.library_draft_pages, draft.pageCount), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f))
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDiscard, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("draft_discard_button")) {
                    Text(stringResource(R.string.library_draft_discard))
                }
                Button(onClick = onResume, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("draft_resume_button")) {
                    Text(stringResource(R.string.library_draft_resume))
                }
            }
        }
    }
}

@Composable
internal fun FirstSaveCelebrationBanner(onDismiss: () -> Unit) {
    SurfaceCard(cornerRadius = 20.dp, containerColor = EmeraldSuccess.copy(alpha = 0.16f), modifier = Modifier.fillMaxWidth()) {
        CenteredRow(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), spacing = 10.dp) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = EmeraldSuccess, modifier = Modifier.size(26.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.library_first_save_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Text(stringResource(R.string.library_first_save_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onDismiss, modifier = Modifier.minimumInteractiveComponentSize()) {
                Text(stringResource(R.string.action_close))
            }
        }
    }
}

@Composable
internal fun EmptySearchCard(onClear: () -> Unit) {
    SurfaceCard(cornerRadius = 24.dp, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
            Text(stringResource(R.string.library_empty_search_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
            Text(stringResource(R.string.library_empty_search_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            OutlinedButton(onClick = onClear, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.library_clear_search_button))
            }
        }
    }
}
