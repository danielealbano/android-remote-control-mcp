package com.danielealbano.androidremotecontrolmcp.services.contacts

import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import com.danielealbano.androidremotecontrolmcp.data.model.ContactEntry
import com.danielealbano.androidremotecontrolmcp.data.model.ContactEntryKind
import com.danielealbano.androidremotecontrolmcp.data.model.ContactSearchPage
import com.danielealbano.androidremotecontrolmcp.data.model.ContactSearchRow
import java.text.Collator

private val CANDIDATE_COLUMNS = listOf(Contacts._ID, Contacts.SORT_KEY_PRIMARY)
private val ROW_COLUMNS = listOf(Contacts._ID, Contacts.DISPLAY_NAME, Contacts.DISPLAY_NAME_SOURCE, Contacts.STARRED)

/** A matching contact before paging. */
private class Candidate(
    val contactId: Long,
    val sortKey: String?,
)

/**
 * `search_contacts`: the provider finds the matches (its search index, plus the phone lookup for a phone-shaped query),
 * then they are sorted and paged here, as the provider ignores limit and offset. The query only ever reaches the
 * provider through the filter URIs, never through a selection.
 */
internal class ContactSearch(
    private val platform: ContactsPlatform,
) {
    suspend fun search(
        query: String?,
        limit: Int,
        offset: Int,
    ): ContactSearchPage {
        val text = query?.trim().orEmpty()
        val found = candidatesOf(text)
        val collator = Collator.getInstance()
        val sorted =
            found.sortedWith(compareBy<Candidate, String?>(nullsLast(collator)) { it.sortKey }.thenBy { it.contactId })
        val page = sorted.drop(offset).take(limit)
        val hasMore = offset + page.size < sorted.size
        return ContactSearchPage(rowsOf(page.map { it.contactId }), sorted.size, offset, hasMore)
    }

    private suspend fun candidatesOf(text: String): List<Candidate> {
        if (text.isEmpty()) {
            return platform
                .rows(ContactsQuery.Contacts(), CANDIDATE_COLUMNS, "${Contacts.IN_DEFAULT_DIRECTORY}=1")
                .mapNotNull(::candidateOf)
        }
        val byIndex = platform.rows(ContactsQuery.Filter(text), CANDIDATE_COLUMNS).mapNotNull(::candidateOf)
        // The phone lookup ignores selections: its rows are filtered here
        val byPhone =
            if (isPhoneShaped(text)) {
                platform
                    .rows(ContactsQuery.PhoneLookup(text), CANDIDATE_COLUMNS + Contacts.IN_DEFAULT_DIRECTORY)
                    .filter { it.flag(Contacts.IN_DEFAULT_DIRECTORY) }
                    .mapNotNull(::candidateOf)
            } else {
                emptyList()
            }
        return (byIndex + byPhone).distinctBy { it.contactId }
    }

    private fun candidateOf(row: ContactRow): Candidate? =
        row.long(Contacts._ID)?.let { Candidate(it, row.string(Contacts.SORT_KEY_PRIMARY)) }

    /** The search rows of [contactIds], in that order; a contact deleted meanwhile is left out. */
    private suspend fun rowsOf(contactIds: List<Long>): List<ContactSearchRow> {
        if (contactIds.isEmpty()) return emptyList()
        val contacts =
            platform
                .rowsIn(ContactsQuery.Contacts(), ROW_COLUMNS, Contacts._ID, contactIds)
                .associateBy { it.long(Contacts._ID) }
        val entries = entriesOf(contactIds)
        return contactIds.mapNotNull { id ->
            contacts[id]?.let { row ->
                val own = entries[id].orEmpty()
                ContactSearchRow(
                    contactId = id,
                    displayName = row.string(Contacts.DISPLAY_NAME),
                    displayNameSource = row.int(Contacts.DISPLAY_NAME_SOURCE) ?: 0,
                    starred = row.flag(Contacts.STARRED),
                    phones = own.filter { it.kind == ContactEntryKind.PHONE },
                    emails = own.filter { it.kind == ContactEntryKind.EMAIL },
                )
            }
        }
    }

    /** The phones and e-mail addresses of [contactIds], by contact, in data row order. */
    private suspend fun entriesOf(contactIds: List<Long>): Map<Long?, List<ContactEntry>> {
        val specs = listOf(ContactEntryKind.PHONE, ContactEntryKind.EMAIL).map { ENTRY_SPECS.getValue(it) }
        val mimeTypes = specs.map { it.mimeType }
        val columns = listOf(Data._ID, Data.CONTACT_ID, Data.MIMETYPE) + specs.flatMap { it.columns }.distinct()
        return platform
            .rowsIn(
                ContactsQuery.Data,
                columns,
                Data.CONTACT_ID,
                contactIds,
                RowFilter(inSelection(Data.MIMETYPE, mimeTypes.size), mimeTypes),
            ).sortedBy { it.long(Data._ID) }
            .groupBy({ it.long(Data.CONTACT_ID) }) { row ->
                val spec = ENTRY_SPECS_BY_MIME.getValue(row.string(Data.MIMETYPE).orEmpty())
                ContactEntry(spec.kind, row.long(Data._ID) ?: 0L, spec.read(row))
            }
    }
}
