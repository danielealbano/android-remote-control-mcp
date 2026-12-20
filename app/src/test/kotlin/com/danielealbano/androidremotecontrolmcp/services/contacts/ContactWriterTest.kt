package com.danielealbano.androidremotecontrolmcp.services.contacts

import com.danielealbano.androidremotecontrolmcp.data.model.ContactEntryKind
import com.danielealbano.androidremotecontrolmcp.data.model.CreatedContact
import com.danielealbano.androidremotecontrolmcp.data.model.NewContact
import com.danielealbano.androidremotecontrolmcp.data.model.NewEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

private const val GOOGLE_ID = "com.google/a@example.com"

@DisplayName("ContactWriter")
class ContactWriterTest {
    private val platform = FakeContactsPlatform()
    private val accounts = ContactAccounts(platform) { "${it.type}/${it.name}" }
    private val writer = ContactWriter(platform, accounts, ContactGroups(platform, accounts))
    private val name = NewEntry(ContactEntryKind.NAME, mapOf("given" to "Ann"))
    private val phone = NewEntry(ContactEntryKind.PHONE, mapOf("number" to "555"))

    private fun group(
        id: Long,
        name: String = "a@example.com",
        flag: String? = null,
        synced: Boolean = true,
    ) = row("_id" to id, "account_type" to "com.google", "account_name" to name, "title" to "G$id") +
        listOfNotNull(flag?.let { it to 1L }, ("sourceid" to "s$id").takeIf { synced })

    @BeforeEach
    fun setUp() {
        platform.syncTypes = setOf("com.google", "org.telegram.messenger")
        platform.authenticatorList =
            listOf(AccountAuthenticator("com.google", "g"), AccountAuthenticator("org.telegram.messenger", "t"))
        platform.accountKeys =
            listOf(AccountKey("com.google", "a@example.com"), AccountKey("org.telegram.messenger", "1"))
        platform.on(ContactsQuery.Groups) {
            listOf(
                group(5, flag = "auto_add"),
                group(6, flag = "favorites"),
                group(7),
                group(8, name = "b@example.com"),
                group(9, flag = "deleted"),
                group(10, synced = false),
                group(11, flag = "favorites", synced = false),
                group(12, name = "b@example.com", synced = false),
                group(14, flag = "auto_add", synced = false),
            ).whereIn("_id", it)
        }
        platform.on(ContactsQuery.RawContacts, "_id=?") { listOf(row("contact_id" to 42L)) }
    }

    private suspend fun failureOf(request: NewContact) =
        runCatching { writer.create(request) { true } }
            .exceptionOrNull()

    /**
     * A Google group not uploaded yet (10) cannot be joined, after every other check; another account's group (12)
     * is `Invalid` first; a favorites group (11) means starring and an automatic one (14) is the provider's to add,
     * uploaded or not.
     */
    private suspend fun assertGroupsJoinedOnceUploaded() {
        val joining = { groupId: Long -> NewContact(GOOGLE_ID, listOf(name), null, listOf(groupId)) }
        assertInstanceOf(ContactsError.GroupNotSynced::class.java, failureOf(joining(10)))
        assertEquals("group_ids[0]", assertInstanceOf(ContactsError.Invalid::class.java, failureOf(joining(12))).path)
        writer.create(joining(11)) { true }
        assertEquals(1, platform.applied.last()[0].values["starred"])
        writer.create(joining(14)) { true }
        assertTrue(platform.applied.last().none { it.values["mimetype"] == GROUP_MEMBERSHIP_MIME })
        val favoritesUnstarred = failureOf(NewContact(GOOGLE_ID, listOf(name), false, listOf(10, 11)))
        assertEquals("starred", assertInstanceOf(ContactsError.Invalid::class.java, favoritesUnstarred).path)
    }

    /** The `contact_id` read-back after the change: a read failure of R12 is null, any other exception is rethrown. */
    private suspend fun assertReadBack() {
        val request = NewContact(GOOGLE_ID, listOf(name), null, emptyList())
        platform.rowsFailure = { if (it.selection == "_id=?") IllegalStateException("gone") else null }
        assertNull(writer.create(request) { true }.contactId)
        platform.rowsFailure = { if (it.selection == "_id=?") ArithmeticException("bug") else null }
        assertInstanceOf(ArithmeticException::class.java, failureOf(request))
        platform.rowsFailure = { if (it.selection == "_id=?") CancellationException("stopped") else null }
        assertInstanceOf(CancellationException::class.java, failureOf(request))
        platform.rowsFailure = { null }
    }

    @Test
    fun `create`() =
        runTest {
            val created = writer.create(NewContact(GOOGLE_ID, listOf(name, phone), null, listOf(7, 5, 7))) { true }

            val writes = platform.applied.single()
            assertEquals(CreatedContact(42, INSERTED_ID_BASE), created)
            assertEquals(
                mapOf("account_type" to "com.google", "account_name" to "a@example.com", "starred" to 0),
                writes[0].values,
            )
            assertEquals(listOf(ContactWrite.Kind.INSERT), writes.map { it.kind }.distinct())
            assertEquals(List(3) { mapOf("raw_contact_id" to 0) }, writes.drop(1).map { it.backReferences })
            assertEquals("Ann", writes[1].values["data2"])
            assertEquals(2, writes[2].values["data2"])
            // The auto-add group 5 is the provider's to add, and 7 is written once
            assertEquals(listOf(7L), writes.drop(3).map { it.values["data1"] })

            assertReadBack()

            // The favorites group means starred, and is the provider's to add
            writer.create(NewContact(GOOGLE_ID, listOf(name), null, listOf(6))) { true }
            assertEquals(1, platform.applied.last()[0].values["starred"])
            assertEquals(2, platform.applied.last().size)
            val unstarred = failureOf(NewContact(GOOGLE_ID, listOf(name), false, listOf(6)))
            assertEquals("starred", assertInstanceOf(ContactsError.Invalid::class.java, unstarred).path)

            listOf(99L, 9L).forEach { groupId ->
                val missing = failureOf(NewContact(GOOGLE_ID, listOf(name), null, listOf(groupId)))
                val notFound = assertInstanceOf(ContactsError.NotFound::class.java, missing)
                assertEquals(ContactsError.IdKind.GROUP, notFound.kind)
            }
            assertGroupsJoinedOnceUploaded()
            val foreign = failureOf(NewContact(GOOGLE_ID, listOf(name), null, listOf(7, 8)))
            assertEquals("group_ids[1]", assertInstanceOf(ContactsError.Invalid::class.java, foreign).path)
            val readOnly = failureOf(NewContact("org.telegram.messenger/1", listOf(name), null, emptyList()))
            assertEquals(
                ContactsError.ReadOnlyKind.ACCOUNT,
                assertInstanceOf(ContactsError.ReadOnly::class.java, readOnly).kind,
            )
            assertEquals(7, platform.applied.size)

            val cancelled =
                runCatching { writer.create(NewContact(GOOGLE_ID, listOf(name), null, emptyList())) { false } }
            assertInstanceOf(CancellationException::class.java, cancelled.exceptionOrNull())
            assertEquals(7, platform.applied.size)
        }

    @Test
    fun `too large and delete`() =
        runTest {
            val nicknames = List(499) { NewEntry(ContactEntryKind.NICKNAME, mapOf("name" to "n$it")) }

            val tooLarge = failureOf(NewContact(GOOGLE_ID, nicknames, null, emptyList()))
            assertInstanceOf(ContactsError.TooLarge::class.java, tooLarge)
            assertTrue(platform.applied.isEmpty())
            writer.create(NewContact(GOOGLE_ID, nicknames.drop(1), null, emptyList())) { true }
            assertEquals(499, platform.applied.single().size)

            platform.on(ContactsQuery.Contacts(7)) { listOf(row("_id" to 7L)) }
            writer.delete(7) { true }
            assertEquals(
                ContactWrite(
                    ContactWrite.Kind.DELETE,
                    ContactWriteTarget.Table(ContactsQuery.Contacts(7)),
                    expectedCount = 1,
                ),
                platform.applied.last().single(),
            )
            val missing = runCatching { writer.delete(8) { true } }.exceptionOrNull()
            val notFound = assertInstanceOf(ContactsError.NotFound::class.java, missing)
            assertEquals(ContactsError.IdKind.CONTACT, notFound.kind)
            assertEquals(2, platform.applied.size)
        }
}
