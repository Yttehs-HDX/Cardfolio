package com.shettydev.cardfolio

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import androidx.room.RoomDatabase
import com.shettydev.cardfolio.wealthfolio.SecretStore

private val Application.legacySettings by preferencesDataStore("settings")

internal val Application.settings: DataStore<Preferences>
    get() = AppStorage.settings(this)

internal object AppStorage {
    fun openDatabase(context: Context): WalletDatabase =
        configureDatabase(Room.databaseBuilder(context, WalletDatabase::class.java, "wallet.db")).build()

    private fun configureDatabase(builder: RoomDatabase.Builder<WalletDatabase>): RoomDatabase.Builder<WalletDatabase> =
        builder.addMigrations(*WalletDatabase.MIGRATIONS).enableMultiInstanceInvalidation()

    fun settings(app: Application): DataStore<Preferences> = app.legacySettings

    fun secrets(context: Context): SecretStore = SecretStore(context)
}
