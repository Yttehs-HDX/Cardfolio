package com.shettydev.cardfolio

import android.app.Application

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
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

    @Test fun settingsOmitsBalanceToggleAndKeepsActions() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        check(app.packageName in setOf("com.shettydev.cardfolio.sandbox", "com.shettydev.cardfolio.safetycheck"))
        val db = Room.inMemoryDatabaseBuilder(app, WalletDatabase::class.java).build()
        val tag = UUID.randomUUID().toString()
        val settings = PreferenceDataStoreFactory.create(produceFile = { File(app.cacheDir, "settings-ui-$tag.preferences_pb") })

        runBlocking { db.walletDao().insertProfile(ProfileEntity("settings-$tag", "Test", "Grid")) }
        val store = ViewModelStore()
        val appScope = testAppScope(app, db, settings)
        val vm = ViewModelProvider(store, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = WalletViewModel(appScope, "settings-$tag", false, db, settings) as T
        })[WalletViewModel::class.java]
        try {
            compose.setContent {
                CompositionLocalProvider(LocalAppScope provides appScope) {
                    MaterialTheme { WalletScreen(vm, {}, {}) }
                }
            }
            compose.waitUntil(10000) { !vm.hideBalances.value }
            compose.setWalletBalancesHidden(true)
            compose.waitUntil(10000) { vm.hideBalances.value && runBlocking { settings.data.first()[booleanPreferencesKey("hide_balances")] == true } }
            compose.setWalletBalancesHidden(false)
            compose.waitUntil(10000) { !vm.hideBalances.value && runBlocking { settings.data.first()[booleanPreferencesKey("hide_balances")] == false } }
            compose.openWalletMenu("设置")
            compose.waitUntil(5000) { compose.onAllNodesWithText("账户管理").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("隐藏所有余额").assertDoesNotExist()
            compose.onNodeWithText("切换卡包").assertDoesNotExist()
            compose.onNodeWithText("重命名卡包").assertDoesNotExist()
            listOf("账户管理", "卡片素材库", "备份与恢复").forEach {
                compose.onNodeWithText(it).performScrollTo().assertIsDisplayed().assertHasClickAction()
            }
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithContentDescription("更多操作").assertIsDisplayed()
        } finally { store.clear(); appScope.close() }
    }

    @Test fun settingsRoutesActions() {
        val actions = mutableListOf<String>()
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(app, WalletDatabase::class.java).build()
        val settings = PreferenceDataStoreFactory.create { File(app.cacheDir, "appearance-${UUID.randomUUID()}.preferences_pb") }
        val appScope = testAppScope(app, db, settings)
        try {
            compose.setContent {
                CompositionLocalProvider(LocalAppScope provides appScope) {
                    MaterialTheme {
                        WalletSettingsScreen(true, { actions += "back" },
                            { actions += "accounts" }, { actions += "library" }, { actions += "order" },
                            { actions += "backup" }, { actions += "retry" }, { actions += "about" })
                    }
                }
            }
            listOf("账户管理", "卡片素材库", "卡片排序", "重试余额查询", "备份与恢复", "关于 Cardfolio").forEach {
                compose.onNodeWithText(it).performScrollTo().performClick()
            }
            assertEquals(listOf("accounts", "library", "order", "retry", "backup", "about"), actions)
        } finally {
            appScope.close()
        }
    }
}
