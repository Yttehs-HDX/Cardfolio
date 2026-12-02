package com.shettydev.cardfolio

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shettydev.cardfolio.finance.AccountCategory
import com.shettydev.cardfolio.finance.AccountKind
import com.shettydev.cardfolio.finance.data.RoomFinancialAccountRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AccountCardRenameTest {
    private lateinit var context: Context
    private lateinit var db: WalletDatabase
    private lateinit var databaseName: String
    private val images = mutableListOf<File>()

    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        databaseName = "account-card-${UUID.randomUUID()}.db"
        db = Room.databaseBuilder(context, WalletDatabase::class.java, databaseName)
            .addMigrations(*WalletDatabase.MIGRATIONS)
            .build()
    }

    @After fun cleanup() {
        db.close()
        context.deleteDatabase(databaseName)
        images.forEach { it.delete() }
    }

    @Test fun renamingAccountRefreshesGeneratedTemplate() = runBlocking {
        db.walletDao().insertProfile(Profile("p", "P").toEntity())
        val account = RoomFinancialAccountRepository(db, db.financeDao())
            .createAccount("p", "Old", AccountCategory.BANK, AccountKind.ASSET, "USD")
        val creator = AccountCardCreator(Platform, db)
        val entryId = creator.create("p", account.id, "Old")
        val face = db.walletDao().faceForEntry(entryId)!!
        val oldFile = File(face.imagePath).also(images::add)
        val before = oldFile.readBytes()

        assertEquals(1, creator.refreshName("p", account.id, "Old", "New"))
        val updatedFace = db.walletDao().faceForEntry(entryId)!!
        val newFile = File(updatedFace.imagePath).also(images::add)
        assertFalse(face.imagePath == updatedFace.imagePath)
        assertFalse(oldFile.exists())
        assertFalse(before.contentEquals(newFile.readBytes()))
        assertEquals("New", db.walletDao().entryById(entryId)!!.name)
    }

    @Test fun customImageIsNotOverwritten() = runBlocking {
        db.walletDao().insertProfile(Profile("p", "P").toEntity())
        val account = RoomFinancialAccountRepository(db, db.financeDao())
            .createAccount("p", "Old", AccountCategory.BANK, AccountKind.ASSET, "USD")
        val creator = AccountCardCreator(Platform, db)
        val entryId = creator.create("p", account.id, "Old")
        val face = db.walletDao().faceForEntry(entryId)!!
        val file = File(face.imagePath).also(images::add)
        val custom = "not the generated template".toByteArray()
        file.writeBytes(custom)

        assertEquals(0, creator.refreshName("p", account.id, "Old", "New"))
        assertArrayEquals(custom, file.readBytes())
        assertEquals("Old", db.walletDao().entryById(entryId)!!.name)
    }
}
