package com.cardfolio.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LazyItemZIndexTest {
    @get:Rule val compose = createComposeRule()

    private val pitch = 52.dp
    private val cardHeight = 200.dp

    @Composable
    private fun LazyProbe(ids: List<String>, modifier: Modifier = Modifier, onTap: (String) -> Unit = {}) {
        LazyColumn(modifier = modifier, state = rememberLazyListState()) {
            itemsIndexed(ids, key = { _, id -> id }) { index, id ->
                Box(
                    Modifier.zIndex(-index.toFloat()).layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints.copy(maxHeight = Constraints.Infinity))
                        val slot = if (index == 0) placeable.height else pitch.roundToPx()
                        layout(placeable.width, slot) {
                            placeable.place(0, if (index == 0) 0 else slot - placeable.height)
                        }
                    }
                ) {
                    Box(
                        Modifier.fillMaxWidth().height(cardHeight).testTag(id).clickable { onTap(id) }
                            .background(if (index == 0) Color.Red else Color.Blue)
                    )
                }
            }
        }
    }

    @Test
    fun lazyZIndexDrawsFrontOnTopAndBandBelow() {
        compose.setContent { LazyProbe(listOf("front", "back"), Modifier.fillMaxSize().testTag("probe")) }
        compose.waitForIdle()
        val image = compose.onNodeWithTag("probe").captureToImage().toPixelMap()
        val y = with(compose.density) { listOf(100.dp.toPx(), 150.dp.toPx(), 210.dp.toPx(), 240.dp.toPx()).map { it.toInt() } }
        val x = image.width / 2
        assertEquals(Color.Red, image[x, y[0]])
        assertEquals(Color.Red, image[x, y[1]])
        assertEquals(Color.Blue, image[x, y[2]])
        assertEquals(Color.Blue, image[x, y[3]])
    }

    @Test
    fun lazyBandAndCoveredBodyHitTheExpectedCards() {
        var tapped: String? = null
        compose.setContent { LazyProbe(listOf("front", "back"), Modifier.fillMaxSize().testTag("probe")) { tapped = it } }
        compose.onNodeWithTag("probe").performTouchInput { click(Offset(center.x, 100.dp.toPx())) }
        compose.runOnIdle { assertEquals("front", tapped) }
        compose.onNodeWithTag("probe").performTouchInput { click(Offset(center.x, 210.dp.toPx())) }
        compose.runOnIdle { assertEquals("back", tapped) }
    }
}
