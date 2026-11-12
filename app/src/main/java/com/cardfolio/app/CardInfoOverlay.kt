package com.cardfolio.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * Draws the account name and amount directly on the card face without a background.
 *
 * Positions are normalized within the movable area. In [editable] mode each label consumes its
 * own drag/tap so the editor preview does not open its image picker; in read-only mode the
 * labels are inert and do not block list or carousel scrolling.
 */
@Composable
internal fun CardInfoOverlay(
    accountName: String,
    amountText: String,
    statusText: String?,
    archived: Boolean,
    settings: CardOverlaySettings,
    textColor: Color,
    shadow: Boolean,
    noteText: String? = null,
    modifier: Modifier = Modifier,
    editable: Boolean = false,
    onSettingsChange: ((CardOverlaySettings) -> Unit)? = null,
    onAmountClick: (() -> Unit)? = null,
    testTagPrefix: String = "card-info",
) {
    BoxWithConstraints(modifier.fillMaxSize().clipToBounds()) {
        val compact = maxWidth < 220.dp || maxHeight < 140.dp
        val large = maxWidth >= 320.dp && maxHeight >= 200.dp
        val inset = if (compact) 10.dp else 14.dp
        val density = LocalDensity.current
        val insetPx = with(density) { inset.toPx() }
        val containerWidth = constraints.maxWidth.toFloat()
        val containerHeight = constraints.maxHeight.toFloat()
        val textShadow = if (shadow) Shadow(Color.Black.copy(alpha = .72f), Offset(0f, 2f), 5f) else null
        val scale = settings.textScale.coerceIn(0.7f, 1.5f)
        val resolvedColor = settings.textColor?.let { Color(it.toInt()) } ?: textColor
        val nameStyle = (if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium).copy(
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.4.sp,
            shadow = textShadow
        ).scaled(scale)
        val amountStyle = (when {
            compact -> MaterialTheme.typography.titleSmall
            large -> MaterialTheme.typography.titleLarge
            else -> MaterialTheme.typography.titleMedium
        }).copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum", shadow = textShadow).scaled(scale)
        val captionStyle = MaterialTheme.typography.labelSmall.copy(shadow = textShadow).scaled(scale)
        val maxContentWidth = (maxWidth - inset * 2).coerceAtLeast(0.dp)
        val change = onSettingsChange

        if (settings.showAccountName && accountName.isNotBlank()) {
            PositionedCardLabel(
                x = settings.accountNameX,
                y = settings.accountNameY,
                containerWidth = containerWidth,
                containerHeight = containerHeight,
                insetPx = insetPx,
                editable = editable,
                onMove = { x, y -> change?.invoke(settings.copy(accountNameX = x, accountNameY = y)) },
                testTag = "$testTagPrefix-account-name"
            ) {
                Text(
                    text = accountName + if (archived) " · 已归档" else "",
                    color = resolvedColor.copy(alpha = .92f),
                    style = nameStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = maxContentWidth)
                )
            }
        }

        if (settings.showAmount && amountText.isNotBlank()) {
            PositionedCardLabel(
                x = settings.amountX,
                y = settings.amountY,
                containerWidth = containerWidth,
                containerHeight = containerHeight,
                insetPx = insetPx,
                editable = editable,
                onMove = { x, y -> change?.invoke(settings.copy(amountX = x, amountY = y)) },
                onClick = onAmountClick,
                testTag = "$testTagPrefix-amount"
            ) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = amountText,
                        color = resolvedColor,
                        style = amountStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = maxContentWidth)
                    )
                    if (statusText != null) {
                        Text(
                            text = statusText,
                            color = resolvedColor.copy(alpha = .78f),
                            style = captionStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = maxContentWidth)
                        )
                    }
                    if (noteText != null) {
                        Text(
                            text = noteText,
                            color = resolvedColor.copy(alpha = .78f),
                            style = captionStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = maxContentWidth)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PositionedCardLabel(
    x: Float,
    y: Float,
    containerWidth: Float,
    containerHeight: Float,
    insetPx: Float,
    editable: Boolean,
    onMove: (Float, Float) -> Unit,
    onClick: (() -> Unit)? = null,
    testTag: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val latestX by rememberUpdatedState(x)
    val latestY by rememberUpdatedState(y)
    val latestContainerWidth by rememberUpdatedState(containerWidth)
    val latestContainerHeight by rememberUpdatedState(containerHeight)
    val latestInset by rememberUpdatedState(insetPx)
    val latestOnMove by rememberUpdatedState(onMove)
    val drag = if (editable) {
        Modifier.cardLabelDrag { dx, dy ->
            val width = size.width.toFloat()
            val height = size.height.toFloat()
            latestOnMove(
                overlayAxisAfterDrag(latestX, dx, latestContainerWidth, width, latestInset),
                overlayAxisAfterDrag(latestY, dy, latestContainerHeight, height, latestInset)
            )
        }
    } else Modifier
    Box(
        Modifier
            .onSizeChanged { size = it }
            .offset {
                IntOffset(
                    overlayOffset(x, containerWidth, size.width.toFloat(), insetPx).roundToInt(),
                    overlayOffset(y, containerHeight, size.height.toFloat(), insetPx).roundToInt()
                )
            }
            .then(drag)
            .then(
                if (onClick != null) Modifier.clickable(
                    onClickLabel = "切换余额显示",
                    onClick = onClick,
                ) else Modifier
            )
            .testTag(testTag)
    ) {
        Column(content = content)
    }
}

private fun Modifier.cardLabelDrag(onDrag: (Float, Float) -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        down.consume()
        var dragging = false
        var total = Offset.Zero
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                change.consume()
                break
            }
            val delta = change.positionChange()
            total += delta
            if (!dragging && total.getDistance() > viewConfiguration.touchSlop) dragging = true
            if (dragging) {
                if (delta != Offset.Zero) onDrag(delta.x, delta.y)
                change.consume()
            }
        }
    }
}

private fun androidx.compose.ui.text.TextStyle.scaled(scale: Float) =
    if (fontSize.value.isFinite()) copy(fontSize = (fontSize.value * scale).sp) else this
