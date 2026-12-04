package com.danielealbano.androidremotecontrolmcp.services.calls

/** One `rows` query the logic sent. */
internal data class RowsQuery(
    val number: String?,
    val selection: String?,
    val args: List<String>,
    val limit: Int,
    val offset: Int,
)

internal fun logRow(vararg values: Pair<String, Any?>): CallLogRow = mapOf(*values)

/** A scripted [CallLogPlatform] that records what the logic asked for. */
internal class FakeCallLogPlatform : CallLogPlatform {
    var rows: List<CallLogRow> = emptyList()
    var latest = 0L
    var after: CallLogRow? = null
    var failure: Throwable? = null
    val queries = mutableListOf<RowsQuery>()
    val afterQueries = mutableListOf<Pair<String?, Long>>()

    override suspend fun rows(
        number: String?,
        selection: String?,
        selectionArgs: List<String>,
        limit: Int,
        offset: Int,
    ): List<CallLogRow> {
        failure?.let { throw it }
        queries += RowsQuery(number, selection, selectionArgs, limit, offset)
        return rows.take(limit)
    }

    override suspend fun latestId(): Long = latest.also { failure?.let { throw it } }

    override suspend fun rowAfter(
        number: String?,
        afterId: Long,
    ): CallLogRow? {
        failure?.let { throw it }
        afterQueries += number to afterId
        return after
    }
}
