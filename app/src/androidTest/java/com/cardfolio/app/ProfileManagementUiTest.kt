package com.cardfolio.app

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

class ProfileManagementUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    @Test fun createRenameAndDeleteManualProfile() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.databaseBuilder(app, WalletDatabase::class.java, "wallet.db")
            .addMigrations(WalletDatabase.MIGRATION_1_2, WalletDatabase.MIGRATION_2_3, WalletDatabase.MIGRATION_3_4, WalletDatabase.MIGRATION_4_5, WalletDatabase.MIGRATION_5_6, WalletDatabase.MIGRATION_6_7, WalletDatabase.MIGRATION_7_8, WalletDatabase.MIGRATION_8_9)
            .enableMultiInstanceInvalidation().build()
        val key = stringPreferencesKey("current_profile")
        val original = runBlocking { app.settings.data.first()[key] }
        val name = "UI Profile ${System.nanoTime()}"
        val renamed = "$name renamed"
        try {
            compose.waitUntil(10000) { compose.onAllNodesWithContentDescription("切换卡包").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("切换卡包").performClick()
            compose.onNodeWithText("新建 Manual 卡包").performClick()
            compose.onNodeWithText("名称").performTextInput(name)
            compose.onNodeWithText("保存").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("切换卡包").performClick()
            compose.onNodeWithContentDescription("重命名卡包 $name").performClick()
            compose.onNodeWithText("名称").performTextReplacement(renamed)
            compose.onNodeWithText("保存").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText(renamed).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("切换卡包").performClick()
            compose.onNodeWithContentDescription("删除卡包 $renamed").performClick()
            compose.onNodeWithText("删除卡包？").assertIsDisplayed()
            compose.onAllNodesWithText("删除").onLast().performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText(renamed).fetchSemanticsNodes().isEmpty() }
        } finally {
            runBlocking {
                app.settings.edit { if (original == null) it.remove(key) else it[key] = original }
                db.walletDao().profiles().first().filter { it.name == name || it.name == renamed }.forEach { db.walletDao().deleteProfile(it.id) }
            }
            db.close()
        }
    }
}
