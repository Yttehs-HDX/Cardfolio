package com.shettydev.cardfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/**
 * Guards resource completeness without needing an Android runtime. Every full locale must expose
 * the same keys as the English base and the same format placeholders. Regional overlays (en-GB,
 * en-AU) may contain only the keys that differ, because Android falls back to the English base.
 */
class LocalizationResourcesTest {
    private fun folderFor(tag: String): String = when (tag) {
        "en-US" -> "values"
        "en-GB" -> "values-en-rGB"
        "en-AU" -> "values-en-rAU"
        "zh-CN", "zh-SG" -> "values-zh"
        "zh-TW" -> "values-zh-rTW"
        "zh-HK" -> "values-zh-rHK"
        else -> "values-$tag"
    }

    private val localeFolders = AppLanguage.entries.mapNotNull { it.languageTag }.map(::folderFor).distinct()
    private val overlayFolders = setOf("values-en-rGB", "values-en-rAU")

    private fun resourceDir(name: String): File {
        val direct = File("src/androidMain/res/$name")
        return if (direct.isDirectory) direct else File("app/src/androidMain/res/$name")
    }

    private fun readFolder(name: String): Map<String, Element> {
        val result = linkedMapOf<String, Element>()
        resourceDir(name).listFiles { file -> file.extension == "xml" }?.sortedBy { it.name }?.forEach { file ->
            val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val nodes = document.documentElement.childNodes
            for (index in 0 until nodes.length) {
                val element = nodes.item(index) as? Element ?: continue
                if (element.tagName != "string" && element.tagName != "plurals") continue
                val key = element.getAttribute("name")
                check(result.put(key, element) == null) { "Duplicate resource key $key in ${file.name}" }
            }
        }
        return result
    }

    private fun placeholders(element: Element): Set<String> {
        val texts = if (element.tagName == "plurals") {
            val items = element.getElementsByTagName("item")
            (0 until items.length).map { (items.item(it) as Element).textContent }
        } else {
            listOf(element.textContent)
        }
        return texts.flatMap { text ->
            Regex("%(?:(\\d+)\\$)?([sd])").findAll(text).map { it.value }.toList()
        }.toSet()
    }

    private fun quantities(element: Element): Set<String> {
        if (element.tagName != "plurals") return emptySet()
        val items = element.getElementsByTagName("item")
        return (0 until items.length).mapTo(mutableSetOf()) { (items.item(it) as Element).getAttribute("quantity") }
    }

    @Test fun everyLocaleExposesTheSameKeys() {
        val english = readFolder("values")
        localeFolders.filter { it != "values" }.forEach { folder ->
            assertTrue("Missing resource folder for $folder", resourceDir(folder).isDirectory)
            val localized = readFolder(folder)
            if (folder in overlayFolders) {
                assertTrue("$folder must override at least one key", localized.isNotEmpty())
                assertTrue("$folder contains keys absent from base", english.keys.containsAll(localized.keys))
            } else {
                assertEquals("Keys differ for $folder", english.keys.sorted(), localized.keys.sorted())
            }
        }
    }

    @Test fun formatPlaceholdersMatchPerKey() {
        val english = readFolder("values")
        localeFolders.filter { it != "values" }.forEach { folder ->
            val localized = readFolder(folder)
            localized.forEach { (key, element) ->
                val base = english[key]
                assertTrue("Unknown key $key in $folder", base != null)
                assertEquals(
                    "Placeholders differ for $key in $folder",
                    placeholders(base!!),
                    placeholders(element),
                )
            }
        }
    }

    @Test fun pluralQuantitiesFitEachLanguage() {
        val english = readFolder("values")
        // English, Spanish, French and German distinguish singular from plural.
        listOf("values", "values-es", "values-fr", "values-de").forEach { folder ->
            english.filterValues { it.tagName == "plurals" }.forEach { (key, _) ->
                assertEquals("$key needs one/other in $folder", setOf("one", "other"), quantities(readFolder(folder).getValue(key)))
            }
        }
        // Chinese, Japanese and Korean use a single plural form.
        listOf("values-zh", "values-zh-rTW", "values-zh-rHK", "values-ja", "values-ko").forEach { folder ->
            val localized = readFolder(folder)
            english.filterValues { it.tagName == "plurals" }.keys.forEach { key ->
                assertEquals("$key must only use other in $folder", setOf("other"), quantities(localized.getValue(key)))
            }
        }
    }

    @Test fun englishVariantsUseBritishSpellings() {
        listOf("values-en-rGB", "values-en-rAU").forEach { folder ->
            val localized = readFolder(folder)
            assertEquals("Colour scheme", localized.getValue("settings_color_scheme").textContent)
            assertEquals("Current colour", localized.getValue("state_current_color").textContent)
            assertEquals("Text colour", localized.getValue("editor_text_color").textContent)
            assertEquals("Centre", localized.getValue("editor_align_center").textContent)
            assertEquals(
                "Dynamic colour on Android 12 and later",
                localized.getValue("color_dynamic_description").textContent,
            )
        }
    }

    @Test fun baseResourcesStayEnglishApartFromTheLanguageAutonyms() {
        val english = readFolder("values")
        english.forEach { (key, element) ->
            if (key.startsWith("language_")) return@forEach
            val text = element.textContent
            assertFalse("CJK text leaked into base resource $key: $text", text.any { it in '\u4E00'..'\u9FFF' })
        }
    }

    @Test fun resourceKeysAreUsableAndroidNames() {
        val pattern = Regex("[a-z][a-z0-9_]*")
        readFolder("values").keys.forEach { key ->
            assertTrue("Invalid resource key $key", pattern.matches(key))
        }
    }

    @Test fun localeConfigListsEverySupportedLanguage() {
        val direct = File("src/androidMain/res/xml/locales_config.xml")
        val file = if (direct.isFile) direct else File("app/src/androidMain/res/xml/locales_config.xml")
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val locales = document.getElementsByTagName("locale")
        val declared = (0 until locales.length)
            .map { (locales.item(it) as Element).getAttribute("android:name") }
            .toSet()
        val expected = AppLanguage.entries.mapNotNull { it.languageTag }.toSet()
        assertEquals(expected, declared)
    }
}
