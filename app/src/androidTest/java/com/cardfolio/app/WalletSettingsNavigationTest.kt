package com.cardfolio.app

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import kotlinx.coroutines.flow.first
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class WalletSettingsNavigationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun settingsShowsExistingActionsAndKeepsPrivacyChoice() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        check(app.packageName in setOf("com.cardfolio.app.sandbox", "com.cardfolio.app.safetycheck"))
        val db = Room.inMemoryDatabaseBuilder(app, WalletDatabase::class.java).build()
        val tag = UUID.randomUUID().toString()
        val settings = PreferenceDataStoreFactory.create(produceFile = { File(app.cacheDir, "settings-ui-$tag.preferences_pb") })
        val isolated = object : ContextWrapper(app) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                super.getSharedPreferences("settings-ui-$tag-$name", mode)
        }
        runBlocking { db.walletDao().insertProfile(ProfileEntity("settings-$tag", "Test", "Grid")) }
        val store = ViewModelStore()
        val vm = ViewModelProvider(store, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = WalletViewModel(app, "settings-$tag", false, db, settings, isolated) as T
        })[WalletViewModel::class.java]
        try {
            compose.setContent { MaterialTheme { WalletScreen(vm, {}) } }
            compose.waitUntil(10000) { !vm.hideBalances.value }
            compose.openWalletMenu("设置")
            compose.waitUntil(5000) { compose.onAllNodesWithText("隐藏所有余额").fetchSemanticsNodes().isNotEmpty() }
            listOf("账户管理", "卡片素材库", "重命名卡包", "备份与恢复").forEach { compose.onNodeWithText(it).assertIsDisplayed().assertHasClickAction() }
            compose.onNodeWithText("隐藏所有余额").assertIsOff().performClick()
            compose.waitUntil(10000) { vm.hideBalances.value && runBlocking { settings.data.first()[booleanPreferencesKey("hide_balances")] == true } }
            compose.onNodeWithContentDescription("返回卡包").performClick()
            compose.openWalletMenu("设置")
            compose.waitUntil(5000) { compose.onAllNodesWithText("隐藏所有余额").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("settings-balance-state", useUnmergedTree = true).assertTextEquals("余额已隐藏")
            compose.onNodeWithText("隐藏所有余额").assertIsOn().performClick()
            compose.waitUntil(10000) { !vm.hideBalances.value && runBlocking { settings.data.first()[booleanPreferencesKey("hide_balances")] == false } }
            compose.onNodeWithContentDescription("返回卡包").performClick()
            compose.onNodeWithContentDescription("更多操作").assertIsDisplayed()
        } finally { store.clear(); db.close() }
    }

    @Test fun settingsRoutesActions() {
        val actions = mutableListOf<String>()
        val app = ApplicationProvider.getApplicationContext<Application>()
        val appearance = AppearanceViewModel(app)
        compose.setContent {
            MaterialTheme {
                WalletSettingsScreen(false, true, { actions += "back" }, { actions += "privacy" },
                    { actions += "accounts" }, { actions += "library" }, { actions += "order" }, { actions += "rename" },
                    { actions += "backup" }, { actions += "retry" }, appearance = appearance)
            }
        }
        listOf("隐藏所有余额", "账户管理", "卡片素材库", "卡片排序", "重命名卡包", "重试余额查询", "备份与恢复").forEach {
            compose.onNodeWithText(it).performScrollTo().performClick()
        }
        assertEquals(listOf("privacy", "accounts", "library", "order", "rename", "retry", "backup"), actions)
    }
}
