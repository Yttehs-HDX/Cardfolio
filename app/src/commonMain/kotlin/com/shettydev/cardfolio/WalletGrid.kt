package com.shettydev.cardfolio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp

private val GridCellMinWidth = 160.dp
private val LargeScreenMinWidth = 600.dp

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
            contentPadding = PaddingValues(top = WalletTopFadeHeight, bottom = maxOf(32.dp, LocalHomeIndicatorInset.current)),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(cards, key = { it.entry.id }) { card ->
                Box(Modifier.animateItem()) { content(card) }
            }
        }
    }
}
