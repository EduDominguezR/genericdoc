package com.genericdoc.app.ui.library

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.genericdoc.app.R
import com.genericdoc.app.data.local.DocumentListItem
import com.genericdoc.app.data.local.SearchNormalizer
import com.genericdoc.app.ui.components.SurfaceCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DocumentCard(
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
            .semantics {
                if (isSelectionActive || isSelected) {
                    selected = isSelected
                }
            }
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
                style = SpanStyle(background = highlightBg, color = highlightFg, fontWeight = FontWeight.Bold),
                start = range.start,
                end = range.end
            )
        }
    }
}
