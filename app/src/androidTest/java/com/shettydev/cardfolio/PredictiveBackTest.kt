package com.shettydev.cardfolio

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PredictiveBackTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun backCompletesTheTopLayer() {
        var backs = 0
        compose.setContent { MaterialTheme { PredictiveBackLayer(onBack = { backs++; true }) { Text("top") } } }
        compose.onNodeWithText("top").assertIsDisplayed()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle { assertEquals(1, backs) }
    }

    @Test fun coveredLayerDoesNotReceiveBack() {
        var covered = 0
        var top = 0
        compose.setContent {
            MaterialTheme {
                PredictiveBackLayer(onBack = { covered++; true }, active = false) { Text("covered") }
                PredictiveBackLayer(onBack = { top++; true }) { Text("top") }
            }
        }
        compose.onNodeWithText("top").assertIsDisplayed()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle { assertEquals(0, covered); assertEquals(1, top) }
    }

    @Test fun coveredLayerDoesNotSwallowTheActiveLayerBelow() {
        var backs = 0
        compose.setContent {
            MaterialTheme {
                PredictiveBackLayer(onBack = { backs++; true }) { Text("active") }
                PredictiveBackLayer(onBack = { backs += 100; true }, active = false) { Text("covered") }
            }
        }
        compose.onNodeWithText("active").assertExists()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle { assertEquals(1, backs) }
    }

    @Test fun disabledPredictiveBackIsSwallowed() {
        var backs = 0
        compose.setContent { MaterialTheme { PredictiveBackLayer(onBack = { backs++; true }, predictive = false) { Text("busy") } } }
        compose.onNodeWithText("busy").assertIsDisplayed()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle { assertEquals(0, backs) }
    }

    @Test fun dirtyEditorShowsDiscardConfirmationOnBack() {
        var closed = false
        compose.setContent { MaterialTheme { CardEditor(null, { closed = true }) { _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, _, done -> done(false) } } }
        compose.onNodeWithText("名称").performTextInput("dirty")
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("放弃未保存的更改？").assertIsDisplayed()
        compose.runOnIdle { assertTrue(!closed) }
    }
}
