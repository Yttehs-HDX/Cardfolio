package com.cardfolio.app

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cardfolio.app.finance.*
import com.cardfolio.app.finance.data.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Rule
import org.junit.Test
import java.time.Instant

class ProfileSwitchUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun switchingProfilesShowsOnlyTheirCardsAndAccounts() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.databaseBuilder(context, WalletDatabase::class.java, "wallet.db")
            .addMigrations(*WalletDatabase.MIGRATIONS)
            .enableMultiInstanceInvalidation().build()
        val tag = System.nanoTime().toString()
        val a = "pa-$tag"; val b = "pb-$tag"
        val nameA = "Alpha $tag"; val nameB = "Beta $tag"
        val cardA = "CardA$tag"; val cardB = "CardB$tag"
        val shared = "Shared$tag"
        val accounts = RoomFinancialAccountRepository(db, db.financeDao())
        val events = RoomBalanceEventRepository(db, db.financeDao())
        val bindings = RoomAccountBindingRepository(db, db.financeDao(), events)
        val hideKey = booleanPreferencesKey("hide_balances")
        val originalHide = runBlocking { (context as android.app.Application).settings.data.first()[hideKey] }
        val originalProfile = runBlocking {
            val id = (context as android.app.Application).settings.data.first()[stringPreferencesKey("current_profile")] ?: "default"
            db.walletDao().profile(id).first() ?: db.walletDao().profile("default").first()!!
        }
        runBlocking {
            db.walletDao().insertProfile(Profile(a, nameA).toEntity())
            db.walletDao().insertProfile(Profile(b, nameB).toEntity())
            db.walletDao().save(CardFace("fs-$tag", "/missing").toEntity(), WalletEntry(shared, "fs-$tag", shared, "", "").toEntity(), true, a)
            db.walletDao().addToProfile(b, shared)
            db.walletDao().save(CardFace("fa-$tag", "/missing").toEntity(), WalletEntry(cardA, "fa-$tag", cardA, "", "").toEntity(), true, a)
            db.walletDao().save(CardFace("fb-$tag", "/missing").toEntity(), WalletEntry(cardB, "fb-$tag", cardB, "", "").toEntity(), true, b)
            val accountA = accounts.createAccount(a, "AccountA$tag", AccountCategory.BANK, AccountKind.ASSET, "USD")
            val accountB = accounts.createAccount(b, "AccountB$tag", AccountCategory.BANK, AccountKind.ASSET, "USD")
            bindings.bind(a, cardA, accountA.id); bindings.bind(b, cardB, accountB.id)
            events.addSnapshot(a, accountA.id, Instant.now(), Money.parse("123.45", "USD"))
            events.addSnapshot(b, accountB.id, Instant.now(), Money.parse("543.21", "USD"))
            db.walletDao().setShowBalance(a, cardA, true); db.walletDao().setShowBalance(b, cardB, true)
        }
        fun switch(name: String) {
            compose.waitUntil(10000) { compose.onAllNodesWithContentDescription("更多操作").fetchSemanticsNodes().isNotEmpty() }
            compose.openWalletMenu("切换卡包")
            compose.waitUntil(10000) { compose.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(name).performClick()
        }
        try {
            switch(nameA)
            compose.waitUntil(10000) { compose.onAllNodesWithContentDescription(cardA, substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodesWithContentDescription(cardB, substring = true).assertCountEquals(0)
            fun setPrivacy(hidden: Boolean) {
                compose.openWalletMenu("设置")
                compose.waitUntil(5000) { compose.onAllNodesWithText("隐藏所有余额").fetchSemanticsNodes().isNotEmpty() }
                val toggle = compose.onNodeWithText("隐藏所有余额")
                if (hidden) toggle.performClick() else {
                    if (compose.onAllNodesWithText("余额已隐藏").fetchSemanticsNodes().isNotEmpty()) toggle.performClick()
                }
                compose.onNodeWithContentDescription("返回卡包").performClick()
            }
            setPrivacy(false)
            val amountA = Money.parse("123.45", "USD").format()
            val amountB = Money.parse("543.21", "USD").format()
            compose.waitUntil(10000) { compose.onAllNodesWithText(amountA).fetchSemanticsNodes().isNotEmpty() }
            setPrivacy(true)
            compose.waitUntil(10000) { compose.onAllNodesWithText(amountA).fetchSemanticsNodes().isEmpty() }
            setPrivacy(false)
            compose.waitUntil(10000) { compose.onAllNodesWithText(amountA).fetchSemanticsNodes().isNotEmpty() }
            listOf("Grid", "Carousel", "Stack").forEach { layout ->
                compose.onNodeWithTag("layout-switcher").performClick()
                compose.onNodeWithTag("layout-option-$layout").performClick()
                compose.waitUntil(10000) { runBlocking { db.walletDao().profile(a).first()?.layout == layout } }
                if (layout == "Carousel") compose.onNodeWithContentDescription(cardA, substring = true).performTouchInput { swipeLeft(durationMillis = 1000) }
                compose.waitUntil(10000) { compose.onAllNodesWithText(amountA).fetchSemanticsNodes().isNotEmpty() }
                compose.onAllNodesWithText(amountB).assertCountEquals(0)
            }
            repeat(2) {
                switch(nameB)
                compose.waitUntil(10000) { compose.onAllNodesWithContentDescription(cardB, substring = true).fetchSemanticsNodes().isNotEmpty() }
                compose.onAllNodesWithContentDescription(cardA, substring = true).assertCountEquals(0)
                compose.waitUntil(10000) { compose.onAllNodesWithText(amountB).fetchSemanticsNodes().isNotEmpty() }
                compose.onAllNodesWithText(amountA).assertCountEquals(0)
                switch(nameA)
                compose.waitUntil(10000) { compose.onAllNodesWithContentDescription(cardA, substring = true).fetchSemanticsNodes().isNotEmpty() }
                compose.onAllNodesWithContentDescription(cardB, substring = true).assertCountEquals(0)
            }
            compose.openWalletMenu("设置")
            compose.onNodeWithText("账户管理").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText("AccountA$tag").fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodesWithText("AccountB$tag").assertCountEquals(0)
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithContentDescription("返回卡包").performClick()
            switch(nameB)
            compose.waitUntil(10000) { compose.onAllNodesWithContentDescription(cardB, substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodesWithContentDescription(cardA, substring = true).assertCountEquals(0)
            switch(nameA)
            compose.waitUntil(10000) { compose.onAllNodesWithContentDescription(cardA, substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodesWithContentDescription(cardB, substring = true).assertCountEquals(0)
        } finally {
            runBlocking {
                (context as android.app.Application).settings.edit {
                    if (originalHide == null) it.remove(hideKey) else it[hideKey] = originalHide
                    it[stringPreferencesKey("current_profile")] = originalProfile.id
                }
                db.walletDao().deleteProfile(a); db.walletDao().deleteProfile(b)
                db.walletDao().deleteEntry(cardA); db.walletDao().deleteEntry(cardB)
                db.walletDao().deleteEntry(shared); db.walletDao().deleteUnusedFace("fs-$tag")
                db.walletDao().deleteUnusedFace("fa-$tag"); db.walletDao().deleteUnusedFace("fb-$tag")
            }
            db.close()
        }
    }
}
