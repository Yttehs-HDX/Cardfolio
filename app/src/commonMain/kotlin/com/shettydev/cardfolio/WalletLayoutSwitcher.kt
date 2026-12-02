package com.shettydev.cardfolio

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.abs

internal enum class WalletLayout(val value: String) {
    Stack("Stack"), Grid("Grid"), Carousel("Carousel"), Wheel("Wheel");
    fun step(delta: Int): WalletLayout = entries[(ordinal + delta + entries.size) % entries.size]

    @Composable
    fun label(): String = if (this == Wheel) stringResource(CardfolioResources.string.layout_wheel_name) else value

    companion object { fun from(value: String) = entries.firstOrNull { it.value == value } ?: Stack }
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
fun WalletLayoutSwitcher(
    layout: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val current = WalletLayout.from(layout)
    val latestCurrent by rememberUpdatedState(current)
    val latestChange by rememberUpdatedState(onChange)
    val threshold = with(LocalDensity.current) { 24.dp.toPx() }
    val maximumOffset = with(LocalDensity.current) { 18.dp.toPx() }
    var menuOpen by remember { mutableStateOf(false) }
    var drag by remember { mutableFloatStateOf(0f) }
    var direction by remember { mutableIntStateOf(1) }
    fun step(delta: Int) { direction = delta; latestChange(latestCurrent.step(delta).value) }
    val nextStyle = stringResource(CardfolioResources.string.layout_next)
    val previousStyle = stringResource(CardfolioResources.string.layout_previous)
    val stateText = stringResource(CardfolioResources.string.layout_switcher_description, current.label())
    val buttonModifier = Modifier.testTag("layout-switcher").semantics {
        stateDescription = stateText
        customActions = listOf(
            CustomAccessibilityAction(nextStyle) { step(1); true },
            CustomAccessibilityAction(previousStyle) { step(-1); true }
        )
    }.pointerInput(threshold) {
        var total = 0f
        detectVerticalDragGestures(
            onDragStart = { total = 0f },
            onDragCancel = { total = 0f; drag = 0f },
            onDragEnd = {
                if (abs(total) >= threshold) step(if (total < 0f) 1 else -1)
                total = 0f; drag = 0f
            },
            onVerticalDrag = { change, amount ->
                total += amount
                drag = total.coerceIn(-maximumOffset, maximumOffset)
                change.consume()
            }
        )
    }
    val content: @Composable () -> Unit = {
        Icon(Icons.Default.SwapVert, contentDescription = null)
        Spacer(Modifier.width(4.dp))
        Box(Modifier.clipToBounds()) {
            AnimatedContent(current, transitionSpec = {
                (slideInVertically(tween(160)) { it * direction } + fadeIn(tween(160))) togetherWith
                    (slideOutVertically(tween(160)) { -it * direction } + fadeOut(tween(160)))
            }, label = "layout style") { target ->
                Text(target.label(), Modifier.graphicsLayer { translationY = drag })
            }
        }
    }
    if (compact) {
        Box(modifier) {
            TextButton(
                modifier = buttonModifier,
                onClick = { menuOpen = true },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            ) { content() }
            LayoutMenu(current, menuOpen, { menuOpen = false }) { item ->
                menuOpen = false
                direction = if (item.ordinal >= current.ordinal) 1 else -1
                if (item != current) onChange(item.value)
            }
        }
    } else {
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(stringResource(CardfolioResources.string.layout_label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Box {
                OutlinedButton(
                    modifier = buttonModifier,
                    onClick = { menuOpen = true },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) { content() }
                LayoutMenu(current, menuOpen, { menuOpen = false }) { item ->
                    menuOpen = false
                    direction = if (item.ordinal >= current.ordinal) 1 else -1
                    if (item != current) onChange(item.value)
                }
            }
        }
    }
}

@Composable
private fun LayoutMenu(
    current: WalletLayout,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onSelect: (WalletLayout) -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        WalletLayout.entries.forEach { item ->
            DropdownMenuItem(
                text = { Text(item.label()) },
                modifier = Modifier.testTag("layout-option-${item.value}"),
                leadingIcon = {
                    Icon(
                        when (item) {
                            WalletLayout.Stack -> Icons.Default.ViewAgenda
                            WalletLayout.Grid -> Icons.Default.GridView
                            WalletLayout.Carousel -> Icons.Default.ViewCarousel
                            WalletLayout.Wheel -> Icons.Default.PieChart
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                trailingIcon = if (item == current) {
                    ({ Icon(Icons.Default.Check, contentDescription = stringResource(CardfolioResources.string.state_current_style), tint = MaterialTheme.colorScheme.primary) })
                } else null,
                onClick = { onSelect(item) },
            )
        }
    }
}
