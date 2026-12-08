package com.danielealbano.androidremotecontrolmcp.services.contacts

private const val MIN_QUERY_DIGITS = 3
private val PHONE_SHAPED_CHARS = "+0123456789 ().-".toSet()

/** A query of only `+ 0-9 space ( ) . -` with at least 3 digits, which also goes to the phone lookup. */
internal fun isPhoneShaped(query: String): Boolean =
    query.all { it in PHONE_SHAPED_CHARS } && query.count { it.isDigit() } >= MIN_QUERY_DIGITS
