package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.services.contacts.ContactsError
import io.mockk.coEvery
import io.mockk.coVerify
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("Contact group tools")
class ContactGroupToolsTest {
    private fun create(
        key: String,
        title: String = "Team",
    ) = buildJsonObject {
        put("account_id", "a1b2c3d4")
        put("title", title)
        put("idempotency_key", key)
    }

    private fun rename(title: String = "Pals") =
        buildJsonObject {
            put("group_id", 5)
            put("title", title)
        }

    @Test
    fun `confirm must be the boolean true`() =
        runTest {
            val tools = ContactToolFixture(this)
            coEvery { tools.manager.deleteGroup(5) } returns Result.success(Unit)

            listOf(null, false, "true").forEach { confirm ->
                val arguments =
                    buildJsonObject {
                        put("group_id", 5)
                        when (confirm) {
                            is Boolean -> put("confirm", confirm)
                            is String -> put("confirm", confirm)
                        }
                    }
                assertInstanceOf(
                    McpToolException.InvalidParams::class.java,
                    tools.failure(ContactToolNames.DELETE_GROUP, arguments),
                )
            }
            coVerify(exactly = 0) { tools.manager.deleteGroup(any()) }

            val deleted =
                tools.call(
                    ContactToolNames.DELETE_GROUP,
                    buildJsonObject {
                        put("group_id", 5)
                        put("confirm", true)
                    },
                )
            assertEquals("""{"deleted_group_id":5}""", firstLineOf(deleted))
        }

    @Test
    fun `keyed tools`() =
        runTest {
            val tools = ContactToolFixture(this)
            coEvery { tools.manager.createGroup("a1b2c3d4", "Team", any()) } returns Result.success(11L)

            val first = tools.call(ContactToolNames.CREATE_GROUP, create("g1"))
            val retry = tools.call(ContactToolNames.CREATE_GROUP, create("g1"))

            assertEquals("""{"group_id":11}""", firstLineOf(first))
            assertEquals(firstLineOf(first), firstLineOf(retry))
            coVerify(exactly = 1) { tools.manager.createGroup(any(), any(), any()) }
            val reused = tools.failure(ContactToolNames.CREATE_GROUP, create("g1", title = "Other"))
            assertInstanceOf(McpToolException.InvalidParams::class.java, reused)
            val blank = tools.failure(ContactToolNames.CREATE_GROUP, create("g2", title = " "))
            assertEquals("title: must not be blank", blank?.message)
        }

    @Test
    fun `errors map to the R12 messages`() =
        runTest {
            val tools = ContactToolFixture(this)
            listOf(
                ContactsError.TooLarge(null) to "The title is too long: shorten it",
                ContactsError.Failed(ContactsError.Failed.Reason.CHANGED, null) to
                    "The group changed during this call: read it again with ${PREFIX}list_contact_groups",
                ContactsError.Failed(ContactsError.Failed.Reason.UNKNOWN, IllegalStateException("x")) to
                    "The outcome is unknown: check with ${PREFIX}list_contact_groups before retrying",
                ContactsError.ReadOnly(ContactsError.ReadOnlyKind.SYSTEM_GROUP) to "The group is a system group",
                ContactsError.NotFound(ContactsError.IdKind.GROUP) to "group_id not found",
            ).forEach { (contactsError, message) ->
                coEvery { tools.manager.renameGroup(5, "Pals") } returns Result.failure(contactsError)

                val error = tools.failure(ContactToolNames.RENAME_GROUP, rename())

                assertEquals(message, assertInstanceOf(McpToolException::class.java, error).message)
                assertNull(error?.cause)
            }

            val refused = ContactsError.Failed(ContactsError.Failed.Reason.REFUSED, IllegalStateException("x"))
            coEvery { tools.manager.listGroups(null) } returns Result.failure(refused)
            assertEquals(
                "The contacts provider could not be read",
                tools.failure(ContactToolNames.LIST_GROUPS, buildJsonObject { })?.message,
            )
            coEvery { tools.manager.createGroup(any(), any(), any()) } returns
                Result.failure(ContactsError.Failed(ContactsError.Failed.Reason.UNKNOWN, null))
            assertEquals(
                "The outcome is unknown: check with ${PREFIX}list_contact_groups before retrying with a new " +
                    "idempotency_key",
                tools.failure(ContactToolNames.CREATE_GROUP, create("unknown"))?.message,
            )
        }
}
