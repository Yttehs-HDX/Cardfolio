package com.shettydev.cardfolio.backup

import android.content.Context
import android.content.SharedPreferences
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import androidx.annotation.RequiresApi
import android.system.Os
import android.system.OsConstants
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.room.Room
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.shettydev.cardfolio.AppLocale
import com.shettydev.cardfolio.AppStorage
import com.shettydev.cardfolio.CARD_CATEGORIES
import com.shettydev.cardfolio.R
import com.shettydev.cardfolio.CURRENT_PROFILE
import com.shettydev.cardfolio.wealthfolio.RemoteSessionStore
import com.shettydev.cardfolio.CardKind
import com.shettydev.cardfolio.DataSafetyCoordinator
import com.shettydev.cardfolio.FaceThumbnails
import com.shettydev.cardfolio.HIDE_BALANCES
import com.shettydev.cardfolio.PRIMARY_CURRENCY
import com.shettydev.cardfolio.WalletDatabase
import com.shettydev.cardfolio.WalletLayout
import com.shettydev.cardfolio.WALLET_SCHEMA_VERSION
import com.shettydev.cardfolio.decodeNetworkTiers
import com.shettydev.cardfolio.decodeCurrencyCodes
import com.shettydev.cardfolio.networkTokens
import com.shettydev.cardfolio.normalizeCardCategory
import com.shettydev.cardfolio.finance.AccountCategory
import com.shettydev.cardfolio.finance.AccountKind
import com.shettydev.cardfolio.finance.ProfileSource
import com.shettydev.cardfolio.finance.TransactionKind
import com.shettydev.cardfolio.finance.currency
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.DataInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.Reader
import java.nio.charset.StandardCharsets
import java.nio.charset.CodingErrorAction
import java.util.UUID
import java.util.zip.ZipFile
import java.util.zip.CRC32

/** Builds restored data in a new database for tests and replaces the current workspace for restore. */
internal object PortableRestorePrototype {
    private const val PREFIX = "cardfolio-backup/"
    private const val MAX_ARCHIVE = 600L * 1024 * 1024
    private const val MAX_ROWS = 10000
    private const val MAX_TOTAL_ROWS = 50000
    private const val MAX_STRING = 1024 * 1024
    private const val MAX_TEXT_TOTAL = 8 * 1024 * 1024
    private val IMAGE_ID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private val FINGERPRINT_TABLES = listOf(
        "profiles", "faces", "entries", "profile_entries",
        "financial_accounts", "account_bindings", "balance_snapshots", "transactions"
    )
    private val V10_FACE_OVERLAY_DEFAULTS: Map<String, Any?> = mapOf(
        "showAccountName" to true, "showAmount" to true,
        "accountNameX" to 0.0, "accountNameY" to 1.0,
        "amountX" to 1.0, "amountY" to 1.0
    )

    internal data class Result(val databaseName: String, val preferences: PortablePreferences, val counts: Map<String, Int>)
    internal data class Preview(val createdAt: Long, val counts: Map<String, Int>)
    internal data class WorkspaceRestoreResult(val preferences: PortablePreferences, val counts: Map<String, Int>, val warning: String?)
    private enum class Type { TEXT, LONG, REAL, BOOLEAN, IMAGE, URL }
    private data class Field(val name: String, val type: Type, val nullable: Boolean = false, val column: String = name)
    private data class Table(val section: String, val name: String, val sqlName: String, val key: List<String>, val fields: List<Field>)
    private fun s(name: String, nullable: Boolean = false) = Field(name, Type.TEXT, nullable)
    private fun n(name: String, nullable: Boolean = false) = Field(name, Type.LONG, nullable)
    private fun f(name: String) = Field(name, Type.REAL)
    private fun b(name: String) = Field(name, Type.BOOLEAN)
    private val tables = listOf(
        Table("profiles", "profiles", "profiles", listOf("id"), listOf(s("id"), s("name"), s("layout"), s("sourceType"))),
        Table("cards", "faces", "faces", listOf("id"), listOf(s("id"), Field("image", Type.IMAGE, column = "imagePath"), s("fit"), f("ratio"), n("corner"), f("zoom"), f("offsetX"), f("offsetY"), b("showAccountName"), b("showAmount"), f("accountNameX"), f("accountNameY"), f("amountX"), f("amountY"), f("overlayTextScale"), n("overlayTextColor", true), f("accountNameScale"))),
        Table("cards", "entries", "entries", listOf("id"), listOf(s("id"), s("faceId"), s("name"), s("description"), s("category"), s("provider"), s("cardKind"), s("network", true), s("tier", true), s("tiers", true))),
        Table("profiles", "memberships", "profile_entries", listOf("profileId", "entryId"), listOf(s("profileId"), s("entryId"), n("position"), b("visible"), b("showBalance"), b("includeInTotal"), s("displayCurrency", true), s("supportedCurrencies", true), b("spendCurrencyAuto"))),
        Table("accounts", "accounts", "financial_accounts", listOf("id"), listOf(s("id"), s("profileId"), s("name"), s("category"), s("kind"), s("currencyCode"), s("sourceType"), b("archived"), n("createdAt"), n("updatedAt"), s("note"))),
        Table("bindings", "bindings", "account_bindings", listOf("profileId", "entryId", "accountId"), listOf(s("profileId"), s("entryId"), s("accountId"), n("createdAt"))),
        Table("ledger", "snapshots", "balance_snapshots", listOf("id"), listOf(s("id"), s("accountId"), n("occurredAt"), n("recordedAt"), n("signedAmountMinor"), s("currencyCode"), s("description"), s("note"), n("createdAt"), n("updatedAt"), n("deletedAt", true))),
        Table("ledger", "transactions", "transactions", listOf("id"), listOf(s("id"), s("accountId"), n("occurredAt"), n("recordedAt"), n("signedAmountMinor"), s("currencyCode"), s("kind"), s("category"), s("description"), s("externalId", true), s("transferGroupId", true), n("createdAt"), n("updatedAt"), n("deletedAt", true))),
        Table("remote", "connections", "remote_connections", listOf("id"), listOf(s("id"), s("profileId"), Field("url", Type.URL), s("remoteProfileId"), b("skipTls"), n("syncedAt", true), b("truncated"), s("lastFailure", true), n("originalCount", true), s("authMode"), s("displayName", true))),
        Table("remote", "accounts", "remote_accounts", listOf("connectionId", "accountId"), listOf(s("connectionId"), s("accountId"), s("name"), s("currency"), s("type"), s("value", true), s("valueType", true), s("updatedAt", true), n("cachedAt", true), b("stale"))),
        Table("remote", "selection", "remote_selection", listOf("profileId"), listOf(s("profileId"), s("connectionId"), n("generation"))),
        Table("remote", "bindings", "remote_bindings", listOf("profileId", "entryId", "connectionId", "accountId"), listOf(s("profileId"), s("entryId"), s("connectionId"), s("accountId")))
    )

    private data class Snapshot(val rows: Map<String, List<Map<String, Any?>>>, val preferences: PortablePreferences)
    private data class Budget(var text: Int = 0, var rows: Int = 0)

    /** The input must be a private immutable copy. This does not create a database or card-face file. */
    suspend fun preview(context: Context, archive: File): Preview = withContext(Dispatchers.IO) {
        val manifest = PortableContainer.validate(archive)
        require(manifest.schemaVersion in 10..WALLET_SCHEMA_VERSION) { "Unsupported data schema" }
        ZipFile(archive).use { zip ->
            val snapshot = parse(zip, manifest.schemaVersion)
            validateGraph(snapshot, manifest)
            snapshot.rows.getValue("faces").map { it.string("image") }.filter { it.isNotEmpty() }.distinct().forEach { id ->
                val temporary = File.createTempFile("portable-preview-", ".image", context.cacheDir)
                try {
                    val info = manifest.files.getValue("${PREFIX}images/$id")
                    zip.getInputStream(requireNotNull(zip.getEntry("${PREFIX}images/$id"))).use { input ->
                        temporary.outputStream().use { output ->
                            val buffer = ByteArray(32768)
                            var size = 0L
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                if (count == 0) continue
                                size += count
                                require(size <= info.size) { "Image size changed" }
                                output.write(buffer, 0, count)
                            }
                            require(size == info.size) { "Image size changed" }
                        }
                    }
                    validateImage(temporary)
                } finally { temporary.delete() }
            }
        }
        Preview(manifest.createdAt, manifest.counts)
    }

    /**
     * Replaces every row in [database] with the archive. A durable journal is written
     * before images are installed or rows change, so a process death at any point is
     * completed by [recoverPendingRestore] on the next start: unreferenced staged
     * images are deleted, credentials for replaced connections are removed, and the
     * appropriate preferences are restored. Preferences are written before the row
     * transaction; a failed write aborts with the previous rows untouched, and a
     * failed transaction rolls the previous preferences back. Until the journal is
     * cleared, the previous rows stay intact if the transaction does not commit.
     *
     * The archive must be a private immutable copy.
     */
    suspend fun restoreIntoCurrentWorkspace(
        context: Context,
        database: WalletDatabase,
        archive: File,
        settings: DataStore<Preferences>
    ): WorkspaceRestoreResult = DataSafetyCoordinator.locked {
        withContext(Dispatchers.IO) {
            val manifest = PortableContainer.validate(archive)
            require(manifest.schemaVersion in 10..WALLET_SCHEMA_VERSION) { "Unsupported data schema" }
            ZipFile(archive).use { zip ->
                val snapshot = parse(zip, manifest.schemaVersion)
                validateGraph(snapshot, manifest)
                val oldImages = database.walletDao().imagePaths().filter { it.isNotBlank() }
                val oldConnections = database.remoteDao().allConnectionIds()
                val previousPreferences = settings.data.first().let { values ->
                    PortablePreferences(
                        values[CURRENT_PROFILE] ?: "default",
                        values[HIDE_BALANCES] ?: false,
                        values[PRIMARY_CURRENCY],
                    )
                }
                val secrets = context.getSharedPreferences("wealthfolio_secrets", Context.MODE_PRIVATE)
                val connectionIds = remapConnectionIds(snapshot.rows.getValue("remote_connections"), secrets)
                val staged = stageImages(context, zip, snapshot, manifest)
                val targets = try {
                    createImageTargets(context, staged.files.keys)
                } catch (failure: Throwable) {
                    staged.directory.deleteRecursively()
                    throw failure
                }
                val pending = PendingRestore(
                    newImages = targets.values.map { it.absolutePath },
                    oldImages = oldImages,
                    oldConnections = oldConnections,
                    preferences = snapshot.preferences,
                    previousPreferences = previousPreferences,
                    fingerprints = snapshotFingerprints(snapshot, targets)
                )
                try {
                    RestoreJournal.write(context, pending)
                } catch (failure: Throwable) {
                    staged.directory.deleteRecursively()
                    targets.values.forEach { it.delete() }
                    throw failure
                }
                val images = try {
                    installImages(staged, targets)
                } catch (failure: Throwable) {
                    targets.values.forEach { it.delete() }
                    RestoreJournal.clear(context)
                    throw failure
                }
                if (!applyPreferences(settings, snapshot.preferences)) {
                    images.values.forEach { it.delete() }
                    RestoreJournal.clear(context)
                    throw IllegalStateException(AppLocale.text(context, R.string.backup_restore_preference_failed))
                }
                try {
                    database.withTransaction {
                        val sql = database.openHelper.writableDatabase
                        tables.asReversed().forEach { sql.execSQL("DELETE FROM `${it.sqlName}`") }
                        insertRows(sql, snapshot.rows, connectionIds, images)
                    }
                } catch (failure: Throwable) {
                    images.values.forEach { it.delete() }
                    if (applyPreferences(settings, previousPreferences)) RestoreJournal.clear(context)
                    throw failure
                }
                RemoteSessionStore.shared.invalidateAll()
                val settled = settleCommittedRestore(context, database, settings, pending)
                if (settled) RestoreJournal.clear(context)
                val warning = if (settled) null else AppLocale.text(context, R.string.backup_restore_warning_cleanup)
                WorkspaceRestoreResult(snapshot.preferences, manifest.counts, warning)
            }
        }
    }

    /**
     * Completes a restore interrupted by process death. Cleanup is driven by the
     * current database, so it is safe whether or not the row transaction committed.
     * Preferences are applied only when the current rows match the journaled archive.
     *
     * @return true when nothing remains to retry.
     */
    suspend fun recoverPendingRestore(
        context: Context,
        database: WalletDatabase,
        settings: DataStore<Preferences>
    ): Boolean = DataSafetyCoordinator.locked {
        withContext(Dispatchers.IO) {
            val pending = RestoreJournal.read(context) ?: return@withContext true
            val committed = databaseFingerprints(database) == pending.fingerprints
            var clean = cleanupImages(context, database, pending.oldImages + pending.newImages)
            if (!cleanupCredentials(context, database, pending.oldConnections)) clean = false
            val preferences = if (committed) pending.preferences else pending.previousPreferences
            if (!applyPreferences(settings, preferences)) clean = false
            if (clean) RestoreJournal.clear(context) else false
        }
    }

    private suspend fun settleCommittedRestore(
        context: Context,
        database: WalletDatabase,
        settings: DataStore<Preferences>,
        pending: PendingRestore
    ): Boolean {
        var clean = cleanupImages(context, database, pending.oldImages + pending.newImages)
        if (!cleanupCredentials(context, database, pending.oldConnections)) clean = false
        if (!applyPreferences(settings, pending.preferences)) clean = false
        return clean
    }

    private suspend fun applyPreferences(settings: DataStore<Preferences>, preferences: PortablePreferences): Boolean = try {
        settings.edit { values ->
            values[CURRENT_PROFILE] = preferences.currentProfile
            values[HIDE_BALANCES] = preferences.hideBalances
            preferences.primaryCurrency?.let { values[PRIMARY_CURRENCY] = it }
                ?: values.remove(PRIMARY_CURRENCY)
        }
        true
    } catch (failure: CancellationException) {
        throw failure
    } catch (_: Exception) {
        false
    }

    /** Deletes journaled card-face files the current database does not reference. */
    private suspend fun cleanupImages(context: Context, database: WalletDatabase, paths: List<String>): Boolean {
        val directory = File(context.filesDir, "card-faces").canonicalFile
        val referenced = database.walletDao().imagePaths()
            .filter { it.isNotBlank() }
            .mapNotNull { canonicalPath(it) }
            .toSet()
        var clean = true
        paths.distinct().forEach { path ->
            runCatching {
                val file = File(path).canonicalFile
                if (file.parentFile == directory && file.canonicalPath !in referenced && file.exists()) {
                    FaceThumbnails.delete(context, file.absolutePath)
                    if (!file.delete()) clean = false
                }
            }.onFailure { clean = false }
        }
        return clean
    }

    /** Removes credentials for connections the current database no longer contains. */
    private suspend fun cleanupCredentials(context: Context, database: WalletDatabase, ids: List<String>): Boolean {
        val live = database.remoteDao().allConnectionIds().toSet()
        val credentials = AppStorage.secrets(context)
        var clean = true
        ids.distinct().filter { it !in live }.forEach { id ->
            runCatching { credentials.delete(id) }.onFailure { clean = false }
        }
        return clean
    }

    private fun canonicalPath(path: String): String? = runCatching { File(path).canonicalPath }.getOrNull()

    private fun snapshotFingerprints(snapshot: Snapshot, images: Map<String, File>): Map<String, String> =
        FINGERPRINT_TABLES.associate { sqlName ->
            val table = tables.first { it.sqlName == sqlName }
            val rows = snapshot.rows.getValue(sqlName).map { row ->
                table.fields.joinToString("\u0001") { field ->
                    val value = row[field.name]
                    when {
                        field.type == Type.IMAGE -> (value as String).let { id -> if (id.isEmpty()) "" else images.getValue(id).absolutePath }
                        value == null -> "\u0000"
                        field.type == Type.BOOLEAN -> if (value as Boolean) "1" else "0"
                        else -> value.toString()
                    }
                }
            }
            sqlName to sha256(rows.sorted().joinToString("\n"))
        }

    internal suspend fun databaseFingerprints(database: WalletDatabase): Map<String, String> = withContext(Dispatchers.IO) {
        val sql = database.openHelper.readableDatabase
        FINGERPRINT_TABLES.associate { sqlName ->
            val table = tables.first { it.sqlName == sqlName }
            val rows = mutableListOf<String>()
            sql.query("SELECT ${table.fields.joinToString(",") { "`${it.column}`" }} FROM `$sqlName`").use { cursor ->
                while (cursor.moveToNext()) {
                    rows.add(table.fields.indices.joinToString("\u0001") { index ->
                        when (cursor.getType(index)) {
                            android.database.Cursor.FIELD_TYPE_NULL -> "\u0000"
                            android.database.Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(index).toString()
                            android.database.Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(index).toString()
                            else -> cursor.getString(index) ?: "\u0000"
                        }
                    })
                }
            }
            sqlName to sha256(rows.sorted().joinToString("\n"))
        }
    }

    private fun sha256(value: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(value.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }

    private fun remapConnectionIds(rows: List<Map<String, Any?>>, secrets: SharedPreferences): Map<String, String> {
        val ids = linkedMapOf<String, String>()
        rows.forEach { row ->
            val old = row.string("id")
            var newId: String
            do { newId = UUID.randomUUID().toString() } while (newId == old || secrets.contains(newId) || newId in ids.values)
            ids[old] = newId
        }
        return ids
    }

    private fun insertRows(
        sql: SupportSQLiteDatabase,
        rows: Map<String, List<Map<String, Any?>>>,
        connectionIds: Map<String, String>,
        images: Map<String, File>
    ) {
        tables.forEach { table ->
            val fields = table.fields
            val columns = fields.joinToString(",") { "`${it.column}`" }
            val placeholders = fields.joinToString(",") { "?" }
            rows.getValue(table.sqlName).forEach { row ->
                val values = fields.map { field ->
                    val value = row[field.name]
                    when {
                        table.sqlName == "remote_connections" && field.name == "id" -> connectionIds.getValue(value as String)
                        table.sqlName in setOf("remote_accounts", "remote_bindings", "remote_selection") && field.name == "connectionId" -> connectionIds.getValue(value as String)
                        field.type == Type.IMAGE -> (value as String).let { id -> if (id.isEmpty()) "" else images.getValue(id).absolutePath }
                        field.type == Type.BOOLEAN -> if (value as Boolean) 1L else 0L
                        else -> value
                    }
                }.toTypedArray()
                sql.execSQL("INSERT INTO `${table.sqlName}` ($columns) VALUES ($placeholders)", values)
            }
        }
        sql.query("PRAGMA foreign_key_check").use { check(!it.moveToFirst()) }
    }

    /** Creates a new test database and image files. It never opens or replaces wallet.db. */
    suspend fun restoreToNewTestSpace(context: Context, archive: File): Result = withContext(Dispatchers.IO) {
        require(context.packageName in setOf("com.shettydev.cardfolio.sandbox", "com.shettydev.cardfolio.safetycheck")) { "Sandbox required" }
        val privateArchive = File.createTempFile("portable-restore-", ".zip", context.cacheDir)
        try {
            archive.inputStream().use { input ->
                FileOutputStream(privateArchive).use { output ->
                    val buffer = ByteArray(32768)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        total += count
                        require(total <= MAX_ARCHIVE) { "Archive is too large" }
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
            val manifest = PortableContainer.validate(privateArchive)
            require(manifest.schemaVersion in 10..WALLET_SCHEMA_VERSION) { "Unsupported data schema" }
            ZipFile(privateArchive).use { zip ->
                val snapshot = parse(zip, manifest.schemaVersion)
                validateGraph(snapshot, manifest)
                val secrets = context.getSharedPreferences("wealthfolio_secrets", Context.MODE_PRIVATE)
                val connectionIds = remapConnectionIds(snapshot.rows.getValue("remote_connections"), secrets)
                val images = writeImages(context, zip, snapshot, manifest)
                val name = "portable-restore-${UUID.randomUUID()}.db"
                val databaseFile = context.getDatabasePath(name)
                check(databaseFile.parentFile?.let { it.isDirectory || it.mkdirs() } == true)
                check(listOf("-wal", "-shm", "-journal").none { File(databaseFile.path + it).exists() })
                check(databaseFile.createNewFile()) { "Destination already exists" }
                val db = Room.databaseBuilder(context, WalletDatabase::class.java, name).build()
                try {
                    db.withTransaction {
                        val sql = db.openHelper.writableDatabase
                        tables.forEach { table ->
                            sql.query("SELECT COUNT(*) FROM `${table.sqlName}`").use { cursor ->
                                check(cursor.moveToFirst() && cursor.getLong(0) == 0L) { "Destination is not empty" }
                            }
                        }
                        insertRows(sql, snapshot.rows, connectionIds, images)
                    }
                } finally { db.close() }
                Result(name, snapshot.preferences, manifest.counts)
            }
        } finally { privateArchive.delete() }
    }

    private fun parse(zip: ZipFile, schemaVersion: Int): Snapshot {
        val budget = Budget()
        val rows = linkedMapOf<String, List<Map<String, Any?>>>()
        val parseTables = tables.map { table ->
            when {
                schemaVersion == 10 && table.sqlName == "faces" -> table.copy(fields = table.fields.take(8))
                schemaVersion <= 13 && table.sqlName == "faces" -> table.copy(fields = table.fields.dropLast(3))
                schemaVersion <= 15 && table.sqlName == "faces" -> table.copy(fields = table.fields.dropLast(1))
                schemaVersion <= 11 && table.sqlName == "profile_entries" -> table.copy(fields = table.fields.take(5))
                schemaVersion <= 19 && table.sqlName == "profile_entries" ->
                    table.copy(fields = table.fields.filterNot { it.name in setOf("supportedCurrencies", "includeInTotal", "spendCurrencyAuto") })
                schemaVersion == 20 && table.sqlName == "profile_entries" ->
                    table.copy(fields = table.fields.filterNot { it.name in setOf("includeInTotal", "spendCurrencyAuto") })
                schemaVersion == 21 && table.sqlName == "profile_entries" ->
                    table.copy(fields = table.fields.filterNot { it.name == "spendCurrencyAuto" })
                schemaVersion <= 12 && table.sqlName == "entries" -> table.copy(fields = table.fields.take(5))
                schemaVersion <= 16 && table.sqlName == "entries" ->
                    table.copy(fields = table.fields.filterNot { it.name in setOf("provider", "tier", "tiers") })
                schemaVersion == 17 && table.sqlName == "entries" ->
                    table.copy(fields = table.fields.filterNot { it.name in setOf("provider", "tiers") })
                schemaVersion == 18 && table.sqlName == "entries" ->
                    table.copy(fields = table.fields.filterNot { it.name == "provider" })
                else -> table
            }
        }
        parseTables.groupBy { it.section }.forEach { (section, expectedTables) ->
            val entry = requireNotNull(zip.getEntry("${PREFIX}data/$section.json"))
            BoundedJsonReader(strictUtf8(zip.getInputStream(entry))).use { input ->
                JsonReader(input).use { reader ->
                    reader.strictness = Strictness.STRICT
                    val seen = mutableSetOf<String>()
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val key = reader.nextName()
                        require(seen.add(key)) { "Duplicate section" }
                        val table = expectedTables.singleOrNull { it.name == key } ?: error("Unknown section")
                        val list = mutableListOf<Map<String, Any?>>()
                        reader.beginArray()
                        while (reader.hasNext()) {
                            require(list.size < MAX_ROWS && ++budget.rows <= MAX_TOTAL_ROWS) { "Too many records" }
                            list.add(readRow(reader, table, budget))
                        }
                        reader.endArray()
                        rows[table.sqlName] = list
                    }
                    reader.endObject()
                    require(reader.peek() == JsonToken.END_DOCUMENT && seen == expectedTables.map { it.name }.toSet())
                }
            }
        }
        if (schemaVersion == 10) {
            rows["faces"] = rows.getValue("faces").map { it + V10_FACE_OVERLAY_DEFAULTS }
        }
        if (schemaVersion <= 11) {
            rows["profile_entries"] = rows.getValue("profile_entries").map { it + ("displayCurrency" to null) }
        }
        if (schemaVersion <= 19) {
            rows["profile_entries"] = rows.getValue("profile_entries").map { it + ("supportedCurrencies" to null) }
        }
        if (schemaVersion <= 20) {
            rows["profile_entries"] = rows.getValue("profile_entries").map { it + ("includeInTotal" to true) }
        }
        if (schemaVersion <= 21) {
            rows["profile_entries"] = rows.getValue("profile_entries").map { it + ("spendCurrencyAuto" to true) }
        }
        // Auto is the default whenever no explicit spend currencies were stored.
        rows["profile_entries"] = rows.getValue("profile_entries").map { row ->
            if ((row["supportedCurrencies"] as? String).isNullOrBlank()) row + ("spendCurrencyAuto" to true) else row
        }
        if (schemaVersion <= 12) {
            rows["entries"] = rows.getValue("entries").map { row ->
                row + ("cardKind" to if (row["category"] == "Account") "ACCOUNT" else "PAYMENT") + ("network" to null)
            }
        }
        if (schemaVersion <= 13) {
            rows["faces"] = rows.getValue("faces").map { row ->
                row + ("overlayTextScale" to 1.0) + ("overlayTextColor" to null) + ("accountNameScale" to 1.0)
            }
        }
        if (schemaVersion in 14..15) {
            rows["faces"] = rows.getValue("faces").map { row ->
                row + ("accountNameScale" to ((row["overlayTextScale"] as? Double) ?: 1.0))
            }
        }
        if (schemaVersion <= 16) {
            rows["entries"] = rows.getValue("entries").map { row -> row + ("tier" to null) + ("tiers" to null) }
        }
        if (schemaVersion == 17) {
            rows["entries"] = rows.getValue("entries").map { row -> row + ("tiers" to null) }
        }
        rows["entries"] = rows.getValue("entries").map { row ->
            row + ("provider" to ((row["provider"] as? String).orEmpty())) +
                ("category" to normalizeCardCategory(row["category"] as? String))
        }
        val preferencesEntry = requireNotNull(zip.getEntry("${PREFIX}data/preferences.json"))
        val preferences = BoundedJsonReader(strictUtf8(zip.getInputStream(preferencesEntry))).use { input ->
            JsonReader(input).use { reader ->
                reader.strictness = Strictness.STRICT
                var current: String? = null
                var hidden: Boolean? = null
                var primary: String? = null
                val seen = mutableSetOf<String>()
                reader.beginObject()
                while (reader.hasNext()) {
                    val name = reader.nextName()
                    require(seen.add(name))
                    when (name) {
                        "currentProfile" -> current = text(reader, budget)
                        "hideBalances" -> { require(reader.peek() == JsonToken.BOOLEAN); hidden = reader.nextBoolean() }
                        "primaryCurrency" -> {
                            primary = if (reader.peek() == JsonToken.NULL) { reader.nextNull(); null }
                            else text(reader, budget).also { currency(it) }
                        }
                        else -> error("Unknown preference")
                    }
                }
                reader.endObject()
                require(reader.peek() == JsonToken.END_DOCUMENT)
                PortablePreferences(requireNotNull(current), requireNotNull(hidden), primary)
            }
        }
        return Snapshot(rows, preferences)
    }

    private fun readRow(reader: JsonReader, table: Table, budget: Budget): Map<String, Any?> {
        val values = linkedMapOf<String, Any?>()
        reader.beginObject()
        while (reader.hasNext()) {
            val name = reader.nextName()
            require(name !in values) { "Duplicate field" }
            val field = table.fields.singleOrNull { it.name == name } ?: error("Unknown field")
            values[name] = if (reader.peek() == JsonToken.NULL) {
                require(field.nullable); reader.nextNull(); null
            } else when (field.type) {
                Type.TEXT, Type.IMAGE, Type.URL -> text(reader, budget)
                Type.LONG -> {
                    require(reader.peek() == JsonToken.NUMBER)
                    reader.nextString().also { require(it.matches(Regex("-?(0|[1-9][0-9]*)"))) }.toLong()
                }
                Type.REAL -> { require(reader.peek() == JsonToken.NUMBER); reader.nextDouble().also { require(it.isFinite()) } }
                Type.BOOLEAN -> { require(reader.peek() == JsonToken.BOOLEAN); reader.nextBoolean() }
            }
        }
        reader.endObject()
        require(values.keys == table.fields.map { it.name }.toSet()) { "Missing field" }
        return values
    }

    private class BoundedJsonReader(private val source: Reader) : Reader() {
        private var inString = false
        private var escaped = false
        private var length = 0
        private var tokenLength = 0

        override fun read(buffer: CharArray, offset: Int, count: Int): Int {
            val result = source.read(buffer, offset, count)
            if (result <= 0) return result
            for (index in offset until offset + result) {
                val character = buffer[index]
                if (!inString) {
                    when {
                        character == '"' -> { inString = true; escaped = false; length = 0; tokenLength = 0 }
                        character.isWhitespace() || character in "{}[],:" -> tokenLength = 0
                        else -> require(++tokenLength <= 128) { "JSON token is too large" }
                    }
                } else if (!escaped && character == '"') {
                    inString = false
                } else {
                    require(++length <= MAX_STRING * 6) { "JSON string is too large" }
                    escaped = if (escaped) false else character == '\\'
                }
            }
            return result
        }

        override fun close() = source.close()
    }

    private fun strictUtf8(input: InputStream): Reader = InputStreamReader(input,
        StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT))

    private fun text(reader: JsonReader, budget: Budget): String {
        require(reader.peek() == JsonToken.STRING)
        val value = requireValidUnicode(reader.nextString())
        val bytes = value.toByteArray(StandardCharsets.UTF_8).size
        require(bytes <= MAX_STRING)
        budget.text += bytes
        require(budget.text <= MAX_TEXT_TOTAL)
        return value
    }

    private fun validateGraph(snapshot: Snapshot, manifest: PortableContainer.Manifest) {
        val rows = snapshot.rows
        val expectedCounts = tables.associate { it.sqlName to rows.getValue(it.sqlName).size }.toMutableMap()
        val imageIds = rows.getValue("faces").map { it.string("image") }.filter { it.isNotEmpty() }.toSet()
        expectedCounts["images"] = imageIds.size
        require(manifest.counts == expectedCounts) { "Record counts differ from manifest" }
        val archiveImages = manifest.files.keys.filter { it.startsWith("${PREFIX}images/") }.map { it.removePrefix("${PREFIX}images/") }.toSet()
        require(imageIds == archiveImages && imageIds.all(IMAGE_ID::matches)) { "Image references differ from archive" }
        tables.forEach { table ->
            val keys = mutableSetOf<List<String>>()
            rows.getValue(table.sqlName).forEach { row ->
                val key = table.key.map { field ->
                    row.string(field).also { require(it.isNotBlank() && it.length <= 128 && it.none(Char::isISOControl)) }
                }
                require(keys.add(key)) { "Duplicate record ID" }
            }
        }
        val profiles = rows.getValue("profiles").associateBy { it.string("id") }
        val faces = rows.getValue("faces").associateBy { it.string("id") }
        val cards = rows.getValue("entries").associateBy { it.string("id") }
        val memberships = rows.getValue("profile_entries").associateBy { it.string("profileId") to it.string("entryId") }
        val accounts = rows.getValue("financial_accounts").associateBy { it.string("id") }
        val connections = rows.getValue("remote_connections").associateBy { it.string("id") }
        val remoteAccounts = rows.getValue("remote_accounts").associateBy { it.string("connectionId") to it.string("accountId") }
        require(snapshot.preferences.currentProfile in profiles) { "Selected profile is missing" }
        profiles.values.forEach { row ->
            require(row.string("sourceType") in ProfileSource.entries.map { it.name })
            require(WalletLayout.entries.any { it.value == row.string("layout") }) { "Invalid profile layout" }
            require(row.string("name").isNotBlank())
        }
        faces.values.forEach { row ->
            require(row.string("fit") in setOf("Crop", "Fit"))
            require(row.real("ratio") in 0.1..10.0 && row.real("zoom") in 0.1..20.0)
            require(row.real("offsetX") in -20.0..20.0 && row.real("offsetY") in -20.0..20.0)
            require(row.long("corner") in 0..1000)
            require(row["showAccountName"] is Boolean && row["showAmount"] is Boolean)
            require(row.real("accountNameX") in 0.0..1.0 && row.real("accountNameY") in 0.0..1.0)
            require(row.real("amountX") in 0.0..1.0 && row.real("amountY") in 0.0..1.0)
        }
        cards.values.forEach { row ->
            require(row.string("faceId") in faces) { "Card face is missing" }
            require(row.string("category") in CARD_CATEGORIES || row.string("category").isEmpty()) { "Invalid card category" }
            require(row.string("provider").length <= 120 && row.string("provider").none(Char::isISOControl)) { "Invalid card provider" }
            require(row.string("cardKind") in CardKind.entries.map { it.name }) { "Invalid card kind" }
            (row["network"] as? String)?.let { network ->
                require(network.isNotBlank() && network.length <= 120 && network.none(Char::isISOControl)) { "Invalid card network" }
            }
            (row["tier"] as? String)?.let { tier ->
                require(tier.isNotBlank() && tier.length <= 40 && tier.none(Char::isISOControl)) { "Invalid card tier" }
            }
            (row["tiers"] as? String)?.let { raw ->
                val tiers = decodeNetworkTiers(raw)
                require(tiers.isNotEmpty()) { "Invalid card tiers" }
                val networks = networkTokens(row["network"] as? String).toSet()
                tiers.forEach { (name, tier) ->
                    require(name in networks && name.length <= 120 && name.none(Char::isISOControl)) { "Invalid card tier network" }
                    require(tier.isNotBlank() && tier.length <= 40 && tier.none(Char::isISOControl)) { "Invalid card tier" }
                }
            }
        }
        memberships.values.forEach { row ->
            require(row.string("profileId") in profiles && row.string("entryId") in cards)
            require(row.long("position") in 0..1000000)
            (row["displayCurrency"] as? String)?.let { currency(it) }
            (row["supportedCurrencies"] as? String)?.let { raw ->
                val codes = decodeCurrencyCodes(raw)
                require(codes.isNotEmpty() && codes.size <= 20 && codes.joinToString(",") == raw) {
                    "Invalid supported currencies"
                }
                codes.forEach { currency(it) }
            }
        }
        accounts.values.forEach { row ->
            val profile = requireNotNull(profiles[row.string("profileId")])
            // A Wealthfolio profile may also hold local accounts for cards without a remote binding.
            require(profile.string("sourceType") in ProfileSource.entries.map { it.name })
            require(row.string("sourceType") == ProfileSource.MANUAL.name && row.string("name").isNotBlank())
            require(row.string("category") in AccountCategory.entries.map { it.name })
            require(row.string("kind") in AccountKind.entries.map { it.name })
            currency(row.string("currencyCode"))
        }
        rows.getValue("account_bindings").forEach { row ->
            val profile = row.string("profileId")
            require((profile to row.string("entryId")) in memberships)
            require(accounts[row.string("accountId")]?.string("profileId") == profile)
        }
        for (table in listOf("balance_snapshots", "transactions")) {
            rows.getValue(table).forEach { row ->
                val account = requireNotNull(accounts[row.string("accountId")])
                require(account.string("currencyCode") == row.string("currencyCode"))
                currency(row.string("currencyCode"))
                if (table == "transactions") require(row.string("kind") in TransactionKind.entries.map { it.name })
            }
        }
        val externalIds = mutableSetOf<Pair<String, String>>()
        rows.getValue("transactions").forEach { row ->
            val external = row["externalId"] as? String
            if (external != null) require(externalIds.add(row.string("accountId") to external))
        }
        connections.values.forEach { row ->
            require(profiles[row.string("profileId")]?.string("sourceType") == ProfileSource.WEALTHFOLIO.name)
            require(row.string("authMode") in setOf("MCP", "REST"))
            PortableSnapshotExporter.checkedRemoteUrl(row.string("url"))
        }
        remoteAccounts.values.forEach { row ->
            require(row.string("connectionId") in connections)
        }
        rows.getValue("remote_selection").forEach { row ->
            require(connections[row.string("connectionId")]?.string("profileId") == row.string("profileId"))
            require(row.long("generation") >= 0)
        }
        rows.getValue("remote_bindings").forEach { row ->
            val profile = row.string("profileId")
            val connection = row.string("connectionId")
            require((profile to row.string("entryId")) in memberships)
            require(connections[connection]?.string("profileId") == profile)
        }
    }

    private fun Map<String, Any?>.string(name: String) = getValue(name) as String
    private fun Map<String, Any?>.long(name: String) = getValue(name) as Long
    private fun Map<String, Any?>.real(name: String) = getValue(name) as Double

    private class StagedImages(val directory: File, val files: Map<String, File>)

    /** Extracts and validates every archive image into a private cache directory. */
    private fun stageImages(context: Context, zip: ZipFile, snapshot: Snapshot, manifest: PortableContainer.Manifest): StagedImages {
        val staging = File(context.cacheDir, "portable-images-${UUID.randomUUID()}")
        check(staging.mkdir())
        try {
            val staged = linkedMapOf<String, File>()
            snapshot.rows.getValue("faces").map { it.string("image") }.filter { it.isNotEmpty() }.distinct().forEach { id ->
                val entryName = "${PREFIX}images/$id"
                val info = manifest.files.getValue(entryName)
                val path = File(staging, id)
                val hash = java.security.MessageDigest.getInstance("SHA-256")
                var size = 0L
                zip.getInputStream(requireNotNull(zip.getEntry(entryName))).use { input ->
                    FileOutputStream(path).use { output ->
                        val buffer = ByteArray(32768)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (count == 0) continue
                            size += count
                            require(size <= info.size)
                            hash.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                        }
                        output.fd.sync()
                    }
                }
                val actualHash = hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
                require(size == info.size && actualHash == info.sha256) { "Image integrity check failed" }
                validateImage(path)
                staged[id] = path
            }
            return StagedImages(staging, staged)
        } catch (failure: Throwable) {
            staging.deleteRecursively()
            throw failure
        }
    }

    /** Picks unique destination names before anything is written, so the journal can name them. */
    private fun createImageTargets(context: Context, ids: Collection<String>): Map<String, File> {
        val directory = File(context.filesDir, "card-faces")
        check(directory.isDirectory || directory.mkdirs())
        require(directory.canonicalFile.parentFile == context.filesDir.canonicalFile)
        return ids.associateWith { id ->
            File(directory, "restore-${UUID.randomUUID()}.image").also { check(!it.exists()) }
        }
    }

    /** Copies staged images into their journaled destinations and syncs them. */
    private fun installImages(staged: StagedImages, targets: Map<String, File>): Map<String, File> {
        try {
            staged.files.forEach { (id, source) ->
                val target = targets.getValue(id)
                source.inputStream().use { input ->
                    FileOutputStream(target).use { output -> input.copyTo(output); output.fd.sync() }
                }
            }
            targets.values.firstOrNull()?.parentFile?.let { directory ->
                val fd = Os.open(directory.absolutePath, OsConstants.O_RDONLY, 0)
                try { Os.fsync(fd) } finally { Os.close(fd) }
            }
            return targets
        } catch (failure: Throwable) {
            targets.values.forEach { it.delete() }
            throw failure
        } finally {
            staged.directory.deleteRecursively()
        }
    }

    private fun writeImages(context: Context, zip: ZipFile, snapshot: Snapshot, manifest: PortableContainer.Manifest): Map<String, File> {
        val staged = stageImages(context, zip, snapshot, manifest)
        val targets = try {
            createImageTargets(context, staged.files.keys)
        } catch (failure: Throwable) {
            staged.directory.deleteRecursively()
            throw failure
        }
        return installImages(staged, targets)
    }

    private fun validateImage(file: File) {
        try {
            validatePngEnvelope(file)
            if (Build.VERSION.SDK_INT >= 28) validateWithImageDecoder(file) else validateWithBitmapFactory(file)
        } catch (failure: IOException) {
            throw IllegalArgumentException("Invalid or incomplete image", failure)
        }
    }

    @RequiresApi(28)
    private fun validateWithImageDecoder(file: File) {
        val decoded = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val width = info.size.width
            val height = info.size.height
            require(width in 1..32768 && height in 1..32768) { "Invalid image dimensions" }
            var sample = 1
            while ((width.toLong() / sample) * (height.toLong() / sample) > 2_000_000L) sample *= 2
            decoder.setTargetSampleSize(sample)
            decoder.setOnPartialImageListener { false }
        }
        decoded.recycle()
    }

    /**
     * Android 8 has no ImageDecoder. PNG is already checked chunk-by-chunk; other formats are
     * bounds-checked and fully decoded at a sampled size. This rejects undecodable files but
     * cannot detect every truncated non-PNG stream the way ImageDecoder's partial-image listener can.
     */
    private fun validateWithBitmapFactory(file: File) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        require(width in 1..32768 && height in 1..32768) { "Invalid image dimensions" }
        var sample = 1
        while ((width.toLong() / sample) * (height.toLong() / sample) > 2_000_000L) sample *= 2
        val decoded = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IllegalArgumentException("Invalid or incomplete image")
        decoded.recycle()
    }

    private fun validatePngEnvelope(file: File) {
        DataInputStream(file.inputStream().buffered()).use { input ->
            val signature = ByteArray(8)
            input.readFully(signature)
            if (!signature.contentEquals(byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10))) return
            var first = true
            var imageData = false
            val buffer = ByteArray(32768)
            while (true) {
                val length = input.readInt().toLong() and 0xffffffffL
                require(length <= file.length()) { "Invalid PNG chunk length" }
                val type = ByteArray(4)
                input.readFully(type)
                val name = String(type, StandardCharsets.US_ASCII)
                require(type.all { (it.toInt() and 255) in 65..90 || (it.toInt() and 255) in 97..122 })
                if (first) require(name == "IHDR" && length == 13L) { "Invalid PNG header" }
                first = false
                val crc = CRC32().apply { update(type) }
                var remaining = length
                while (remaining > 0) {
                    val count = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                    if (count < 0) throw IOException("Incomplete PNG chunk")
                    if (count == 0) continue
                    crc.update(buffer, 0, count)
                    remaining -= count
                }
                require((input.readInt().toLong() and 0xffffffffL) == crc.value) { "Invalid PNG checksum" }
                if (name == "IDAT") imageData = true
                if (name == "IEND") {
                    require(length == 0L && imageData && input.read() == -1) { "Invalid PNG ending" }
                    return
                }
            }
        }
    }
}
