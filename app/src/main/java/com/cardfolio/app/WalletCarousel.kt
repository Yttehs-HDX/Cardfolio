package com.cardfolio.app

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun WalletCarousel(cards: List<DisplayCard>, modifier: Modifier = Modifier, content: @Composable (DisplayCard) -> Unit) {
    val pager = rememberPagerState(pageCount = { cards.size })
    HorizontalPager(pager, modifier = modifier, contentPadding = PaddingValues(horizontal = 24.dp),
        pageSpacing = 12.dp, key = { cards[it].entry.id }) { page -> content(cards[page]) }
}
