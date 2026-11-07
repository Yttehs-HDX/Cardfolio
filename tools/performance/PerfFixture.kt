package com.cardfolio.app

import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File

class PerfFixture {
    private val marker = "cardfolio-benchmark-20261107"
    @Test fun prepare() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.databaseBuilder(context, WalletDatabase::class.java, "wallet.db")
            .addMigrations(WalletDatabase.MIGRATION_1_2, WalletDatabase.MIGRATION_2_3, WalletDatabase.MIGRATION_3_4, WalletDatabase.MIGRATION_4_5, WalletDatabase.MIGRATION_5_6, WalletDatabase.MIGRATION_6_7, WalletDatabase.MIGRATION_7_8, WalletDatabase.MIGRATION_8_9, WalletDatabase.MIGRATION_9_10)
            .build()
        try {
            val repo = WalletRepository(context, db.walletDao())
            repo.initialize()
            db.walletDao().cards("default").first().filter { it.entry.category == marker }.forEach { repo.delete(it.entry.id) }
            val files = File(context.getExternalFilesDir(null), "cardfolio-perf-20261107").listFiles { f -> f.extension == "jpg" }?.sortedBy { it.name }.orEmpty()
            require(files.size == 20) { "expected 20 images, got ${files.size}" }
            files.forEachIndexed { index, file -> repo.save(null, "Performance card ${index + 1}", "", marker, Uri.fromFile(file), "Crop", 1.586f, 20) }
            check(db.walletDao().cards("default").first().count { it.entry.category == marker } == 20)
        } finally { db.close() }
    }
    @Test fun cleanup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.databaseBuilder(context, WalletDatabase::class.java, "wallet.db")
            .addMigrations(WalletDatabase.MIGRATION_1_2, WalletDatabase.MIGRATION_2_3, WalletDatabase.MIGRATION_3_4, WalletDatabase.MIGRATION_4_5, WalletDatabase.MIGRATION_5_6, WalletDatabase.MIGRATION_6_7, WalletDatabase.MIGRATION_7_8, WalletDatabase.MIGRATION_8_9, WalletDatabase.MIGRATION_9_10)
            .build()
        try {
            val repo = WalletRepository(context, db.walletDao())
            db.walletDao().cards("default").first().filter { it.entry.category == marker }.forEach { repo.delete(it.entry.id) }
        } finally { db.close() }
    }
}
