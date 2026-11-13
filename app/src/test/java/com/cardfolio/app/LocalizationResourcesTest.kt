package com.cardfolio.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/**
 * Guards resource completeness without needing an Android runtime. Every shipped locale must
 * expose the same keys as the English base and the same format placeholders; the base folder stays
 * English apart from the language autonyms shown in the picker.
 */
class LocalizationResourcesTest {
    private fun folderFor(tag: String): String = when (tag) {
        "en" -> "values"
        "zh-CN" -> "values-zh"
        "zh-Hant" -> "values-b+zh+Hant"
        else -> "values-$tag"
    }

    private val localeFolders = AppLanguage.entries.mapNotNull { it.languageTag }.map(::folderFor).distinct()

    private fun resourceDir(name: String): File {
        val direct = File("src/main/res/$name")
        return if (direct.isDirectory) direct else File("app/src/main/res/$name")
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
            assertEquals("Keys differ for $folder", english.keys.sorted(), localized.keys.sorted())
        }
    }

    @Test fun formatPlaceholdersMatchPerKey() {
        val english = readFolder("values")
        localeFolders.filter { it != "values" }.forEach { folder ->
            val localized = readFolder(folder)
            english.forEach { (key, element) ->
                assertEquals(
                    "Placeholders differ for $key in $folder",
                    placeholders(element),
                    placeholders(localized.getValue(key)),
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
        listOf("values-zh", "values-b+zh+Hant", "values-ja", "values-ko").forEach { folder ->
            val localized = readFolder(folder)
            english.filterValues { it.tagName == "plurals" }.keys.forEach { key ->
                assertEquals("$key must only use other in $folder", setOf("other"), quantities(localized.getValue(key)))
            }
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
        val direct = File("src/main/res/xml/locales_config.xml")
        val file = if (direct.isFile) direct else File("app/src/main/res/xml/locales_config.xml")
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val locales = document.getElementsByTagName("locale")
        val declared = (0 until locales.length)
            .map { (locales.item(it) as Element).getAttribute("android:name") }
            .toSet()
        val expected = AppLanguage.entries.mapNotNull { it.languageTag }.toSet()
        assertEquals(expected, declared)
    }
}
