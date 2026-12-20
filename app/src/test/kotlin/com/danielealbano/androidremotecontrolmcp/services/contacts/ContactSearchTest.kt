package com.danielealbano.androidremotecontrolmcp.services.contacts

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

private const val PHONE_MIME = "vnd.android.cursor.item/phone_v2"
private const val EMAIL_MIME = "vnd.android.cursor.item/email_v2"

@DisplayName("ContactSearch")
class ContactSearchTest {
    private val platform = FakeContactsPlatform()
    private val search = ContactSearch(platform)

    private fun candidate(
        id: Long,
        sortKey: String?,
        inDefaultDirectory: Int = 1,
    ) = row(
        "_id" to id,
        "sort_key" to sortKey,
        "in_default_directory" to inDefaultDirectory.toLong(),
    )

    @Test
    fun `query is never in a selection`() =
        runTest {
            val query = "50%_'x"

            search.search("  $query  ", 50, 0)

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

            val page = search.search(query, limit = 2, offset = 1)

            // alpha(3), alpha(4) (ties by id), beta(1), then no sort key (2); 5 is not in the default directory
            assertEquals(listOf(4L, 1L), page.contacts.map { it.contactId })
            assertEquals(4, page.total)
            assertTrue(page.hasMore)
            assertEquals(
                listOf("555-0100" to "mobile"),
                page.contacts[0].phones.map { it.fields["number"] to it.fields["type"] },
            )
            assertEquals(listOf("d@example.com"), page.contacts[0].emails.map { it.fields["address"] })
            assertFalse(search.search(query, limit = 2, offset = 2).hasMore)

            search.search("  ", 50, 0)
            val listing = platform.queries.last { it.target == ContactsQuery.Contacts() }
            assertEquals("in_default_directory=1", listing.selection)
        }

    @Test
    fun `every provider match is kept`() =
        runTest {
            // Contact 2 matches only through its note: the provider's match is kept as it is
            platform.on(ContactsQuery.Filter("Иван")) { listOf(candidate(1, "a"), candidate(2, "b")) }
            platform.on(ContactsQuery.Contacts(), "_id IN") {
                listOf(row("_id" to 1L), row("_id" to 2L)).whereIn("_id", it)
            }

            val page = search.search("Иван", 50, 0)

            assertEquals(listOf(1L, 2L), page.contacts.map { it.contactId })
            assertEquals(2, page.total)
            // The only Data query reads the page's phones and e-mail addresses
            val dataQueries = platform.queries.filter { it.target == ContactsQuery.Data }
            assertEquals(listOf(listOf(PHONE_MIME, EMAIL_MIME)), dataQueries.map { it.args.takeLast(2) })
            assertFalse(platform.queries.any { it.target is ContactsQuery.PhoneLookup })
        }

    @Test
    fun `phone-shaped queries`() {
        listOf("+1 (650) 555-0123", "555", "1.2.3").forEach { assertTrue(isPhoneShaped(it), it) }
        listOf("55", "...", "ann 555", "50%", "Иван").forEach { assertFalse(isPhoneShaped(it), it) }
    }

    @Test
    fun `ids are queried in lists of at most 500`() =
        runTest {
            val ids = (1L..600L) + listOf(1L, 2L)

            val filter = RowFilter("x IN (?,?)", listOf("a", "b"))
            platform.rowsIn(ContactsQuery.Data, listOf("_id"), "contact_id", ids, filter)

            val received = platform.queries.map { it.args }
            assertEquals(listOf(502, 102), received.map { it.size })
            received.forEach { assertEquals(listOf("a", "b"), it.takeLast(2)) }
            assertEquals((1L..600L).map(Long::toString), received.flatMap { it.dropLast(2) })
        }
}
