package com.cardfolio.app

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WalletPersistenceTest {
    private lateinit var db: WalletDatabase
    @Before fun setup() {
        db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), WalletDatabase::class.java, "test-wallet.db")
            .addMigrations(WalletDatabase.MIGRATION_1_2, WalletDatabase.MIGRATION_2_3, WalletDatabase.MIGRATION_3_4, WalletDatabase.MIGRATION_4_5, WalletDatabase.MIGRATION_5_6, WalletDatabase.MIGRATION_6_7, WalletDatabase.MIGRATION_7_8, WalletDatabase.MIGRATION_8_9, WalletDatabase.MIGRATION_9_10)
            .build()
    }
    @After fun cleanup() { db.close(); ApplicationProvider.getApplicationContext<android.content.Context>().deleteDatabase("test-wallet.db") }
    @Test fun cardsAndOrderSurviveReopenAndEdit() = runBlocking {
        val dao = db.walletDao()
        dao.insertProfile(Profile("p", "Personal").toEntity())
        val face = CardFace("face", "/private/image", zoom = 2f, offsetX = .3f, offsetY = -.2f)
        dao.save(face.toEntity(), WalletEntry("one", face.id, "One", "", "").toEntity(), true, "p")
        dao.save(face.toEntity(), WalletEntry("two", face.id, "Two", "", "").toEntity(), true, "p")
        dao.reorder("p", listOf("two", "one"))
        dao.save(face.toEntity(), WalletEntry("one", face.id, "Edited", "", "").toEntity(), false, "p")
        db.close()
        db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), WalletDatabase::class.java, "test-wallet.db")
            .addMigrations(WalletDatabase.MIGRATION_1_2, WalletDatabase.MIGRATION_2_3, WalletDatabase.MIGRATION_3_4, WalletDatabase.MIGRATION_4_5, WalletDatabase.MIGRATION_5_6, WalletDatabase.MIGRATION_6_7, WalletDatabase.MIGRATION_7_8, WalletDatabase.MIGRATION_8_9, WalletDatabase.MIGRATION_9_10)
            .build()
        val restored = db.walletDao().cards("p").first()
        assertEquals(listOf("Two", "Edited"), restored.map { it.entry.name })
        assertEquals(2f, restored.first().face.zoom, 0f)
        assertEquals(.3f, restored.first().face.offsetX, 0f)
        assertEquals(-.2f, restored.first().face.offsetY, 0f)
    }
    @Test fun cardWithoutImagePersistsAsPresetFace() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dao = db.walletDao()
        dao.insertProfile(Profile("p", "Personal").toEntity())
        val repository = WalletRepository(context, dao, "p")
        repository.save(null, "Preset", "", "", null, "Crop", 1.586f, 20)
        val card = dao.cards("p").first().single()
        assertEquals("", card.face.imagePath)
        repository.permanentlyDelete(card.entry.id)
        org.junit.Assert.assertTrue(dao.library().first().isEmpty())
    }

    @Test fun importedImageRemainsAfterOriginalIsDeleted() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val original = java.io.File(context.cacheDir, "original.png")
        val bitmap = android.graphics.Bitmap.createBitmap(4, 4, android.graphics.Bitmap.Config.ARGB_8888)
        original.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        val repository = WalletRepository(context, db.walletDao())
        repository.initialize()
        repository.save(null, "Card", "", "", android.net.Uri.fromFile(original), "Crop", 1.586f, 20)
        val stored = db.walletDao().cards("default").first().single().face.imagePath
        original.delete()
        org.junit.Assert.assertTrue(java.io.File(stored).exists())
        org.junit.Assert.assertNotNull(android.graphics.BitmapFactory.decodeFile(stored))
        repository.delete(db.walletDao().cards("default").first().single().entry.id)
        org.junit.Assert.assertTrue(java.io.File(stored).exists())
        repository.permanentlyDelete(db.walletDao().library().first().single().entry.id)
        org.junit.Assert.assertFalse(java.io.File(stored).exists())
    }

}
