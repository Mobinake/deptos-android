package com.deptos.android.core.i18n

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class StringsParityTest {
    private data class ParsedStrings(
        val strings: Set<String>,
        val plurals: Map<String, Set<String>>,
        val duplicates: List<String>,
    )

    private fun resDir(): File {
        val candidates = listOf(File("src/main/res"), File("app/src/main/res"))
        return candidates.firstOrNull { File(it, "values/strings.xml").isFile }
            ?: error("No se encontró values/strings.xml; cwd=${File("").absolutePath}")
    }

    private fun parse(file: File): ParsedStrings {
        val document = DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(file)
        val root = document.documentElement
        val nodes = root.childNodes
        val names = mutableListOf<String>()
        val strings = mutableSetOf<String>()
        val plurals = mutableMapOf<String, Set<String>>()
        for (index in 0 until nodes.length) {
            val element = nodes.item(index) as? Element ?: continue
            val name = element.getAttribute("name")
            names += name
            when (element.tagName) {
                "string" -> strings += name
                "plurals" -> {
                    val quantities = mutableSetOf<String>()
                    val items = element.childNodes
                    for (itemIndex in 0 until items.length) {
                        val item = items.item(itemIndex) as? Element ?: continue
                        if (item.tagName == "item") quantities += item.getAttribute("quantity")
                    }
                    plurals[name] = quantities
                }
            }
        }
        val duplicates = names.groupingBy { it }.eachCount().filterValues { it > 1 }.keys.toList()
        return ParsedStrings(strings, plurals, duplicates)
    }

    private fun valuesEs(): ParsedStrings = parse(File(resDir(), "values/strings.xml"))

    private fun valuesPt(): ParsedStrings = parse(File(resDir(), "values-pt/strings.xml"))

    @Test
    fun `values-pt tiene exactamente las mismas claves que values`() {
        val spanish = valuesEs()
        val portuguese = valuesPt()
        val missingInPortuguese = spanish.strings - portuguese.strings
        val extraInPortuguese = portuguese.strings - spanish.strings

        assertEquals("Faltan claves en values-pt/strings.xml", emptySet<String>(), missingInPortuguese)
        assertEquals("Sobran claves en values-pt/strings.xml", emptySet<String>(), extraInPortuguese)
    }

    @Test
    fun `ninguno de los dos archivos tiene claves duplicadas`() {
        assertTrue("Claves duplicadas en values: ${valuesEs().duplicates}", valuesEs().duplicates.isEmpty())
        assertTrue("Claves duplicadas en values-pt: ${valuesPt().duplicates}", valuesPt().duplicates.isEmpty())
    }

    @Test
    fun `los plurals tienen las mismas claves y cantidades en ambos idiomas`() {
        val spanish = valuesEs()
        val portuguese = valuesPt()

        assertEquals("Plurals distintos", spanish.plurals.keys, portuguese.plurals.keys)
        spanish.plurals.forEach { (name, quantities) ->
            assertEquals("Cantidades distintas en plurals $name", quantities, portuguese.plurals[name])
        }
    }

    @Test
    fun `values-pt no deja textos vacios`() {
        val file = File(resDir(), "values-pt/strings.xml")
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = document.documentElement.childNodes
        val empty = mutableListOf<String>()
        for (index in 0 until nodes.length) {
            val element = nodes.item(index) as? Element ?: continue
            val name = element.getAttribute("name")
            when (element.tagName) {
                "string" -> if (element.textContent.isBlank()) empty += name
                "plurals" -> {
                    val items = element.childNodes
                    for (itemIndex in 0 until items.length) {
                        val item = items.item(itemIndex) as? Element ?: continue
                        if (item.tagName == "item" && item.textContent.isBlank()) empty += "$name/${item.getAttribute("quantity")}"
                    }
                }
            }
        }
        assertEquals("Textos vacíos en values-pt", emptyList<String>(), empty)
    }
}
