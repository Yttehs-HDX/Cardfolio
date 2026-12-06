package com.shettydev.cardfolio

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.datastore.preferences.core.*
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.shettydev.cardfolio.finance.Money
import com.shettydev.cardfolio.finance.ProfileSource
import com.shettydev.cardfolio.wealthfolio.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

class RemoteWalletUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun openBindingDialog() {
        compose.onNodeWithContentDescription("更多操作").performClick()
        compose.onNodeWithTag("detail-menu-bind").performClick()
    }
    @Test fun cachedRemoteAccountCanBeBoundAndHidden() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.databaseBuilder(app, WalletDatabase::class.java, "wallet.db").addMigrations(*WalletDatabase.MIGRATIONS).enableMultiInstanceInvalidation().build()
        val prefs = runBlocking { app.settings.data.first() }
        val oldProfile = prefs[stringPreferencesKey("current_profile")]; val oldHide = prefs[booleanPreferencesKey("hide_balances")]
        val id = "remote-ui-${System.nanoTime()}"; val face = "$id-face"; val entry = "$id-card"
        try {
            runBlocking {
                db.walletDao().insertProfile(Profile(id, "Remote UI test", sourceType = ProfileSource.WEALTHFOLIO).toEntity())
                val connection = RemoteConnectionEntity("$id-connection", id, "https://example.invalid", "remote", false, null, false)
                db.remoteDao().insertConnection(connection)
                SecretStore(app).save(connection.id, "synthetic-token")
                db.remoteDao().replaceCache(connection, listOf(
                    RemoteAccountEntity(connection.id, "account", "Sample account", "USD", "CASH", "12.34", "现金余额", null),
                    RemoteAccountEntity(connection.id, "investment", "Sample investment", "EUR", "SECURITIES", "3.50", "原币现金余额", null),
                    RemoteAccountEntity(connection.id, "credit", "Sample credit", "USD", "CREDIT_CARD", null, "当前欠款", null)
                ), 1000, false)
                val other = RemoteConnectionEntity("$id-other", id, "https://example.invalid", "remote-other", false, null, false)
                db.remoteDao().insertConnection(other)
                SecretStore(app).save(other.id, "synthetic-token-two")
                db.remoteDao().selectConnection(id, other.id)
                db.remoteDao().replaceCache(other, listOf(RemoteAccountEntity(other.id, "credit", "Other account", "USD", "CASH", "77", "原币现金余额", null)), 1500, false)
                db.remoteDao().selectConnection(id, connection.id)
                db.walletDao().save(CardFace(face, "/missing").toEntity(), WalletEntry(entry, face, "Remote test card", "", "").toEntity(), true, id)
                app.settings.edit { it[stringPreferencesKey("current_profile")] = id; it[booleanPreferencesKey("hide_balances")] = false }
            }
            compose.waitUntil(10000) { compose.onAllNodesWithContentDescription("Remote test card", substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("Remote test card", substring = true).performClick()
            openBindingDialog()
            compose.onNodeWithText("搜索账户名称").performTextInput("Sample acc")
            compose.onNodeWithText("Sample investment · EUR").assertDoesNotExist()
            compose.onNodeWithText("Sample account · USD").performClick()
            compose.onNodeWithText("完成").performClick()
            val amount = Money.parse("12.34", "USD").format()
            val faceAmount = hasAnyAncestor(hasTestTag("card-info-amount")) and hasText(amount)
            compose.waitUntil(10000) { compose.onAllNodes(faceAmount, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            openBindingDialog()
            compose.onNodeWithText("计入余额统计").assertIsOn().performClick()
            compose.waitUntil(10000) { compose.onAllNodes(hasText("计入余额统计") and isOff()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("取消").performClick()
            compose.onNode(faceAmount, useUnmergedTree = true).assertIsDisplayed()
            runBlocking {
                val connection = db.remoteDao().connection(id)!!
                db.remoteDao().replaceCache(connection, emptyList(), 2000, true)
            }
            compose.waitUntil(10000) { compose.onAllNodesWithText("现金余额").fetchSemanticsNodes().isNotEmpty() }
            compose.setWalletBalancesHidden(true)
            compose.waitUntil(10000) { compose.onAllNodesWithText("现金余额").fetchSemanticsNodes().isEmpty() }
            compose.setWalletBalancesHidden(false)
            compose.waitUntil(10000) { compose.onAllNodesWithText("现金余额").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("Remote test card", substring = true).performClick()
            runBlocking { db.remoteDao().recordFailure("$id-connection", "AUTH", 2000) }
            compose.waitUntil(10000) { compose.onAllNodesWithText("现金余额").fetchSemanticsNodes().isNotEmpty() }
            openBindingDialog()
            compose.onNodeWithText("Sample account · USD").performClick()
            compose.onNodeWithText("Sample investment · EUR").performClick()
            compose.onNodeWithText("完成").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText("资产市值暂不支持").fetchSemanticsNodes().isNotEmpty() }
            openBindingDialog()
            compose.onNodeWithText("Sample investment · EUR").performClick()
            compose.onNodeWithText("Sample credit · USD").performClick()
            compose.onNodeWithText("完成").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText("暂不支持").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("返回卡包").performClick()
            compose.openWalletMenu("设置")
            compose.onNodeWithText("账户管理").performClick()
            compose.onNodeWithText("选择远程 Profile").performClick()
            compose.onNodeWithText("https://example.invalid\nremote-other").performClick()
            compose.waitUntil(10000) { runBlocking { db.remoteDao().connection(id)?.id == "$id-other" } }
            compose.waitUntil(10000) { compose.onAllNodesWithText("远程 Profile ID：remote-other").fetchSemanticsNodes().isNotEmpty() }
            compose.activityRule.scenario.recreate()
            compose.waitUntil(10000) { compose.onAllNodesWithText("远程 Profile ID：remote-other").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithContentDescription("返回卡包").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText("暂不支持").fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithContentDescription("Remote test card", substring = true).performClick()
            openBindingDialog()
            compose.onNodeWithText("Other account · USD").performClick()
            compose.onNodeWithText("完成").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText("原币现金余额").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("返回卡包").performClick()
            compose.openWalletMenu("设置")
            compose.onNodeWithText("账户管理").performClick()
            compose.onNodeWithText("选择远程 Profile").performClick()
            compose.onNodeWithText("https://example.invalid\nremote").performClick()
            compose.waitUntil(10000) { runBlocking { db.remoteDao().connection(id)?.id == "$id-connection" } }
            compose.waitUntil(10000) { compose.onAllNodesWithText("远程 Profile ID：remote").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithContentDescription("返回卡包").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText("暂不支持").fetchSemanticsNodes().isNotEmpty() }
            compose.openWalletMenu("切换卡包")
            compose.onNodeWithContentDescription("删除卡包 Remote UI test").performClick()
            compose.onNodeWithText("将删除 Remote UI test 的本地连接、凭据、缓存和绑定，不会修改远程账户与账本，也不会删除共享卡面。").assertIsDisplayed()
            compose.onAllNodesWithText("删除").onLast().performClick()
            compose.waitUntil(10000) { runBlocking { db.remoteDao().connection(id) == null && SecretStore(app).load("$id-connection") == null && SecretStore(app).load("$id-other") == null } }
        } finally {
            runBlocking {
                app.settings.edit { if (oldProfile == null) it.remove(stringPreferencesKey("current_profile")) else it[stringPreferencesKey("current_profile")] = oldProfile; if (oldHide == null) it.remove(booleanPreferencesKey("hide_balances")) else it[booleanPreferencesKey("hide_balances")] = oldHide }
                db.walletDao().deleteProfile(id); db.walletDao().deleteEntry(entry); db.walletDao().deleteUnusedFace(face)
            }
            SecretStore(app).delete("$id-connection")
            SecretStore(app).delete("$id-other")
            db.close()
        }
    }
}
