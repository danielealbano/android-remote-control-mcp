package com.danielealbano.androidremotecontrolmcp.services.contacts

import java.text.Normalizer
import java.util.Locale

private const val MIN_QUERY_DIGITS = 3
private const val MIN_SUFFIX_DIGITS = 7
private val PHONE_SHAPED_CHARS = "+0123456789 ().-".toSet()

/** The clear values of a contact that a search query may match with Privacy Mode on. */
internal class ContactClearValues(
    val texts: List<String>,
    val phones: List<String>,
)

/** A query of only `+ 0-9 space ( ) . -` with at least 3 digits, which also goes to the phone lookup. */
internal fun isPhoneShaped(query: String): Boolean =
    query.all { it in PHONE_SHAPED_CHARS } && query.count { it.isDigit() } >= MIN_QUERY_DIGITS

/**
 * Whether [query] matches a contact's clear values, so that with Privacy Mode on a search cannot probe notes, addresses
 * or organizations, which the provider's search index also covers.
 *
 * A phone-shaped query matches when its digits occur in a phone's digits, or a phone's digits (7 or more) end it, so
 * `+1 555-555-0123` matches a stored `5555550123`. Any other query is split into words at every character that is not
 * a letter or digit, and each word must start a word of a value (case and accent insensitive), or, with 3 or more
 * digits, occur in a phone's digits. A query with no words matches nothing.
 */
internal fun matchesClearValues(
    query: String,
    values: ContactClearValues,
): Boolean {
    val phoneDigits = values.phones.map(::digitsOf).filter { it.isNotEmpty() }
    if (isPhoneShaped(query)) {
        val digits = digitsOf(query)
        return phoneDigits.any { it.contains(digits) || (it.length >= MIN_SUFFIX_DIGITS && digits.endsWith(it)) }
    }
    val queryWords = wordsOf(query)
    val valueWords = values.texts.flatMap(::wordsOf)
    return queryWords.isNotEmpty() &&
        queryWords.all { word ->
            valueWords.any { it.startsWith(word) } || wordDigitsInPhones(word, phoneDigits)
        }
}

private fun wordDigitsInPhones(
    word: String,
    phoneDigits: List<String>,
): Boolean {
    val digits = digitsOf(word)
    return digits.length >= MIN_QUERY_DIGITS && phoneDigits.any { it.contains(digits) }
}

private fun digitsOf(text: String): String = text.filter { it.isDigit() }

/** The words of [text]: runs of letters and digits (any script), without accents and in lowercase. */
private fun wordsOf(text: String): List<String> {
    val words = mutableListOf<String>()
    val current = StringBuilder()
    var index = 0
    while (index < text.length) {
        val codePoint = text.codePointAt(index)
        if (Character.isLetterOrDigit(codePoint)) {
            current.appendCodePoint(codePoint)
        } else if (current.isNotEmpty()) {
            words += folded(current.toString())
            current.clear()
        }
        index += Character.charCount(codePoint)
    }
    if (current.isNotEmpty()) words += folded(current.toString())
    return words
}

private fun folded(word: String): String =
    Normalizer
        .normalize(word, Normalizer.Form.NFD)
        .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
        .lowercase(Locale.ROOT)
