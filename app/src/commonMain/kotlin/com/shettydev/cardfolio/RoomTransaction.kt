package com.shettydev.cardfolio

internal expect suspend fun <T> WalletDatabase.withTransaction(block: suspend () -> T): T
