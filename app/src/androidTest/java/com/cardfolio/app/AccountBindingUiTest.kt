package com.cardfolio.app

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cardfolio.app.finance.AccountCategory
import com.cardfolio.app.finance.AccountKind
import com.cardfolio.app.finance.data.RoomAccountBindingRepository
import com.cardfolio.app.finance.data.RoomBalanceEventRepository
import com.cardfolio.app.finance.data.RoomFinancialAccountRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AccountBindingUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    @Test fun cardBindsAndUnbindsAccount() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.databaseBuilder(context, WalletDatabase::class.java, "wallet.db")
            .addMigrations(WalletDatabase.MIGRATION_1_2, WalletDatabase.MIGRATION_2_3, WalletDatabase.MIGRATION_3_4)
            .enableMultiInstanceInvalidation().build()
        val id = "binding-test-${System.nanoTime()}"
        val accounts = RoomFinancialAccountRepository(db, db.financeDao())
        val events = RoomBalanceEventRepository(db, db.financeDao())
        val bindings = RoomAccountBindingRepository(db, db.financeDao(), events)
        val account = runBlocking {
            db.walletDao().insertProfile(Profile("default", "test").toEntity())
            db.walletDao().save(CardFace(id, "/missing").toEntity(), WalletEntry(id, id, id, "", "").toEntity(), true, "default")
            accounts.createAccount("default", id, AccountCategory.BANK, AccountKind.ASSET, "TWD")
        }
        try {
            compose.waitUntil(10000) { compose.onAllNodesWithContentDescription(id).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription(id).performClick()
            compose.onNodeWithContentDescription("绑定账户").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText("$id · TWD").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("$id · TWD").performClick()
            compose.waitUntil(10000) { runBlocking { bindings.binding("default", id)?.accountId == account.id } }
            assertEquals(account.id, runBlocking { bindings.binding("default", id)?.accountId })
            compose.onNodeWithContentDescription("绑定账户").performClick()
            compose.onNodeWithText("不绑定").performClick()
            compose.waitUntil(10000) { runBlocking { bindings.binding("default", id) == null } }
        } finally {
            runBlocking { db.walletDao().deleteEntry(id); db.walletDao().deleteUnusedFace(id); accounts.deleteAccountAndLedger("default", account.id) }
            db.close()
        }
    }
}
