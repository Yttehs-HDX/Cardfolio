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
    @Before fun setup() { db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), WalletDatabase::class.java, "test-wallet.db").build() }
    @After fun cleanup() { db.close(); ApplicationProvider.getApplicationContext<android.content.Context>().deleteDatabase("test-wallet.db") }
    @Test fun cardsAndOrderSurviveReopenAndEdit() = runBlocking {
        val dao = db.walletDao()
        dao.insertProfile(Profile("p", "Personal").toEntity())
        val face = CardFace("face", "/private/image")
        dao.save(face.toEntity(), WalletEntry("one", face.id, "One", "", "").toEntity(), true, "p")
        dao.save(face.toEntity(), WalletEntry("two", face.id, "Two", "", "").toEntity(), true, "p")
        dao.reorder("p", listOf("two", "one"))
        dao.save(face.toEntity(), WalletEntry("one", face.id, "Edited", "", "").toEntity(), false, "p")
        db.close()
        db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), WalletDatabase::class.java, "test-wallet.db").build()
        assertEquals(listOf("Two", "Edited"), db.walletDao().cards("p").first().map { it.entry.name })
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
        org.junit.Assert.assertFalse(java.io.File(stored).exists())
    }

}
