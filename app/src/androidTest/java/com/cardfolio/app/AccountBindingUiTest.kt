package com.cardfolio.app

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cardfolio.app.finance.AccountCategory
import com.cardfolio.app.finance.AccountKind
import com.cardfolio.app.finance.Money
import com.cardfolio.app.finance.data.RoomAccountBindingRepository
import com.cardfolio.app.finance.data.RoomBalanceEventRepository
import com.cardfolio.app.finance.data.RoomFinancialAccountRepository
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.Instant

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
        val db = Room.databaseBuilder(context, WalletDatabase::class.java, "wallet.db")
            .addMigrations(*WalletDatabase.MIGRATIONS)
            .enableMultiInstanceInvalidation().build()
        val id = "binding-test-${System.nanoTime()}"
        val accounts = RoomFinancialAccountRepository(db, db.financeDao())
        val events = RoomBalanceEventRepository(db, db.financeDao())
        val bindings = RoomAccountBindingRepository(db, db.financeDao(), events)
        val account = runBlocking {
            db.walletDao().insertProfile(Profile("default", "test").toEntity())
            db.walletDao().save(CardFace(id, "/missing").toEntity(), WalletEntry(id, id, id, "", "").toEntity(), true, "default")
            db.walletDao().moveToEdge("default", id, true)
            accounts.createAccount("default", id, AccountCategory.BANK, AccountKind.ASSET, "TWD").also {
                events.addSnapshot("default", it.id, Instant.now(), Money.parse("1234.00", "TWD"))
            }
        }
        try {
            compose.waitUntil(30000) { compose.onAllNodesWithContentDescription(id, substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription(id, substring = true).performClick()
            openBindingDialog()
            compose.waitUntil(30000) { compose.onAllNodesWithText("$id · TWD").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("$id · TWD").performClick()
            compose.waitUntil(30000) { compose.onAllNodes(hasText("完成") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("完成").performClick()
            compose.waitUntil(30000) { runBlocking { bindings.binding("default", id)?.accountId == account.id } }
            assertEquals(account.id, runBlocking { bindings.binding("default", id)?.accountId })
            openBindingDialog()
            compose.onNodeWithText("显示卡面余额").performClick()
            compose.onNodeWithText("取消").performClick()
            if (compose.onAllNodesWithContentDescription("余额已隐藏").fetchSemanticsNodes().isNotEmpty()) {
                compose.onNodeWithContentDescription("余额已隐藏").performClick()
            }
            val amount = Money.parse("1234.00", "TWD").format()
            compose.waitUntil(30000) { compose.onAllNodesWithText(amount).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("隐藏所有余额").performClick()
            compose.waitUntil(30000) { compose.onAllNodesWithText(amount).fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithContentDescription("余额已隐藏").performClick()
            compose.waitUntil(30000) { compose.onAllNodesWithText(amount).fetchSemanticsNodes().isNotEmpty() }
            openBindingDialog()
            compose.onNodeWithText("不绑定").performClick()
            compose.waitUntil(30000) { runBlocking { bindings.binding("default", id) == null } }
        } finally {
            val isHidden = compose.onAllNodesWithContentDescription("余额已隐藏").fetchSemanticsNodes().isNotEmpty()
            if (isHidden != wasHidden) {
                compose.onNodeWithContentDescription(if (isHidden) "余额已隐藏" else "隐藏所有余额").performClick()
            }
            runBlocking { db.walletDao().deleteEntry(id); db.walletDao().deleteUnusedFace(id); accounts.deleteAccountAndLedger("default", account.id) }
            db.close()
        }
    }

    @Test fun cardSumsSeveralLocalAccounts() {
        compose.waitUntil(30000) { compose.onAllNodesWithContentDescription("更多操作").fetchSemanticsNodes().isNotEmpty() }
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wasHidden = runBlocking { (context as android.app.Application).settings.data.first()[androidx.datastore.preferences.core.booleanPreferencesKey("hide_balances")] ?: false }
        val db = Room.databaseBuilder(context, WalletDatabase::class.java, "wallet.db")
            .addMigrations(*WalletDatabase.MIGRATIONS)
            .enableMultiInstanceInvalidation().build()
        val id = "multi-binding-${System.nanoTime()}"
        val accounts = RoomFinancialAccountRepository(db, db.financeDao())
        val events = RoomBalanceEventRepository(db, db.financeDao())
        val bindings = RoomAccountBindingRepository(db, db.financeDao(), events)
        val created = runBlocking {
            db.walletDao().insertProfile(Profile("default", "test").toEntity())
            db.walletDao().save(CardFace(id, "/missing").toEntity(), WalletEntry(id, id, id, "", "").toEntity(), true, "default")
            db.walletDao().moveToEdge("default", id, true)
            val first = accounts.createAccount("default", "$id-first", AccountCategory.BANK, AccountKind.ASSET, "TWD").also {
                events.addSnapshot("default", it.id, Instant.now(), Money.parse("100.00", "TWD"))
            }
            val second = accounts.createAccount("default", "$id-second", AccountCategory.BANK, AccountKind.ASSET, "TWD").also {
                events.addSnapshot("default", it.id, Instant.now(), Money.parse("23.45", "TWD"))
            }
            first to second
        }
        try {
            if (compose.onAllNodesWithContentDescription("余额已隐藏").fetchSemanticsNodes().isNotEmpty()) {
                compose.onNodeWithContentDescription("余额已隐藏").performClick()
            }
            compose.waitUntil(30000) { compose.onAllNodesWithContentDescription(id, substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription(id, substring = true).performClick()
            openBindingDialog()
            compose.waitUntil(30000) { compose.onAllNodesWithText("$id-first · TWD").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("$id-first · TWD").performClick()
            compose.onNodeWithText("$id-second · TWD").performClick()
            compose.onNodeWithText("合计币种：自动").performClick()
            compose.onNodeWithText("TWD").performClick()
            compose.waitUntil(30000) { compose.onAllNodes(hasText("完成") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("完成").performClick()
            compose.waitUntil(30000) {
                runBlocking { bindings.bindingsForEntry("default", id).map { it.accountId }.toSet() == setOf(created.first.id, created.second.id) }
            }
            assertEquals("TWD", runBlocking { db.walletDao().displayCurrency("default", id) })
            openBindingDialog()
            compose.onNodeWithText("显示卡面余额").performClick()
            compose.onNodeWithText("取消").performClick()
            val amount = Money.parse("123.45", "TWD").format()
            compose.waitUntil(30000) { compose.onAllNodesWithText(amount).fetchSemanticsNodes().isNotEmpty() }
        } finally {
            val isHidden = compose.onAllNodesWithContentDescription("余额已隐藏").fetchSemanticsNodes().isNotEmpty()
            if (isHidden != wasHidden) compose.onNodeWithContentDescription(if (isHidden) "余额已隐藏" else "隐藏所有余额").performClick()
            runBlocking {
                db.walletDao().deleteEntry(id)
                db.walletDao().deleteUnusedFace(id)
                accounts.deleteAccountAndLedger("default", created.first.id)
                accounts.deleteAccountAndLedger("default", created.second.id)
            }
            db.close()
        }
    }
}
