package com.shettydev.cardfolio

import androidx.room.withTransaction as roomTransaction

// SupportSQLite transactions belong to a thread, including across coroutine suspensions.
internal actual suspend fun <T> WalletDatabase.withTransaction(block: suspend () -> T): T =
    roomTransaction(block)
