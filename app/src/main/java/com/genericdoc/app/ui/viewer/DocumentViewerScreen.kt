package com.genericdoc.app.ui.viewer

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.genericdoc.app.R
import com.genericdoc.app.ui.components.CenteredRow
import com.genericdoc.app.ui.components.SurfaceCard
import kotlin.math.abs

@Composable
fun DocumentViewerScreen(
    docId: Long,
    initialQuery: String,
    viewModel: DocumentViewerViewModel,
    onEditDocument: (Long, DocumentEditKind) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    refreshToken: Long = 0L
) {
    BackHandler { onBack() }

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.actionMessage) {
        val msg = state.actionMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearActionMessage()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            ViewerTopBar(
                title = state.title.ifBlank { stringResource(R.string.nav_documents) },
                canShare = state.status == DocumentViewerStatus.Ready && !state.isLegacyToolPreview,
                canEdit = state.status == DocumentViewerStatus.Ready &&
                    state.editKind != DocumentEditKind.NONE &&
                    !state.isLegacyToolPreview,
                onBack = onBack,
                onShare = viewModel::shareCurrentDocument,
                onEdit = { onEditDocument(docId, state.editKind) }
            )
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
            contentAlignment = Alignment.Center
        ) {
            val density = LocalDensity.current
            val targetWidthPx = remember(maxWidth, density) {
                with(density) { maxWidth.coerceAtMost(720.dp).toPx().toInt().coerceIn(480, 1800) }
            }

            LaunchedEffect(docId, initialQuery, targetWidthPx, refreshToken) {
                viewModel.loadDocument(
                    docId = docId,
                    initialQuery = initialQuery,
                    targetWidthPx = targetWidthPx,
                    forceReload = refreshToken > 0L
                )
            }

            when (val status = state.status) {
                DocumentViewerStatus.Loading -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = stringResource(R.string.viewer_loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                DocumentViewerStatus.MissingFile -> {
                    ViewerStatusCard(
                        icon = Icons.Rounded.Description,
                        title = stringResource(R.string.viewer_missing_file_title),
                        body = stringResource(R.string.viewer_missing_file_body),
                        onBack = onBack
                    )
                }

                DocumentViewerStatus.EncryptedPdf -> {
                    ViewerStatusCard(
                        icon = Icons.Rounded.Lock,
                        title = stringResource(R.string.viewer_encrypted_title),
                        body = stringResource(R.string.viewer_encrypted_body),
                        onBack = onBack
                    )
                }

                is DocumentViewerStatus.Error -> {
                    ViewerStatusCard(
                        icon = Icons.Rounded.ErrorOutline,
                        title = stringResource(R.string.viewer_error_title),
                        body = status.message,
                        onRetry = {
                            viewModel.loadDocument(
                                docId = docId,
                                initialQuery = initialQuery,
                                targetWidthPx = targetWidthPx,
                                forceReload = true
                            )
                        },
                        onBack = onBack
                    )
                }

                DocumentViewerStatus.Ready -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (state.isLegacyToolPreview) {
                            LegacyToolNoticeBanner(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 720.dp)
                                    .align(Alignment.CenterHorizontally)
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                            )
                        }
                        ViewerPagesContent(
                            state = state,
                            targetWidthPx = targetWidthPx,
                            onVisibleRangeChanged = { first, last ->
                                viewModel.onVisiblePagesChanged(first, last, targetWidthPx)
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewerTopBar(
    title: String,
    canShare: Boolean,
    canEdit: Boolean,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onEdit: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        CenteredRow(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            spacing = 4.dp
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("viewer_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() }
            )
            if (canShare) {
                IconButton(
                    onClick = onShare,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("viewer_share_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = stringResource(R.string.viewer_share_cd),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            if (canEdit) {
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("viewer_edit_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = stringResource(R.string.viewer_edit_cd),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun LegacyToolNoticeBanner(modifier: Modifier = Modifier) {
    SurfaceCard(
        cornerRadius = 14.dp,
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        modifier = modifier.testTag("viewer_legacy_tool_notice")
    ) {
        CenteredRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            spacing = 10.dp
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = stringResource(R.string.viewer_legacy_tool_notice),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ViewerPagesContent(
    state: DocumentViewerUiState,
    targetWidthPx: Int,
    onVisibleRangeChanged: (firstVisible: Int, lastVisible: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    var scrolledToInitial by remember(state.docId, state.initialPageIndex) { mutableStateOf(false) }

    LaunchedEffect(state.status, state.docId, state.initialPageIndex, state.pageCount) {
        if (!scrolledToInitial && state.status == DocumentViewerStatus.Ready && state.pageCount > 0) {
            val target = state.initialPageIndex.coerceIn(0, state.pageCount - 1)
            if (target > 0) {
                listState.scrollToItem(target)
            }
            scrolledToInitial = true
        }
    }

    val visibleRange by remember(state.pageCount) {
        derivedStateOf {
            val layout = listState.layoutInfo
            val first = layout.visibleItemsInfo.firstOrNull()?.index ?: 0
            val last = layout.visibleItemsInfo.lastOrNull()?.index ?: first
            first to last
        }
    }

    LaunchedEffect(visibleRange, targetWidthPx, state.pageCount) {
        if (state.pageCount > 0) {
            onVisibleRangeChanged(visibleRange.first, visibleRange.second)
        }
    }

    val currentPageOneBased by remember(state.pageCount) {
        derivedStateOf {
            (listState.firstVisibleItemIndex + 1).coerceIn(1, state.pageCount.coerceAtLeast(1))
        }
    }

    Box(modifier = modifier.fillMaxWidth()) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .testTag("viewer_pages_list")
        ) {
            items(count = state.pageCount, key = { idx -> idx }) { pageIndex ->
                val bmp = state.pageBitmaps[pageIndex]
                val aspectRatio = state.pageAspectRatios[pageIndex] ?: (1f / 1.414f)
                ZoomableViewerPageCard(
                    bitmap = bmp,
                    aspectRatio = aspectRatio,
                    contentDescription = stringResource(R.string.viewer_page_cd, pageIndex + 1, state.pageCount),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)
                )
            }
            item(key = "viewer_bottom_padding") {
                Spacer(modifier = Modifier.height(52.dp))
            }
        }

        if (state.pageCount > 0) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.88f),
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                tonalElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp)
                    .testTag("viewer_page_indicator")
            ) {
                Text(
                    text = stringResource(R.string.viewer_page_indicator, currentPageOneBased, state.pageCount),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun ZoomableViewerPageCard(
    bitmap: Bitmap?,
    aspectRatio: Float,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    fun clampOffset(candidate: Offset, targetScale: Float): Offset {
        if (targetScale <= 1.01f || containerSize.width <= 0 || containerSize.height <= 0) {
            return Offset.Zero
        }
        val maxX = (containerSize.width * (targetScale - 1f)) / 2f
        val maxY = (containerSize.height * (targetScale - 1f)) / 2f
        return Offset(
            x = candidate.x.coerceIn(-maxX, maxX),
            y = candidate.y.coerceIn(-maxY, maxY)
        )
    }

    SurfaceCard(
        cornerRadius = 14.dp,
        containerColor = Color.White,
        modifier = modifier
            .onSizeChanged { containerSize = it }
            .clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.2f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                            offset = Offset.Zero
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        val isPinching = pressedCount > 1 && abs(zoomChange - 1f) > 0.001f
                        if (isPinching || scale > 1.02f) {
                            val newScale = (scale * zoomChange).coerceIn(1f, 4f)
                            val newOffset = if (newScale <= 1.02f) {
                                Offset.Zero
                            } else {
                                clampOffset(offset + panChange, newScale)
                            }
                            scale = newScale
                            offset = newOffset
                            if (pressedCount > 1 || (newScale > 1.02f && panChange != Offset.Zero)) {
                                event.changes.forEach { change ->
                                    if (change.positionChanged()) change.consume()
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
    ) {
        val safeRatio = aspectRatio.coerceIn(0.35f, 3.0f)
        if (bitmap != null && !bitmap.isRecycled) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y
                    )
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(safeRatio)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
            }
        }
    }
}

@Composable
private fun ViewerStatusCard(
    icon: ImageVector,
    title: String,
    body: String,
    onRetry: (() -> Unit)? = null,
    onBack: () -> Unit
) {
    SurfaceCard(
        cornerRadius = 22.dp,
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 460.dp)
            .padding(24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(44.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (onRetry != null) {
                Button(
                    onClick = onRetry,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.action_retry))
                }
            }
            OutlinedButton(
                onClick = onBack,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.cd_back))
            }
        }
    }
}
