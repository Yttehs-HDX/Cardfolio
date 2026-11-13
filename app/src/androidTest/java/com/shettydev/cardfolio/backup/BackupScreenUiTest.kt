package com.shettydev.cardfolio.backup

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupScreenUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun exportRequiresExplicitUnencryptedConfirmation() {
        var preparations = 0
        compose.setContent {
            MaterialTheme { BackupScreen(BackupScreenState(), { preparations++ }, {}, {}, restore = {}, close = {}) }
        }
        compose.onNodeWithText("准备导出备份").performClick()
        compose.onNodeWithText("导出未加密备份？").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, preparations) }
        compose.onNodeWithText("取消").performClick()
        compose.runOnIdle { assertEquals(0, preparations) }
        compose.onNodeWithText("准备导出备份").performClick()
        compose.onNodeWithText("确认导出").performClick()
        compose.runOnIdle { assertEquals(1, preparations) }
    }

    @Test fun previewDisplaysScopeAndUnavailableRestore() {
        val preview = PortableRestorePrototype.Preview(1234, mapOf("entries" to 2, "profiles" to 3, "financial_accounts" to 4, "transactions" to 5, "balance_snapshots" to 6, "images" to 7))
        compose.setContent { MaterialTheme { BackupScreen(BackupScreenState(preview = preview), {}, {}, {}, restore = {}, close = {}) } }
        compose.onNodeWithText("卡片 2 · 卡包 3 · 账户 4").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("交易 5 · 快照 6 · 图片 7").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("恢复此备份").performScrollTo().assertIsDisplayed()
    }

    @Test fun restoreRequiresDestructiveConfirmation() {
        val preview = PortableRestorePrototype.Preview(1234, mapOf("entries" to 1))
        var restores = 0
        compose.setContent {
            MaterialTheme { BackupScreen(BackupScreenState(preview = preview), {}, {}, {}, restore = { restores++ }, close = {}) }
        }
        compose.onNodeWithText("恢复此备份").performScrollTo().performClick()
        compose.onNodeWithText("用备份替换当前数据？").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, restores) }
        compose.onNodeWithText("取消").performClick()
        compose.runOnIdle { assertEquals(0, restores) }
        compose.onNodeWithText("恢复此备份").performClick()
        compose.onNodeWithText("恢复并替换").performClick()
        compose.runOnIdle { assertEquals(1, restores) }
    }

    @Test fun restoredStateShowsCompletionDialog() {
        compose.setContent {
            MaterialTheme { BackupScreen(BackupScreenState(restored = true, message = "恢复完成。"), {}, {}, {}, restore = {}, close = {}) }
        }
        compose.onNodeWithText("恢复完成").assertIsDisplayed()
        compose.onNodeWithText("数据已恢复。").assertDoesNotExist()
    }
}
