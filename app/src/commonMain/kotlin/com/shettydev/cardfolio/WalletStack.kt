package com.shettydev.cardfolio

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
fun WalletStack(
    cards: List<DisplayCard>,
    modifier: Modifier = Modifier,
    onOpen: (DisplayCard) -> Unit,
    content: @Composable (DisplayCard, () -> Unit) -> Unit,
) {
    var expandedId by rememberSaveable { mutableStateOf<String?>(null) }
    val bottomInset = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = cards.lastIndex.coerceAtLeast(0))
    LazyColumn(
        modifier = modifier.fillMaxSize().walletTopFade(blurEnabled = listState.isScrollInProgress),
        state = listState,
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(
            top = WalletTopFadeHeight,
            bottom = maxOf(bottomInset, LocalHomeIndicatorInset.current) + 16.dp,
        ),
    ) {
        items(cards.size, key = { cards[cards.lastIndex - it].entry.id }) { index ->
            val card = cards[cards.lastIndex - index]
            val expanded = expandedId == card.entry.id
            val last = index == cards.lastIndex
            val progress = remember { Animatable(if (expanded) 1f else 0f) }
            val requester = remember { BringIntoViewRequester() }
            LaunchedEffect(expanded) {
                val target = if (expanded) 1f else 0f
                if (progress.value == target) return@LaunchedEffect
                progress.animateTo(target, tween(240))
                if (expanded) {
                    withFrameNanos { }
                    requester.bringIntoView()
                }
            }
            Box(
                Modifier.padding(horizontal = 16.dp).widthIn(max = 520.dp).fillMaxWidth()
                    .bringIntoViewRequester(requester)
                    .layout { measurable, constraints ->
                        val face = measurable.measure(constraints)
                        val band = if (last) face.height else minOf(face.height, 56.dp.roundToPx())
                        val height = band + (face.height + 12.dp.roundToPx() - band) * progress.value
                        layout(face.width, height.roundToInt()) { face.place(0, 0) }
                    }
            ) {
                CompositionLocalProvider(LocalCardElevation provides 2.dp) {
                    content(card) {
                        if (expanded || (last && expandedId == null)) onOpen(card) else expandedId = card.entry.id
                    }
                }
            }
        }
    }
}
