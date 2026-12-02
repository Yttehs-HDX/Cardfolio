package com.shettydev.cardfolio

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.shettydev.cardfolio.wealthfolio.CredentialStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okio.Closeable

class AppScope(
    val database: WalletDatabase,
    val settings: DataStore<Preferences>,
    val credentials: CredentialStore,
    val platform: PlatformServices,
    val coroutineScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : Closeable {
    override fun close() {
        database.close()
        platform.close()
        coroutineScope.cancel()
    }
}

expect fun createAppScope(): AppScope
