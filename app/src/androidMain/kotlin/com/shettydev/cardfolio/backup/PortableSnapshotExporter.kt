package com.shettydev.cardfolio.backup

import android.content.Context
import android.database.Cursor
import androidx.annotation.VisibleForTesting
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.shettydev.cardfolio.WalletDatabase
import com.shettydev.cardfolio.WALLET_SCHEMA_VERSION
import com.shettydev.cardfolio.CURRENT_PROFILE
import com.shettydev.cardfolio.HIDE_BALANCES
import com.shettydev.cardfolio.PRIMARY_CURRENCY
import com.shettydev.cardfolio.DataSafetyCoordinator
import com.google.gson.stream.JsonWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStreamWriter
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.UUID

/** The portable, non-secret subset of settings. */
internal data class PortablePreferences(
    val currentProfile: String,
    val hideBalances: Boolean,
    val primaryCurrency: String? = null,
)

/** Prototype only. It is not wired to SAF or a user-facing export action. */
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
        Section("accounts", listOf(Table("financial_accounts", "accounts", listOf(s("id"), s("profileId"), s("name"), s("category"), s("kind"), s("currencyCode"), s("sourceType"), b("archived"), n("createdAt"), n("updatedAt"), s("note"))))),
        Section("ledger", listOf(
            Table("balance_snapshots", "snapshots", listOf(s("id"), s("accountId"), n("occurredAt"), n("recordedAt"), n("signedAmountMinor"), s("currencyCode"), s("description"), s("note"), n("createdAt"), n("updatedAt"), n("deletedAt", true))),
            Table("transactions", "transactions", listOf(s("id"), s("accountId"), n("occurredAt"), n("recordedAt"), n("signedAmountMinor"), s("currencyCode"), s("kind"), s("category"), s("description"), s("externalId", true), s("transferGroupId", true), n("createdAt"), n("updatedAt"), n("deletedAt", true)))
        )),
        Section("bindings", listOf(Table("account_bindings", "bindings", listOf(s("profileId"), s("entryId"), s("accountId"), n("createdAt"))))),
        Section("remote", listOf(
            Table("remote_connections", "connections", listOf(s("id"), s("profileId"), Field("url", "url", Kind.URL), s("remoteProfileId"), b("skipTls"), n("syncedAt", true), b("truncated"), Field("lastFailure", "lastFailure", Kind.FAILURE, true), n("originalCount", true), s("authMode"), s("displayName", true))),
            Table("remote_accounts", "accounts", listOf(s("connectionId"), s("accountId"), s("name"), s("currency"), s("type"), s("value", true), s("valueType", true), s("updatedAt", true), n("cachedAt", true), b("stale"))),
            Table("remote_bindings", "bindings", listOf(s("profileId"), s("entryId"), s("connectionId"), s("accountId"))),
            Table("remote_selection", "selection", listOf(s("profileId"), s("connectionId"), n("generation")))
        ))
    )

    suspend fun export(context: Context, database: WalletDatabase, destination: File, appVersion: String,
                       createdAt: Long, settings: DataStore<Preferences>): PortableContainer.Manifest = exportChecked(
        context, database, destination, appVersion, createdAt,
        preferences = {
            val values = settings.data.first()
            PortablePreferences(
                values[CURRENT_PROFILE] ?: "default",
                values[HIDE_BALANCES] ?: false,
                values[PRIMARY_CURRENCY],
            )
        }, validate = { PortableRestorePrototype.preview(context, it) }
    )

    /** Fixture-only entry point: supplied values do not form a snapshot with a real DataStore. */
    @VisibleForTesting(otherwise = VisibleForTesting.NONE)
    suspend fun exportFixture(context: Context, database: WalletDatabase, destination: File, appVersion: String,
                       createdAt: Long, preferences: PortablePreferences): PortableContainer.Manifest = exportChecked(
        context, database, destination, appVersion, createdAt, { preferences }, {}
    )

    private suspend fun exportChecked(context: Context, database: WalletDatabase, destination: File,
                                      appVersion: String, createdAt: Long,
                                      preferences: suspend () -> PortablePreferences,
                                      validate: suspend (File) -> Unit): PortableContainer.Manifest {
        var created = false
        try {
            return withContext(Dispatchers.IO) {
                val manifest = DataSafetyCoordinator.locked {
                    val snapshotPreferences = preferences()
                    database.withTransaction {
                        val sql = database.openHelper.readableDatabase
                        require(sql.version == WALLET_SCHEMA_VERSION) { "Unsupported database schema" }
                        val paths = mutableListOf<String>()
                        sql.query("SELECT imagePath FROM faces").use { cursor ->
                            while (cursor.moveToNext()) {
                                val path = cursor.getString(0) ?: error("Missing image path")
                                if (path.isBlank()) continue
                                require(paths.size < MAX_ROWS)
                                paths.add(path)
                            }
                        }
                        val pinned = if (paths.isNotEmpty()) PinnedImageDirectory.open(File(context.filesDir, "card-faces")) else null
                        try {
                            val images = linkedMapOf<String, Pair<String, PinnedImageDirectory.Image>>()
                            paths.forEach { path ->
                                val file = File(path)
                                require(file.isAbsolute && checkNotNull(pinned).containsParent(file)) { "Invalid card image path" }
                                images.getOrPut(path) { UUID.randomUUID().toString() to pinned.snapshot(file.name) }
                            }
                            val counts = linkedMapOf<String, Int>()
                            sections.flatMap { it.tables }.forEach { table ->
                                sql.query("SELECT COUNT(*) FROM ${table.name}").use { cursor ->
                                    check(cursor.moveToFirst())
                                    val count = cursor.getLong(0)
                                    require(count in 0..MAX_ROWS.toLong()) { "Too many records in ${table.name}" }
                                    counts[table.name] = count.toInt()
                                }
                            }
                            counts["images"] = images.size
                            val entries = sections.map { section ->
                                PortableContainer.EntrySource("${PREFIX}data/${section.name}.json") {
                                    SectionInputStream(sql, section, images)
                                }
                            } + PortableContainer.EntrySource("${PREFIX}data/preferences.json") {
                                val bytes = ByteArrayOutputStream()
                                JsonWriter(OutputStreamWriter(bytes, StandardCharsets.UTF_8)).use { writer ->
                                    writer.beginObject().name("currentProfile").value(limitedString(snapshotPreferences.currentProfile))
                                        .name("hideBalances").value(snapshotPreferences.hideBalances)
                                        .name("primaryCurrency").apply {
                                            val code = snapshotPreferences.primaryCurrency
                                            if (code == null) nullValue() else value(limitedString(code))
                                        }
                                        .endObject()
                                }
                                ByteArrayInputStream(bytes.toByteArray())
                            } + images.values.map { (name, image) ->
                                PortableContainer.EntrySource("${PREFIX}images/$name") { checkNotNull(pinned).open(image) }
                            }
                            PortableContainer.write(destination, appVersion, createdAt, sql.version, counts, entries).also { created = true }
                        } finally { pinned?.close() }
                    }
                }
                validate(destination)
                manifest
            }
        } catch (failure: Throwable) {
            if (created) destination.delete()
            throw failure
        }
    }

    private class SectionInputStream(
        private val db: SupportSQLiteDatabase,
        private val section: Section,
        private val images: Map<String, Pair<String, PinnedImageDirectory.Image>>
    ) : InputStream() {
        private var tableIndex = -1
        private var cursor: Cursor? = null
        private var firstRow = true
        private var ended = false
        private var buffer = byteArrayOf()
        private var offset = 0

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) == -1) -1 else one[0].toInt() and 255
        }

        override fun read(bytes: ByteArray, start: Int, length: Int): Int {
            if (length == 0) return 0
            if (offset == buffer.size) {
                buffer = nextChunk() ?: return -1
                offset = 0
            }
            val count = minOf(length, buffer.size - offset)
            buffer.copyInto(bytes, start, offset, offset + count)
            offset += count
            return count
        }

        private fun nextChunk(): ByteArray? {
            if (ended) return null
            if (tableIndex == -1) { tableIndex = 0; openTable(); return ("{\"${section.tables[0].jsonName}\":[").toByteArray() }
            val active = requireNotNull(cursor)
            if (active.moveToNext()) {
                val table = section.tables[tableIndex]
                val bytes = ByteArrayOutputStream()
                JsonWriter(OutputStreamWriter(bytes, StandardCharsets.UTF_8)).use { writer ->
                    writer.beginObject()
                    table.fields.forEachIndexed { index, field ->
                        writer.name(field.key)
                        if (active.isNull(index)) {
                            require(field.nullable) { "Unexpected null in ${table.name}.${field.column}" }
                            writer.nullValue()
                        } else when (field.kind) {
                            Kind.STRING -> writer.value(limitedString(active.getString(index)))
                            Kind.LONG -> writer.value(active.getLong(index))
                            Kind.FLOAT -> writer.value(active.getDouble(index).also { require(it.isFinite()) })
                            Kind.BOOLEAN -> writer.value(when (active.getLong(index)) { 0L -> false; 1L -> true; else -> error("Invalid boolean") })
                            Kind.IMAGE -> {
                                val path = requireNotNull(active.getString(index))
                                writer.value(if (path.isBlank()) "" else requireNotNull(images[path]).first)
                            }
                            Kind.URL -> writer.value(checkedRemoteUrl(active.getString(index)))
                            Kind.FAILURE -> writer.value(active.getString(index).also { value ->
                                require(value == "ERROR" || com.shettydev.cardfolio.wealthfolio.WealthfolioException.Reason.entries.any { it.name == value })
                            })
                        }
                    }
                    writer.endObject()
                }
                val row = bytes.toByteArray()
                require(row.size <= MAX_ROW_BYTES)
                val prefix = if (firstRow) "" else ","
                firstRow = false
                return prefix.toByteArray() + row
            }
            active.close()
            cursor = null
            tableIndex++
            if (tableIndex == section.tables.size) { ended = true; return "]}".toByteArray() }
            openTable()
            return ("],\"${section.tables[tableIndex].jsonName}\":[").toByteArray()
        }

        private fun openTable() {
            val table = section.tables[tableIndex]
            val columns = table.fields.joinToString(",") { "`${it.column}`" }
            cursor = db.query("SELECT $columns FROM `${table.name}`")
            firstRow = true
        }
        override fun close() { cursor?.close(); cursor = null }
    }

    private fun limitedString(value: String): String {
        requireValidUnicode(value)
        require(value.toByteArray(StandardCharsets.UTF_8).size <= MAX_TEXT_BYTES) { "Text field too large" }
        return value
    }

    internal fun checkedRemoteUrl(value: String): String {
        val uri = URI(value)
        require(uri.scheme in setOf("http", "https") && uri.host != null && uri.userInfo == null && uri.query == null && uri.fragment == null) { "Remote URL has sensitive or unsupported components" }
        require(uri.rawPath in setOf("", "/", "/mcp", "/wealthfolio", "/wealthfolio/", "/wealthfolio/mcp")) { "Remote URL path is not supported" }
        return limitedString(value)
    }
}
