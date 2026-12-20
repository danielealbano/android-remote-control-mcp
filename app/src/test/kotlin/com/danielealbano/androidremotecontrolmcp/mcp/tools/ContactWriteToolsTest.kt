package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.CreatedContact
import com.danielealbano.androidremotecontrolmcp.data.model.NewContact
import com.danielealbano.androidremotecontrolmcp.data.model.PlaceholderFormat
import com.danielealbano.androidremotecontrolmcp.data.model.UpdatedContact
import com.danielealbano.androidremotecontrolmcp.mcp.KEY_REUSED_MESSAGE
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.privacy.PiiCategory
import com.danielealbano.androidremotecontrolmcp.services.contacts.ContactsError
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("Contact write tools")
class ContactWriteToolsTest {
    private fun create(
        key: String?,
        number: String = "555",
        accountId: String = "a1b2c3d4",
    ) = buildJsonObject {
        put("account_id", accountId)
        key?.let { put("idempotency_key", it) }
        putJsonArray("phones") { addJsonObject { put("number", number) } }
    }

    private fun update(key: String = "u1") =
        buildJsonObject {
            put("contact_id", 7)
            put("idempotency_key", key)
            putJsonArray("operations") {
                addJsonObject {
                    put("op", "remove_entry")
                    put("entry_id", 3)
                }
            }
        }

    private fun confirmedDelete() =
        buildJsonObject {
            put("contact_id", 7)
            put("confirm", true)
        }

    @Test
    fun `confirm must be the boolean true`() =
        runTest {
            val tools = ContactToolFixture(this)
            coEvery { tools.manager.deleteContact(7) } returns Result.success(Unit)

            listOf(
                buildJsonObject { put("contact_id", 7) },
                buildJsonObject {
                    put("contact_id", 7)
                    put("confirm", false)
                },
                buildJsonObject {
                    put("contact_id", 7)
                    put("confirm", "true")
                },
            ).forEach { arguments ->
                val error = tools.failure(ContactToolNames.DELETE, arguments)
                assertInstanceOf(McpToolException.InvalidParams::class.java, error)
            }
            coVerify(exactly = 0) { tools.manager.deleteContact(any()) }

            val deleted = tools.call(ContactToolNames.DELETE, confirmedDelete())
            assertEquals("""{"deleted_contact_id":7}""", firstLineOf(deleted))
        }

    @Test
    fun `keyed tools`() =
        runTest {
            val tools = ContactToolFixture(this)
            val request = slot<NewContact>()
            coEvery { tools.manager.createContact(capture(request), any()) } answers {
                secondArg<() -> Boolean>().invoke()
                Result.success(CreatedContact(42, 900))
            }

            listOf(
                create(key = null) to "idempotency_key: required",
                create(key = "") to "idempotency_key: must be 1 to 200 characters",
                create(key = "k".repeat(201)) to "idempotency_key: must be 1 to 200 characters",
            ).forEach { (arguments, message) ->
                val error = tools.failure(ContactToolNames.CREATE, arguments)
                assertEquals(message, assertInstanceOf(McpToolException.InvalidParams::class.java, error).message)
            }

            val phone =
                tools.pseudonyms.placeholderFor("+15555550100", PiiCategory.PHONE_NUMBERS, PlaceholderFormat.HASHED)
            val first = tools.call(ContactToolNames.CREATE, create("k1", phone))
            assertEquals(
                "+15555550100",
                request.captured.entries
                    .single()
                    .fields["number"],
            )
            assertEquals("""{"contact_id":42,"raw_contact_id":900}""", firstLineOf(first))

            // The recorded result answers the retry, even once the placeholder no longer resolves
            tools.pseudonyms.clear()
            assertEquals(firstLineOf(first), firstLineOf(tools.call(ContactToolNames.CREATE, create("k1", phone))))
            coVerify(exactly = 1) { tools.manager.createContact(any(), any()) }

            val reused = tools.failure(ContactToolNames.CREATE, create("k1", phone, accountId = "e5f6a7b8"))
            val reusedError = assertInstanceOf(McpToolException.InvalidParams::class.java, reused)
            assertEquals(KEY_REUSED_MESSAGE, reusedError.message)

            coEvery { tools.manager.updateContact(7, null, any(), any()) } returns
                Result.success(UpdatedContact(7, null, emptyList()))
            assertEquals(
                """{"contact_id":7,"raw_contact_id":null,"added_entry_ids":[]}""",
                firstLineOf(tools.call(ContactToolNames.UPDATE, update())),
            )
            val missing = tools.failure(ContactToolNames.UPDATE, JsonObject(update() - "idempotency_key"))
            assertInstanceOf(McpToolException.InvalidParams::class.java, missing)
        }

    @Test
    fun `a Google group not synced yet is ActionFailed and not recorded under the key`() =
        runTest {
            val tools = ContactToolFixture(this)
            coEvery { tools.manager.updateContact(7, null, any(), any()) } returns
                Result.failure(ContactsError.GroupNotSynced())

            val refused = tools.failure(ContactToolNames.UPDATE, update("join"))

            assertInstanceOf(McpToolException.ActionFailed::class.java, refused)
            coEvery { tools.manager.updateContact(7, null, any(), any()) } returns
                Result.success(UpdatedContact(7, 1, emptyList()))
            tools.call(ContactToolNames.UPDATE, update("join"))
            coVerify(exactly = 2) { tools.manager.updateContact(7, null, any(), any()) }
        }

    @Test
    fun `errors map to the R12 messages`() =
        runTest {
            val tools = ContactToolFixture(this)
            val updates =
                listOf(
                    ContactsError.TooLarge(null) to
                        "Too many or too large changes in one call: split them into several ${PREFIX}update_contact " +
                        "calls or shorten the longest values",
                    ContactsError.Failed(ContactsError.Failed.Reason.CHANGED, null) to
                        "The contact changed during this call: read it again with ${PREFIX}get_contact",
                    ContactsError.ReadOnly(ContactsError.ReadOnlyKind.ACCOUNT) to "The account is read-only",
                    ContactsError.ReadOnly(ContactsError.ReadOnlyKind.ENTRY) to "entry_id belongs to a read-only entry",
                    ContactsError.ReadOnly(ContactsError.ReadOnlyKind.NAME) to "The name of this part is read-only",
                    ContactsError.ReadOnly(ContactsError.ReadOnlyKind.NOTE) to "The note of this part is read-only",
                    ContactsError.ReadOnly(ContactsError.ReadOnlyKind.MEMBERSHIP) to
                        "The membership of this group is read-only",
                    ContactsError.GroupNotSynced() to
                        "The group is not synced with Google yet: try again once it is, usually within a minute",
                    ContactsError.NotFound(ContactsError.IdKind.ENTRY) to "entry_id not found",
                    ContactsError.Invalid("operations[0]", "repeats an earlier operation") to
                        "operations[0]: repeats an earlier operation",
                )
            updates.forEachIndexed { index, (contactsError, message) ->
                coEvery { tools.manager.updateContact(7, null, any(), any()) } returns Result.failure(contactsError)
                val error = tools.failure(ContactToolNames.UPDATE, update("u$index"))
                assertEquals(message, assertInstanceOf(McpToolException::class.java, error).message)
                assertNull(error?.cause)
            }

            coEvery { tools.manager.createContact(any(), any()) } returns Result.failure(ContactsError.TooLarge(null))
            assertEquals(
                "Too many or too large entries in one contact: create it with fewer entries and add the rest with " +
                    "${PREFIX}update_contact, or shorten the longest values",
                tools.failure(ContactToolNames.CREATE, create("big"))?.message,
            )

            val unknown = ContactsError.Failed(ContactsError.Failed.Reason.UNKNOWN, IllegalStateException("x"))
            coEvery { tools.manager.deleteContact(7) } returns Result.failure(unknown)
            val deleted = tools.failure(ContactToolNames.DELETE, confirmedDelete())
            assertEquals(
                "The outcome is unknown: check with ${PREFIX}get_contact or ${PREFIX}search_contacts before retrying",
                assertInstanceOf(McpToolException.ActionFailed::class.java, deleted).message,
            )
            assertNull(deleted?.cause)

            // A keyed tool's unknown outcome is recorded: the retry gets it without calling the provider again
            coEvery { tools.manager.createContact(any(), any()) } returns Result.failure(unknown)
            val keyedMessage =
                "The outcome is unknown: check with ${PREFIX}get_contact or ${PREFIX}search_contacts before retrying " +
                    "with a new idempotency_key"
            assertEquals(keyedMessage, tools.failure(ContactToolNames.CREATE, create("unknown"))?.message)
            assertEquals(keyedMessage, tools.failure(ContactToolNames.CREATE, create("unknown"))?.message)
            coVerify(exactly = 2) { tools.manager.createContact(any(), any()) }

            val refused = ContactsError.Failed(ContactsError.Failed.Reason.REFUSED, IllegalStateException("x"))
            coEvery { tools.manager.deleteContact(7) } returns Result.failure(refused)
            assertEquals(
                "The contacts provider refused the change",
                tools.failure(ContactToolNames.DELETE, confirmedDelete())?.message,
            )
        }
}
