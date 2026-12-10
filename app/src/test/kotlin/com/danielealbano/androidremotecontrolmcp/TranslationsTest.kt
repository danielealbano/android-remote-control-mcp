package com.danielealbano.androidremotecontrolmcp

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Guards the translations of the app's text by reading the string files only, every language at once: each
 * translation covers its English source and nothing else, keeps the placeholders of every string, and escapes what
 * Android would otherwise drop or refuse. A wrong placeholder crashes the screen that formats the string.
 */
@DisplayName("Translations")
class TranslationsTest {
    @Test
    fun `every language translates every string of its source, and only translatable ones`() {
        forEachTranslation { source, locale, translation ->
            val sourceTranslatable = source.filterValues { it.translatable }.keys
            val extra = translation.keys - sourceTranslatable
            assertTrue(extra.isEmpty()) { "$locale has strings its source does not translate: $extra" }
            if (locale.dirName !in OVERRIDE_ONLY_LOCALES) {
                val missing = sourceTranslatable - translation.keys
                assertTrue(missing.isEmpty()) { "$locale misses $missing" }
            }
        }
    }

    @Test
    fun `every translation keeps the placeholders of its source`() {
        forEachTranslation { source, locale, translation ->
            translation.forEach { (name, entry) ->
                if (entry.plural) {
                    checkPluralPlaceholders("$locale $name", source.getValue(name), entry)
                } else {
                    assertEquals(placeholders(source.getValue(name).text), placeholders(entry.text)) {
                        "$locale $name placeholders"
                    }
                }
            }
        }
    }

    @Test
    fun `every translation escapes apostrophes and quotes`() {
        forEachTranslation { _, locale, translation ->
            translation.forEach { (name, entry) ->
                entry.items.values.forEach { text ->
                    assertTrue(!UNESCAPED_APOSTROPHE.containsMatchIn(text)) { "$locale $name has a bare ': $text" }
                    assertTrue(!UNESCAPED_QUOTE.containsMatchIn(text)) { "$locale $name has an unescaped \": $text" }
                }
            }
        }
    }

    @Test
    fun `every language of the app has its files in every build that overrides the main strings`() {
        val main = localeDirs(SourceSet.MAIN).map { it.name }.toSet()
        val gms = localeDirs(SourceSet.GMS).map { it.name }.toSet()

        assertEquals(main - OVERRIDE_ONLY_LOCALES, gms - OVERRIDE_ONLY_LOCALES) { "main and gms differ in languages" }
    }

    /** A source set of the app with its own string resources. */
    private enum class SourceSet(
        val resDir: String,
    ) {
        MAIN("src/main/res"),
        GMS("src/gms/res"),
    }

    /** A translation of [sourceSet] in the `values-*` folder [dirName]. */
    private data class Locale(
        val sourceSet: SourceSet,
        val dirName: String,
    ) {
        override fun toString(): String = "${sourceSet.name.lowercase()}/$dirName"
    }

    /** A string, or a plural with its [items] by quantity (a plain string has the single item `""`). */
    private data class Entry(
        val translatable: Boolean,
        val plural: Boolean,
        val items: Map<String, String>,
    ) {
        val text: String get() = items.getValue("")
    }

    // The "other" form keeps every placeholder; a form for one item may leave the number out ("a request")
    private fun checkPluralPlaceholders(
        what: String,
        english: Entry,
        translation: Entry,
    ) {
        val expected = placeholders(english.items.getValue("other"))
        val other = translation.items["other"] ?: fail("$what has no 'other' plural form")

        assertEquals(expected, placeholders(other)) { "$what[other] placeholders" }
        translation.items.forEach { (quantity, text) ->
            val found = placeholders(text)
            assertTrue(expected.entries.containsAll(found.entries)) { "$what[$quantity] has $found, not in $expected" }
        }
    }

    private fun forEachTranslation(check: (Map<String, Entry>, Locale, Map<String, Entry>) -> Unit) {
        SourceSet.entries.forEach { sourceSet ->
            val source = entries(File(resDir(sourceSet), "values/strings.xml"))
            localeDirs(sourceSet).forEach { dir ->
                check(source, Locale(sourceSet, dir.name), entries(File(dir, "strings.xml")))
            }
        }
    }

    private fun localeDirs(sourceSet: SourceSet): List<File> =
        resDir(sourceSet)
            .listFiles { dir -> dir.isDirectory && dir.name.startsWith("values-") && File(dir, "strings.xml").isFile }
            .orEmpty()
            .sortedBy { it.name }

    private fun resDir(sourceSet: SourceSet): File =
        listOf(File(sourceSet.resDir), File("app", sourceSet.resDir)).firstOrNull { it.isDirectory }
            ?: fail("${sourceSet.resDir} not found from ${File(".").absolutePath}")

    private fun entries(file: File): Map<String, Entry> {
        val root =
            DocumentBuilderFactory
                .newInstance()
                .newDocumentBuilder()
                .parse(file)
                .documentElement
        val children = root.childNodes
        return (0 until children.length)
            .map { children.item(it) }
            .filterIsInstance<Element>()
            .associate { element ->
                val translatable = element.getAttribute("translatable") != "false"
                val name = element.getAttribute("name")
                when (element.tagName) {
                    "plurals" -> {
                        val items = element.getElementsByTagName("item")
                        name to
                            Entry(
                                translatable,
                                plural = true,
                                items =
                                    (0 until items.length).associate {
                                        val item = items.item(it) as Element
                                        item.getAttribute("quantity") to item.textContent
                                    },
                            )
                    }

                    else -> {
                        name to Entry(translatable, plural = false, items = mapOf("" to element.textContent))
                    }
                }
            }
    }

    // The format specifiers of a string, with their count: %1$s, %2$d, %1$.4f, %%
    private fun placeholders(text: String): Map<String, Int> =
        PLACEHOLDER
            .findAll(text)
            .map { it.value }
            .groupingBy { it }
            .eachCount()

    private companion object {
        /** Languages that only override the few words that differ from their parent language. */
        val OVERRIDE_ONLY_LOCALES = setOf("values-fr-rCA", "values-zh-rHK")

        val PLACEHOLDER = Regex("""%%|%\d+\$[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z]""")

        // Android drops an unescaped double quote and refuses an unescaped apostrophe
        val UNESCAPED_APOSTROPHE = Regex("""(?<!\\)'""")
        val UNESCAPED_QUOTE = Regex("""(?<!\\)"""")
    }
}
