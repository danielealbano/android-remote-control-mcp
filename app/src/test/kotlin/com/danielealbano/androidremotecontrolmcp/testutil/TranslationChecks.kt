package com.danielealbano.androidremotecontrolmcp.testutil

import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The checks of a translation of the app's strings against its English source: it translates every translatable
 * string and nothing else, keeps the format specifiers of every string and plural form, and escapes what Android
 * would otherwise drop or refuse. A wrong specifier crashes the screen that formats the string.
 */
object TranslationChecks {
    /** A string, or a plural with its [items] by quantity (a plain string has the single item `""`). */
    data class Entry(
        val translatable: Boolean,
        val plural: Boolean,
        val items: Map<String, String>,
    )

    /** The entries of a `strings.xml` [file], by name. */
    fun parse(file: File): Map<String, Entry> = parse(file.readText())

    /** The entries of the `strings.xml` content [xml], by name. */
    fun parse(xml: String): Map<String, Entry> {
        val root = documentBuilder().parse(xml.byteInputStream()).documentElement
        val children = root.childNodes
        return (0 until children.length)
            .map { children.item(it) }
            .filterIsInstance<Element>()
            .associate { element -> element.getAttribute("name") to entryOf(element) }
    }

    /**
     * What is wrong with [translation], the strings of [language], against [source]. A language that only overrides
     * the words that differ from its parent language ([overrideOnly]) may leave strings out.
     */
    fun problems(
        source: Map<String, Entry>,
        language: String,
        translation: Map<String, Entry>,
        overrideOnly: Boolean = false,
    ): List<String> {
        val translatable = source.filterValues { it.translatable }
        val problems = mutableListOf<String>()
        (translation.keys - translatable.keys).forEach { problems += "$language: $it is not a translatable string" }
        if (!overrideOnly) {
            (translatable.keys - translation.keys).forEach { problems += "$language: $it is missing" }
        }
        translation.filterKeys { it in translatable }.forEach { (name, entry) ->
            problems += entryProblems("$language: $name", translatable.getValue(name), entry)
        }
        return problems
    }

    /**
     * The full translations of the main strings ([mainLanguages], `values-*` folder names) without their gms strings
     * ([gmsLanguages]), which the gms build would show in English; [overrideOnly] languages need no gms file.
     */
    fun languagesMissingGms(
        mainLanguages: Set<String>,
        gmsLanguages: Set<String>,
        overrideOnly: Set<String>,
    ): Set<String> = mainLanguages - overrideOnly - gmsLanguages

    /**
     * The strings a language that only overrides some strings overrides in main ([mainOverride]) but not in gms
     * ([gmsOverride]), among the ones gms has its own text of ([gmsSource]): the gms build would show its main text.
     */
    fun gmsOverridesMissing(
        mainOverride: Map<String, Entry>,
        gmsSource: Map<String, Entry>,
        gmsOverride: Map<String, Entry>,
    ): Set<String> = (mainOverride.keys intersect gmsSource.keys) - gmsOverride.keys

    private fun entryProblems(
        what: String,
        english: Entry,
        translation: Entry,
    ): List<String> {
        if (english.plural != translation.plural) {
            val kinds = listOf(english, translation).map { if (it.plural) "a plural" else "a string" }
            return listOf("$what is ${kinds[1]} where the source has ${kinds[0]}")
        }
        val problems = mutableListOf<String>()
        // Every form shows a number, also "one", which covers 21, 31... in Russian and 0 in French
        val expected = specifiers(english.items.getValue(if (english.plural) "other" else ""))
        if (english.plural && "other" !in translation.items) problems += "$what has no 'other' form"
        translation.items.forEach { (quantity, text) ->
            val form = if (english.plural) "$what[$quantity]" else what
            val found = specifiers(text)
            if (found != expected) problems += "$form has the specifiers $found instead of $expected"
            if (BARE_APOSTROPHE.containsMatchIn(text)) problems += "$form has an apostrophe without a backslash"
            if (BARE_QUOTE.containsMatchIn(text)) problems += "$form has a double quote without a backslash"
        }
        return problems
    }

    private fun entryOf(element: Element): Entry {
        val translatable = element.getAttribute("translatable") != "false"
        if (element.tagName != "plurals") {
            return Entry(translatable, plural = false, items = mapOf("" to element.textContent))
        }
        val items = element.getElementsByTagName("item")
        return Entry(
            translatable,
            plural = true,
            items =
                (0 until items.length).associate {
                    val item = items.item(it) as Element
                    item.getAttribute("quantity") to item.textContent
                },
        )
    }

    // A parser that refuses a DOCTYPE, so a contributed file cannot pull in external entities
    private fun documentBuilder() =
        DocumentBuilderFactory
            .newInstance()
            .apply {
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                isExpandEntityReferences = false
            }.newDocumentBuilder()

    // Every % sequence with its count: %1$s, %2$d, %1$.4f, %%, and also %s, %d or a stray % a translation added
    private fun specifiers(text: String): Map<String, Int> =
        SPECIFIER
            .findAll(text)
            .map { it.value }
            .groupingBy { it }
            .eachCount()

    private val SPECIFIER = Regex("""%(?:%|\d+\$[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z]|[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z]|.?)""")

    // An even number of backslashes, none included, leaves the next character unescaped
    private val BARE_APOSTROPHE = Regex("""(?<!\\)(?:\\\\)*'""")
    private val BARE_QUOTE = Regex("""(?<!\\)(?:\\\\)*"""")
}
