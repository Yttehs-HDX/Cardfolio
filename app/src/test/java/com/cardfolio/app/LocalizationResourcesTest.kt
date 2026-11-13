package com.cardfolio.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/**
 * Guards resource completeness without needing an Android runtime. Both language folders must
 * expose the same keys and the same format placeholders; the base folder stays English apart from
 * the Chinese language autonym.
 */
class LocalizationResourcesTest {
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

    @Test fun englishAndChineseKeysMatch() {
        val english = readFolder("values")
        val chinese = readFolder("values-zh")
        assertEquals(english.keys.sorted(), chinese.keys.sorted())
    }

    @Test fun formatPlaceholdersMatchPerKey() {
        val english = readFolder("values")
        val chinese = readFolder("values-zh")
        english.forEach { (key, element) ->
            assertEquals("Placeholders differ for $key", placeholders(element), placeholders(chinese.getValue(key)))
        }
    }

    @Test fun baseResourcesStayEnglishApartFromTheLanguageAutonym() {
        val english = readFolder("values")
        english.forEach { (key, element) ->
            if (key == "language_chinese") return@forEach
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
}
