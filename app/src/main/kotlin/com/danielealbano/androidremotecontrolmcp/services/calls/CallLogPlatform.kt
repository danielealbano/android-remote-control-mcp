package com.danielealbano.androidremotecontrolmcp.services.calls

/** A call log row: column name to value (`Long`, `String` or null). */
typealias CallLogRow = Map<String, Any?>

/**
 * The seam over the call log provider, on the IO dispatcher. Every query projects the same columns; the platform
 * encodes the number into the filter URI and owns the sort orders, so the logic never builds a URI or a sort order.
 *
 * Queries take no selection arguments: the provider's filter URI puts its number condition before the caller's
 * selection but binds the number after the caller's arguments, so every argument would bind to the wrong `?`. A
 * selection holds fixed conditions on numbers only (type codes, dates, row ids), never input text.
 */
interface CallLogPlatform {
    /** The rows matching [selection], through the filter URI when [number] is set, newest first, paged in the URI. */
    suspend fun rows(
        number: String?,
        selection: String?,
        limit: Int,
        offset: Int,
    ): List<CallLogRow>

    /** The highest row id, or 0 for an empty call log. */
    suspend fun latestId(): Long

    /** The last row created after [afterId], through the filter URI when [number] is set, or null. */
    suspend fun rowAfter(
        number: String?,
        afterId: Long,
    ): CallLogRow?
}
