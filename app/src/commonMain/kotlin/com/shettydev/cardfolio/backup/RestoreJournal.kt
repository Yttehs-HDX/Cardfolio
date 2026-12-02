package com.shettydev.cardfolio.backup
import com.shettydev.cardfolio.closeAfter

import com.shettydev.cardfolio.PlatformServices
import okio.Path
import okio.use

internal data class PendingRestore(
    val newImages: List<String>,
    val oldImages: List<String>,
    val oldConnections: List<String>,
    val preferences: PortablePreferences,
    val previousPreferences: PortablePreferences,
    val fingerprints: Map<String, String>,
)

/** Durable description of a workspace restore that has not finished settling. */
internal object RestoreJournal {
    private const val NAME = "restore-journal.json"
    private const val VERSION = 1
    private const val MAX_ENTRIES = 50_000
    private const val MAX_STRING = 4096

    fun file(platform: PlatformServices): Path = PortableFiles.path("${platform.filesDir}/$NAME")

    fun write(platform: PlatformServices, pending: PendingRestore) {
        require(pending.newImages.size <= MAX_ENTRIES && pending.oldImages.size <= MAX_ENTRIES && pending.oldConnections.size <= MAX_ENTRIES)
        require(pending.fingerprints.size <= MAX_ENTRIES)
        val target = file(platform)
        val temporary = PortableFiles.tempFile(platform, "restore-journal-", ".tmp", platform.filesDir)
        try {
            PortableFiles.sink(temporary).closeAfter { output ->
                val writer = PortableJsonWriter(output)
                writer.beginObject()
                writer.name("version").value(VERSION)
                writer.name("newImages").writeStrings(pending.newImages)
                writer.name("oldImages").writeStrings(pending.oldImages)
                writer.name("oldConnections").writeStrings(pending.oldConnections)
                writer.name("preferences").writePreferences(pending.preferences)
                writer.name("previousPreferences").writePreferences(pending.previousPreferences)
                writer.name("fingerprints").beginObject()
                pending.fingerprints.entries.sortedBy { it.key }.associate { it.key to it.value }.forEach { (table, value) -> writer.name(table).value(limited(value)) }
                writer.endObject()
                writer.endObject()
                writer.flush()
                platform.syncFile(temporary.toString())
            }
            platform.atomicMove(temporary.toString(), target.toString())
            platform.syncDirectory(platform.filesDir)
        } catch (failure: Throwable) {
            PortableFiles.delete(temporary)
            throw failure
        }
    }

    /** Returns null when no restore was interrupted. Malformed journals are left for the caller to report. */
    fun read(platform: PlatformServices): PendingRestore? {
        val file = file(platform)
        if (!PortableFiles.fileSystem.exists(file)) return null
        val reader = PortableJsonReader(PortableFiles.source(file), MAX_STRING)
        return reader.closeAfter {
            var version: Int? = null
            var newImages: List<String>? = null
            var oldImages: List<String>? = null
            var oldConnections: List<String>? = null
            var preferences: PortablePreferences? = null
            var previousPreferences: PortablePreferences? = null
            var fingerprints: Map<String, String>? = null
            val seen = mutableSetOf<String>()
            it.beginObject()
            while (it.hasNext()) {
                val name = it.nextName()
                require(seen.add(name)) { "Duplicate journal field" }
                when (name) {
                    "version" -> version = it.nextLong().also { value -> require(value in Int.MIN_VALUE..Int.MAX_VALUE) }.toInt()
                    "newImages" -> newImages = readStrings(it)
                    "oldImages" -> oldImages = readStrings(it)
                    "oldConnections" -> oldConnections = readStrings(it)
                    "preferences" -> preferences = readPreferences(it)
                    "previousPreferences" -> previousPreferences = readPreferences(it)
                    "fingerprints" -> {
                        val values = linkedMapOf<String, String>()
                        it.beginObject()
                        while (it.hasNext()) {
                            val table = it.nextName()
                            require(table !in values && values.size < MAX_ENTRIES)
                            values[table] = limited(it.nextString())
                        }
                        it.endObject()
                        fingerprints = values
                    }
                    else -> error("Unknown journal field")
                }
            }
            it.endObject()
            it.requireEndDocument()
            require(version == VERSION) { "Unsupported restore journal" }
            PendingRestore(
                newImages = requireNotNull(newImages),
                oldImages = requireNotNull(oldImages),
                oldConnections = requireNotNull(oldConnections),
                preferences = requireNotNull(preferences),
                previousPreferences = requireNotNull(previousPreferences),
                fingerprints = requireNotNull(fingerprints),
            )
        }
    }

    /** @return true when no journal remains. */
    fun clear(platform: PlatformServices): Boolean {
        val file = file(platform)
        if (!PortableFiles.fileSystem.exists(file)) return true
        return try {
            PortableFiles.fileSystem.delete(file)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun PortableJsonWriter.writeStrings(values: List<String>) {
        beginArray()
        values.forEach { value(limited(it)) }
        endArray()
    }

    private fun readStrings(reader: PortableJsonReader): List<String> {
        val values = mutableListOf<String>()
        reader.beginArray()
        while (reader.hasNext()) {
            require(values.size < MAX_ENTRIES) { "Restore journal is too large" }
            values.add(limited(reader.nextString()))
        }
        reader.endArray()
        return values
    }

    private fun PortableJsonWriter.writePreferences(preferences: PortablePreferences) {
        beginObject()
        name("currentProfile").value(limited(preferences.currentProfile))
        name("hideBalances").value(preferences.hideBalances)
        name("primaryCurrency").apply {
            val code = preferences.primaryCurrency
            if (code == null) nullValue() else value(limited(code))
        }
        endObject()
    }

    private fun readPreferences(reader: PortableJsonReader): PortablePreferences {
        var current: String? = null
        var hidden: Boolean? = null
        var primary: String? = null
        val seen = mutableSetOf<String>()
        reader.beginObject()
        while (reader.hasNext()) {
            val name = reader.nextName()
            require(seen.add(name)) { "Duplicate preference field" }
            when (name) {
                "currentProfile" -> current = limited(reader.nextString())
                "hideBalances" -> hidden = reader.nextBoolean()
                "primaryCurrency" -> primary = if (reader.peek() == PortableJsonToken.NULL) {
                    reader.nextNull()
                    null
                } else {
                    limited(reader.nextString())
                }
                else -> error("Unknown preference field")
            }
        }
        reader.endObject()
        return PortablePreferences(requireNotNull(current), requireNotNull(hidden), primary)
    }

    private fun limited(value: String): String {
        requireValidUnicode(value)
        require(value.length <= MAX_STRING) { "Restore journal entry is too large" }
        return value
    }
}
