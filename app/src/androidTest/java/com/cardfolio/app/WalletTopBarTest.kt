package com.cardfolio.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.asAndroidBitmap
import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WalletTopBarTest {
    @get:Rule val compose = createComposeRule()

    @Test fun titleAndActionsRemainSeparateAtLargeFontSizes() {
        var fontScale by mutableFloatStateOf(1f)
        var barWidth by mutableStateOf(320.dp)
        var accountsOpened = false
        compose.setContent {
            val current = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(current.density, fontScale)) {
                MaterialTheme {
                    Box(Modifier.width(barWidth)) {
                        WalletTopBar("我的卡包", false, false, {}, {}, {}, { accountsOpened = true }, {}, {}, {})
                    }
                }
            }
        }
        for (scale in listOf(1f, 1.15f, 1.3f, 1.5f, 2f)) {
            for (width in listOf(320.dp, 400.dp)) {
                compose.runOnIdle { fontScale = scale; barWidth = width; accountsOpened = false }
                if (width == 320.dp) {
                    val file = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "topbar-${UUID.randomUUID()}-$scale.png")
                    file.outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
                    println("TOPBAR_SCREENSHOT=${file.name}")
                }
                val title = compose.onNodeWithText("我的卡包").fetchSemanticsNode().boundsInRoot
                val profiles = compose.onNodeWithContentDescription("切换卡包").fetchSemanticsNode().boundsInRoot
                assertTrue("title and actions overlap at $scale and $width", !title.overlaps(profiles))
                compose.onNodeWithContentDescription("更多操作").performClick()
                compose.onNodeWithText("账户管理").performClick()
                compose.runOnIdle { assertTrue(accountsOpened) }
            }
        }
    }
}
