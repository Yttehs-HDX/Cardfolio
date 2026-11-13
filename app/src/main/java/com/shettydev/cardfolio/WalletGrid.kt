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
import androidx.compose.ui.unit.dp

@Composable
fun WalletGrid(
    cards: List<DisplayCard>,
    modifier: Modifier = Modifier,
    content: @Composable (DisplayCard) -> Unit
) {
    val state = rememberLazyGridState()
    Box(Modifier.fillMaxSize().walletTopFade(blurEnabled = state.isScrollInProgress)) {
        LazyVerticalGrid(
            GridCells.Adaptive(160.dp),
            modifier = modifier,
            state = state,
            contentPadding = PaddingValues(top = WalletTopFadeHeight, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(cards, key = { it.entry.id }) { card ->
                Box(Modifier.animateItem()) { content(card) }
            }
        }
    }
}
