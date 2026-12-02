package com.danielealbano.androidremotecontrolmcp.services.contacts

/** One provider row: column name to value (a `Long`, `Double`, `String` or null; blobs are never read). */
typealias ContactRow = Map<String, Any?>

/** What a provider query or write targets, so the contacts logic never builds a URI. */
sealed interface ContactsQuery {
    /** `Contacts.CONTENT_URI`, or `Contacts.CONTENT_URI/<contactId>`, which the aggregate writes MUST use. */
    data class Contacts(
        val contactId: Long? = null,
    ) : ContactsQuery

    /** `Contacts.CONTENT_FILTER_URI/<text>`, [text] going through `Uri.encode`. */
    data class Filter(
        val text: String,
    ) : ContactsQuery

    /** `PhoneLookup.CONTENT_FILTER_URI/<text>`, [text] going through `Uri.encode`; the provider ignores selections. */
    data class PhoneLookup(
        val text: String,
    ) : ContactsQuery

    /** `Data.CONTENT_URI`. */
    data object Data : ContactsQuery

    /** `RawContactsEntity.CONTENT_URI`. */
    data object RawContactsEntity : ContactsQuery

    /** `RawContacts.CONTENT_URI`. */
    data object RawContacts : ContactsQuery

    /** `Groups.CONTENT_URI`. */
    data object Groups : ContactsQuery

    /** `Groups.CONTENT_SUMMARY_URI`. */
    data object GroupsSummary : ContactsQuery
}

/** The table a [ContactWrite] changes: a [ContactsQuery] target, or the aggregation exceptions (update only). */
sealed interface ContactWriteTarget {
    data class Table(
        val query: ContactsQuery,
    ) : ContactWriteTarget

    data object AggregationExceptions : ContactWriteTarget
}

/**
 * One operation of a batch. [backReferences] maps a column to the index of an earlier insert whose id it takes;
 * [expectedCount] is the number of rows an update, delete or assert must touch (null: any).
 */
data class ContactWrite(
    val kind: Kind,
    val target: ContactWriteTarget,
    val values: Map<String, Any?> = emptyMap(),
    val selection: String? = null,
    val selectionArgs: List<String> = emptyList(),
    val backReferences: Map<String, Int> = emptyMap(),
    val expectedCount: Int? = null,
) {
    enum class Kind { INSERT, UPDATE, DELETE, ASSERT }
}

/** An account by its type and name, either of which can be null (the local null/null account). */
data class AccountKey(
    val type: String?,
    val name: String?,
)

/** An account authenticator: the account type and the package that declares it. */
data class AccountAuthenticator(
    val type: String,
    val packageName: String,
)

/** A contacts XML (`ContactsAccountType` or `ContactsSource` and friends): its root tag and the tags right under it. */
data class ContactsXml(
    val rootTag: String,
    val childTags: List<String>,
)

/**
 * The only door from the contacts logic to Android (`ContentResolver`, `AccountManager`, `PackageManager`). It returns
 * plain Kotlin data and throws the raw platform exceptions, except where a method says otherwise.
 */
interface ContactsPlatform {
    suspend fun rows(
        query: ContactsQuery,
        projection: List<String>,
        selection: String? = null,
        selectionArgs: List<String> = emptyList(),
        sortOrder: String? = null,
    ): List<ContactRow>

    /** Applies [writes] as ONE `applyBatch`; returns, by index, the id each insert created (null for the others). */
    suspend fun apply(writes: List<ContactWrite>): List<Long?>

    /** The accounts `AccountManager` shows the app. */
    suspend fun accounts(): List<AccountKey>

    suspend fun authenticators(): List<AccountAuthenticator>

    /** The account types with a sync adapter for the contacts authority. */
    suspend fun contactsSyncAccountTypes(): Set<String>

    /** The account Android stores local contacts under (`RawContacts.getLocalAccountType/Name`). */
    suspend fun localAccount(): AccountKey

    /** The contact's display photo, else its thumbnail; null when it has none or it cannot be read. */
    suspend fun openPhoto(contactId: Long): ByteArray?

    /**
     * The contacts XML candidates of [packageName], in lookup order: for each `android.content.SyncAdapter` service,
     * `android.provider.ALTERNATE_CONTACTS_STRUCTURE` then `android.provider.CONTACTS_STRUCTURE`. A candidate is null
     * when that metadata is missing or does not parse.
     */
    suspend fun contactsXmlCandidates(packageName: String): List<ContactsXml?>
}
