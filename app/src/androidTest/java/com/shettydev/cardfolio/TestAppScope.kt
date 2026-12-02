package com.shettydev.cardfolio

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.shettydev.cardfolio.wealthfolio.CredentialStore
import com.shettydev.cardfolio.wealthfolio.SecretStore

internal fun testAppScope(
    context: Context,
    database: WalletDatabase,
    settings: DataStore<Preferences>,
    credentials: CredentialStore = SecretStore(context),
): AppScope = AppScope(database, settings, credentials, Platform)
