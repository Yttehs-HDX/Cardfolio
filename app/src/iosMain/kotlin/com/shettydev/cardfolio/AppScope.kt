package com.shettydev.cardfolio

import com.shettydev.cardfolio.wealthfolio.KeychainCredentialStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

actual fun createAppScope(): AppScope {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    return AppScope(
        database = IosAppStorage.openDatabase(),
        settings = IosAppStorage.settings(scope),
        credentials = KeychainCredentialStore(),
        platform = Platform,
        coroutineScope = scope,
    )
}
