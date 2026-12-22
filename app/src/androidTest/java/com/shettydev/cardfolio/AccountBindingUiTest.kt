package com.shettydev.cardfolio

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import com.shettydev.cardfolio.finance.AccountCategory
import com.shettydev.cardfolio.finance.AccountKind
import com.shettydev.cardfolio.finance.Money
import com.shettydev.cardfolio.finance.data.RoomAccountBindingRepository
import com.shettydev.cardfolio.finance.data.RoomBalanceEventRepository
import com.shettydev.cardfolio.finance.data.RoomFinancialAccountRepository
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import kotlin.time.Clock

class AccountBindingUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun openBindingDialog() {
        compose.waitUntil(30000) {
            compose.onAllNodesWithText("卡片详情").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithContentDescription("更多操作").fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithContentDescription("更多操作").performClick()
        compose.onNodeWithTag("detail-menu-bind").performClick()
    }

    @Test fun cardBindsAndUnbindsAccount() {
        compose.waitUntil(30000) { compose.onAllNodesWithContentDescription("更多操作").fetchSemanticsNodes().isNotEmpty() }
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wasHidden = runBlocking { (context as android.app.Application).settings.data.first()[androidx.datastore.preferences.core.booleanPreferencesKey("hide_balances")] ?: false }
        val db = AppStorage.openDatabase(context)
        val id = "binding-test-${System.nanoTime()}"
        val accounts = RoomFinancialAccountRepository(db, db.financeDao())
        val events = RoomBalanceEventRepository(db, db.financeDao())
        val bindings = RoomAccountBindingRepository(db, db.financeDao(), events)
        val account = runBlocking {
            db.walletDao().insertProfile(Profile("default", "test").toEntity())
            db.walletDao().save(CardFace(id, "/missing").toEntity(), WalletEntry(id, id, id, "", "").toEntity(), true, "default")
            db.walletDao().moveToEdge("default", id, true)
            accounts.createAccount("default", id, AccountCategory.BANK, AccountKind.ASSET, "TWD").also {
                events.addSnapshot("default", it.id, Clock.System.now(), Money.parse("1234.00", "TWD"))
            }
        }
        try {
            compose.setWalletBalancesHidden(false)
            compose.waitUntil(30000) { compose.onAllNodesWithContentDescription(id, substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription(id, substring = true).performClick()
            openBindingDialog()
            compose.waitUntil(30000) { compose.onAllNodesWithText("$id · TWD").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("$id · TWD").performClick()
            compose.waitUntil(30000) { compose.onAllNodes(hasText("完成") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("完成").performClick()
            compose.waitUntil(30000) { runBlocking { bindings.binding("default", id)?.accountId == account.id } }
            assertEquals(account.id, runBlocking { bindings.binding("default", id)?.accountId })
            val amount = Money.parse("1234.00", "TWD").format()
            val faceAmount = hasAnyAncestor(hasTestTag("card-info-amount")) and hasText(amount)
            compose.waitUntil(30000) { compose.onAllNodes(faceAmount, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            openBindingDialog()
            compose.onNodeWithText("计入余额统计").assertDoesNotExist()
            compose.onNodeWithText("取消").performClick()
            compose.onNodeWithContentDescription("更多操作").performClick()
            compose.onNodeWithTag("detail-menu-balance").performClick()
            val switchTag = accountTotalSwitchTag(manualAccountIdentity("default", account.id))
            compose.waitUntil(30000) { compose.onAllNodes(hasTestTag(switchTag)).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag(switchTag))
            compose.onNodeWithTag(switchTag).assertIsOn().performClick()
            compose.waitUntil(10000) { compose.onAllNodes(hasTestTag(switchTag) and isOff()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("balance-management-back").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithTag("balance-management-page").fetchSemanticsNodes().isEmpty() }
            compose.onNode(faceAmount, useUnmergedTree = true).assertIsDisplayed()
            compose.setWalletBalancesHidden(false)
            compose.waitUntil(10000) {
                compose.onAllNodes(hasTestTag("wallet-balance-subtitle") and hasText("暂无余额")).fetchSemanticsNodes().isNotEmpty()
            }
            compose.waitUntil(30000) { compose.onAllNodesWithText(amount).fetchSemanticsNodes().isNotEmpty() }
            compose.setWalletBalancesHidden(true)
            compose.waitUntil(30000) { compose.onAllNodesWithText(amount).fetchSemanticsNodes().isEmpty() }
            compose.setWalletBalancesHidden(false)
            compose.waitUntil(30000) { compose.onAllNodesWithText(amount).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription(id, substring = true).performClick()
            openBindingDialog()
            compose.onNodeWithText("不绑定").performClick()
            compose.waitUntil(30000) { runBlocking { bindings.binding("default", id) == null } }
        } finally {
            runCatching { compose.setWalletBalancesHidden(wasHidden) }
            runBlocking { db.walletDao().deleteEntry(id); db.walletDao().deleteUnusedFace(id); accounts.deleteAccountAndLedger("default", account.id) }
            db.close()
        }
    }

    @Test fun cardSumsSeveralLocalAccounts() {
        compose.waitUntil(30000) { compose.onAllNodesWithContentDescription("更多操作").fetchSemanticsNodes().isNotEmpty() }
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wasHidden = runBlocking { (context as android.app.Application).settings.data.first()[androidx.datastore.preferences.core.booleanPreferencesKey("hide_balances")] ?: false }
        val db = AppStorage.openDatabase(context)
        val id = "multi-binding-${System.nanoTime()}"
        val settings = (context as android.app.Application).settings
        val previousCurrency = runBlocking { settings.data.first()[PRIMARY_CURRENCY] }
        val accounts = RoomFinancialAccountRepository(db, db.financeDao())
        val events = RoomBalanceEventRepository(db, db.financeDao())
        val bindings = RoomAccountBindingRepository(db, db.financeDao(), events)
        val created = runBlocking {
            db.walletDao().insertProfile(Profile("default", "test").toEntity())
            db.walletDao().save(CardFace(id, "/missing").toEntity(), WalletEntry(id, id, id, "", "").toEntity(), true, "default")
            db.walletDao().moveToEdge("default", id, true)
            val first = accounts.createAccount("default", "$id-first", AccountCategory.BANK, AccountKind.ASSET, "TWD").also {
                events.addSnapshot("default", it.id, Clock.System.now(), Money.parse("100.00", "TWD"))
            }
            val second = accounts.createAccount("default", "$id-second", AccountCategory.BANK, AccountKind.ASSET, "TWD").also {
                events.addSnapshot("default", it.id, Clock.System.now(), Money.parse("23.45", "TWD"))
            }
            first to second
        }
        try {
            runBlocking { settings.edit { it[PRIMARY_CURRENCY] = "TWD" } }
            compose.setWalletBalancesHidden(false)
            compose.waitUntil(30000) { compose.onAllNodesWithContentDescription(id, substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription(id, substring = true).performClick()
            openBindingDialog()
            compose.waitUntil(30000) { compose.onAllNodesWithText("$id-first · TWD").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("$id-first · TWD").performClick()
            compose.onNodeWithText("$id-second · TWD").performClick()
            compose.onNodeWithText("余额显示币种", substring = true).performClick()
            compose.onNodeWithText("TWD ✓").performScrollTo().performClick()
            compose.waitUntil(30000) { compose.onAllNodes(hasText("完成") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("完成").performClick()
            compose.waitUntil(30000) {
                runBlocking { bindings.bindingsForEntry("default", id).map { it.accountId }.toSet() == setOf(created.first.id, created.second.id) }
            }
            assertEquals("TWD", runBlocking { db.walletDao().displayCurrency("default", id) })
            val amount = Money.parse("123.45", "TWD").format()
            compose.waitUntil(30000) { compose.onAllNodesWithText(amount).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("更多操作").performClick()
            compose.onNodeWithTag("detail-menu-balance").performClick()
            val firstSwitch = accountTotalSwitchTag(manualAccountIdentity("default", created.first.id))
            val secondSwitch = accountTotalSwitchTag(manualAccountIdentity("default", created.second.id))
            compose.waitUntil(30000) {
                compose.onAllNodes(hasTestTag(firstSwitch)).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag(firstSwitch))
            compose.onNodeWithTag(firstSwitch).assertIsOn().performClick()
            compose.waitUntil(10000) { compose.onAllNodes(hasTestTag(firstSwitch) and isOff()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag("balance-account-manual:${created.second.id}"))
            compose.onNodeWithTag("balance-account-manual:${created.second.id}").performClick()
            compose.waitUntil(10000) { compose.onAllNodes(hasTestTag(secondSwitch)).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("balance-management-page").performScrollToNode(hasTestTag(secondSwitch))
            compose.onNodeWithTag(secondSwitch).assertIsOn()
            compose.onNodeWithTag("balance-management-back").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithTag("balance-management-page").fetchSemanticsNodes().isEmpty() }
            compose.setWalletBalancesHidden(false)
            compose.waitUntil(10000) {
                compose.onAllNodes(
                    hasTestTag("wallet-balance-subtitle") and hasText(Money.parse("23.45", "TWD").format())
                ).fetchSemanticsNodes().isNotEmpty()
            }
        } finally {
            runCatching { compose.setWalletBalancesHidden(wasHidden) }
            runBlocking {
                settings.edit { values ->
                    if (previousCurrency == null) values.remove(PRIMARY_CURRENCY) else values[PRIMARY_CURRENCY] = previousCurrency
                }
                db.walletDao().deleteEntry(id)
                db.walletDao().deleteUnusedFace(id)
                accounts.deleteAccountAndLedger("default", created.first.id)
                accounts.deleteAccountAndLedger("default", created.second.id)
            }
            db.close()
        }
    }
}
