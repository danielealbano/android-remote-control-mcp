package com.danielealbano.androidremotecontrolmcp.services.contacts

/** The id the fake gives the insert at index `i` of a batch: `INSERTED_ID_BASE + i`. */
internal const val INSERTED_ID_BASE = 900L

/** One query the fake received. */
internal class FakeQuery(
    val target: ContactsQuery,
    val projection: List<String>,
    val selection: String?,
    val args: List<String>,
    val sortOrder: String?,
)

/** A provider row from column-value pairs. */
internal fun row(vararg values: Pair<String, Any?>): ContactRow = mapOf(*values)

/** The rows whose [column] is one of the query's arguments (the `IN` list of a `rowsIn` query). */
internal fun List<ContactRow>.whereIn(
    column: String,
    query: FakeQuery,
): List<ContactRow> = filter { it[column]?.toString() in query.args }

/**
 * A [ContactsPlatform] answering queries from rules (the last matching rule answers; no rule: no rows) and recording
 * every query and batch. Inserts get the ids `INSERTED_ID_BASE + index`.
 */
internal class FakeContactsPlatform : ContactsPlatform {
    private val rules = mutableListOf<Pair<(FakeQuery) -> Boolean, (FakeQuery) -> List<ContactRow>>>()

    val queries = mutableListOf<FakeQuery>()
    val applied = mutableListOf<List<ContactWrite>>()
    val photoRequests = mutableListOf<Long>()

    var applyIds: (List<ContactWrite>) -> List<Long?> = { writes ->
        writes.mapIndexed { index, write ->
            if (write.kind == ContactWrite.Kind.INSERT) INSERTED_ID_BASE + index else null
        }
    }
    var rowsFailure: (FakeQuery) -> Throwable? = { null }
    var applyFailure: Throwable? = null
    var accountKeys: List<AccountKey> = emptyList()
    var authenticatorList: List<AccountAuthenticator> = emptyList()
    var syncTypes: Set<String> = emptySet()
    var local: AccountKey = AccountKey(null, null)
    var photo: ByteArray? = null
    var xmlByPackage: Map<String, List<ContactsXml?>> = emptyMap()

    /** Answers the queries of [target] (whose selection contains [selection], when given) with [rows]. */
    fun on(
        target: ContactsQuery,
        selection: String? = null,
        rows: (FakeQuery) -> List<ContactRow>,
    ) {
        rules += { query: FakeQuery ->
            query.target == target && (selection == null || query.selection?.contains(selection) == true)
        } to rows
    }

    override suspend fun rows(
        query: ContactsQuery,
        projection: List<String>,
        selection: String?,
        selectionArgs: List<String>,
        sortOrder: String?,
    ): List<ContactRow> {
        val received = FakeQuery(query, projection, selection, selectionArgs, sortOrder)
        queries += received
        rowsFailure(received)?.let { throw it }
        return rules
            .lastOrNull { it.first(received) }
            ?.second
            ?.invoke(received)
            .orEmpty()
    }

    override suspend fun apply(writes: List<ContactWrite>): List<Long?> {
        applied += writes
        applyFailure?.let { throw it }
        return applyIds(writes)
    }

    override suspend fun accounts(): List<AccountKey> = accountKeys

    override suspend fun authenticators(): List<AccountAuthenticator> = authenticatorList

    override suspend fun contactsSyncAccountTypes(): Set<String> = syncTypes

    override suspend fun localAccount(): AccountKey = local

    override suspend fun openPhoto(contactId: Long): ByteArray? = photo.also { photoRequests += contactId }

    override suspend fun contactsXmlCandidates(packageName: String): List<ContactsXml?> =
        xmlByPackage
            .getOrElse(packageName) { emptyList() }
}
