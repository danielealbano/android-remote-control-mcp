package com.danielealbano.androidremotecontrolmcp.services.contacts

import com.danielealbano.androidremotecontrolmcp.data.model.ContactEntryKind
import com.danielealbano.androidremotecontrolmcp.data.model.ContactOperation
import com.danielealbano.androidremotecontrolmcp.data.model.NewEntry
import com.danielealbano.androidremotecontrolmcp.data.model.UpdatedContact
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

private const val CONTACT = 7L
private const val GOOGLE_ID = "com.google/a@example.com"
private const val TELEGRAM_ID = "org.telegram.messenger/1"
private const val NAME_MIME = "vnd.android.cursor.item/name"
private const val NOTE_MIME = "vnd.android.cursor.item/note"
private const val PHONE_MIME = "vnd.android.cursor.item/phone_v2"
private const val GROUP_MIME = "vnd.android.cursor.item/group_membership"

@DisplayName("ContactUpdatePlanner")
class ContactUpdatePlannerTest {
    private val platform = FakeContactsPlatform()
    private val accounts = ContactAccounts(platform) { "${it.type}/${it.name}" }
    private val planner = ContactUpdatePlanner(platform, accounts, ContactGroups(platform, accounts))
    private val google = AccountKey("com.google", "a@example.com")
    private val telegram = AccountKey("org.telegram.messenger", "1")
    private val phone = ContactOperation.AddPhone(NewEntry(ContactEntryKind.PHONE, mapOf("number" to "555")))

    private var starred = 0L
    private var parts = listOf<Pair<Long, AccountKey>>()
    private var dataRows = listOf<ContactRow>()
    private var readOnlyRowIds = setOf<Long>()

    private fun data(
        id: Long,
        rawContactId: Long,
        mimeType: String,
        groupId: Long? = null,
    ) = row("_id" to id, "raw_contact_id" to rawContactId, "mimetype" to mimeType, "data1" to groupId?.toString())

    private fun group(
        id: Long,
        key: AccountKey = google,
        flag: String? = null,
        synced: Boolean = true,
    ) = row("_id" to id, "account_type" to key.type, "account_name" to key.name) +
        listOfNotNull(flag?.let { it to 1L }, ("sourceid" to "s$id").takeIf { synced })

    @BeforeEach
    fun setUp() {
        platform.syncTypes = setOf("com.google", "org.telegram.messenger")
        platform.authenticatorList =
            listOf(AccountAuthenticator("com.google", "g"), AccountAuthenticator("org.telegram.messenger", "t"))
        platform.accountKeys = listOf(google, telegram)
        platform.on(ContactsQuery.Contacts(CONTACT)) { listOf(row("_id" to CONTACT, "starred" to starred)) }
        // "contact_id=?" contains "_id=?": the parts rule comes last, so it answers the parts query
        platform.on(ContactsQuery.RawContacts, "_id=?") { listOf(row("contact_id" to CONTACT)) }
        platform.on(ContactsQuery.RawContacts, "contact_id=?") {
            parts.map { (id, key) -> row("_id" to id, "account_type" to key.type, "account_name" to key.name) }
        }
        platform.on(ContactsQuery.Data, "raw_contact_id IN") { dataRows.whereIn("raw_contact_id", it) }
        platform.on(ContactsQuery.Data, "is_read_only=1") { query ->
            dataRows.whereIn("raw_contact_id", query).filter { (it["_id"] as Long) in readOnlyRowIds }
        }
        platform.on(ContactsQuery.Groups) {
            listOf(
                group(5, flag = "auto_add"),
                group(6, flag = "favorites"),
                group(7),
                group(8),
                group(9, key = AccountKey("com.google", "b@example.com")),
                group(10, synced = false),
                group(11, key = AccountKey(null, null), synced = false),
                group(12, flag = "favorites", synced = false),
                group(13, key = AccountKey("com.google", "b@example.com"), synced = false),
                group(14, flag = "auto_add", synced = false),
            ).whereIn("_id", it)
        }
    }

    private suspend fun update(
        vararg operations: ContactOperation,
        accountId: String? = null,
    ): UpdatedContact = planner.update(CONTACT, accountId, operations.toList()) { true }

    private suspend fun failure(
        vararg operations: ContactOperation,
        accountId: String? = null,
    ): Throwable? = runCatching { update(*operations, accountId = accountId) }.exceptionOrNull()

    private fun lastBatch() = platform.applied.last()

    @Test
    fun `target part`() =
        runTest {
            parts = listOf(1L to google, 2L to telegram)
            assertEquals(1L, update(phone).rawContactId)
            assertEquals(rawContactAssert(1), lastBatch()[0])
            assertEquals(1L to "555", lastBatch()[1].values["raw_contact_id"] to lastBatch()[1].values["data1"])
            assertEquals(2, lastBatch().size)

            parts = listOf(1L to google, 3L to AccountKey(null, null))
            val several = assertInstanceOf(ContactsError.Invalid::class.java, failure(phone))
            assertEquals("account_id", several.path)
            assertEquals("required, the contact has writable parts in $GOOGLE_ID, null/null", several.rule)
            parts = listOf(2L to telegram)
            val none = assertInstanceOf(ContactsError.Invalid::class.java, failure(phone))
            assertEquals("required to add a part to this contact", none.rule)

            parts = listOf(4L to google, 1L to google)
            assertEquals(1L, update(phone, accountId = GOOGLE_ID).rawContactId)
            val readOnly =
                assertInstanceOf(ContactsError.ReadOnly::class.java, failure(phone, accountId = TELEGRAM_ID))
            assertEquals(ContactsError.ReadOnlyKind.ACCOUNT, readOnly.kind)

            // A removal needs no target part, so two writable parts are fine
            parts = listOf(1L to google, 3L to AccountKey(null, null))
            dataRows = listOf(data(30, 3, PHONE_MIME))
            val removed = update(ContactOperation.RemoveEntry(30))
            assertEquals(null, removed.rawContactId)
            assertEquals(listOf(rawContactAssert(3), dataDelete(30, 3)), lastBatch())
        }

    @Test
    fun `linked part`() =
        runTest {
            starred = 1
            parts = listOf(2L to telegram)

            val updated =
                update(
                    phone,
                    ContactOperation.SetStarred(true),
                    ContactOperation.AddToGroup(5),
                    accountId = GOOGLE_ID,
                )

            val batch = lastBatch()
            assertEquals(rawContactAssert(2), batch[0])
            assertEquals(rawContactInsert(google, starred = true), batch[1])
            assertEquals(ContactWriteTarget.AggregationExceptions, batch[2].target)
            assertEquals(mapOf<String, Any>("type" to 1, "raw_contact_id1" to 2L), batch[2].values)
            assertEquals(mapOf("raw_contact_id2" to 1), batch[2].backReferences)
            assertEquals(mapOf("raw_contact_id" to 1), batch[3].backReferences)
            // The starring did not change and the auto-add and favorites groups are the provider's to add
            assertEquals(4, batch.size)
            assertEquals(UpdatedContact(CONTACT, INSERTED_ID_BASE + 1, listOf(INSERTED_ID_BASE + 3)), updated)
        }

    @Test
    fun `read-only parts and rows`() =
        runTest {
            parts = listOf(1L to google, 2L to telegram)
            dataRows =
                listOf(
                    data(10, 2, PHONE_MIME),
                    data(11, 1, PHONE_MIME),
                    data(12, 1, NAME_MIME),
                    data(13, 1, NOTE_MIME),
                    data(14, 1, GROUP_MIME, groupId = 7),
                )
            readOnlyRowIds = setOf(11, 12, 13, 14)
            val name = ContactOperation.SetName(NewEntry(ContactEntryKind.NAME, mapOf("given" to "Bo")))

            listOf(
                ContactOperation.RemoveEntry(10) to ContactsError.ReadOnlyKind.ENTRY,
                ContactOperation.RemoveEntry(11) to ContactsError.ReadOnlyKind.ENTRY,
                name to ContactsError.ReadOnlyKind.NAME,
                ContactOperation.SetNote("new") to ContactsError.ReadOnlyKind.NOTE,
                ContactOperation.RemoveFromGroup(7) to ContactsError.ReadOnlyKind.MEMBERSHIP,
            ).forEach { (operation, kind) ->
                assertEquals(kind, assertInstanceOf(ContactsError.ReadOnly::class.java, failure(operation)).kind)
            }
            assertTrue(platform.applied.isEmpty())

            val readOnlyQuery = platform.queries.last { it.selection.orEmpty().contains("is_read_only=1") }
            assertEquals(listOf("_id"), readOnlyQuery.projection)
            assertEquals(listOf("1"), readOnlyQuery.args)
            // Groups' group_is_read_only is a real column; the provider rejects these two in projections
            val rejected = setOf("is_read_only", "raw_contact_is_read_only")
            assertFalse(platform.queries.any { query -> query.projection.any { it in rejected } })
        }

    @Test
    fun `operations`() =
        runTest {
            parts = listOf(1L to google)
            dataRows =
                listOf(
                    data(20, 1, NAME_MIME),
                    data(21, 1, NAME_MIME),
                    data(22, 1, NOTE_MIME),
                    data(23, 1, PHONE_MIME),
                    data(24, 1, GROUP_MIME, groupId = 7),
                )
            val name = ContactOperation.SetName(NewEntry(ContactEntryKind.NAME, mapOf("given" to "Bo")))
            val email =
                ContactOperation.AddEmail(NewEntry(ContactEntryKind.EMAIL, mapOf("address" to "b@example.com")))

            val updated =
                update(
                    name,
                    ContactOperation.SetNote("hi"),
                    phone,
                    email,
                    ContactOperation.SetStarred(true),
                    ContactOperation.AddToGroup(7),
                    ContactOperation.RemoveFromGroup(8),
                    ContactOperation.RemoveEntry(23),
                )

            val batch = lastBatch()
            assertEquals(rawContactAssert(1), batch[0])
            assertEquals(listOf(dataDelete(20, 1), dataDelete(21, 1)), batch.subList(1, 3))
            assertEquals("Bo", batch[3].values["data2"])
            assertEquals(dataDelete(22, 1), batch[4])
            assertEquals("hi", batch[5].values["data1"])
            assertEquals(listOf("555", "b@example.com"), batch.subList(6, 8).map { it.values["data1"] })
            assertEquals(dataDelete(23, 1), batch[8])
            assertEquals(ContactWriteTarget.Table(ContactsQuery.Contacts(CONTACT)), batch[9].target)
            assertEquals(mapOf("starred" to 1) to 1, batch[9].values to batch[9].expectedCount)
            assertEquals(10, batch.size)
            assertEquals(UpdatedContact(CONTACT, 1, listOf(INSERTED_ID_BASE + 6, INSERTED_ID_BASE + 7)), updated)

            // An empty note only removes; starring the starred contact, or a favorites group, writes it only on change
            starred = 1
            update(ContactOperation.SetNote(""), ContactOperation.AddToGroup(6))
            assertEquals(listOf(rawContactAssert(1), dataDelete(22, 1)), lastBatch())
            assertFavoritesAsStarring()
            update(ContactOperation.RemoveFromGroup(7))
            assertEquals(listOf(rawContactAssert(1), dataDelete(24, 1)), lastBatch())
            update(ContactOperation.AddToGroup(8))
            assertEquals(
                mapOf("mimetype" to GROUP_MIME, "data1" to 8L, "raw_contact_id" to 1L),
                lastBatch()[1].values,
            )
            val applied = platform.applied.size

            assertOperationRefusals(name)
            assertEquals(applied, platform.applied.size)
            assertGoogleGroupsJoinedOnceSynced()
        }

    /**
     * A Google group not uploaded yet (10) cannot be joined, after every other operation's checks, but a member of it
     * stays a no-op; another account's group (13) is `Invalid` first; a favorites group (12) means starring; a local
     * group with no SOURCE_ID (11) is joined; on a new linked part, (10) is refused and an automatic group (14) is the
     * provider's to add.
     */
    private suspend fun assertGoogleGroupsJoinedOnceSynced() {
        assertInstanceOf(ContactsError.GroupNotSynced::class.java, failure(ContactOperation.AddToGroup(10)))
        val laterRefusal = failure(ContactOperation.AddToGroup(10), ContactOperation.RemoveEntry(99))
        assertInstanceOf(ContactsError.NotFound::class.java, laterRefusal)
        assertInstanceOf(ContactsError.Invalid::class.java, failure(ContactOperation.AddToGroup(13)))
        update(ContactOperation.AddToGroup(12))
        assertEquals(mapOf("starred" to 1), lastBatch().single().values)
        val applied = platform.applied.size
        dataRows = dataRows + data(25, 1, GROUP_MIME, groupId = 10)
        update(ContactOperation.AddToGroup(10))
        assertEquals(applied, platform.applied.size)
        parts = listOf(3L to AccountKey(null, null))
        dataRows = emptyList()
        update(ContactOperation.AddToGroup(11))
        assertEquals(
            mapOf("mimetype" to GROUP_MIME, "data1" to 11L, "raw_contact_id" to 3L),
            lastBatch()[1].values,
        )
        parts = listOf(2L to telegram)
        val linked = failure(ContactOperation.AddToGroup(10), accountId = GOOGLE_ID)
        assertInstanceOf(ContactsError.GroupNotSynced::class.java, linked)
        update(ContactOperation.AddToGroup(14), accountId = GOOGLE_ID)
        assertTrue(lastBatch().none { it.values["mimetype"] == GROUP_MIME })
    }

    /** Adding or removing the favorites group (6) stars or unstars the contact, writing only on change. */
    private suspend fun assertFavoritesAsStarring() {
        starred = 0
        update(ContactOperation.AddToGroup(6))
        assertEquals(mapOf("starred" to 1), lastBatch().single().values)
        val unchanged = platform.applied.size
        update(ContactOperation.RemoveFromGroup(6))
        assertEquals(unchanged, platform.applied.size)
        starred = 1
        update(ContactOperation.RemoveFromGroup(6))
        assertEquals(mapOf("starred" to 0), lastBatch().single().values)
        starred = 0
    }

    /** The refused operations of the `operations` test, on the same rows; [name] is its `set_name`. */
    private suspend fun assertOperationRefusals(name: ContactOperation.SetName) {
        val foreign =
            assertInstanceOf(ContactsError.NotFound::class.java, failure(ContactOperation.RemoveEntry(99)))
        assertEquals(ContactsError.IdKind.ENTRY, foreign.kind)
        listOf(20L, 24L).forEach { rowId ->
            val refused =
                assertInstanceOf(ContactsError.Invalid::class.java, failure(ContactOperation.RemoveEntry(rowId)))
            assertEquals("operations[0].entry_id" to "not a removable entry", refused.path to refused.rule)
        }
        val otherAccount =
            assertInstanceOf(ContactsError.Invalid::class.java, failure(ContactOperation.AddToGroup(9)))
        assertEquals("operations[0].group_id", otherAccount.path)
        listOf(
            listOf(name, name),
            listOf(ContactOperation.SetStarred(true), ContactOperation.AddToGroup(6)),
            listOf(ContactOperation.RemoveEntry(22), ContactOperation.SetNote("x")),
            listOf(ContactOperation.SetNote("x"), ContactOperation.RemoveEntry(22)),
            listOf(ContactOperation.RemoveEntry(23), ContactOperation.RemoveEntry(23)),
            listOf(ContactOperation.AddToGroup(7), ContactOperation.RemoveFromGroup(7)),
        ).forEach { operations ->
            val repeated =
                assertInstanceOf(ContactsError.Invalid::class.java, failure(*operations.toTypedArray()))
            assertEquals("operations[1]" to "repeats an earlier operation", repeated.path to repeated.rule)
        }
    }
}
