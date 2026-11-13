package com.shettydev.cardfolio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test

@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
class ReducedMotionInteractionTest {
    private val noMotion = object : MotionDurationScale { override val scaleFactor = 0f }
    @get:Rule val compose = createComposeRule(effectContext = noMotion)

    @Test fun stackPagingAndPagerSwipesWorkWithZeroDurationScale() {
        val cards = (0 until 4).map {
            val id = "motion-$it"
            DisplayCard(WalletEntry(id, id, id, "", ""), CardFace(id, "/missing"))
        }
        var showStack by mutableStateOf(true)
        compose.setContent {
            val card: @androidx.compose.runtime.Composable (DisplayCard) -> Unit = {
                Box(Modifier.fillMaxWidth().height(160.dp).testTag(it.entry.id)) { Text(it.entry.name) }
            }
            if (showStack) WalletStack(cards, Modifier.testTag("wallet"), content = card)
            else WalletCarousel(cards, Modifier.testTag("pager"), card)
        }
        val page = with(compose.density) { 160.dp.toPx() }
        compose.onNodeWithTag("wallet").performTouchInput {
            swipe(center, center + Offset(0f, -page * 0.65f), durationMillis = 250)
        }
        compose.onNodeWithTag("motion-1").assertIsDisplayed()
        compose.runOnIdle { showStack = false }
        compose.onNodeWithTag("pager").performTouchInput {
            swipe(percentOffset(.75f, .5f), percentOffset(.25f, .5f), durationMillis = 180)
        }
        compose.onNodeWithTag("motion-1").assertIsDisplayed()
    }
}
