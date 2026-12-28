package com.fileapex.watch

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchStringsTest {
    private fun strings(folder: String): Map<String, String> {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$folder/strings.xml")).getElementsByTagName("string")
        return (0 until nodes.length).map { nodes.item(it) }
            .filter { it.attributes.getNamedItem("translatable")?.nodeValue != "false" }
            .associate { it.attributes.getNamedItem("name").nodeValue to it.textContent }
    }

    @Test
    fun everyLanguageHasEveryTextWithTheSamePlaceholders() {
        val english = strings("values")
        listOf("values-es", "values-zh-rCN").forEach { folder ->
            val other = strings(folder)
            assertEquals(folder, english.keys, other.keys)
            english.forEach { (key, text) ->
                assertEquals("$folder $key", Regex("%\\d\\$[sd]").findAll(text).map { it.value }.toSet(), Regex("%\\d\\$[sd]").findAll(other.getValue(key)).map { it.value }.toSet())
                assertTrue("$folder $key", other.getValue(key).isNotBlank())
            }
        }
    }
}
