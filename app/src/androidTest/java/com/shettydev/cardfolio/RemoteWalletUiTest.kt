package com.shettydev.cardfolio

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.datastore.preferences.core.*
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

    private fun waitForWallet() {
        compose.waitUntil(10000) { compose.onAllNodesWithContentDescription("更多操作").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitForDetail() {
        compose.waitUntil(10000) {
            compose.onAllNodesWithText("卡片详情").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithContentDescription("更多操作").fetchSemanticsNodes().size == 1
        }
    }

    private fun openBindingDialog() {
        waitForDetail()
        compose.onNodeWithContentDescription("更多操作").performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithTag("detail-menu-bind").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("detail-menu-bind").performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithText("搜索账户名称").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(10000) { compose.onAllNodes(hasText("完成") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun faceAmount(amount: String) = hasAnyAncestor(hasTestTag("card-info-amount")) and hasText(amount)

    private fun leaveSettingsForWallet() {
        compose.waitUntil(10000) {
            compose.onAllNodesWithText("账户管理").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithContentDescription("返回").fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithContentDescription("返回").performClick()
        waitForWallet()
    }

    @Test fun cachedRemoteAccountCanBeBoundAndHidden() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = AppStorage.openDatabase(app)
        val prefs = runBlocking { app.settings.data.first() }
        val oldProfile = prefs[stringPreferencesKey("current_profile")]; val oldHide = prefs[booleanPreferencesKey("hide_balances")]
        val id = "remote-ui-${System.nanoTime()}"; val face = "$id-face"; val entry = "$id-card"
        try {
            // Let the running wallet subscribe to Room before the fixture writes from a second instance.
            waitForWallet()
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
            compose.waitUntil(10000) { compose.onAllNodesWithText("Remote UI test").fetchSemanticsNodes().isNotEmpty() }
            compose.waitUntil(10000) { compose.onAllNodesWithContentDescription("Remote test card", substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("Remote test card", substring = true).performClick()
            openBindingDialog()
            compose.waitUntil(10000) { compose.onAllNodesWithText("Sample account · USD").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("搜索账户名称").performTextInput("Sample acc")
            compose.onNodeWithText("Sample investment · EUR").assertDoesNotExist()
            compose.onNodeWithText("Sample account · USD").performClick()
            compose.waitUntil(10000) { compose.onAllNodes(hasText("完成") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("完成").performClick()
            val amount = Money.parse("12.34", "USD").format()
            val firstAmount = faceAmount(amount)
            compose.waitUntil(10000) { compose.onAllNodes(firstAmount, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            openBindingDialog()
            compose.onNodeWithText("计入余额统计").assertDoesNotExist()
            compose.onNodeWithText("取消").performClick()
            val switchTag = accountTotalSwitchTag(remoteAccountIdentity(id, "$id-connection", "account"))
            compose.onNodeWithContentDescription("更多操作").performClick()
            compose.onNodeWithTag("detail-menu-balance").performClick()
            compose.waitUntil(10000) { compose.onAllNodes(hasTestTag(switchTag)).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag(switchTag))
            compose.onNodeWithTag(switchTag).assertIsOn().performClick()
            compose.waitUntil(10000) { compose.onAllNodes(hasTestTag(switchTag) and isOff()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("balance-management-back").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithTag("balance-management-page").fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithContentDescription("返回卡包").performClick()
            waitForWallet()
            compose.waitUntil(10000) {
                compose.onAllNodes(hasTestTag("wallet-balance-subtitle") and hasText("暂无余额")).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithContentDescription("Remote test card", substring = true).performClick()
            waitForDetail()
            compose.onNode(firstAmount, useUnmergedTree = true).assertIsDisplayed()
            runBlocking {
                val connection = db.remoteDao().connection(id)!!
                db.remoteDao().replaceCache(connection, emptyList(), 2000, true)
            }
            compose.onNode(firstAmount, useUnmergedTree = true).assertIsDisplayed()
            compose.setWalletBalancesHidden(true)
            compose.waitUntil(10000) { compose.onAllNodes(firstAmount, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
            compose.setWalletBalancesHidden(false)
            compose.waitUntil(10000) { compose.onAllNodes(firstAmount, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("Remote test card", substring = true).performClick()
            waitForDetail()
            runBlocking { db.remoteDao().recordFailure("$id-connection", "AUTH", 2000) }
            compose.onNode(firstAmount, useUnmergedTree = true).assertIsDisplayed()
            openBindingDialog()
            compose.waitUntil(10000) { compose.onAllNodesWithText("Sample account · USD").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Sample account · USD").performClick()
            compose.onNodeWithText("Sample investment · EUR").performClick()
            compose.waitUntil(10000) { compose.onAllNodes(hasText("完成") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("完成").performClick()
            compose.waitUntil(10000) {
                runBlocking { db.remoteDao().bindingsForEntry(id, entry).map { it.accountId } == listOf("investment") }
            }
            compose.waitUntil(10000) { compose.onAllNodes(firstAmount, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
            openBindingDialog()
            compose.waitUntil(10000) { compose.onAllNodesWithText("Sample investment · EUR").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Sample investment · EUR").performClick()
            compose.onNodeWithText("Sample credit · USD").performClick()
            compose.waitUntil(10000) { compose.onAllNodes(hasText("完成") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("完成").performClick()
            compose.waitUntil(10000) {
                runBlocking { db.remoteDao().bindingsForEntry(id, entry).map { it.accountId } == listOf("credit") }
            }
            compose.waitUntil(10000) { compose.onAllNodesWithText("当前欠款暂不支持").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("返回卡包").performClick()
            waitForWallet()
            compose.openWalletMenu("设置")
            compose.waitUntil(10000) { compose.onAllNodesWithText("账户管理").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("账户管理").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText("选择远程 Profile").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("选择远程 Profile").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText("https://example.invalid\nremote-other").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("https://example.invalid\nremote-other").performClick()
            compose.waitUntil(10000) { runBlocking { db.remoteDao().connection(id)?.id == "$id-other" } }
            compose.waitUntil(10000) { compose.onAllNodesWithText("远程 Profile ID：remote-other").fetchSemanticsNodes().isNotEmpty() }
            compose.activityRule.scenario.recreate()
            compose.waitUntil(10000) { compose.onAllNodesWithText("远程 Profile ID：remote-other").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("返回").performClick()
            leaveSettingsForWallet()
            compose.waitUntil(10000) { compose.onAllNodesWithText("当前欠款暂不支持").fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithContentDescription("Remote test card", substring = true).performClick()
            openBindingDialog()
            compose.waitUntil(10000) { compose.onAllNodesWithText("Other account · USD").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Other account · USD").performClick()
            compose.waitUntil(10000) { compose.onAllNodes(hasText("完成") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("完成").performClick()
            compose.waitUntil(10000) {
                runBlocking { db.remoteDao().bindingsForEntry(id, entry).map { it.connectionId to it.accountId } == listOf("$id-other" to "credit") }
            }
            val otherAmount = Money.parse("77", "USD").format()
            compose.waitUntil(10000) { compose.onAllNodes(faceAmount(otherAmount), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("返回卡包").performClick()
            waitForWallet()
            compose.openWalletMenu("设置")
            compose.waitUntil(10000) { compose.onAllNodesWithText("账户管理").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("账户管理").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText("选择远程 Profile").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("选择远程 Profile").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText("https://example.invalid\nremote").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("https://example.invalid\nremote").performClick()
            compose.waitUntil(10000) { runBlocking { db.remoteDao().connection(id)?.id == "$id-connection" } }
            compose.waitUntil(10000) { compose.onAllNodesWithText("远程 Profile ID：remote").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("返回").performClick()
            leaveSettingsForWallet()
            compose.waitUntil(10000) { compose.onAllNodesWithText("当前欠款暂不支持").fetchSemanticsNodes().isNotEmpty() }
            compose.openWalletMenu("切换卡包")
            compose.waitUntil(10000) { compose.onAllNodesWithContentDescription("删除卡包 Remote UI test").fetchSemanticsNodes().isNotEmpty() }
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
