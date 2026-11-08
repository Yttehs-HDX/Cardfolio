package com.cardfolio.app

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

class CardDetailNavigationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun cardOpensDetailSurvivesRecreationAndReturnsToWallet() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        check(app.packageName in setOf("com.cardfolio.app.sandbox", "com.cardfolio.app.safetycheck"))
        val db = Room.inMemoryDatabaseBuilder(app, WalletDatabase::class.java).build()
        val tag = UUID.randomUUID().toString()
        val settingsFile = File(app.cacheDir, "detail-settings-$tag.preferences_pb")
        val settings = PreferenceDataStoreFactory.create(produceFile = { settingsFile })
        val isolatedContext = object : ContextWrapper(app) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                super.getSharedPreferences("detail-$tag-$name", mode)
        }
        runBlocking {
            db.walletDao().insertProfile(ProfileEntity("detail-$tag", "Test", "Grid"))
            db.walletDao().save(FaceEntity("face-$tag", "/missing", "Crop", 1.586f, 20),
                EntryEntity("card-$tag", "face-$tag", "Synthetic detail card", "Synthetic note", "Test"), true, "detail-$tag")
            repeat(2) { n ->
                db.walletDao().save(FaceEntity("face-$tag-$n", "/missing", "Crop", 1.586f, 20),
                    EntryEntity("card-$tag-$n", "face-$tag-$n", "Synthetic other $n", "", "Test"), true, "detail-$tag")
            }
        }
        val store = ViewModelStore()
        val vm = ViewModelProvider(store, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = WalletViewModel(app, "detail-$tag", false, db, settings, isolatedContext) as T
        })[WalletViewModel::class.java]
        try {
            val restoration = StateRestorationTester(compose)
            restoration.setContent { MaterialTheme { WalletScreen(vm, {}) } }
            compose.waitUntil(15000) { compose.onAllNodesWithContentDescription("Synthetic detail card", substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("Synthetic detail card", substring = true).performClick()
            compose.onNodeWithText("卡片详情").assertIsDisplayed()
            compose.onNodeWithContentDescription("编辑").assertIsDisplayed()
            compose.onNodeWithContentDescription("绑定账户").assertIsDisplayed()
            compose.onNodeWithText("上移").assertIsNotEnabled()
            compose.onNodeWithText("下移").assertIsEnabled()
            compose.onNodeWithText("翻转").performClick()
            compose.onNodeWithText("点击翻回").assertIsDisplayed()
            restoration.emulateSavedInstanceStateRestore()
            compose.onNodeWithText("卡片详情").assertIsDisplayed()
            compose.onNodeWithContentDescription("返回卡包").performClick()
            compose.onNodeWithText("卡片详情").assertDoesNotExist()
            compose.onNodeWithContentDescription("Synthetic detail card", substring = true).assertIsDisplayed()
            compose.onNodeWithText("Carousel").performClick()
            compose.waitUntil(10000) { vm.profile.value?.layout == "Carousel" }
            compose.onNodeWithContentDescription("Synthetic detail card", substring = true).performTouchInput { swipeLeft() }
            compose.onNodeWithContentDescription("Synthetic other 0", substring = true).performClick()
            compose.onNodeWithText("卡片详情").assertIsDisplayed()
            compose.onNodeWithContentDescription("返回卡包").performClick()
            val cardCenter = compose.onNodeWithContentDescription("Synthetic other 0", substring = true).fetchSemanticsNode().boundsInRoot.center.x
            val screenCenter = compose.onRoot().fetchSemanticsNode().boundsInRoot.center.x
            org.junit.Assert.assertTrue("carousel page is retained when returning", kotlin.math.abs(cardCenter - screenCenter) < 30f)
        } finally {
            store.clear()
            db.close()
        }
    }
}
