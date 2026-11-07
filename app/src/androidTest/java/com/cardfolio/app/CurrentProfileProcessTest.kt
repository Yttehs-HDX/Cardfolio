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
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runners.MethodSorters
import java.io.File
import java.util.UUID

@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class CurrentProfileProcessTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val key = stringPreferencesKey("current_profile")
    private val record get() = File(app.cacheDir, "process-profile-acceptance.txt")
    private fun database() = Room.databaseBuilder(app, WalletDatabase::class.java, "wallet.db")
        .addMigrations(WalletDatabase.MIGRATION_1_2, WalletDatabase.MIGRATION_2_3, WalletDatabase.MIGRATION_3_4, WalletDatabase.MIGRATION_4_5, WalletDatabase.MIGRATION_5_6, WalletDatabase.MIGRATION_6_7, WalletDatabase.MIGRATION_7_8, WalletDatabase.MIGRATION_8_9, WalletDatabase.MIGRATION_9_10)
        .enableMultiInstanceInvalidation().build()

    @Test fun aPrepareProfile() = runBlocking {
        val old = app.settings.data.first()[key] ?: "default"
        val id = "profile-process-${UUID.randomUUID()}"
        record.writeText("$old\n$id")
        val db = database()
        try {
            db.walletDao().insertProfile(Profile(id, "Process profile test").toEntity())
            app.settings.edit { it[key] = id }
            compose.waitUntil(10000) { compose.onAllNodesWithText("Process profile test").fetchSemanticsNodes().isNotEmpty() }
        } finally { db.close() }
    }

    @Test fun bVerifyProfileAfterRestart() = runBlocking {
        val (old, id) = record.readLines()
        try {
            compose.waitUntil(10000) { compose.onAllNodesWithText("Process profile test").fetchSemanticsNodes().isNotEmpty() }
            val db = database()
            try { check(db.walletDao().profile(id).first() != null) } finally { db.close() }
        } finally {
            app.settings.edit { it[key] = old }
            val db = database()
            try { db.walletDao().deleteProfile(id) } finally { db.close() }
            record.delete()
        }
    }
}
