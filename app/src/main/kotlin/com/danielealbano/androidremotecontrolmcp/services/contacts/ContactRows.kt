package com.danielealbano.androidremotecontrolmcp.services.contacts

import android.provider.ContactsContract.RawContacts

/** At most this many ids go in one `IN (...)` list. */
internal const val MAX_IN_IDS = 500

/** The provider refuses the 500th operation of a batch, so a change needing this many or more is too large. */
internal const val MAX_BATCH_OPERATIONS = 500

/** A condition added to a query, with its arguments. */
internal class RowFilter(
    val selection: String,
    val args: List<String> = emptyList(),
)

/** [column] as a number; data columns hold text, so a number stored there comes back as a string. */
internal fun ContactRow.long(column: String): Long? =
    when (val value = this[column]) {
        is Long -> value
        is String -> value.toLongOrNull()
        is Double -> value.toLong()
        else -> null
    }

internal fun ContactRow.int(column: String): Int? = long(column)?.toInt()

internal fun ContactRow.string(column: String): String? = this[column]?.toString()

internal fun ContactRow.flag(column: String): Boolean = (long(column) ?: 0L) != 0L

/** The account of a raw contact or group row. */
internal fun ContactRow.accountKey(): AccountKey =
    AccountKey(
        string(RawContacts.ACCOUNT_TYPE),
        string(RawContacts.ACCOUNT_NAME),
    )

/** `<column> IN (?,…)` for [count] arguments. */
internal fun inSelection(
    column: String,
    count: Int,
): String = "$column IN (${List(count) { "?" }.joinToString(",")})"

/** The rows of [query] whose [column] is one of [ids] (`IN` lists of at most [MAX_IN_IDS]) that match [filter]. */
internal suspend fun ContactsPlatform.rowsIn(
    query: ContactsQuery,
    projection: List<String>,
    column: String,
    ids: Collection<Long>,
    filter: RowFilter? = null,
): List<ContactRow> =
    ids.distinct().chunked(MAX_IN_IDS).flatMap { chunk ->
        val selection = inSelection(column, chunk.size) + filter?.let { " AND (${it.selection})" }.orEmpty()
        rows(query, projection, selection, chunk.map(Long::toString) + filter?.args.orEmpty())
    }
