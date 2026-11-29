package com.shettydev.cardfolio

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class WalletLayoutSwitcherTest {
    @get:Rule val compose = createComposeRule()

    @Test fun verticalSwipesCycleAndCancelledDragDoesNotChangeStyle() {
        var layout by mutableStateOf("Stack")
        val changes = mutableListOf<String>()
        compose.setContent { MaterialTheme { WalletLayoutSwitcher(layout, { layout = it; changes += it }) } }
        val switcher = compose.onNodeWithTag("layout-switcher")
        switcher.performTouchInput { swipeUp(durationMillis = 180) }
        compose.onNodeWithText("Grid").assertIsDisplayed()
        switcher.performTouchInput { swipeUp(durationMillis = 180) }
        compose.onNodeWithText("Carousel").assertIsDisplayed()
        switcher.performTouchInput { swipeUp(durationMillis = 180) }
        compose.onNodeWithText("Wheel").assertIsDisplayed()
        switcher.performTouchInput { swipeUp(durationMillis = 180) }
        compose.onNodeWithText("Stack").assertIsDisplayed()
        switcher.performTouchInput { swipeDown(durationMillis = 180) }
        compose.onNodeWithText("Wheel").assertIsDisplayed()
        switcher.performTouchInput { down(center); moveBy(Offset(0f, -height * .8f)); cancel() }
        compose.onNodeWithText("Wheel").assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf("Grid", "Carousel", "Wheel", "Stack", "Wheel"), changes) }
    }

    @Test fun tapOffersExplicitChoicesAndAccessibleActions() {
        var layout by mutableStateOf("Stack")
        compose.setContent { MaterialTheme { WalletLayoutSwitcher(layout, { layout = it }) } }
        val switcher = compose.onNodeWithTag("layout-switcher")
        switcher.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "当前样式 Stack；上下滑动切换，点击选择"))
        switcher.performClick()
        compose.onNodeWithTag("layout-option-Carousel").performClick()
        compose.onNodeWithText("Carousel").assertIsDisplayed()
        val actions = switcher.fetchSemanticsNode().config[SemanticsActions.CustomActions]
        compose.runOnIdle { actions.single { it.label == "下一个样式" }.action() }
        compose.onNodeWithText("Wheel").assertIsDisplayed()
    }

    @Test fun wheelCanBeSelectedFromTheMenuAndKeepsStableStorageValue() {
        var layout by mutableStateOf("Stack")
        val changes = mutableListOf<String>()
        compose.setContent { MaterialTheme { WalletLayoutSwitcher(layout, { layout = it; changes += it }) } }
        compose.onNodeWithTag("layout-switcher").performClick()
        compose.onNodeWithTag("layout-option-Wheel").performClick()
        compose.onNodeWithText("Wheel").assertIsDisplayed()
        compose.onNodeWithTag("layout-switcher").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "当前样式 Wheel；上下滑动切换，点击选择")
        )
        compose.runOnIdle { assertEquals(listOf("Wheel"), changes) }
    }
}
