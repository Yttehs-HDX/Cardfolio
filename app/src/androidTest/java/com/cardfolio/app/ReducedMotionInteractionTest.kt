package com.cardfolio.app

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
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
class ReducedMotionInteractionTest {
    private val noMotion = object : MotionDurationScale { override val scaleFactor = 0f }
    @get:Rule val compose = createComposeRule(effectContext = noMotion)

    @Test fun stackReorderCommitsAndPagerStillSwipesWithZeroDurationScale() {
        val cards = (0 until 4).map {
            val id = "motion-$it"
            DisplayCard(WalletEntry(id, id, id, "", ""), CardFace(id, "/missing"))
        }
        var order: List<String>? = null
        var showStack by mutableStateOf(true)
        compose.setContent {
            val card: @androidx.compose.runtime.Composable (DisplayCard) -> Unit = {
                Box(Modifier.fillMaxWidth().height(160.dp).testTag(it.entry.id)) { Text(it.entry.name) }
            }
            if (showStack) WalletStack(cards, false, { ids, done -> order = ids; done(true) }, Modifier.testTag("wallet"), content = card)
            else WalletCarousel(cards, Modifier.testTag("pager"), card)
        }
        compose.onNodeWithTag("wallet").performTouchInput {
            down(Offset(center.x, top + 20f)); advanceEventTime(700); moveTo(Offset(center.x, bottom - 1f)); up()
        }
        compose.runOnIdle { assertEquals(listOf("motion-1", "motion-2", "motion-3", "motion-0"), order); showStack = false }
        compose.onNodeWithTag("pager").performTouchInput {
            swipe(percentOffset(.75f, .5f), percentOffset(.25f, .5f), durationMillis = 180)
        }
        compose.onNodeWithTag("motion-1").assertIsDisplayed()
    }
}
