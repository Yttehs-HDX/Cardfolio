package com.shettydev.cardfolio

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shettydev.cardfolio.finance.AccountIdentity
import com.shettydev.cardfolio.finance.AccountSource
import com.shettydev.cardfolio.finance.data.FinancialAccountEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WalletPersistenceTest {
    private lateinit var db: WalletDatabase
    @Before fun setup() {
        db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), WalletDatabase::class.java, "test-wallet.db")
            .addMigrations(*WalletDatabase.MIGRATIONS)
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
            .addMigrations(*WalletDatabase.MIGRATIONS)
            .build()
        val restored = db.walletDao().cards("p").first()
        assertEquals(listOf("Two", "Edited"), restored.map { it.entry.name })
        assertEquals(2f, restored.first().face.zoom, 0f)
        assertEquals(.3f, restored.first().face.offsetX, 0f)
        assertEquals(-.2f, restored.first().face.offsetY, 0f)
    }

    @Test fun wheelStyleAndCardOrderSurviveReopen() = runBlocking {
        val dao = db.walletDao()
        dao.insertProfile(Profile("p", "Personal", layout = "Wheel").toEntity())
        val face = CardFace("face", "")
        dao.save(face.toEntity(), WalletEntry("one", face.id, "One", "", "").toEntity(), true, "p")
        dao.save(face.toEntity(), WalletEntry("two", face.id, "Two", "", "").toEntity(), true, "p")
        dao.reorder("p", listOf("two", "one"))
        db.close()
        db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), WalletDatabase::class.java, "test-wallet.db")
            .addMigrations(*WalletDatabase.MIGRATIONS)
            .build()
        val restored = db.walletDao()
        assertEquals("Wheel", restored.profile("p").first()!!.layout)
        assertEquals(listOf("two", "one"), restored.cards("p").first().map { it.entry.id })
    }

    @Test fun overlaySettingsSurviveBothCardProjections() = runBlocking {
        val dao = db.walletDao()
        dao.insertProfile(Profile("p", "Personal").toEntity())
        val face = CardFace("face", "", overlay = CardOverlaySettings(
            showAccountName = false, showAmount = true,
            accountNameX = .1f, accountNameY = .2f, amountX = .8f, amountY = .9f,
            textScale = 1.3f, textColor = 0xFFFFFFFFL,
        ))
        dao.save(face.toEntity(), WalletEntry("one", face.id, "One", "", "").toEntity(), true, "p")
        val card = dao.cards("p").first().single().face
        val library = dao.library().first().single().face
        for (row in listOf(card, library)) {
            assertEquals(false, row.showAccountName)
            assertEquals(true, row.showAmount)
            assertEquals(.1f, row.accountNameX, 0f)
            assertEquals(.2f, row.accountNameY, 0f)
            assertEquals(.8f, row.amountX, 0f)
            assertEquals(.9f, row.amountY, 0f)
            assertEquals(1.3f, row.overlayTextScale, 0f)
            assertEquals(0xFFFFFFFFL, row.overlayTextColor)
        }
    }

    @Test fun staleSaveRejectsAFaceThatOnlyDiffersInOverlayPosition() = runBlocking {
        val dao = db.walletDao()
        dao.insertProfile(Profile("p", "Personal").toEntity())
        val face = CardFace("face", "")
        dao.save(face.toEntity(), WalletEntry("one", face.id, "One", "", "").toEntity(), true, "p")
        val expectedFace = dao.faceForEntry("one")!!
        val expectedEntry = dao.entryById("one")!!
        dao.putFace(expectedFace.copy(amountX = .5f))
        try {
            dao.saveExisting(expectedFace, expectedEntry, expectedFace, expectedEntry)
            fail("A concurrent overlay change must reject the stale save")
        } catch (_: IllegalArgumentException) { }
        assertEquals(.5f, dao.faceForEntry("one")!!.amountX, 0f)
    }

    @Test fun cardWithoutImagePersistsAsPresetFace() = runBlocking {

        val dao = db.walletDao()
        dao.insertProfile(Profile("p", "Personal").toEntity())
        val repository = WalletRepository(Platform, dao, "p")
        repository.save(null, "Preset", "", "", "", null, "Crop", 1.586f, 20)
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
        db.walletDao().insertProfile(Profile("default", "Personal").toEntity())
        val repository = WalletRepository(Platform, db.walletDao())
        repository.save(null, "Card", "", "", "", android.net.Uri.fromFile(original).toString(), "Crop", 1.586f, 20)
        val stored = db.walletDao().cards("default").first().single().face.imagePath
        org.junit.Assert.assertTrue("Imported faces are stored as WebP", stored.endsWith(".webp"))
        val bytes = java.io.File(stored).readBytes()
        org.junit.Assert.assertTrue("Stored face is too small to be WebP", bytes.size > 12)
        org.junit.Assert.assertEquals("WEBP", String(bytes, 8, 4, Charsets.US_ASCII))
        original.delete()
        org.junit.Assert.assertTrue(java.io.File(stored).exists())
        org.junit.Assert.assertNotNull(android.graphics.BitmapFactory.decodeFile(stored))
        repository.delete(db.walletDao().cards("default").first().single().entry.id)
        org.junit.Assert.assertTrue(java.io.File(stored).exists())
        repository.permanentlyDelete(db.walletDao().library().first().single().entry.id)
        org.junit.Assert.assertFalse(java.io.File(stored).exists())
    }


    @Test fun faceImageCanBeReplacedAndCleared() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        fun png(name: String): java.io.File {
            val file = java.io.File(context.cacheDir, name)
            val bitmap = android.graphics.Bitmap.createBitmap(4, 4, android.graphics.Bitmap.Config.ARGB_8888)
            file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            return file
        }
        db.walletDao().insertProfile(Profile("default", "Personal").toEntity())
        val repository = WalletRepository(Platform, db.walletDao())
        repository.save(null, "Card", "", "", "", android.net.Uri.fromFile(png("face-first.png")).toString(), "Crop", 1.586f, 20)
        val card = db.walletDao().cards("default").first().single().toDisplayCard()
        val firstPath = card.face.imagePath
        repository.save(card, "Card", "", "", "", android.net.Uri.fromFile(png("face-second.png")).toString(), "Crop", 1.586f, 20)
        val replacedCard = db.walletDao().cards("default").first().single().toDisplayCard()
        val replaced = replacedCard.face.imagePath
        assertNotEquals(firstPath, replaced)
        assertFalse(java.io.File(firstPath).exists())
        assertTrue(java.io.File(replaced).exists())
        repository.save(replacedCard, "Card", "", "", "", null, "Crop", 1.586f, 20, removeImage = true)
        assertEquals("", db.walletDao().cards("default").first().single().face.imagePath)
        assertFalse(java.io.File(replaced).exists())
    }

    @Test fun duplicateNamesPersistWithProviderAndCategory() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dao = db.walletDao()
        dao.insertProfile(Profile("p", "Personal").toEntity())
        val repository = WalletRepository(Platform, dao, "p")
        repository.save(null, "同名卡", "", "招商银行", "借记卡", null, "Crop", 1.586f, 20)
        repository.save(null, "同名卡", "", "中国银行", "信用卡", null, "Crop", 1.586f, 20)
        val cards = dao.cards("p").first()
        assertEquals(2, cards.size)
        assertEquals(setOf("同名卡"), cards.map { it.entry.name }.toSet())
        val byProvider = cards.associateBy { it.entry.provider }
        assertEquals("借记卡", byProvider.getValue("招商银行").entry.category)
        assertEquals("信用卡", byProvider.getValue("中国银行").entry.category)
    }

    @Test fun spendAndDisplayCurrenciesPersistOnTheCard() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dao = db.walletDao()
        dao.insertProfile(Profile("p", "Personal").toEntity())
        val repository = WalletRepository(Platform, dao, "p")
        repository.save(
            null, "Currency card", "", "招商银行", "信用卡", null, "Crop", 1.586f, 20,
            supportedCurrencies = setOf("CNY", "USD"), displayCurrency = "USD",
        )
        val card = dao.cards("p").first().single()
        assertEquals(setOf("CNY", "USD"), card.toDisplayCard().supportedCurrencies)
        assertEquals("USD", card.displayCurrency)
        repository.save(
            card.toDisplayCard(), "Currency card", "", "招商银行", "信用卡", null, "Crop", 1.586f, 20,
            supportedCurrencies = emptySet(), displayCurrency = null,
        )
        val cleared = dao.cards("p").first().single()
        org.junit.Assert.assertTrue(cleared.supportedCurrencies.orEmpty().isEmpty())
        assertEquals("USD", cleared.displayCurrency)
        org.junit.Assert.assertTrue(cleared.spendCurrencyAuto)
    }

    @Test fun spendCurrencyAutoPersistsWithTheMembership() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dao = db.walletDao()
        dao.insertProfile(Profile("p", "Personal").toEntity())
        val repository = WalletRepository(Platform, dao, "p")
        repository.save(
            null, "Auto card", "", "", "", null, "Crop", 1.586f, 20,
            supportedCurrencies = emptySet(), spendCurrencyAuto = true,
        )
        val card = dao.cards("p").first().single()
        assertTrue(card.spendCurrencyAuto)
        assertTrue(card.supportedCurrencies.isNullOrEmpty())
        repository.save(
            card.toDisplayCard(), "Auto card", "", "", "", null, "Crop", 1.586f, 20,
            supportedCurrencies = setOf("CNY"), spendCurrencyAuto = false,
        )
        val cleared = dao.cards("p").first().single()
        assertFalse(cleared.spendCurrencyAuto)
        assertEquals("CNY", cleared.supportedCurrencies)
    }

    @Test fun accountTotalExclusionsPersistPerProfile() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dao = db.walletDao()
        dao.insertProfile(Profile("p", "Personal").toEntity())
        dao.insertProfile(Profile("q", "Other").toEntity())
        val account = FinancialAccountEntity(
            id = "account",
            profileId = "p",
            name = "Everyday",
            category = "CASH",
            kind = "ASSET",
            currencyCode = "USD",
            sourceType = "MANUAL",
            archived = false,
            createdAt = 0,
            updatedAt = 0,
        )
        db.financeDao().insertAccount(account)
        db.financeDao().insertAccount(account.copy(id = "other", profileId = "q"))
        val identity = AccountIdentity(AccountSource.MANUAL, "p", null, account.id)
        assertTrue(dao.observeExcludedAccounts("p").first().isEmpty())
        dao.setAccountIncluded(identity, false)
        assertEquals(setOf(identity), dao.observeExcludedAccounts("p").first())
        assertTrue(dao.observeExcludedAccounts("q").first().isEmpty())
        db.close()
        db = Room.databaseBuilder(context, WalletDatabase::class.java, "test-wallet.db")
            .addMigrations(*WalletDatabase.MIGRATIONS)
            .build()
        assertEquals(setOf(identity), db.walletDao().observeExcludedAccounts("p").first())
        db.walletDao().setAccountIncluded(identity, true)
        assertTrue(db.walletDao().observeExcludedAccounts("p").first().isEmpty())
    }

    @Test fun cardMetadataSurvivesArtEdit() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dao = db.walletDao()
        dao.insertProfile(Profile("p", "Personal").toEntity())
        val repository = WalletRepository(Platform, dao, "p")
        repository.save(null, "Everyday", "", "", "", null, "Crop", 1.586f, 20)
        val card = dao.cards("p").first().single().toDisplayCard()
        repository.save(card, "Everyday", "", "", "", null, "Crop", 1.586f, 20,
            cardKind = CardKind.BOTH, network = "Visa", networkTiers = mapOf("Visa" to "Platinum"))
        val tagged = dao.cards("p").first().single().toDisplayCard()
        assertEquals(CardKind.BOTH, tagged.entry.cardKind)
        assertEquals("Visa", tagged.entry.network)
        assertEquals(mapOf("Visa" to "Platinum"), tagged.entry.networkTiers)
        repository.save(tagged, "Everyday", "", "", "", null, "Crop", 1.586f, 20, zoom = 1.4f)
        val edited = dao.cards("p").first().single().toDisplayCard()
        assertEquals(CardKind.BOTH, edited.entry.cardKind)
        assertEquals("Visa", edited.entry.network)
        assertEquals(mapOf("Visa" to "Platinum"), edited.entry.networkTiers)
        repository.save(edited, "Everyday", "", "", "", null, "Crop", 1.586f, 20,
            cardKind = CardKind.ACCOUNT, network = "Visa", networkTiers = mapOf("Visa" to "Platinum"))
        val account = dao.cards("p").first().single().toDisplayCard()
        assertEquals(CardKind.ACCOUNT, account.entry.cardKind)
        org.junit.Assert.assertNull(account.entry.network)
        org.junit.Assert.assertTrue(account.entry.networkTiers.isEmpty())
    }
}
