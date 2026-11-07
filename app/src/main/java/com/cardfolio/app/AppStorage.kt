package com.cardfolio.app

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import androidx.room.RoomDatabase
import com.cardfolio.app.wealthfolio.SecretStore

private val Application.legacySettings by preferencesDataStore("settings")

internal val Application.settings: DataStore<Preferences>
    get() = AppStorage.settings(this)

internal object AppStorage {
    fun openDatabase(context: Context): WalletDatabase =
        configureDatabase(Room.databaseBuilder(context, WalletDatabase::class.java, "wallet.db")).build()

    private fun configureDatabase(builder: RoomDatabase.Builder<WalletDatabase>): RoomDatabase.Builder<WalletDatabase> =
        builder.addMigrations(
            WalletDatabase.MIGRATION_1_2, WalletDatabase.MIGRATION_2_3,
            WalletDatabase.MIGRATION_3_4, WalletDatabase.MIGRATION_4_5,
            WalletDatabase.MIGRATION_5_6, WalletDatabase.MIGRATION_6_7,
            WalletDatabase.MIGRATION_7_8, WalletDatabase.MIGRATION_8_9,
            WalletDatabase.MIGRATION_9_10
        ).enableMultiInstanceInvalidation()

    fun settings(app: Application): DataStore<Preferences> = app.legacySettings

    fun secrets(context: Context): SecretStore = SecretStore(context)
}
