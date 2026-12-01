package com.danielealbano.androidremotecontrolmcp.services.contacts

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

private const val PHONE_MIME = "vnd.android.cursor.item/phone_v2"
private const val EMAIL_MIME = "vnd.android.cursor.item/email_v2"
private const val NOTE_MIME = "vnd.android.cursor.item/note"

@DisplayName("ContactSearch")
class ContactSearchTest {
    private val platform = FakeContactsPlatform()
    private val search = ContactSearch(platform)

    private fun candidate(
        id: Long,
        sortKey: String?,
        displayName: String? = "Contact $id",
        inDefaultDirectory: Int = 1,
    ) = row(
        "_id" to id,
        "sort_key" to sortKey,
        "display_name" to displayName,
        "in_default_directory" to inDefaultDirectory.toLong(),
    )

    @Test
    fun `query is never in a selection`() =
        runTest {
            val query = "50%_'x"

            search.search("  $query  ", 50, 0, privacyFilter = true)

            assertEquals(ContactsQuery.Filter(query), platform.queries.first().target)
            platform.queries.forEach { received ->
                assertFalse(received.selection.orEmpty().contains(query))
                assertFalse(query in received.args)
                assertFalse(received.selection.orEmpty().contains("LIKE", ignoreCase = true))
                assertFalse(received.sortOrder.orEmpty().contains("LIMIT", ignoreCase = true))
            }
        }

    @Test
    fun `merge, default directory and paging`() =
        runTest {
            val query = "+1 555-0100"
            platform.on(ContactsQuery.Filter(query)) {
                listOf(candidate(1, "beta"), candidate(2, null), candidate(3, "alpha"))
            }
            platform.on(ContactsQuery.PhoneLookup(query)) {
                listOf(candidate(2, null), candidate(4, "alpha"), candidate(5, "aaa", inDefaultDirectory = 0))
            }
            val contacts = (1L..5L).map { row("_id" to it, "display_name" to "C$it", "display_name_source" to 40L) }
            platform.on(ContactsQuery.Contacts(), "_id IN") { contacts.whereIn("_id", it) }
            platform.on(ContactsQuery.Data, "contact_id IN") {
                listOf(
                    row("_id" to 11L, "contact_id" to 4L, "mimetype" to EMAIL_MIME, "data1" to "d@example.com"),
                    row(
                        "_id" to 10L,
                        "contact_id" to 4L,
                        "mimetype" to PHONE_MIME,
                        "data1" to "555-0100",
                        "data2" to "2",
                    ),
                ).whereIn("contact_id", it)
            }

            val page = search.search(query, limit = 2, offset = 1, privacyFilter = false)

            // alpha(3), alpha(4) (ties by id), beta(1), then no sort key (2); 5 is not in the default directory
            assertEquals(listOf(4L, 1L), page.contacts.map { it.contactId })
            assertEquals(4, page.total)
            assertTrue(page.hasMore)
            assertEquals(
                listOf("555-0100" to "mobile"),
                page.contacts[0].phones.map { it.fields["number"] to it.fields["type"] },
            )
            assertEquals(listOf("d@example.com"), page.contacts[0].emails.map { it.fields["address"] })
            assertFalse(search.search(query, limit = 2, offset = 2, privacyFilter = false).hasMore)

            search.search("  ", 50, 0, privacyFilter = true)
            val listing = platform.queries.last { it.target == ContactsQuery.Contacts() }
            assertEquals("in_default_directory=1", listing.selection)
        }

    @Test
    fun `privacy filter`() =
        runTest {
            platform.on(ContactsQuery.Filter("Иван")) {
                listOf(candidate(1, "a", "Иван Петров"), candidate(2, "b", "Bob"))
            }
            // The provider returns only the MIME types asked for: the note never counts as a clear value
            platform.on(ContactsQuery.Data, "mimetype IN") { query ->
                listOf(row("contact_id" to 2L, "mimetype" to NOTE_MIME, "data1" to "met Иван"))
                    .whereIn("contact_id", query)
                    .filter { it["mimetype"] in query.args }
            }
            platform.on(ContactsQuery.Contacts(), "_id IN") { listOf(row("_id" to 1L)).whereIn("_id", it) }

            val kept = search.search("Иван", 50, 0, privacyFilter = true)
            assertEquals(listOf(1L), kept.contacts.map { it.contactId })
            assertEquals(2, search.search("Иван", 50, 0, privacyFilter = false).total)

            val jose = ContactClearValues(listOf("José García", "jose.g@example.com"), listOf("+1 555-555-0123"))
            assertTrue(matchesClearValues("jose", jose))
            assertTrue(matchesClearValues("GAR jo", jose))
            assertTrue(matchesClearValues("jose.g@example.com", jose))
            assertFalse(matchesClearValues("arc", jose))
            assertTrue(matchesClearValues("ИВАН", ContactClearValues(listOf("Иван Петров"), emptyList())))
            assertTrue(matchesClearValues("+1 555-555-0123", ContactClearValues(emptyList(), listOf("5555550123"))))
            assertTrue(matchesClearValues("555 0123", jose))
            assertTrue(matchesClearValues("jose 0123", jose))
            assertFalse(matchesClearValues("jose 01", jose))
            assertFalse(matchesClearValues("...", jose))

            // The clear values are read in chunks of 500 contacts
            platform.on(ContactsQuery.Filter("many")) { (1L..600L).map { candidate(it, "k$it") } }
            val before = platform.queries.size
            search.search("many", 50, 0, privacyFilter = true)
            val clearValueQueries =
                platform.queries.drop(before).filter { it.target == ContactsQuery.Data && "data6" in it.projection }
            assertEquals(listOf(504, 104), clearValueQueries.map { it.args.size })
        }
}
