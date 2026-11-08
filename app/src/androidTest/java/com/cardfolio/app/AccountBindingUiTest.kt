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
    @Test fun cardBindsAndUnbindsAccount() {
        compose.waitUntil(10000) { compose.onAllNodesWithContentDescription("设置").fetchSemanticsNodes().isNotEmpty() }
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wasHidden = runBlocking { (context as android.app.Application).settings.data.first()[androidx.datastore.preferences.core.booleanPreferencesKey("hide_balances")] ?: false }
        val db = Room.databaseBuilder(context, WalletDatabase::class.java, "wallet.db")
            .addMigrations(WalletDatabase.MIGRATION_1_2, WalletDatabase.MIGRATION_2_3, WalletDatabase.MIGRATION_3_4, WalletDatabase.MIGRATION_4_5, WalletDatabase.MIGRATION_5_6, WalletDatabase.MIGRATION_6_7, WalletDatabase.MIGRATION_7_8, WalletDatabase.MIGRATION_8_9, WalletDatabase.MIGRATION_9_10)
            .enableMultiInstanceInvalidation().build()
        val id = "binding-test-${System.nanoTime()}"
        val accounts = RoomFinancialAccountRepository(db, db.financeDao())
        val events = RoomBalanceEventRepository(db, db.financeDao())
        val bindings = RoomAccountBindingRepository(db, db.financeDao(), events)
        val account = runBlocking {
            db.walletDao().insertProfile(Profile("default", "test").toEntity())
            db.walletDao().save(CardFace(id, "/missing").toEntity(), WalletEntry(id, id, id, "", "").toEntity(), true, "default")
            accounts.createAccount("default", id, AccountCategory.BANK, AccountKind.ASSET, "TWD").also {
                events.addSnapshot("default", it.id, Instant.now(), Money.parse("1234.00", "TWD"))
            }
        }
        try {
            compose.waitUntil(10000) { compose.onAllNodesWithContentDescription(id, substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription(id, substring = true).performClick()
            compose.onNodeWithContentDescription(id, substring = true).performClick()
            compose.onNodeWithContentDescription("绑定账户").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText("$id · TWD").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("$id · TWD").performClick()
            compose.waitUntil(10000) { runBlocking { bindings.binding("default", id)?.accountId == account.id } }
            assertEquals(account.id, runBlocking { bindings.binding("default", id)?.accountId })
            compose.onNodeWithContentDescription("绑定账户").performClick()
            compose.onNodeWithText("显示卡面余额").performClick()
            compose.onNodeWithText("关闭").performClick()
            if (compose.onAllNodesWithContentDescription("余额已隐藏").fetchSemanticsNodes().isNotEmpty()) {
                compose.onNodeWithContentDescription("余额已隐藏").performClick()
            }
            val amount = Money.parse("1234.00", "TWD").format()
            compose.waitUntil(10000) { compose.onAllNodesWithText(amount).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("隐藏所有余额").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText(amount).fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithContentDescription("余额已隐藏").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText(amount).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("绑定账户").performClick()
            compose.onNodeWithText("不绑定").performClick()
            compose.waitUntil(10000) { runBlocking { bindings.binding("default", id) == null } }
        } finally {
            val isHidden = compose.onAllNodesWithContentDescription("余额已隐藏").fetchSemanticsNodes().isNotEmpty()
            if (isHidden != wasHidden) {
                compose.onNodeWithContentDescription(if (isHidden) "余额已隐藏" else "隐藏所有余额").performClick()
            }
            runBlocking { db.walletDao().deleteEntry(id); db.walletDao().deleteUnusedFace(id); accounts.deleteAccountAndLedger("default", account.id) }
            db.close()
        }
    }
}
