package com.shettydev.cardfolio

import androidx.room.Transactor
import androidx.room.useWriterConnection

/**
 * Runs [block] in one immediate write transaction.
 *
 * The KMP Room artifact exposes transactions on the writer connection rather than as a
 * `RoomDatabase` extension, so every repository goes through this single helper.
 */
internal suspend fun <T> WalletDatabase.withTransaction(block: suspend () -> T): T =
    useWriterConnection { connection ->
        connection.withTransaction(Transactor.SQLiteTransactionType.IMMEDIATE) { block() }
    }
