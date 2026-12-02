package com.shettydev.cardfolio.backup

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.shettydev.cardfolio.AppScope
import com.shettydev.cardfolio.Platform
import com.shettydev.cardfolio.PlatformServices
import com.shettydev.cardfolio.WalletDatabase_Impl
import com.shettydev.cardfolio.wealthfolio.CredentialStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

internal object UnitTestPlatform : PlatformServices by Platform

internal fun unitTestAppScope(): AppScope {
    val settings = object : DataStore<Preferences> {
        override val data: Flow<Preferences> = emptyFlow()
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            transform(emptyPreferences())
    }
    val credentials = object : CredentialStore {
        override fun save(id: String, secret: String) = Unit
        override fun load(id: String): String? = null
        override fun delete(id: String) = Unit
    }
    return AppScope(WalletDatabase_Impl(), settings, credentials, UnitTestPlatform)
}
