package com.cardfolio.app

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class StackRoomIntegrationTest {
    @get:Rule val compose = createComposeRule()
    @Test fun dragOrderSurvivesDatabaseReopen() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "stack-integration.db"
        context.deleteDatabase(dbName)
        var db = Room.databaseBuilder(context, WalletDatabase::class.java, dbName)
            .addMigrations(WalletDatabase.MIGRATION_1_2, WalletDatabase.MIGRATION_2_3, WalletDatabase.MIGRATION_3_4, WalletDatabase.MIGRATION_4_5, WalletDatabase.MIGRATION_5_6, WalletDatabase.MIGRATION_6_7, WalletDatabase.MIGRATION_7_8, WalletDatabase.MIGRATION_8_9, WalletDatabase.MIGRATION_9_10)
            .build()
        try {
            runBlocking {
                val dao = db.walletDao()
                dao.insertProfile(Profile("p", "test").toEntity())
                repeat(3) { n ->
                    val id = "db-$n"
                    dao.save(CardFace(id, "/missing").toEntity(), WalletEntry(id, id, id, "", "").toEntity(), true, "p")
                }
            }
            var visible by mutableStateOf(true)
            compose.setContent {
                if (visible) {
                    val rows by db.walletDao().cards("p").collectAsState(initial = emptyList())
                    val cards = rows.map { row ->
                        DisplayCard(WalletEntry(row.entry.id, row.entry.faceId, row.entry.name, row.entry.description, row.entry.category),
                            CardFace(row.face.id, row.face.imagePath))
                    }
                    val scope = rememberCoroutineScope()
                    WalletStack(cards, false, { ids, done -> scope.launch { db.walletDao().reorder("p", ids); done(true) } }, Modifier.testTag("stack")) { card ->
                        Box(Modifier.fillMaxWidth().height(160.dp).testTag(card.entry.id)) { Text(card.entry.name) }
                    }
                }
            }
            compose.waitUntil(5000) { runBlocking { db.walletDao().cards("p").first().size == 3 } }
            compose.onNodeWithTag("stack").performTouchInput {
                down(Offset(center.x, top + 20f)); advanceEventTime(700); moveTo(Offset(center.x, bottom - 1f)); up()
            }
            compose.waitForIdle()
            compose.waitUntil(5000) { runBlocking { db.walletDao().orderedIds("p") == listOf("db-1", "db-2", "db-0") } }
            compose.runOnIdle { visible = false }
            compose.waitForIdle()
            db.close()
            db = Room.databaseBuilder(context, WalletDatabase::class.java, dbName)
                .addMigrations(WalletDatabase.MIGRATION_1_2, WalletDatabase.MIGRATION_2_3, WalletDatabase.MIGRATION_3_4, WalletDatabase.MIGRATION_4_5, WalletDatabase.MIGRATION_5_6, WalletDatabase.MIGRATION_6_7, WalletDatabase.MIGRATION_7_8, WalletDatabase.MIGRATION_8_9, WalletDatabase.MIGRATION_9_10)
                .build()
            assertEquals(listOf("db-1", "db-2", "db-0"), runBlocking { db.walletDao().orderedIds("p") })
        } finally { db.close(); context.deleteDatabase(dbName) }
    }
}
