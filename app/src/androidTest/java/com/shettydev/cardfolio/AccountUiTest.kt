package com.shettydev.cardfolio

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import android.app.Application
import com.shettydev.cardfolio.finance.data.RoomFinancialAccountRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccountUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    @Test fun createEditArchiveAndRestoreAccount() {
        val name = "Test ${System.nanoTime()}"
        compose.openWalletMenu("设置")
            compose.onNodeWithText("账户管理").performClick()
        compose.onNodeWithContentDescription("新建账户").performClick()
        compose.onNodeWithText("账户名称").performTextInput(name)
        val currency = compose.onNodeWithText("货币代码（ISO 4217）")
        currency.performTextClearance()
        currency.performTextInput("TWD")
        compose.onNodeWithText("保存").performTouchInput { doubleClick() }
        compose.waitUntil(10000) {
            compose.onAllNodesWithText("账户详情").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() &&
                compose.onNodeWithText(name).isDisplayed()
        }
        compose.onNodeWithText(name).assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText(name).assertCountEquals(1)
        val includeLabel = "$name · 计入余额统计"
        compose.onNodeWithText(includeLabel).assertIsOn().performClick()
        compose.waitUntil(10000) { compose.onAllNodes(hasText(includeLabel) and isOff()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(includeLabel).performClick()
        compose.waitUntil(10000) { compose.onAllNodes(hasText(includeLabel) and isOn()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(name).performClick()
        compose.onNodeWithText("编辑").performClick()
        compose.onNodeWithText(name).performTextReplacement("${name} updated")
        compose.onNodeWithText("保存").performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithText("${name} updated").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("归档账户").performClick()
        compose.onNodeWithText("确认").performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithText("恢复账户").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("恢复账户").performClick()
        compose.onNodeWithText("确认").performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithText("归档账户").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("删除账户").performClick()
        compose.onNodeWithText("删除", useUnmergedTree = true).performClick()
    }

    @Test fun createAccountWithAccountCard() {
        val name = "Account card ${System.nanoTime()}"
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = AppStorage.openDatabase(app)
        val profileId = runBlocking { app.settings.data.first()[stringPreferencesKey("current_profile")] ?: "default" }
        try {
            compose.openWalletMenu("设置")
            compose.onNodeWithText("账户管理").performClick()
            compose.onNodeWithContentDescription("新建账户").performClick()
            compose.onNodeWithText("账户名称").performTextInput(name)
            compose.onNodeWithText("货币代码（ISO 4217）").performTextClearance()
            compose.onNodeWithText("货币代码（ISO 4217）").performTextInput("USD")
            compose.onNodeWithText("添加账户卡到当前卡包").performScrollTo()
            compose.onAllNodes(isToggleable()).onFirst().performClick()
            compose.onNodeWithText("保存").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText("账户详情").fetchSemanticsNodes().isNotEmpty() }
            runBlocking {
                val account = RoomFinancialAccountRepository(db, db.financeDao()).accounts(profileId).single { it.name == name }
                val entry = db.walletDao().cards(profileId).first().single { it.entry.name == name }
                org.junit.Assert.assertEquals(account.id, db.financeDao().binding(profileId, entry.entry.id)!!.accountId)
            }
        } finally {
            runBlocking {
                val repo = RoomFinancialAccountRepository(db, db.financeDao())
                db.walletDao().cards(profileId).first().filter { it.entry.name == name }.forEach { row ->
                    db.walletDao().permanentlyRemove(row.entry.id)?.let { java.io.File(it).delete() }
                }
                repo.accounts(profileId).filter { it.name == name }.forEach { repo.deleteAccountAndLedger(profileId, it.id) }
            }
            db.close()
        }
    }
}
