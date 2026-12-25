package com.shettydev.cardfolio

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private val GridCellMinWidth = 160.dp
private val LargeScreenMinWidth = 600.dp
private val GridContentHorizontalPadding = 16.dp
private val GridScrollbarWidth = 20.dp
private val GridScrollbarThumbWidth = 8.dp
private val GridScrollbarActiveThumbWidth = 12.dp
private val GridScrollbarVerticalInset = 6.dp
private val GridScrollbarMinThumbHeight = 32.dp

@Composable
fun WalletGrid(
    cards: List<DisplayCard>,
    modifier: Modifier = Modifier,
    content: @Composable (DisplayCard) -> Unit
) {
    val state = rememberLazyGridState()
    // Phones stay single-column; tablets and unfolded foldables get adaptive columns.
    val windowWidth = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.width.toDp()
    }
    val columns = if (windowWidth >= LargeScreenMinWidth) {
        GridCells.Adaptive(GridCellMinWidth)
    } else {
        GridCells.Fixed(1)
    }
    Box(Modifier.fillMaxSize().walletTopFade(blurEnabled = state.isScrollInProgress)) {
        LazyVerticalGrid(
            columns,
            modifier = modifier,
            state = state,
            contentPadding = PaddingValues(
                start = GridContentHorizontalPadding,
                end = GridContentHorizontalPadding,
                top = WalletTopFadeHeight,
                bottom = maxOf(32.dp, LocalHomeIndicatorInset.current),
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(cards, key = { it.entry.id }) { card ->
                Box(Modifier.animateItem()) { content(card) }
            }
        }
        GridScrollbar(state, Modifier.align(Alignment.CenterEnd))
    }
}

private data class GridScrollbarInfo(
    val metrics: GridScrollbarMetrics,
    val columns: Int,
    val itemCount: Int,
)

private fun gridScrollbarInfo(state: LazyGridState): GridScrollbarInfo? {
    val layout = state.layoutInfo
    val visible = layout.visibleItemsInfo
    val itemCount = layout.totalItemsCount
    if (itemCount <= 0 || visible.isEmpty()) return null
    val columns = (visible.maxOfOrNull { it.column } ?: 0) + 1
    val totalRows = (itemCount + columns - 1) / columns
    val firstRow = (state.firstVisibleItemIndex / columns).coerceAtLeast(0)
    val lastRow = visible.maxOf { it.row }
    val visibleRows = (lastRow - firstRow + 1).coerceAtLeast(1)
    val firstRowHeight = visible.filter { it.row == firstRow }.maxOfOrNull { it.size.height }?.coerceAtLeast(1) ?: 1
    val offsetFraction = state.firstVisibleItemScrollOffset.toFloat() / firstRowHeight
    val metrics = GridScrollbarMath.metrics(totalRows, visibleRows, firstRow, offsetFraction)
    if (!metrics.visible) return null
    return GridScrollbarInfo(metrics = metrics, columns = columns, itemCount = itemCount)
}

@Composable
private fun GridScrollbar(state: LazyGridState, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val info by remember(state) { derivedStateOf { gridScrollbarInfo(state) } }
    var draggingProgress by remember { mutableStateOf<Float?>(null) }
    var scrollJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val current = info ?: return
    val active = draggingProgress != null || state.isScrollInProgress
    val thumbColor by animateColorAsState(
        targetValue = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (active) 0.55f else 0.32f),
        label = "grid scrollbar thumb color",
    )
    val thumbWidth by animateDpAsState(
        targetValue = if (active) GridScrollbarActiveThumbWidth else GridScrollbarThumbWidth,
        label = "grid scrollbar thumb width",
    )
    val layoutDirection = LocalLayoutDirection.current
    val insetPx = with(density) { GridScrollbarVerticalInset.toPx() }
    val minThumbPx = with(density) { GridScrollbarMinThumbHeight.toPx() }
    val latestInfo by rememberUpdatedState(current)
    Box(
        modifier
            .width(GridScrollbarWidth)
            .fillMaxHeight()
            .testTag("grid-scrollbar")
            .pointerInput(state) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = latestInfo
                    val trackHeight = size.height - insetPx * 2f
                    if (trackHeight <= 0f) return@awaitEachGesture
                    val thumbHeight = GridScrollbarMath.thumbHeightPx(trackHeight, start.metrics.thumbFraction, minThumbPx)
                    val thumbTop = GridScrollbarMath.thumbTopPx(trackHeight, thumbHeight, start.metrics.progress)
                    var grabOffset = (down.position.y - insetPx) - thumbTop
                    if (grabOffset !in 0f..thumbHeight) grabOffset = thumbHeight / 2f
                    try {
                        fun applyProgress(progress: Float) {
                            draggingProgress = progress
                            val row = GridScrollbarMath.targetRow(progress, start.metrics.maxFirstRow)
                            val index = GridScrollbarMath.targetItemIndex(row, start.columns, start.itemCount)
                            scrollJob?.cancel()
                            scrollJob = scope.launch { state.scrollToItem(index) }
                        }
                        val downProgress = GridScrollbarMath.dragProgress(
                            touchY = down.position.y - insetPx,
                            grabOffsetPx = grabOffset,
                            trackHeightPx = trackHeight,
                            thumbHeightPx = thumbHeight,
                        )
                        if (downProgress != start.metrics.progress) applyProgress(downProgress)
                        else draggingProgress = start.metrics.progress
                        down.consume()
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val progress = GridScrollbarMath.dragProgress(
                                touchY = change.position.y - insetPx,
                                grabOffsetPx = grabOffset,
                                trackHeightPx = trackHeight,
                                thumbHeightPx = thumbHeight,
                            )
                            change.consume()
                            applyProgress(progress)
                        }
                    } finally {
                        draggingProgress = null
                    }
                }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val trackHeight = size.height - insetPx * 2f
            if (trackHeight <= 0f) return@Canvas
            val thumbHeight = GridScrollbarMath.thumbHeightPx(trackHeight, current.metrics.thumbFraction, minThumbPx)
            val progress = draggingProgress ?: current.metrics.progress
            val top = insetPx + GridScrollbarMath.thumbTopPx(trackHeight, thumbHeight, progress)
            val thumbWidthPx = thumbWidth.toPx()
            val left = if (layoutDirection == LayoutDirection.Rtl) 0f else size.width - thumbWidthPx
            drawRoundRect(
                color = thumbColor,
                topLeft = Offset(left, top),
                size = Size(thumbWidthPx, thumbHeight),
                cornerRadius = CornerRadius(thumbWidthPx / 2f, thumbWidthPx / 2f),
            )
        }
    }
}
