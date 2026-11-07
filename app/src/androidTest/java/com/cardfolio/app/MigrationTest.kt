package com.cardfolio.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @Test fun preservesVersionOneCardsAndOrder() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-test.db"
        context.deleteDatabase(name)
        val old = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name).apply { parentFile?.mkdirs() }, null)
        old.execSQL("CREATE TABLE faces (id TEXT NOT NULL PRIMARY KEY, imagePath TEXT NOT NULL, fit TEXT NOT NULL, ratio REAL NOT NULL, corner INTEGER NOT NULL)")
        old.execSQL("CREATE TABLE entries (id TEXT NOT NULL PRIMARY KEY, faceId TEXT NOT NULL, name TEXT NOT NULL, description TEXT NOT NULL, category TEXT NOT NULL, FOREIGN KEY(faceId) REFERENCES faces(id) ON UPDATE NO ACTION ON DELETE RESTRICT)")
        old.execSQL("CREATE INDEX index_entries_faceId ON entries(faceId)")
        old.execSQL("CREATE TABLE profiles (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, layout TEXT NOT NULL)")
        old.execSQL("CREATE TABLE profile_entries (profileId TEXT NOT NULL, entryId TEXT NOT NULL, position INTEGER NOT NULL, visible INTEGER NOT NULL, PRIMARY KEY(profileId, entryId), FOREIGN KEY(profileId) REFERENCES profiles(id) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(entryId) REFERENCES entries(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
        old.execSQL("CREATE INDEX index_profile_entries_entryId ON profile_entries(entryId)")
        old.execSQL("INSERT INTO faces VALUES ('f','/private/card','Crop',1.586,20)")
        old.execSQL("INSERT INTO entries VALUES ('e','f','Card','','')")
        old.execSQL("INSERT INTO profiles VALUES ('default','Wallet','Stack')")
        old.execSQL("INSERT INTO profile_entries VALUES ('default','e',0,1)")
        old.version = 1
        old.close()
        val db = Room.databaseBuilder(context, WalletDatabase::class.java, name).addMigrations(WalletDatabase.MIGRATION_1_2).build()
        try {
            val card = db.walletDao().cards("default").first().single()
            assertEquals("Card", card.entry.name)
            assertEquals(1f, card.face.zoom, 0f)
            assertEquals(0f, card.face.offsetX, 0f)
        } finally { db.close(); context.deleteDatabase(name) }
    }
}
