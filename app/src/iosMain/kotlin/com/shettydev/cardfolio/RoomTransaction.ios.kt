package com.shettydev.cardfolio

import androidx.room.Transactor
import androidx.room.useWriterConnection

internal actual suspend fun <T> WalletDatabase.withTransaction(block: suspend () -> T): T =
    useWriterConnection { connection ->
        connection.withTransaction(Transactor.SQLiteTransactionType.IMMEDIATE) { block() }
    }
