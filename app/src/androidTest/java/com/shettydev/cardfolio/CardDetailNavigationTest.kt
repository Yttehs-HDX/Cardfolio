package com.shettydev.cardfolio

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

    @Test fun wheelCardReturnsThroughToolbarBack() = compose.cardReturnsThroughToolbarBack("Wheel")

    @Test fun cardOpensDetailSurvivesRecreationAndReturnsToWallet() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        check(app.packageName in setOf("com.shettydev.cardfolio.sandbox", "com.shettydev.cardfolio.safetycheck"))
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
            db.walletDao().setShowBalance("detail-$tag", "card-$tag", true)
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
            compose.onNodeWithContentDescription("Synthetic detail card", substring = true).performTouchInput { click() }
            compose.onNodeWithText("卡片详情").assertIsDisplayed()
            compose.onNodeWithContentDescription("更多操作").performClick()
            compose.onNodeWithTag("detail-menu-edit").assertIsDisplayed()
            compose.onNodeWithTag("detail-menu-bind").assertIsDisplayed()
            compose.onNodeWithTag("detail-menu-remove").assertIsDisplayed()
            compose.onNodeWithTag("detail-menu-total").assertIsDisplayed().performClick()
            compose.waitUntil(10000) {
                vm.cards.value.first { it.entry.id == "card-$tag" }.includeInTotal.not()
            }
            compose.onNodeWithContentDescription("更多操作").performClick()
            compose.onNodeWithTag("detail-menu-edit").performClick()
            compose.onNodeWithText("编辑卡片").assertIsDisplayed()
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithText("卡片信息").assertIsDisplayed()
            compose.onNodeWithText("基本信息").assertDoesNotExist()
            compose.onNodeWithTag("detail-card-face").performClick()
            compose.onNodeWithText("点击翻回").assertIsDisplayed()
            restoration.emulateSavedInstanceStateRestore()
            compose.onNodeWithText("卡片详情").assertIsDisplayed()
            compose.onNodeWithContentDescription("返回卡包").performClick()
            compose.onNodeWithText("卡片详情").assertDoesNotExist()
            compose.onNodeWithContentDescription("Synthetic detail card", substring = true).assertIsDisplayed()
            compose.onNodeWithContentDescription("Synthetic detail card", substring = true).performTouchInput {
                down(center); advanceEventTime(700); moveBy(androidx.compose.ui.geometry.Offset(60f, 20f)); cancel()
            }
            compose.onNodeWithContentDescription("Synthetic detail card", substring = true).assertIsDisplayed()
            compose.onNodeWithTag("layout-switcher").performClick()
            compose.onNodeWithTag("layout-option-Carousel").performClick()
            compose.waitUntil(10000) { vm.profile.value?.layout == "Carousel" }
            compose.onNodeWithContentDescription("Synthetic detail card", substring = true).performTouchInput { swipeLeft(durationMillis = 1000) }
            compose.onNodeWithContentDescription("Synthetic other 0", substring = true).performClick()
            compose.onNodeWithText("卡片详情").assertIsDisplayed()
            compose.onNodeWithContentDescription("返回卡包").performClick()
            val cardCenter = compose.onNodeWithContentDescription("Synthetic other 0", substring = true).fetchSemanticsNode().boundsInRoot.center.x
            val screenCenter = compose.onRoot().fetchSemanticsNode().boundsInRoot.center.x
            org.junit.Assert.assertTrue("carousel page is retained when returning", kotlin.math.abs(cardCenter - screenCenter) < 30f)
            compose.onNodeWithTag("layout-switcher").performClick()
            compose.onNodeWithTag("layout-option-Stack").performClick()
            compose.waitUntil(10000) { vm.profile.value?.layout == "Stack" }
            compose.onNodeWithContentDescription("Synthetic detail card", substring = true).performTouchInput {
                down(percentOffset(.5f, .08f)); advanceEventTime(700); moveBy(androidx.compose.ui.geometry.Offset(0f, 160f)); cancel()
            }
            compose.onNodeWithContentDescription("Synthetic detail card", substring = true).assertIsDisplayed()
            compose.onNodeWithContentDescription("Synthetic detail card", substring = true).performTouchInput { click(percentOffset(.5f, .08f)) }
            compose.onNodeWithText("卡片详情").assertIsDisplayed()
            compose.onNodeWithContentDescription("返回卡包").performClick()
            compose.onNodeWithContentDescription("Synthetic detail card", substring = true).assertIsDisplayed()
            compose.mainClock.autoAdvance = false
            try {
                compose.onNodeWithContentDescription("Synthetic detail card", substring = true).performClick()
                compose.mainClock.advanceTimeBy(48)
                androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                compose.mainClock.advanceTimeBy(1200)
                // Re-open and leave while the shared-element transition is still running.
                repeat(5) {
                    compose.onAllNodesWithContentDescription("Synthetic detail card", substring = true).onFirst().performClick()
                    compose.mainClock.advanceTimeBy(48)
                    compose.onNodeWithContentDescription("返回卡包").performClick()
                    compose.mainClock.advanceTimeBy(16)
                }
                compose.mainClock.advanceTimeBy(1200)
            } finally { compose.mainClock.autoAdvance = true }
            compose.onNodeWithContentDescription("Synthetic detail card", substring = true).assertIsDisplayed()
        } finally {
            store.clear()
            db.close()
        }
    }
}

@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
class CardDetailNoMotionTest {
    private val noMotion = object : androidx.compose.ui.MotionDurationScale { override val scaleFactor = 0f }
    @get:Rule val compose = createComposeRule(effectContext = noMotion)

    @Test fun detailOpensAndReturnsWithAnimationsDisabled() = compose.cardReturnsThroughToolbarBack("Grid")

    @Test fun wheelReturnsWithAnimationsDisabled() = compose.cardReturnsThroughToolbarBack("Wheel")
}

private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.cardReturnsThroughToolbarBack(layout: String) {
    val app = ApplicationProvider.getApplicationContext<Application>()
    check(app.packageName in setOf("com.shettydev.cardfolio.sandbox", "com.shettydev.cardfolio.safetycheck"))
    val db = Room.inMemoryDatabaseBuilder(app, WalletDatabase::class.java).build()
    val tag = UUID.randomUUID().toString()
    val settings = PreferenceDataStoreFactory.create(produceFile = { File(app.cacheDir, "detail-motion-$tag.preferences_pb") })
    val isolatedContext = object : ContextWrapper(app) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            super.getSharedPreferences("detail-motion-$tag-$name", mode)
    }
    runBlocking {
        db.walletDao().insertProfile(ProfileEntity("detail-$tag", "Test", layout))
        repeat(if (layout == "Wheel") 8 else 1) { n ->
            db.walletDao().save(FaceEntity("face-$tag-$n", "/missing", "Crop", 1.586f, 20),
                EntryEntity("card-$tag-$n", "face-$tag-$n", "Navigation card $n", "", "Test"), true, "detail-$tag")
        }
    }
    val store = ViewModelStore()
    val vm = ViewModelProvider(store, object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = WalletViewModel(app, "detail-$tag", false, db, settings, isolatedContext) as T
    })[WalletViewModel::class.java]
    try {
        setContent { MaterialTheme { WalletScreen(vm, {}) } }
        val card = onNodeWithContentDescription("Navigation card 0", substring = true)
        waitUntil(15000) { onAllNodesWithContentDescription("Navigation card 0", substring = true).fetchSemanticsNodes().isNotEmpty() }
        val wheel = onNode(hasContentDescription("卡片以右边界中点为轴", substring = true))
        if (layout == "Wheel") {
            val center = card.fetchSemanticsNode().boundsInRoot.center - wheel.fetchSemanticsNode().boundsInRoot.topLeft
            wheel.performTouchInput { click(center) }
        } else card.performTouchInput { click() }
        onNodeWithText("卡片详情").assertIsDisplayed()
        onNodeWithContentDescription("返回卡包").performTouchInput { click() }
        onNodeWithText("卡片详情").assertDoesNotExist()
        if (layout == "Wheel") wheel.assertIsDisplayed()
        card.assertIsDisplayed()
    } finally {
        store.clear()
        db.close()
    }
}
