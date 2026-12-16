package com.shettydev.cardfolio.backup
import com.shettydev.cardfolio.closeAfter

import androidx.room.PooledConnection
import androidx.room.immediateTransaction
import androidx.datastore.preferences.core.edit
import androidx.room.execSQL
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import com.shettydev.cardfolio.AppLocale
import com.shettydev.cardfolio.CARD_CATEGORIES
import com.shettydev.cardfolio.CURRENT_PROFILE
import com.shettydev.cardfolio.CardfolioResources
import com.shettydev.cardfolio.CardKind
import com.shettydev.cardfolio.DataSafetyCoordinator
import com.shettydev.cardfolio.HIDE_BALANCES
import com.shettydev.cardfolio.PRIMARY_CURRENCY
import com.shettydev.cardfolio.WALLET_SCHEMA_VERSION
import com.shettydev.cardfolio.WalletLayout
import com.shettydev.cardfolio.decodeCurrencyCodes
import com.shettydev.cardfolio.decodeNetworkTiers
import com.shettydev.cardfolio.finance.AccountCategory
import com.shettydev.cardfolio.finance.AccountKind
import com.shettydev.cardfolio.finance.ProfileSource
import com.shettydev.cardfolio.finance.TransactionKind
import com.shettydev.cardfolio.finance.isCurrencyCode
import com.shettydev.cardfolio.networkTokens
import com.shettydev.cardfolio.normalizeCardCategory
import com.shettydev.cardfolio.wealthfolio.RemoteSessionStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.IOException
import okio.Path
import okio.use

/** Builds restored data in a new database for tests and replaces the current workspace for restore. */
internal object PortableRestorePrototype {
    private const val PREFIX = "cardfolio-backup/"
    private const val MAX_ARCHIVE = 600L * 1024 * 1024
    private const val MAX_ROWS = 10000
    private const val MAX_TOTAL_ROWS = 50000
    private const val MAX_STRING = 1024 * 1024
    private const val MAX_TEXT_TOTAL = 8 * 1024 * 1024
    private const val EXCLUSIONS_SCHEMA_VERSION = 23
    private val IMAGE_ID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private val EXCLUSION_TABLES = setOf("account_total_exclusions", "remote_total_exclusions")
    private val FINGERPRINT_TABLES = listOf(
        "profiles", "faces", "entries", "profile_entries",
        "financial_accounts", "account_total_exclusions", "account_bindings", "balance_snapshots", "transactions",
        "remote_total_exclusions"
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
        Table("accounts", "exclusions", "account_total_exclusions", listOf("profileId", "accountId"), listOf(s("profileId"), s("accountId"))),
        Table("bindings", "bindings", "account_bindings", listOf("profileId", "entryId", "accountId"), listOf(s("profileId"), s("entryId"), s("accountId"), n("createdAt"))),
        Table("ledger", "snapshots", "balance_snapshots", listOf("id"), listOf(s("id"), s("accountId"), n("occurredAt"), n("recordedAt"), n("signedAmountMinor"), s("currencyCode"), s("description"), s("note"), n("createdAt"), n("updatedAt"), n("deletedAt", true))),
        Table("ledger", "transactions", "transactions", listOf("id"), listOf(s("id"), s("accountId"), n("occurredAt"), n("recordedAt"), n("signedAmountMinor"), s("currencyCode"), s("kind"), s("category"), s("description"), s("externalId", true), s("transferGroupId", true), n("createdAt"), n("updatedAt"), n("deletedAt", true))),
        Table("remote", "connections", "remote_connections", listOf("id"), listOf(s("id"), s("profileId"), Field("url", Type.URL), s("remoteProfileId"), b("skipTls"), n("syncedAt", true), b("truncated"), s("lastFailure", true), n("originalCount", true), s("authMode"), s("displayName", true))),
        Table("remote", "accounts", "remote_accounts", listOf("connectionId", "accountId"), listOf(s("connectionId"), s("accountId"), s("name"), s("currency"), s("type"), s("value", true), s("valueType", true), s("updatedAt", true), n("cachedAt", true), b("stale"))),
        Table("remote", "selection", "remote_selection", listOf("profileId"), listOf(s("profileId"), s("connectionId"), n("generation"))),
        Table("remote", "bindings", "remote_bindings", listOf("profileId", "entryId", "connectionId", "accountId"), listOf(s("profileId"), s("entryId"), s("connectionId"), s("accountId"))),
        Table("remote", "exclusions", "remote_total_exclusions", listOf("profileId", "connectionId", "accountId"), listOf(s("profileId"), s("connectionId"), s("accountId")))
    )

    private data class Snapshot(val rows: Map<String, List<Map<String, Any?>>>, val preferences: PortablePreferences)
    private data class Budget(var text: Int = 0, var rows: Int = 0)

    /** The input must be a private immutable copy. This does not create a database or card-face file. */
    suspend fun preview(scope: com.shettydev.cardfolio.AppScope, archive: Path): Preview = withContext(Dispatchers.Default) {
        val manifest = PortableContainer.validate(scope.platform, archive)
        require(manifest.schemaVersion in 10..WALLET_SCHEMA_VERSION) { "Unsupported data schema" }
        PortableZip.reader(archive).closeAfter { zip ->
            val snapshot = parse(zip, manifest.schemaVersion)
            validateGraph(snapshot, manifest)
            snapshot.rows.getValue("faces").map { it.string("image") }.filter { it.isNotEmpty() }.distinct().forEach { id ->
                val temporary = PortableFiles.tempFile(scope.platform, "portable-preview-", ".image")
                try {
                    extractImage(scope, zip, manifest, id, temporary)
                    validateImage(scope, temporary)
                } finally {
                    PortableFiles.delete(temporary)
                }
            }
        }
        Preview(manifest.createdAt, manifest.counts)
    }

    /**
     * Replaces every row in the app-scope database with the archive. A durable journal is written
     * before images are installed or rows change. Recovery uses current database fingerprints to
     * distinguish a committed transaction from an interrupted one.
     */
    suspend fun restoreIntoCurrentWorkspace(scope: com.shettydev.cardfolio.AppScope, archive: Path): WorkspaceRestoreResult =
        DataSafetyCoordinator.locked {
            withContext(Dispatchers.Default) {
                val manifest = PortableContainer.validate(scope.platform, archive)
                require(manifest.schemaVersion in 10..WALLET_SCHEMA_VERSION) { "Unsupported data schema" }
                PortableZip.reader(archive).closeAfter { zip ->
                    val snapshot = parse(zip, manifest.schemaVersion)
                    validateGraph(snapshot, manifest)
                    val oldImages = scope.database.walletDao().imagePaths().filter { it.isNotBlank() }
                    val oldConnections = scope.database.remoteDao().allConnectionIds()
                    val previousPreferences = scope.settings.data.first().let { values ->
                        PortablePreferences(
                            values[CURRENT_PROFILE] ?: "default",
                            values[HIDE_BALANCES] ?: false,
                            values[PRIMARY_CURRENCY],
                        )
                    }
                    val connectionIds = remapConnectionIds(scope, snapshot.rows.getValue("remote_connections"))
                    val staged = stageImages(scope, zip, snapshot, manifest)
                    val targets = try {
                        createImageTargets(scope, staged.files.keys)
                    } catch (failure: Throwable) {
                        PortableFiles.delete(staged.directory)
                        throw failure
                    }
                    val pending = PendingRestore(
                        newImages = targets.values.map { it.toString() },
                        oldImages = oldImages,
                        oldConnections = oldConnections,
                        preferences = snapshot.preferences,
                        previousPreferences = previousPreferences,
                        fingerprints = snapshotFingerprints(scope, snapshot, targets, connectionIds)
                    )
                    try {
                        RestoreJournal.write(scope.platform, pending)
                    } catch (failure: Throwable) {
                        PortableFiles.delete(staged.directory)
                        targets.values.forEach(PortableFiles::delete)
                        throw failure
                    }
                    val images = try {
                        installImages(scope, staged, targets)
                    } catch (failure: Throwable) {
                        targets.values.forEach(PortableFiles::delete)
                        RestoreJournal.clear(scope.platform)
                        throw failure
                    }
                    if (!applyPreferences(scope, snapshot.preferences)) {
                        images.values.forEach(PortableFiles::delete)
                        RestoreJournal.clear(scope.platform)
                        throw IllegalStateException(AppLocale.text(CardfolioResources.string.backup_restore_preference_failed))
                    }
                    try {
                        scope.database.useWriterConnection { connection ->
                            connection.immediateTransaction<String?> {
                                tables.asReversed().forEach { execSQL("DELETE FROM `${it.sqlName}`") }
                                insertRows(this, snapshot.rows, connectionIds, images)
                                null
                            }
                        }
                    } catch (failure: Throwable) {
                        images.values.forEach(PortableFiles::delete)
                        if (applyPreferences(scope, previousPreferences)) { RestoreJournal.clear(scope.platform) }
                        throw failure
                    }
                    RemoteSessionStore.shared.invalidateAll()
                    val settled = settleCommittedRestore(scope, pending)
                    if (settled) RestoreJournal.clear(scope.platform)
                    val warning = if (settled) null else AppLocale.text(CardfolioResources.string.backup_restore_warning_cleanup)
                    WorkspaceRestoreResult(snapshot.preferences, manifest.counts, warning)
                }
            }
        }

    /** Completes a restore interrupted by process death. Cleanup is driven by the current database. */
    internal suspend fun recoverPendingRestore(scope: com.shettydev.cardfolio.AppScope): Boolean = DataSafetyCoordinator.locked {
        withContext(Dispatchers.Default) {
            val pending = RestoreJournal.read(scope.platform) ?: return@withContext true
            val current = databaseFingerprints(scope)
            val committed = current == pending.fingerprints || current - EXCLUSION_TABLES == pending.fingerprints
            var clean = cleanupImages(scope, pending.oldImages + pending.newImages)
            if (!cleanupCredentials(scope, pending.oldConnections)) clean = false
            val preferences = if (committed) pending.preferences else pending.previousPreferences
            if (!applyPreferences(scope, preferences)) clean = false
            if (clean) RestoreJournal.clear(scope.platform) else false
        }
    }

    private suspend fun settleCommittedRestore(scope: com.shettydev.cardfolio.AppScope, pending: PendingRestore): Boolean {
        var clean = cleanupImages(scope, pending.oldImages + pending.newImages)
        if (!cleanupCredentials(scope, pending.oldConnections)) clean = false
        if (!applyPreferences(scope, pending.preferences)) clean = false
        return clean
    }

    private suspend fun applyPreferences(scope: com.shettydev.cardfolio.AppScope, preferences: PortablePreferences): Boolean = try {
        scope.settings.edit { values ->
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
    private suspend fun cleanupImages(scope: com.shettydev.cardfolio.AppScope, paths: List<String>): Boolean {
        val directory = canonicalPath(scope, "${scope.platform.filesDir}/card-faces")
        val referenced = scope.database.walletDao().imagePaths()
            .filter { it.isNotBlank() }
            .mapNotNull { canonicalPath(scope, it) }
            .toSet()
        var clean = true
        paths.distinct().forEach { path ->
            runCatching {
                val file = canonicalPath(scope, path) ?: return@forEach
                val candidate = PortableFiles.path(file)
                if (candidate.parent?.toString() == directory && file !in referenced && PortableFiles.fileSystem.exists(candidate)) {
                    scope.platform.deleteImageThumbnails(file)
                    PortableFiles.fileSystem.delete(candidate)
                    if (PortableFiles.fileSystem.exists(candidate)) clean = false
                }
            }.onFailure { clean = false }
        }
        return clean
    }

    /** Removes credentials for connections the current database no longer contains. */
    private suspend fun cleanupCredentials(scope: com.shettydev.cardfolio.AppScope, ids: List<String>): Boolean {
        val live = scope.database.remoteDao().allConnectionIds().toSet()
        var clean = true
        ids.distinct().filter { it !in live }.forEach { id ->
            runCatching { scope.credentials.delete(id) }.onFailure { clean = false }
        }
        return clean
    }

    private fun canonicalPath(scope: com.shettydev.cardfolio.AppScope, path: String): String? =
        runCatching { scope.platform.canonicalPath(path) }.getOrNull()

    private fun snapshotFingerprints(
        scope: com.shettydev.cardfolio.AppScope,
        snapshot: Snapshot,
        images: Map<String, Path>,
        connectionIds: Map<String, String>,
    ): Map<String, String> =
        FINGERPRINT_TABLES.associate { sqlName ->
            val table = tables.first { it.sqlName == sqlName }
            val rows = snapshot.rows.getValue(sqlName).map { row ->
                table.fields.joinToString("\u0001") { field ->
                    val value = row[field.name]
                    when {
                        sqlName == "remote_total_exclusions" && field.name == "connectionId" -> connectionIds.getValue(value as String)
                        field.type == Type.IMAGE -> (value as String).let { id -> if (id.isEmpty()) "" else images.getValue(id).toString() }
                        value == null -> "\u0000"
                        field.type == Type.BOOLEAN -> if (value as Boolean) "1" else "0"
                        else -> value.toString()
                    }
                }
            }
            sqlName to sha256(scope, rows.sorted().joinToString("\n"))
        }

    internal suspend fun databaseFingerprints(scope: com.shettydev.cardfolio.AppScope): Map<String, String> = withContext(Dispatchers.Default) {
        scope.database.useReaderConnection { connection ->
            FINGERPRINT_TABLES.associate { sqlName ->
                val table = tables.first { it.sqlName == sqlName }
                val rows = mutableListOf<String>()
                val columns = table.fields.joinToString(",") { "`${it.column}`" }
                connection.usePrepared("SELECT $columns FROM `$sqlName`") { statement ->
                    while (statement.step()) {
                        rows.add(table.fields.indices.joinToString("\u0001") { index ->
                            val field = table.fields[index]
                            when {
                                statement.isNull(index) -> "\u0000"
                                field.type == Type.LONG || field.type == Type.BOOLEAN -> statement.getLong(index).toString()
                                field.type == Type.REAL -> statement.getDouble(index).toString()
                                else -> statement.getText(index)
                            }
                        })
                    }
                }
                sqlName to sha256(scope, rows.sorted().joinToString("\n"))
            }
        }
    }

    private fun sha256(scope: com.shettydev.cardfolio.AppScope, value: String): String =
        scope.platform.newSha256().also { it.update(value.encodeToByteArray()) }.digest().hex()

    private fun remapConnectionIds(scope: com.shettydev.cardfolio.AppScope, rows: List<Map<String, Any?>>): Map<String, String> {
        val ids = linkedMapOf<String, String>()
        rows.forEach { row ->
            val old = row.string("id")
            var newId: String
            do {
                newId = scope.platform.randomUuid()
            } while (newId == old || scope.credentials.load(newId) != null || newId in ids.values)
            ids[old] = newId
        }
        return ids
    }

    private suspend fun insertRows(
        connection: PooledConnection,
        rows: Map<String, List<Map<String, Any?>>>,
        connectionIds: Map<String, String>,
        images: Map<String, Path>,
    ) {
        tables.forEach { table ->
            val fields = table.fields
            val columns = fields.joinToString(",") { "`${it.column}`" }
            val placeholders = fields.joinToString(",") { "?" }
            rows.getValue(table.sqlName).forEach { row ->
                connection.usePrepared("INSERT INTO `${table.sqlName}` ($columns) VALUES ($placeholders)") { statement ->
                    fields.forEachIndexed { index, field ->
                        val value = row[field.name]
                        val bound = when {
                            table.sqlName == "remote_connections" && field.name == "id" -> connectionIds.getValue(value as String)
                            table.sqlName in setOf("remote_accounts", "remote_bindings", "remote_selection", "remote_total_exclusions") && field.name == "connectionId" -> connectionIds.getValue(value as String)
                            field.type == Type.IMAGE -> (value as String).let { id -> if (id.isEmpty()) "" else images.getValue(id).toString() }
                            field.type == Type.BOOLEAN -> if (value as Boolean) 1L else 0L
                            else -> value
                        }
                        when (bound) {
                            null -> statement.bindNull(index + 1)
                            is String -> statement.bindText(index + 1, bound)
                            is Long -> statement.bindLong(index + 1, bound)
                            is Double -> statement.bindDouble(index + 1, bound)
                            else -> error("Unsupported restored value")
                        }
                    }
                    statement.step()
                }
            }
        }
        connection.usePrepared("PRAGMA foreign_key_check") { check(!it.step()) }
    }

    /** Creates a new test database and image files. It never opens or replaces wallet.db. */
    internal suspend fun restoreToNewTestSpace(scope: com.shettydev.cardfolio.AppScope, archive: Path): Result = withContext(Dispatchers.Default) {
        require(scope.platform.version.packageName in setOf("com.shettydev.cardfolio.sandbox", "com.shettydev.cardfolio.safetycheck")) { "Sandbox required" }
        val privateArchive = PortableFiles.tempFile(scope.platform, "portable-restore-", ".zip")
        try {
            PortableFiles.source(archive).closeAfter { input ->
                PortableFiles.sink(privateArchive).closeAfter { output ->
                    copyBuffered(input, output, MAX_ARCHIVE)
                    output.flush()
                    scope.platform.syncFile(privateArchive.toString())
                }
            }
            val manifest = PortableContainer.validate(scope.platform, privateArchive)
            require(manifest.schemaVersion in 10..WALLET_SCHEMA_VERSION) { "Unsupported data schema" }
            PortableZip.reader(privateArchive).closeAfter { zip ->
                val snapshot = parse(zip, manifest.schemaVersion)
                validateGraph(snapshot, manifest)
                val connectionIds = remapConnectionIds(scope, snapshot.rows.getValue("remote_connections"))
                val images = writeImages(scope, zip, snapshot, manifest)
                val name = "portable-restore-${scope.platform.randomUuid()}.db"
                val databasePath = PortableFiles.path(scope.platform.databasePath(name))
                check(listOf("-wal", "-shm", "-journal").none { PortableFiles.fileSystem.exists(PortableFiles.path(databasePath.toString() + it)) })
                check(!PortableFiles.fileSystem.exists(databasePath)) { "Destination already exists" }
                val database = scope.platform.createDatabase(scope.platform.databasePath(name))
                try {
                    database.useWriterConnection { connection ->
                        connection.immediateTransaction {
                            tables.forEach { table ->
                                usePrepared("SELECT COUNT(*) FROM `${table.sqlName}`") { statement ->
                                    check(statement.step() && statement.getLong(0) == 0L) { "Destination is not empty" }
                                }
                            }
                            insertRows(this, snapshot.rows, connectionIds, images)
                        }
                    }
                } finally {
                    database.close()
                }
                Result(name, snapshot.preferences, manifest.counts)
            }
        } finally {
            PortableFiles.delete(privateArchive)
        }
    }

    private fun tablesFor(schemaVersion: Int): List<Table> =
        if (schemaVersion >= EXCLUSIONS_SCHEMA_VERSION) tables else tables.filterNot { it.sqlName in EXCLUSION_TABLES }

    private fun parse(zip: PortableZipReader, schemaVersion: Int): Snapshot {
        val budget = Budget()
        val rows = linkedMapOf<String, List<Map<String, Any?>>>()
        val parseTables = tablesFor(schemaVersion).map { table ->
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
            val entry = requireNotNull(zip.entry("${PREFIX}data/$section.json"))
            require(requireNotNull(entry.size) in 0..PortableContainer.MAX_DATA)
            PortableJsonReader(zip.open("${PREFIX}data/$section.json"), MAX_STRING * 6).closeAfter { reader ->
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
                reader.requireEndDocument()
                require(seen == expectedTables.map { it.name }.toSet())
            }
        }
        if (schemaVersion == 10) rows["faces"] = rows.getValue("faces").map { it + V10_FACE_OVERLAY_DEFAULTS }
        if (schemaVersion <= 11) rows["profile_entries"] = rows.getValue("profile_entries").map { it + ("displayCurrency" to null) }
        if (schemaVersion <= 19) rows["profile_entries"] = rows.getValue("profile_entries").map { it + ("supportedCurrencies" to null) }
        if (schemaVersion <= 20) rows["profile_entries"] = rows.getValue("profile_entries").map { it + ("includeInTotal" to true) }
        if (schemaVersion <= 21) rows["profile_entries"] = rows.getValue("profile_entries").map { it + ("spendCurrencyAuto" to true) }
        rows["profile_entries"] = rows.getValue("profile_entries").map { row ->
            if ((row["supportedCurrencies"] as? String).isNullOrBlank()) row + ("spendCurrencyAuto" to true) else row
        }
        if (schemaVersion < EXCLUSIONS_SCHEMA_VERSION) {
            val legacy = legacyExclusions(
                rows.getValue("profile_entries"),
                rows.getValue("account_bindings"),
                rows.getValue("remote_bindings"),
            )
            rows["account_total_exclusions"] = legacy.first
            rows["remote_total_exclusions"] = legacy.second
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
        if (schemaVersion <= 16) rows["entries"] = rows.getValue("entries").map { row -> row + ("tier" to null) + ("tiers" to null) }
        if (schemaVersion == 17) rows["entries"] = rows.getValue("entries").map { row -> row + ("tiers" to null) }
        rows["entries"] = rows.getValue("entries").map { row ->
            row + ("provider" to ((row["provider"] as? String).orEmpty())) +
                ("category" to normalizeCardCategory(row["category"] as? String))
        }
        val preferencesEntry = requireNotNull(zip.entry("${PREFIX}data/preferences.json"))
        require(requireNotNull(preferencesEntry.size) in 0..PortableContainer.MAX_DATA)
        val preferences = PortableJsonReader(zip.open("${PREFIX}data/preferences.json"), MAX_STRING * 6).closeAfter { reader ->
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
                    "hideBalances" -> hidden = reader.nextBoolean()
                    "primaryCurrency" -> primary = if (reader.peek() == PortableJsonToken.NULL) {
                        reader.nextNull()
                        null
                    } else {
                        text(reader, budget).also { require(isCurrencyCode(it)) { "Invalid currency" } }
                    }
                    else -> error("Unknown preference")
                }
            }
            reader.endObject()
            reader.requireEndDocument()
            PortablePreferences(requireNotNull(current), requireNotNull(hidden), primary)
        }
        return Snapshot(rows, preferences)
    }

    /** Schema 21 and 22 stored inclusion per bound card; an account is excluded only when every bound card was excluded. */
    private fun legacyExclusions(
        memberships: List<Map<String, Any?>>,
        localBindings: List<Map<String, Any?>>,
        remoteBindings: List<Map<String, Any?>>,
    ): Pair<List<Map<String, Any?>>, List<Map<String, Any?>>> {
        val included = memberships.associate { row ->
            (row.string("profileId") to row.string("entryId")) to (row.getValue("includeInTotal") as Boolean)
        }
        fun allBoundCardsExcluded(bindings: List<Map<String, Any?>>): Boolean =
            bindings.all { row ->
                included[row.string("profileId") to row.string("entryId")] == false
            }
        val local = localBindings.groupBy { it.string("profileId") to it.string("accountId") }
            .filterValues { allBoundCardsExcluded(it) }
            .map { (key, _) -> mapOf<String, Any?>("profileId" to key.first, "accountId" to key.second) }
            .sortedWith(compareBy({ it.string("profileId") }, { it.string("accountId") }))
        val remote = remoteBindings.groupBy { Triple(it.string("profileId"), it.string("connectionId"), it.string("accountId")) }
            .filterValues { allBoundCardsExcluded(it) }
            .map { (key, _) ->
                mapOf<String, Any?>("profileId" to key.first, "connectionId" to key.second, "accountId" to key.third)
            }
            .sortedWith(compareBy({ it.string("profileId") }, { it.string("connectionId") }, { it.string("accountId") }))
        return local to remote
    }

    private fun readRow(reader: PortableJsonReader, table: Table, budget: Budget): Map<String, Any?> {
        val values = linkedMapOf<String, Any?>()
        reader.beginObject()
        while (reader.hasNext()) {
            val name = reader.nextName()
            require(name !in values) { "Duplicate field" }
            val field = table.fields.singleOrNull { it.name == name } ?: error("Unknown field")
            values[name] = if (reader.peek() == PortableJsonToken.NULL) {
                require(field.nullable)
                reader.nextNull()
                null
            } else when (field.type) {
                Type.TEXT, Type.IMAGE, Type.URL -> text(reader, budget)
                Type.LONG -> reader.nextLong()
                Type.REAL -> reader.nextDouble()
                Type.BOOLEAN -> reader.nextBoolean()
            }
        }
        reader.endObject()
        require(values.keys == table.fields.map { it.name }.toSet()) { "Missing field" }
        return values
    }

    private fun text(reader: PortableJsonReader, budget: Budget): String {
        val value = reader.nextString()
        val bytes = value.encodeToByteArray().size
        require(bytes <= MAX_STRING)
        budget.text += bytes
        require(budget.text <= MAX_TEXT_TOTAL)
        return value
    }

    private fun validateGraph(snapshot: Snapshot, manifest: PortableContainer.Manifest) {
        val rows = snapshot.rows
        val expectedCounts = tablesFor(manifest.schemaVersion).associate { it.sqlName to rows.getValue(it.sqlName).size }.toMutableMap()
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
            (row["displayCurrency"] as? String)?.let { require(isCurrencyCode(it)) { "Invalid currency" } }
            (row["supportedCurrencies"] as? String)?.let { raw ->
                val codes = decodeCurrencyCodes(raw)
                require(codes.isNotEmpty() && codes.size <= 20 && codes.joinToString(",") == raw) { "Invalid supported currencies" }
                codes.forEach { require(isCurrencyCode(it)) { "Invalid currency" } }
            }
        }
        accounts.values.forEach { row ->
            val profile = requireNotNull(profiles[row.string("profileId")])
            require(profile.string("sourceType") in ProfileSource.entries.map { it.name })
            require(row.string("sourceType") == ProfileSource.MANUAL.name && row.string("name").isNotBlank())
            require(row.string("category") in AccountCategory.entries.map { it.name })
            require(row.string("kind") in AccountKind.entries.map { it.name })
            require(isCurrencyCode(row.string("currencyCode"))) { "Invalid currency" }
        }
        rows.getValue("account_bindings").forEach { row ->
            val profile = row.string("profileId")
            require((profile to row.string("entryId")) in memberships)
            require(accounts[row.string("accountId")]?.string("profileId") == profile)
        }
        rows.getValue("account_total_exclusions").forEach { row ->
            val profile = row.string("profileId")
            require(profile in profiles && accounts[row.string("accountId")]?.string("profileId") == profile) { "Excluded account is missing" }
        }
        for (table in listOf("balance_snapshots", "transactions")) {
            rows.getValue(table).forEach { row ->
                val account = requireNotNull(accounts[row.string("accountId")])
                require(account.string("currencyCode") == row.string("currencyCode"))
                require(isCurrencyCode(row.string("currencyCode"))) { "Invalid currency" }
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
        remoteAccounts.values.forEach { row -> require(row.string("connectionId") in connections) }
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
        rows.getValue("remote_total_exclusions").forEach { row ->
            val profile = row.string("profileId")
            require(connections[row.string("connectionId")]?.string("profileId") == profile) { "Excluded remote connection is missing" }
        }
    }

    private fun Map<String, Any?>.string(name: String) = getValue(name) as String
    private fun Map<String, Any?>.long(name: String) = getValue(name) as Long
    private fun Map<String, Any?>.real(name: String) = getValue(name) as Double

    private data class StagedImages(val directory: Path, val files: Map<String, Path>)

    /** Extracts and validates every archive image into a private cache directory. */
    private fun stageImages(scope: com.shettydev.cardfolio.AppScope, zip: PortableZipReader, snapshot: Snapshot, manifest: PortableContainer.Manifest): StagedImages {
        val staging = PortableFiles.tempDirectory(scope.platform, "portable-images-")
        try {
            val staged = linkedMapOf<String, Path>()
            snapshot.rows.getValue("faces").map { it.string("image") }.filter { it.isNotEmpty() }.distinct().forEach { id ->
                val path = staging / id
                extractImage(scope, zip, manifest, id, path)
                validateImage(scope, path)
                staged[id] = path
            }
            return StagedImages(staging, staged)
        } catch (failure: Throwable) {
            PortableFiles.delete(staging)
            throw failure
        }
    }

    private fun extractImage(scope: com.shettydev.cardfolio.AppScope, zip: PortableZipReader, manifest: PortableContainer.Manifest, id: String, path: Path) {
        val entryName = "${PREFIX}images/$id"
        val info = manifest.files.getValue(entryName)
        val hash = scope.platform.newSha256()
        var size = 0L
        zip.open(entryName).closeAfter { input ->
            PortableFiles.sink(path).closeAfter { output ->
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
                output.flush()
                scope.platform.syncFile(path.toString())
            }
        }
        require(size == info.size && hash.digest().hex() == info.sha256) { "Image integrity check failed" }
    }

    /** Picks unique destination names before anything is written, so the journal can name them. */
    private fun createImageTargets(scope: com.shettydev.cardfolio.AppScope, ids: Collection<String>): Map<String, Path> {
        val directory = PortableFiles.path("${scope.platform.filesDir}/card-faces")
        if (!PortableFiles.fileSystem.exists(directory)) PortableFiles.fileSystem.createDirectories(directory)
        val canonicalDirectory = canonicalPath(scope, directory.toString())
        val canonicalParent = canonicalPath(scope, scope.platform.filesDir)
        require(canonicalDirectory != null && canonicalParent != null && PortableFiles.path(canonicalDirectory).parent?.toString() == canonicalParent) { "Invalid image directory" }
        return ids.associateWith { id ->
            val target = directory / "restore-${scope.platform.randomUuid()}.image"
            check(!PortableFiles.fileSystem.exists(target))
            target
        }
    }

    /** Copies staged images into their journaled destinations and syncs them. */
    private fun installImages(scope: com.shettydev.cardfolio.AppScope, staged: StagedImages, targets: Map<String, Path>): Map<String, Path> {
        try {
            staged.files.forEach { (id, source) ->
                val target = targets.getValue(id)
                PortableFiles.source(source).closeAfter { input ->
                    PortableFiles.sink(target).closeAfter { output ->
                        copyBuffered(input, output, PortableContainer.MAX_IMAGE_BYTES)
                        output.flush()
                        scope.platform.syncFile(target.toString())
                    }
                }
            }
            targets.values.firstOrNull()?.parent?.let { scope.platform.syncDirectory(it.toString()) }
            return targets
        } catch (failure: Throwable) {
            targets.values.forEach(PortableFiles::delete)
            throw failure
        } finally {
            PortableFiles.delete(staged.directory)
        }
    }

    private fun writeImages(scope: com.shettydev.cardfolio.AppScope, zip: PortableZipReader, snapshot: Snapshot, manifest: PortableContainer.Manifest): Map<String, Path> {
        val staged = stageImages(scope, zip, snapshot, manifest)
        val targets = try {
            createImageTargets(scope, staged.files.keys)
        } catch (failure: Throwable) {
            PortableFiles.delete(staged.directory)
            throw failure
        }
        return installImages(scope, staged, targets)
    }

    private fun validateImage(scope: com.shettydev.cardfolio.AppScope, file: Path) {
        try {
            validatePngEnvelope(file)
            require(scope.platform.validateImage(file.toString())) { "Invalid or incomplete image" }
        } catch (failure: IOException) {
            throw IllegalArgumentException("Invalid or incomplete image", failure)
        }
    }

    private fun validatePngEnvelope(file: Path) {
        PortableFiles.source(file).closeAfter { input ->
            val signature = input.readByteArray(8)
            if (!signature.contentEquals(byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10))) return
            var first = true
            var imageData = false
            val buffer = ByteArray(32768)
            while (true) {
                val length = input.readInt().toLong() and 0xffffffffL
                require(length <= PortableFiles.size(file)) { "Invalid PNG chunk length" }
                val type = input.readByteArray(4)
                val name = type.map { (it.toInt() and 255).toChar() }.joinToString("")
                require(type.all { (it.toInt() and 255) in 65..90 || (it.toInt() and 255) in 97..122 })
                if (first) require(name == "IHDR" && length == 13L) { "Invalid PNG header" }
                first = false
                val crc = PortableCrc32().also { it.update(type) }
                var remaining = length
                while (remaining > 0) {
                    val count = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                    if (count < 0) throw IOException("Incomplete PNG chunk")
                    if (count == 0) continue
                    crc.update(buffer, 0, count)
                    remaining -= count
                }
                require((input.readInt().toLong() and 0xffffffffL) == crc.digest()) { "Invalid PNG checksum" }
                if (name == "IDAT") imageData = true
                if (name == "IEND") {
                    require(length == 0L && imageData && input.exhausted()) { "Invalid PNG ending" }
                    return
                }
            }
        }
    }
}
