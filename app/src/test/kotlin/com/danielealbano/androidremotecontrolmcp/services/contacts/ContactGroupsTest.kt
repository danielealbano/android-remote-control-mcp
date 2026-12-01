package com.danielealbano.androidremotecontrolmcp.services.contacts

import com.danielealbano.androidremotecontrolmcp.data.model.ContactGroup
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

private const val GOOGLE_ID = "com.google/a@example.com"
private const val TELEGRAM_ID = "org.telegram.messenger/1"

@DisplayName("ContactGroups")
class ContactGroupsTest {
    private val platform = FakeContactsPlatform()
    private val accounts = ContactAccounts(platform) { "${it.type}/${it.name}" }
    private val groups = ContactGroups(platform, accounts)

    private fun group(
        id: Long,
        type: String,
        name: String,
        vararg extra: Pair<String, Any?>,
    ) = row("_id" to id, "account_type" to type, "account_name" to name, "title" to "G$id", *extra)

    private suspend fun failure(block: suspend () -> Unit) = runCatching { block() }.exceptionOrNull()

    /**
     * A writable Google account with a user group (1), a system group (2) and a deleted group (5), and a read-only
     * Telegram account with a read-only group (3) and a plain one (4).
     */
    private fun seedGroups() {
        platform.syncTypes = setOf("com.google", "org.telegram.messenger")
        platform.authenticatorList =
            listOf(AccountAuthenticator("com.google", "g"), AccountAuthenticator("org.telegram.messenger", "t"))
        platform.accountKeys =
            listOf(AccountKey("com.google", "a@example.com"), AccountKey("org.telegram.messenger", "1"))
        val rows =
            listOf(
                group(2, "com.google", "a@example.com", "system_id" to "Contacts", "summ_count" to 9L),
                group(1, "com.google", "a@example.com", "summ_count" to 3L),
                group(3, "org.telegram.messenger", "1", "group_is_read_only" to 1L),
                group(4, "org.telegram.messenger", "1"),
                group(5, "com.google", "a@example.com", "deleted" to 1L),
            )
        platform.on(ContactsQuery.GroupsSummary) { rows.take(4) }
        platform.on(ContactsQuery.Groups) { rows.whereIn("_id", it) }
    }

    @Test
    fun `groups`() =
        runTest {
            seedGroups()

            assertEquals(
                listOf(
                    ContactGroup(1, GOOGLE_ID, "G1", false, 3),
                    ContactGroup(2, GOOGLE_ID, "G2", true, 9),
                    ContactGroup(3, TELEGRAM_ID, "G3", true, 0),
                    ContactGroup(4, TELEGRAM_ID, "G4", false, 0),
                ),
                groups.list(null),
            )
            val summary = platform.queries.last { it.target == ContactsQuery.GroupsSummary }
            assertEquals("deleted=0", summary.selection)
            assertEquals(listOf(1L, 2L), groups.list(GOOGLE_ID).map { it.groupId })

            assertEquals(INSERTED_ID_BASE, groups.create(GOOGLE_ID, "Team") { true })
            assertEquals(
                mapOf(
                    "account_type" to "com.google",
                    "account_name" to "a@example.com",
                    "title" to "Team",
                    "group_visible" to 1,
                ),
                platform.applied
                    .last()
                    .single()
                    .values,
            )
            groups.rename(1, "Pals") { true }
            val rename = platform.applied.last().single()
            assertEquals(ContactWrite.Kind.UPDATE to mapOf("title" to "Pals"), rename.kind to rename.values)
            assertEquals("_id=? AND deleted=0", rename.selection)
            assertEquals(listOf("1") to 1, rename.selectionArgs to rename.expectedCount)
            groups.delete(1) { true }
            val delete = platform.applied.last().single()
            assertEquals(ContactWrite.Kind.DELETE to 1, delete.kind to delete.expectedCount)

            val readOnlyAccount = failure { groups.create(TELEGRAM_ID, "Team") { true } }
            assertEquals(
                ContactsError.ReadOnlyKind.ACCOUNT,
                assertInstanceOf(ContactsError.ReadOnly::class.java, readOnlyAccount).kind,
            )
            listOf(
                2L to ContactsError.ReadOnlyKind.SYSTEM_GROUP,
                3L to ContactsError.ReadOnlyKind.SYSTEM_GROUP,
                4L to ContactsError.ReadOnlyKind.ACCOUNT,
            ).forEach { (groupId, kind) ->
                val refused = failure { groups.rename(groupId, "x") { true } }
                assertEquals(kind, assertInstanceOf(ContactsError.ReadOnly::class.java, refused).kind)
                assertInstanceOf(ContactsError.ReadOnly::class.java, failure { groups.delete(groupId) { true } })
            }
            listOf(5L, 99L).forEach { groupId ->
                val missing = failure { groups.delete(groupId) { true } }
                val notFound = assertInstanceOf(ContactsError.NotFound::class.java, missing)
                assertEquals(ContactsError.IdKind.GROUP, notFound.kind)
            }
            assertEquals(3, platform.applied.size)
        }
}
