package com.shettydev.cardfolio.backup

import android.content.Context
import android.system.Os
import android.system.OsConstants
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Durable description of a workspace restore that has not finished settling.
 *
 * It is written before any image or row changes and removed only after the
 * committed workspace has no unreferenced staged images, no credentials for
 * replaced connections, and the restored preferences are applied. A process
 * death at any point can therefore be completed on the next app start.
 */
internal data class PendingRestore(
    val newImages: List<String>,
    val oldImages: List<String>,
    val oldConnections: List<String>,
    val preferences: PortablePreferences,
    val previousPreferences: PortablePreferences,
    val fingerprints: Map<String, String>
)

internal object RestoreJournal {
    private const val NAME = "restore-journal.json"
    private const val VERSION = 1
    private const val MAX_ENTRIES = 50_000
    private const val MAX_STRING = 4096

    internal fun file(context: Context): File = File(context.filesDir, NAME)

    fun write(context: Context, pending: PendingRestore) {
        val target = file(context)
        val temporary = File.createTempFile("restore-journal-", ".tmp", context.filesDir)
        try {
            val document = JsonObject().apply {
                addProperty("version", VERSION)
                add("newImages", strings(pending.newImages))
                add("oldImages", strings(pending.oldImages))
                add("oldConnections", strings(pending.oldConnections))
                add("preferences", JsonObject().apply {
                    addProperty("currentProfile", pending.preferences.currentProfile)
                    addProperty("hideBalances", pending.preferences.hideBalances)
                    addProperty("primaryCurrency", pending.preferences.primaryCurrency)
                })
                add("previousPreferences", JsonObject().apply {
                    addProperty("currentProfile", pending.previousPreferences.currentProfile)
                    addProperty("hideBalances", pending.previousPreferences.hideBalances)
                    addProperty("primaryCurrency", pending.previousPreferences.primaryCurrency)
                })
                add("fingerprints", JsonObject().apply {
                    pending.fingerprints.forEach { (table, value) -> addProperty(table, value) }
                })
            }
            FileOutputStream(temporary).use { output ->
                output.write(document.toString().toByteArray(StandardCharsets.UTF_8))
                output.fd.sync()
            }
            try {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            fsyncDirectory(context.filesDir)
        } catch (failure: Throwable) {
            temporary.delete()
            throw failure
        }
    }

    /** Returns null when no restore was interrupted. Malformed journals are left for the caller to report. */
    fun read(context: Context): PendingRestore? {
        val file = file(context)
        if (!file.isFile) return null
        val document = JsonParser.parseString(file.readText(StandardCharsets.UTF_8)).asJsonObject
        require(document.get("version")?.asInt == VERSION) { "Unsupported restore journal" }
        fun list(name: String): List<String> {
            val array = document.getAsJsonArray(name)
            require(array.size() <= MAX_ENTRIES) { "Restore journal is too large" }
            return array.map { element ->
                element.asString.also { require(it.length <= MAX_STRING) { "Restore journal entry is too large" } }
            }
        }
        fun preferences(name: String): PortablePreferences {
            val values = document.getAsJsonObject(name)
            return PortablePreferences(
                requireNotNull(values.get("currentProfile")).asString,
                requireNotNull(values.get("hideBalances")).asBoolean,
                values.get("primaryCurrency")?.takeIf { !it.isJsonNull }?.asString,
            )
        }
        val fingerprintValues = document.getAsJsonObject("fingerprints")
        return PendingRestore(
            newImages = list("newImages"),
            oldImages = list("oldImages"),
            oldConnections = list("oldConnections"),
            preferences = preferences("preferences"),
            previousPreferences = preferences("previousPreferences"),
            fingerprints = fingerprintValues.keySet().associateWith { table -> fingerprintValues.get(table).asString }
        )
    }

    /** @return true when no journal remains. */
    fun clear(context: Context): Boolean {
        val file = file(context)
        return !file.exists() || file.delete()
    }

    private fun strings(values: List<String>) =
        com.google.gson.JsonArray().apply { values.forEach { add(it) } }

    private fun fsyncDirectory(directory: File) {
        val fd = Os.open(directory.absolutePath, OsConstants.O_RDONLY, 0)
        try { Os.fsync(fd) } finally { Os.close(fd) }
    }
}
