package com.shettydev.cardfolio

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

actual fun createAppScope(): AppScope = AppScope(
    database = AppStorage.openDatabase(AppStorage.requireApplication()),
    settings = AppStorage.settings(AppStorage.requireApplication()),
    credentials = AppStorage.secrets(AppStorage.requireApplication()),
    platform = Platform,
    coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
)
