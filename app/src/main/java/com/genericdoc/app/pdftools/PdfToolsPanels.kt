package com.genericdoc.app.pdftools

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected as semanticsSelected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.genericdoc.app.R
import com.genericdoc.app.ui.components.CenteredRow
import com.genericdoc.app.ui.components.SurfaceCard
import com.genericdoc.app.ui.theme.AmberWarning
import com.genericdoc.app.ui.theme.IndigoPrimary
import com.genericdoc.app.vision.NormalizedPoint
import com.genericdoc.app.vision.PdfCompression
import com.genericdoc.app.vision.SignatureStroke

internal data class ToolPanelCallbacks(
    val onSetImageFormat: (ToolImageFormat) -> Unit,
    val onSetImageDpi: (ToolImageDpi) -> Unit,
    val onMoveMergeFile: (Int, Int) -> Unit,
    val onRemoveMergeFile: (Int) -> Unit,
    val onUpdatePageRangeInput: (String) -> Unit,
    val onTogglePageSelection: (Int) -> Unit,
    val onMovePageInOrder: (Int, Int) -> Unit,
    val onSetCompression: (PdfCompression) -> Unit,
    val onSetPassword: (String) -> Unit,
    val onSetPasswordConfirm: (String) -> Unit,
    val onSetSignaturePage: (Int) -> Unit,
    val onSetSignatureStrokes: (List<SignatureStroke>) -> Unit,
    val onSetSignaturePlacement: (Float, Float, Float) -> Unit,
    val onSetWatermarkUseSignature: (Boolean) -> Unit,
    val onSetWatermarkText: (String) -> Unit,
    val onSetWatermarkPosition: (WatermarkPosition) -> Unit,
    val onSetWatermarkOpacity: (Float) -> Unit,
    val onSetWatermarkAllPages: (Boolean) -> Unit
)

@Composable
internal fun ToolConfigurationPanel(
    tool: PdfToolType,
    state: PdfToolsUiState,
    callbacks: ToolPanelCallbacks
) {
    val pdf = state.primaryPdf
    SurfaceCard {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (tool) {
                PdfToolType.PDF_TO_IMAGES -> PdfToImagesConfigPanel(state, callbacks.onSetImageFormat, callbacks.onSetImageDpi)
                PdfToolType.PDF_TO_LONG_IMAGE -> PdfToLongImageConfigPanel(state, callbacks.onSetImageFormat)
                PdfToolType.MERGE_PDFS -> MergePdfsConfigPanel(state, callbacks.onMoveMergeFile, callbacks.onRemoveMergeFile)
                PdfToolType.EXTRACT_PAGES -> ExtractPagesConfigPanel(pdf, state, callbacks.onUpdatePageRangeInput, callbacks.onTogglePageSelection)
                PdfToolType.REORDER_PAGES -> if (pdf != null) ReorderPagesConfigPanel(pdf, state, callbacks.onMovePageInOrder)
                PdfToolType.COMPRESS_PDF -> CompressPdfConfigPanel(state, callbacks.onSetCompression)
                PdfToolType.PROTECT_PASSWORD -> ProtectPasswordConfigPanel(state, callbacks.onSetPassword, callbacks.onSetPasswordConfirm)
                PdfToolType.SIGN_PDF -> SignPdfConfigPanel(pdf, state, callbacks.onSetSignaturePage, callbacks.onSetSignatureStrokes, callbacks.onSetSignaturePlacement)
                PdfToolType.WATERMARK_PDF -> WatermarkPdfConfigPanel(pdf, state, callbacks)
                PdfToolType.TO_WORD_DOCX,
                PdfToolType.TO_PPTX,
                PdfToolType.TO_EXCEL_XLSX -> BasicOfficeNoticeCard()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PdfToImagesConfigPanel(
    state: PdfToolsUiState,
    onSetImageFormat: (ToolImageFormat) -> Unit,
    onSetImageDpi: (ToolImageDpi) -> Unit
) {
    Text(stringResource(R.string.pdf_tools_img_format), style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ToolImageFormat.entries.forEach { fmt ->
            FilterChip(
                selected = state.imageFormat == fmt,
                onClick = { onSetImageFormat(fmt) },
                label = { Text(stringResource(fmt.labelRes)) },
                modifier = Modifier.minimumInteractiveComponentSize()
            )
        }
    }
    Text(stringResource(R.string.pdf_tools_dpi), style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ToolImageDpi.entries.forEach { dpi ->
            FilterChip(
                selected = state.imageDpi == dpi,
                onClick = { onSetImageDpi(dpi) },
                label = { Text(stringResource(dpi.labelRes)) },
                modifier = Modifier.minimumInteractiveComponentSize()
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PdfToLongImageConfigPanel(
    state: PdfToolsUiState,
    onSetImageFormat: (ToolImageFormat) -> Unit
) {
    Text(stringResource(R.string.pdf_tools_img_format), style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ToolImageFormat.entries.forEach { fmt ->
            FilterChip(
                selected = state.imageFormat == fmt,
                onClick = { onSetImageFormat(fmt) },
                label = { Text(stringResource(fmt.labelRes)) },
                modifier = Modifier.minimumInteractiveComponentSize()
            )
        }
    }
    Text(stringResource(R.string.pdf_tools_long_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun MergePdfsConfigPanel(
    state: PdfToolsUiState,
    onMoveMergeFile: (Int, Int) -> Unit,
    onRemoveMergeFile: (Int) -> Unit
) {
    Text(stringResource(R.string.pdf_tools_merge_order, state.mergePdfs.size), style = MaterialTheme.typography.titleMedium)
    state.mergePdfs.forEachIndexed { idx, file ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.pdf_tools_merge_item_name, idx + 1, file.displayName), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.pdf_tools_pages_short, file.pageCount), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { onMoveMergeFile(idx, -1) }, enabled = idx > 0, modifier = Modifier.minimumInteractiveComponentSize()) {
                Icon(Icons.Rounded.ArrowUpward, contentDescription = stringResource(R.string.pdf_tools_move_up))
            }
            IconButton(onClick = { onMoveMergeFile(idx, +1) }, enabled = idx < state.mergePdfs.lastIndex, modifier = Modifier.minimumInteractiveComponentSize()) {
                Icon(Icons.Rounded.ArrowDownward, contentDescription = stringResource(R.string.pdf_tools_move_down))
            }
            IconButton(onClick = { onRemoveMergeFile(idx) }, modifier = Modifier.minimumInteractiveComponentSize()) {
                Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.pdf_tools_remove))
            }
        }
    }
}

@Composable
private fun ExtractPagesConfigPanel(
    pdf: LoadedPdfInfo?,
    state: PdfToolsUiState,
    onUpdatePageRangeInput: (String) -> Unit,
    onTogglePageSelection: (Int) -> Unit
) {
    OutlinedTextField(
        value = state.pageRangeInput,
        onValueChange = onUpdatePageRangeInput,
        label = { Text(stringResource(R.string.pdf_tools_pages_range_label)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("pdf_tools_range_input")
    )
    if (pdf != null) {
        PageThumbnailSelectorRow(thumbs = pdf.thumbnails, selected = state.selectedPages, onToggle = onTogglePageSelection)
    }
}

@Composable
private fun ReorderPagesConfigPanel(
    pdf: LoadedPdfInfo,
    state: PdfToolsUiState,
    onMovePageInOrder: (Int, Int) -> Unit
) {
    Text(stringResource(R.string.pdf_tools_reorder_hint), style = MaterialTheme.typography.titleMedium)
    state.reorderedIndices.forEachIndexed { pos, originalIdx ->
        CenteredRow(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(10.dp),
            spacing = 10.dp
        ) {
            pdf.thumbnails.getOrNull(originalIdx)?.takeIf { !it.isRecycled }?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = stringResource(R.string.pdf_tools_page_cd, originalIdx + 1),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(width = 44.dp, height = 58.dp).clip(RoundedCornerShape(8.dp))
                )
            }
            Text(stringResource(R.string.pdf_tools_reorder_pos, pos + 1, originalIdx + 1), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { onMovePageInOrder(pos, -1) }, enabled = pos > 0, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.pdf_tools_move_up))
            }
            OutlinedButton(onClick = { onMovePageInOrder(pos, +1) }, enabled = pos < state.reorderedIndices.lastIndex, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.pdf_tools_move_down))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompressPdfConfigPanel(
    state: PdfToolsUiState,
    onSetCompression: (PdfCompression) -> Unit
) {
    Text(stringResource(R.string.pdf_tools_compression_level), style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PdfCompression.entries.forEach { preset ->
            FilterChip(
                selected = state.compression == preset,
                onClick = { onSetCompression(preset) },
                label = { Text(stringResource(preset.labelRes)) },
                modifier = Modifier.minimumInteractiveComponentSize()
            )
        }
    }
    Text(
        text = stringResource(
            R.string.pdf_tools_compression_detail,
            stringResource(state.compression.descriptionRes),
            state.compression.maxLongSidePx,
            state.compression.jpegQuality
        ),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun ProtectPasswordConfigPanel(
    state: PdfToolsUiState,
    onSetPassword: (String) -> Unit,
    onSetPasswordConfirm: (String) -> Unit
) {
    SurfaceCard(cornerRadius = 14.dp, containerColor = AmberWarning) {
        CenteredRow(modifier = Modifier.padding(12.dp)) {
            Icon(Icons.Rounded.Warning, contentDescription = null, tint = Color(0xFF1A1A1A))
            Text(stringResource(R.string.pdf_tools_password_warning), style = MaterialTheme.typography.bodyMedium, color = Color(0xFF1A1A1A))
        }
    }
    OutlinedTextField(
        value = state.password,
        onValueChange = onSetPassword,
        label = { Text(stringResource(R.string.pdf_tools_password_label)) },
        visualTransformation = PasswordVisualTransformation(),
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("pdf_tools_password_input")
    )
    OutlinedTextField(
        value = state.passwordConfirm,
        onValueChange = onSetPasswordConfirm,
        label = { Text(stringResource(R.string.pdf_tools_password_confirm_label)) },
        visualTransformation = PasswordVisualTransformation(),
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("pdf_tools_password_confirm")
    )
}

@Composable
private fun SignPdfConfigPanel(
    pdf: LoadedPdfInfo?,
    state: PdfToolsUiState,
    onSetSignaturePage: (Int) -> Unit,
    onSetSignatureStrokes: (List<SignatureStroke>) -> Unit,
    onSetSignaturePlacement: (Float, Float, Float) -> Unit
) {
    if (pdf != null && pdf.pageCount > 1) {
        Text(stringResource(R.string.pdf_tools_page_to_sign), style = MaterialTheme.typography.titleMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(pdf.pageCount) { idx ->
                FilterChip(
                    selected = state.signaturePageIndex == idx,
                    onClick = { onSetSignaturePage(idx) },
                    label = { Text(stringResource(R.string.page_number_only, idx + 1)) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                )
            }
        }
    }
    SignatureDrawBox(strokes = state.signatureStrokes, onStrokesChanged = onSetSignatureStrokes)
    val pageThumb = pdf?.thumbnails?.getOrNull(state.signaturePageIndex)
    if (pageThumb != null && state.signatureStrokes.isNotEmpty()) {
        Text(stringResource(R.string.pdf_tools_drag_signature), style = MaterialTheme.typography.labelLarge)
        SignaturePlacementBox(
            pageBitmap = pageThumb,
            strokes = state.signatureStrokes,
            centerX = state.signatureCenterX,
            centerY = state.signatureCenterY,
            widthFrac = state.signatureWidthFraction,
            onMove = { nx, ny -> onSetSignaturePlacement(nx, ny, state.signatureWidthFraction) }
        )
        Text(stringResource(R.string.pdf_tools_signature_size), style = MaterialTheme.typography.labelLarge)
        Slider(
            value = state.signatureWidthFraction,
            onValueChange = { onSetSignaturePlacement(state.signatureCenterX, state.signatureCenterY, it) },
            valueRange = 0.16f..0.60f
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WatermarkPdfConfigPanel(
    pdf: LoadedPdfInfo?,
    state: PdfToolsUiState,
    callbacks: ToolPanelCallbacks
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = !state.watermarkUseSignature,
            onClick = { callbacks.onSetWatermarkUseSignature(false) },
            label = { Text(stringResource(R.string.pdf_tools_watermark_text_tab)) },
            modifier = Modifier.weight(1f).minimumInteractiveComponentSize()
        )
        FilterChip(
            selected = state.watermarkUseSignature,
            onClick = { callbacks.onSetWatermarkUseSignature(true) },
            label = { Text(stringResource(R.string.pdf_tools_watermark_sig_tab)) },
            modifier = Modifier.weight(1f).minimumInteractiveComponentSize()
        )
    }
    if (!state.watermarkUseSignature) {
        OutlinedTextField(
            value = state.watermarkText,
            onValueChange = callbacks.onSetWatermarkText,
            label = { Text(stringResource(R.string.pdf_tools_watermark_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    } else {
        SignatureDrawBox(strokes = state.signatureStrokes, onStrokesChanged = callbacks.onSetSignatureStrokes)
    }
    Text(stringResource(R.string.pdf_tools_watermark_position), style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WatermarkPosition.entries.forEach { pos ->
            FilterChip(
                selected = state.watermarkPosition == pos,
                onClick = { callbacks.onSetWatermarkPosition(pos) },
                label = { Text(stringResource(pos.labelRes)) },
                modifier = Modifier.minimumInteractiveComponentSize()
            )
        }
    }
    Text(stringResource(R.string.pdf_tools_watermark_opacity, (state.watermarkOpacity * 100).toInt()), style = MaterialTheme.typography.labelLarge)
    Slider(value = state.watermarkOpacity, onValueChange = callbacks.onSetWatermarkOpacity, valueRange = 0.10f..0.85f)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.pdf_tools_watermark_all_pages), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = state.watermarkAllPages, onCheckedChange = callbacks.onSetWatermarkAllPages)
    }
    if (!state.watermarkAllPages && pdf != null) {
        PageThumbnailSelectorRow(thumbs = pdf.thumbnails, selected = state.selectedPages, onToggle = callbacks.onTogglePageSelection)
    }
}

@Composable
private fun BasicOfficeNoticeCard() {
    SurfaceCard(cornerRadius = 14.dp, containerColor = MaterialTheme.colorScheme.surfaceVariant) {
        Text(
            text = stringResource(R.string.pdf_tools_basic_notice),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(12.dp)
        )
    }
}

@Composable
private fun PageThumbnailSelectorRow(
    thumbs: List<android.graphics.Bitmap>,
    selected: Set<Int>,
    onToggle: (Int) -> Unit
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(thumbs) { idx, bmp ->
            val isSel = selected.contains(idx)
            Box(
                modifier = Modifier
                    .size(width = 76.dp, height = 104.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .border(width = if (isSel) 3.dp else 1.dp, color = if (isSel) IndigoPrimary else MaterialTheme.colorScheme.outline, shape = RoundedCornerShape(12.dp))
                    .clickable(role = androidx.compose.ui.semantics.Role.Checkbox) { onToggle(idx) }
                    .semantics { semanticsSelected = isSel }
            ) {
                if (!bmp.isRecycled) {
                    Image(bitmap = bmp.asImageBitmap(), contentDescription = stringResource(R.string.pdf_tools_page_cd, idx + 1), contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                if (isSel) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = stringResource(R.string.pdf_tools_selected_cd), tint = IndigoPrimary, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp))
                }
                Text(
                    text = stringResource(R.string.page_number_only, idx + 1),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    modifier = Modifier.align(Alignment.BottomStart).background(Color.Black.copy(alpha = 0.65f)).padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun SignatureDrawBox(
    strokes: List<SignatureStroke>,
    onStrokesChanged: (List<SignatureStroke>) -> Unit
) {
    val draft = remember(strokes) { mutableStateListOf<SignatureStroke>().apply { addAll(strokes) } }
    var activePts by remember { mutableStateOf<List<NormalizedPoint>>(emptyList()) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.pdf_tools_draw_signature), style = MaterialTheme.typography.labelLarge)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(130.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
        ) {
            val wPx = with(LocalDensity.current) { maxWidth.toPx() }.coerceAtLeast(1f)
            val hPx = with(LocalDensity.current) { maxHeight.toPx() }.coerceAtLeast(1f)
            val sigPadCd = stringResource(R.string.pdf_tools_draw_signature)
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .semantics { contentDescription = sigPadCd }
                    .pointerInput(wPx, hPx) {
                        detectDragGestures(
                            onDragStart = { start -> activePts = listOf(NormalizedPoint((start.x / wPx).coerceIn(0f, 1f), (start.y / hPx).coerceIn(0f, 1f))) },
                            onDrag = { change, _ ->
                                change.consume()
                                activePts = activePts + NormalizedPoint((change.position.x / wPx).coerceIn(0f, 1f), (change.position.y / hPx).coerceIn(0f, 1f))
                            },
                            onDragEnd = {
                                if (activePts.size >= 2) {
                                    draft.add(SignatureStroke(activePts))
                                    onStrokesChanged(draft.toList())
                                }
                                activePts = emptyList()
                            },
                            onDragCancel = { activePts = emptyList() }
                        )
                    }
            ) {
                val all = if (activePts.isNotEmpty()) draft + SignatureStroke(activePts) else draft
                all.forEach { stroke ->
                    if (stroke.points.size >= 2) {
                        val path = Path().apply {
                            moveTo(stroke.points.first().x * size.width, stroke.points.first().y * size.height)
                            for (i in 1 until stroke.points.size) {
                                lineTo(stroke.points[i].x * size.width, stroke.points[i].y * size.height)
                            }
                        }
                        drawPath(path, Color(0xFF141852), style = Stroke(4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
            }
        }
        OutlinedButton(
            onClick = { draft.clear(); onStrokesChanged(emptyList()) },
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Text(stringResource(R.string.pdf_tools_clear_signature))
        }
    }
}

@Composable
private fun SignaturePlacementBox(
    pageBitmap: android.graphics.Bitmap,
    strokes: List<SignatureStroke>,
    centerX: Float,
    centerY: Float,
    widthFrac: Float,
    onMove: (Float, Float) -> Unit
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
    ) {
        val wPx = with(LocalDensity.current) { maxWidth.toPx() }.coerceAtLeast(1f)
        val hPx = with(LocalDensity.current) { maxHeight.toPx() }.coerceAtLeast(1f)
        if (!pageBitmap.isRecycled) {
            Image(bitmap = pageBitmap.asImageBitmap(), contentDescription = stringResource(R.string.pdf_tools_sign_preview_cd), contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(wPx, hPx) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        onMove((change.position.x / wPx).coerceIn(0.12f, 0.88f), (change.position.y / hPx).coerceIn(0.12f, 0.88f))
                    }
                }
        ) {
            val boxW = size.width * widthFrac
            val boxH = boxW * 0.48f
            val left = centerX * size.width - boxW * 0.5f
            val top = centerY * size.height - boxH * 0.5f
            drawRect(color = IndigoPrimary.copy(alpha = 0.14f), topLeft = Offset(left, top), size = Size(boxW, boxH))
            drawRect(color = IndigoPrimary, topLeft = Offset(left, top), size = Size(boxW, boxH), style = Stroke(width = 3f))
            strokes.forEach { stroke ->
                if (stroke.points.size >= 2) {
                    val path = Path().apply {
                        moveTo(left + stroke.points.first().x * boxW, top + stroke.points.first().y * boxH)
                        for (i in 1 until stroke.points.size) {
                            lineTo(left + stroke.points[i].x * boxW, top + stroke.points[i].y * boxH)
                        }
                    }
                    drawPath(path, Color(0xFF141852), style = Stroke(3.5f, cap = StrokeCap.Round))
                }
            }
        }
    }
}
