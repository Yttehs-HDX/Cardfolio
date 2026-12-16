package com.shettydev.cardfolio.backup
import com.shettydev.cardfolio.closeAfter

import androidx.room.PooledConnection
import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import androidx.sqlite.SQLiteStatement
import com.shettydev.cardfolio.AppScope
import com.shettydev.cardfolio.CURRENT_PROFILE
import com.shettydev.cardfolio.DataSafetyCoordinator
import com.shettydev.cardfolio.HIDE_BALANCES
import com.shettydev.cardfolio.PRIMARY_CURRENCY
import com.shettydev.cardfolio.WALLET_SCHEMA_VERSION
import com.shettydev.cardfolio.wealthfolio.WealthfolioException
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.use
import okio.BufferedSink
import okio.Path

/** The portable, non-secret subset of settings. */
internal data class PortablePreferences(
    val currentProfile: String,
    val hideBalances: Boolean,
    val primaryCurrency: String? = null,
)
internal object PortableSnapshotExporter {
    private const val PREFIX = "cardfolio-backup/"
    private const val MAX_ROWS = 10000
    private const val MAX_TEXT_BYTES = 1024 * 1024
    private const val MAX_ROW_BYTES = 2 * 1024 * 1024

    private enum class Kind { STRING, LONG, FLOAT, BOOLEAN, IMAGE, URL, FAILURE }
    private data class Field(val column: String, val key: String, val kind: Kind, val nullable: Boolean = false)
    private data class Table(val name: String, val jsonName: String, val fields: List<Field>)
    private data class Section(val name: String, val tables: List<Table>)
    private fun s(name: String, nullable: Boolean = false) = Field(name, name, Kind.STRING, nullable)
    private fun n(name: String, nullable: Boolean = false) = Field(name, name, Kind.LONG, nullable)
    private fun f(name: String) = Field(name, name, Kind.FLOAT)
    private fun b(name: String) = Field(name, name, Kind.BOOLEAN)
    private val sections = listOf(
        Section("cards", listOf(
            Table("entries", "entries", listOf(s("id"), s("faceId"), s("name"), s("description"), s("category"), s("provider"), s("cardKind"), s("network", true), s("tier", true), s("tiers", true))),
            Table("faces", "faces", listOf(s("id"), Field("imagePath", "image", Kind.IMAGE), s("fit"), f("ratio"), n("corner"), f("zoom"), f("offsetX"), f("offsetY"), b("showAccountName"), b("showAmount"), f("accountNameX"), f("accountNameY"), f("amountX"), f("amountY"), f("overlayTextScale"), n("overlayTextColor", true), f("accountNameScale")))
        )),
        Section("profiles", listOf(
            Table("profiles", "profiles", listOf(s("id"), s("name"), s("layout"), s("sourceType"))),
            Table("profile_entries", "memberships", listOf(s("profileId"), s("entryId"), n("position"), b("visible"), b("showBalance"), b("includeInTotal"), s("displayCurrency", true), s("supportedCurrencies", true), b("spendCurrencyAuto")))
        )),
        Section("accounts", listOf(
            Table("financial_accounts", "accounts", listOf(s("id"), s("profileId"), s("name"), s("category"), s("kind"), s("currencyCode"), s("sourceType"), b("archived"), n("createdAt"), n("updatedAt"), s("note"))),
            Table("account_total_exclusions", "exclusions", listOf(s("profileId"), s("accountId")))
        )),
        Section("ledger", listOf(
            Table("balance_snapshots", "snapshots", listOf(s("id"), s("accountId"), n("occurredAt"), n("recordedAt"), n("signedAmountMinor"), s("currencyCode"), s("description"), s("note"), n("createdAt"), n("updatedAt"), n("deletedAt", true))),
            Table("transactions", "transactions", listOf(s("id"), s("accountId"), n("occurredAt"), n("recordedAt"), n("signedAmountMinor"), s("currencyCode"), s("kind"), s("category"), s("description"), s("externalId", true), s("transferGroupId", true), n("createdAt"), n("updatedAt"), n("deletedAt", true)))
        )),
        Section("bindings", listOf(Table("account_bindings", "bindings", listOf(s("profileId"), s("entryId"), s("accountId"), n("createdAt"))))),
        Section("remote", listOf(
            Table("remote_connections", "connections", listOf(s("id"), s("profileId"), Field("url", "url", Kind.URL), s("remoteProfileId"), b("skipTls"), n("syncedAt", true), b("truncated"), Field("lastFailure", "lastFailure", Kind.FAILURE, true), n("originalCount", true), s("authMode"), s("displayName", true))),
            Table("remote_accounts", "accounts", listOf(s("connectionId"), s("accountId"), s("name"), s("currency"), s("type"), s("value", true), s("valueType", true), s("updatedAt", true), n("cachedAt", true), b("stale"))),
            Table("remote_bindings", "bindings", listOf(s("profileId"), s("entryId"), s("connectionId"), s("accountId"))),
            Table("remote_selection", "selection", listOf(s("profileId"), s("connectionId"), n("generation"))),
            Table("remote_total_exclusions", "exclusions", listOf(s("profileId"), s("connectionId"), s("accountId")))
        ))
    )

    internal suspend fun export(scope: AppScope, destination: Path, createdAt: Long): PortableContainer.Manifest = exportChecked(
        scope, destination, createdAt,
        preferences = {
            val values = scope.settings.data.first()
            PortablePreferences(
                values[CURRENT_PROFILE] ?: "default",
                values[HIDE_BALANCES] ?: false,
                values[PRIMARY_CURRENCY],
            )
        },
        validate = { PortableRestorePrototype.preview(scope, it) },
    )

    /** Fixture-only entry point for a snapshot with supplied preferences. */
    internal suspend fun exportFixture(scope: AppScope, destination: Path, createdAt: Long, preferences: PortablePreferences): PortableContainer.Manifest =
        exportChecked(scope, destination, createdAt, { preferences }, {})

    private suspend fun exportChecked(
        scope: AppScope,
        destination: Path,
        createdAt: Long,
        preferences: suspend () -> PortablePreferences,
        validate: suspend (Path) -> Unit,
    ): PortableContainer.Manifest {
        var created = false
        try {
            return withContext(Dispatchers.Default) {
                val manifest = DataSafetyCoordinator.locked {
                    val snapshotPreferences = preferences()
                    scope.database.useWriterConnection { connection ->
                        connection.immediateTransaction {
                            val schemaVersion = queryLong("PRAGMA user_version")
                            require(schemaVersion == WALLET_SCHEMA_VERSION.toLong()) { "Unsupported database schema" }
                            val paths = mutableListOf<String>()
                            usePrepared("SELECT imagePath FROM faces") { statement ->
                                while (statement.step()) {
                                    val path = statement.getText(0)
                                    if (path.isBlank()) continue
                                    require(paths.size < MAX_ROWS)
                                    paths.add(path)
                                }
                            }
                            val imageDirectory = PortableFiles.path("${scope.platform.filesDir}/card-faces")
                            val pinned = if (paths.isNotEmpty()) scope.platform.openPinnedImageDirectory(imageDirectory.toString()) else null
                            try {
                                val images = linkedMapOf<String, Pair<String, PortableImageDirectory.Image>>()
                                paths.forEach { path ->
                                    val file = PortableFiles.path(path)
                                    require(file.isAbsolute && checkNotNull(pinned).containsParent(file.toString())) { "Invalid card image path" }
                                    images.getOrPut(path) { scope.platform.randomUuid() to pinned.capture(file.name) }
                                }
                                val counts = linkedMapOf<String, Int>()
                                sections.flatMap { it.tables }.forEach { table ->
                                    val count = queryLong("SELECT COUNT(*) FROM `${table.name}`")
                                    require(count in 0..MAX_ROWS.toLong()) { "Too many records in ${table.name}" }
                                    counts[table.name] = count.toInt()
                                }
                                counts["images"] = images.size
                                val entries = sections.map { section ->
                                    PortableContainer.EntrySource("${PREFIX}data/${section.name}.json") { output ->
                                        writeSection(this, section, images, output)
                                    }
                                } + PortableContainer.EntrySource("${PREFIX}data/preferences.json") { output ->
                                    PortableJsonWriter(output).closeAfter { writer ->
                                        writer.beginObject()
                                            .name("currentProfile").value(limitedString(snapshotPreferences.currentProfile))
                                            .name("hideBalances").value(snapshotPreferences.hideBalances)
                                            .name("primaryCurrency").apply {
                                                val code = snapshotPreferences.primaryCurrency
                                                if (code == null) nullValue() else value(limitedString(code))
                                            }
                                        writer.endObject()
                                    }
                                } + images.values.map { (name, image) ->
                                    PortableContainer.EntrySource("${PREFIX}images/$name") { output ->
                                        checkNotNull(pinned).openSource(image).closeAfter { input -> copyBuffered(input, output, PortableContainer.MAX_IMAGE_BYTES) }
                                    }
                                }
                                PortableContainer.write(scope.platform, destination, scope.platform.version.versionName, createdAt, schemaVersion.toInt(), counts, entries).also { created = true }
                            } finally {
                                pinned?.close()
                            }
                        }
                    }
                }
                validate(destination)
                manifest
            }
        } catch (failure: Throwable) {
            if (created) PortableFiles.delete(destination)
            throw failure
        }
    }

    private suspend fun PooledConnection.queryLong(sql: String): Long = usePrepared(sql) { statement ->
        check(statement.step())
        statement.getLong(0)
    }

    private suspend fun writeSection(connection: PooledConnection, section: Section, images: Map<String, Pair<String, PortableImageDirectory.Image>>, output: BufferedSink) {
        PortableJsonWriter(output).closeAfter { writer ->
            writer.beginObject()
            section.tables.forEach { table ->
                writer.name(table.jsonName).beginArray()
                val columns = table.fields.joinToString(",") { "`${it.column}`" }
                connection.usePrepared("SELECT $columns FROM `${table.name}`") { statement ->
                    var first = true
                    while (statement.step()) {
                        if (!first) output.writeUtf8(",")
                        first = false
                        val row = Buffer()
                        writeRow(row, statement, table, images)
                        require(row.size <= MAX_ROW_BYTES)
                        output.write(row, row.size)
                    }
                }
                writer.endArray()
            }
            writer.endObject()
        }
    }

    private fun writeRow(output: Buffer, statement: SQLiteStatement, table: Table, images: Map<String, Pair<String, PortableImageDirectory.Image>>) {
        PortableJsonWriter(output).closeAfter { writer ->
            writer.beginObject()
            table.fields.forEachIndexed { index, field ->
                writer.name(field.key)
                if (statement.isNull(index)) {
                    require(field.nullable) { "Unexpected null in ${table.name}.${field.column}" }
                    writer.nullValue()
                } else when (field.kind) {
                    Kind.STRING -> writer.value(limitedString(statement.getText(index)))
                    Kind.LONG -> writer.value(statement.getLong(index))
                    Kind.FLOAT -> writer.value(statement.getDouble(index).also { require(it.isFinite()) })
                    Kind.BOOLEAN -> writer.value(when (statement.getLong(index)) { 0L -> false; 1L -> true; else -> error("Invalid boolean") })
                    Kind.IMAGE -> {
                        val path = statement.getText(index)
                        writer.value(if (path.isBlank()) "" else requireNotNull(images[path]).first)
                    }
                    Kind.URL -> writer.value(checkedRemoteUrl(statement.getText(index)))
                    Kind.FAILURE -> writer.value(statement.getText(index).also { value ->
                        require(value == "ERROR" || WealthfolioException.Reason.entries.any { it.name == value })
                    })
                }
            }
            writer.endObject()
        }
    }

    private fun limitedString(value: String): String {
        requireValidUnicode(value)
        require(value.encodeToByteArray().size <= MAX_TEXT_BYTES) { "Text field too large" }
        return value
    }

    internal fun checkedRemoteUrl(value: String): String {
        val url = try {
            Url(value)
        } catch (failure: IllegalArgumentException) {
            throw IllegalArgumentException("Remote URL is not a valid URL", failure)
        }
        require(
            (url.protocol == URLProtocol.HTTP || url.protocol == URLProtocol.HTTPS) && url.host.isNotBlank() &&
                url.user == null && url.password == null && url.parameters.isEmpty() && '#' !in value,
        ) { "Remote URL has sensitive or unsupported components" }
        require(url.encodedPath in REMOTE_PATHS) { "Remote URL path is not supported" }
        return limitedString(value)
    }

    private val REMOTE_PATHS = setOf("", "/", "/mcp", "/wealthfolio", "/wealthfolio/", "/wealthfolio/mcp")
}
