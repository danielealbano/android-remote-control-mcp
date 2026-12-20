package com.danielealbano.androidremotecontrolmcp.testutil

/**
 * The words a regional glossary (`translations/glossary/<code>.csv`, such as zh-HK.csv) replaces, read from the
 * "instead of" comments of its developer_comments column, and the strings of the regional language that still show
 * one of them: a regional language overrides only some strings, so every other one shows its parent's words.
 */
object RegionalGlossary {
    /** The rows of the CSV [text], header first (RFC 4180: quoted fields may hold commas, doubled quotes, newlines). */
    fun rows(text: String): List<List<String>> {
        val reader = CsvReader(text)
        return generateSequence { reader.nextRow() }.toList()
    }

    /** The parent's words the glossary CSV [text] replaces: each "instead of a/b" comment gives a and b. */
    fun replacedWords(text: String): List<String> {
        val rows = rows(text)
        val column = rows.first().indexOf("developer_comments")
        return rows
            .drop(1)
            .mapNotNull { INSTEAD_OF.find(it[column])?.groupValues?.get(1) }
            .flatMap { it.split("/") }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    /**
     * The strings a regional language shows (its [override], else its [parent]'s) that still hold one of [words],
     * compared without case, as "name: word".
     */
    fun wordsLeft(
        parent: Map<String, TranslationChecks.Entry>,
        override: Map<String, TranslationChecks.Entry>,
        words: List<String>,
    ): List<String> =
        parent.flatMap { (name, entry) ->
            val shown = override[name] ?: entry
            words
                .filter { word -> shown.items.values.any { it.contains(word, ignoreCase = true) } }
                .map { "$name: $it" }
        }

    private val INSTEAD_OF = Regex("""^instead of ([^;]+)""")

    /** Reads the rows of a CSV text one after another. */
    private class CsvReader(
        private val text: String,
    ) {
        private var i = 0

        /** The next row, or null at the end of the text. */
        fun nextRow(): List<String>? {
            if (i >= text.length) return null
            val row = mutableListOf(nextField())
            while (text.getOrNull(i) == ',') {
                i++
                row += nextField()
            }
            if (text.getOrNull(i) == '\r') i++
            if (text.getOrNull(i) == '\n') i++
            return row
        }

        private fun nextField(): String = if (text.getOrNull(i) == '"') quotedField() else plainField()

        private fun plainField(): String {
            val start = i
            while (i < text.length && text[i] !in ",\r\n") i++
            return text.substring(start, i)
        }

        // Up to the quote that closes the field, a doubled quote being one quote of its text
        private fun quotedField(): String {
            val field = StringBuilder()
            i++
            while (i < text.length && !(text[i] == '"' && text.getOrNull(i + 1) != '"')) {
                if (text[i] == '"') i++
                field.append(text[i])
                i++
            }
            i++
            return field.toString()
        }
    }
}
