package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.ContactAccount
import com.danielealbano.androidremotecontrolmcp.data.model.ContactDetail
import com.danielealbano.androidremotecontrolmcp.data.model.ContactGroup
import com.danielealbano.androidremotecontrolmcp.data.model.ContactPhoto
import com.danielealbano.androidremotecontrolmcp.data.model.ContactSearchPage
import com.danielealbano.androidremotecontrolmcp.data.model.ContactSearchRow
import com.danielealbano.androidremotecontrolmcp.data.model.Limit
import com.danielealbano.androidremotecontrolmcp.data.model.LimitsConfig
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.services.contacts.ContactsError
import io.mockk.coEvery
import io.mockk.coVerify
import io.modelcontextprotocol.kotlin.sdk.types.ImageContent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.util.Base64

@DisplayName("Contact read tools")
class ContactReadToolsTest {
    private val emptyPage = ContactSearchPage(emptyList(), 0, 0, false)

    private fun detail(photo: ContactPhoto?) = ContactDetail(7, "Ann", 40, false, emptyList(), photo)

    private fun photoArguments(contactId: Long) =
        buildJsonObject {
            put("contact_id", contactId)
            put("include_photo", true)
        }

    @Test
    fun `search params`() =
        runTest {
            val tools = ContactToolFixture(this)
            coEvery { tools.manager.search(any(), any(), any()) } returns Result.success(emptyPage)

            tools.call(ContactToolNames.SEARCH, buildJsonObject { })
            tools.call(
                ContactToolNames.SEARCH,
                buildJsonObject {
                    put("query", "ann")
                    put("limit", 200)
                    put("offset", 3)
                },
            )
            coVerify { tools.manager.search(null, 50, 0) }
            coVerify { tools.manager.search("ann", 200, 3) }

            listOf(
                buildJsonObject { put("limit", 0) } to "limit: must be 1 to 200",
                buildJsonObject { put("limit", 201) } to "limit: must be 1 to 200",
                buildJsonObject { put("offset", -1) } to "offset: must be 0 or more",
            ).forEach { (arguments, message) ->
                val error = tools.failure(ContactToolNames.SEARCH, arguments)
                assertEquals(message, assertInstanceOf(McpToolException.InvalidParams::class.java, error).message)
            }

            val privacyOn = ContactToolFixture(this, privacyEnabled = true)
            coEvery { privacyOn.manager.search(any(), any(), any()) } returns Result.success(emptyPage)
            privacyOn.call(ContactToolNames.SEARCH, buildJsonObject { put("query", "ann") })
            coVerify { privacyOn.manager.search("ann", 50, 0) }
        }

    @Test
    fun `search limit follows the page size limit and can be unlimited`() =
        runTest {
            val small = ContactToolFixture(this, limits = LimitsConfig(values = mapOf(Limit.PAGE_SIZE to 10)))
            coEvery { small.manager.search(any(), any(), any()) } returns Result.success(emptyPage)
            small.call(ContactToolNames.SEARCH, buildJsonObject { put("limit", 10) })
            coVerify { small.manager.search(null, 10, 0) }
            val error = small.failure(ContactToolNames.SEARCH, buildJsonObject { put("limit", 11) })
            assertEquals(
                "limit: must be 1 to 10",
                assertInstanceOf(McpToolException.InvalidParams::class.java, error).message,
            )

            val unlimited =
                ContactToolFixture(
                    this,
                    limits = LimitsConfig(unlimited = setOf(Limit.PAGE_SIZE)),
                )
            coEvery { unlimited.manager.search(any(), any(), any()) } returns Result.success(emptyPage)
            unlimited.call(ContactToolNames.SEARCH, buildJsonObject { put("limit", 100_000) })
            coVerify { unlimited.manager.search(null, 100_000, 0) }
        }

    @Test
    fun `get_contact photo flag`() =
        runTest {
            val tools = ContactToolFixture(this)
            val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1)
            val photo = ContactPhoto(jpeg, "image/jpeg")
            coEvery { tools.manager.getContact(7, true) } returns Result.success(detail(photo))
            coEvery { tools.manager.getContact(8, true) } returns Result.success(detail(null))
            coEvery { tools.manager.getContact(9, false) } returns Result.success(detail(null))

            val withPhoto = tools.call(ContactToolNames.GET, photoArguments(7))
            assertEquals(JsonPrimitive("attached"), jsonOf(withPhoto)["photo"])
            val image = assertInstanceOf(ImageContent::class.java, withPhoto.content[1])
            assertEquals("image/jpeg" to Base64.getEncoder().encodeToString(jpeg), image.mimeType to image.data)
            assertEquals(McpToolUtils.UNTRUSTED_CONTENT_WARNING, firstLineOf(withPhoto))

            val noPhoto = tools.call(ContactToolNames.GET, photoArguments(8))
            assertEquals(JsonNull, jsonOf(noPhoto)["photo"])
            assertEquals(1, noPhoto.content.size)

            val withoutFlag = tools.call(ContactToolNames.GET, buildJsonObject { put("contact_id", 9) })
            assertFalse("photo" in jsonOf(withoutFlag))
        }

    @Test
    fun `read tools use the privacy gate only with Privacy Mode on`() =
        runTest {
            // Each tool returns one value: an e-mail account name, two display names (structured), a group title (text)
            val reads =
                listOf(
                    Triple(ContactToolNames.LIST_ACCOUNTS, buildJsonObject { }, false),
                    Triple(ContactToolNames.SEARCH, buildJsonObject { }, false),
                    Triple(ContactToolNames.GET, buildJsonObject { put("contact_id", 7) }, false),
                    Triple(ContactToolNames.LIST_GROUPS, buildJsonObject { }, true),
                )
            val row = ContactSearchRow(7, "Ann", 40, false, emptyList(), emptyList())
            val page = ContactSearchPage(listOf(row), 1, 0, false)
            listOf(false, true).forEach { privacyEnabled ->
                reads.forEach { (name, arguments, freeText) ->
                    val tools = ContactToolFixture(this, privacyEnabled)
                    coEvery { tools.manager.listAccounts() } returns
                        Result.success(listOf(ContactAccount("a1", "com.google", "ann@example.com", false, true)))
                    coEvery { tools.manager.search(any(), any(), any()) } returns Result.success(page)
                    coEvery { tools.manager.getContact(7, false) } returns Result.success(detail(null))
                    coEvery { tools.manager.listGroups(null) } returns
                        Result.success(listOf(ContactGroup(5, "a1", "Friends", false, 1)))

                    tools.call(name, arguments)

                    val batches = if (privacyEnabled) 1 else 0
                    coVerify(exactly = if (freeText) 0 else batches) { tools.gate.fields(any()) }
                    coVerify(exactly = if (freeText) batches else 0) { tools.gate.texts(any()) }
                }
            }
        }

    @Test
    fun `errors map to the R12 messages`() =
        runTest {
            val tools = ContactToolFixture(this)
            val failures =
                listOf(
                    ContactsError.PermissionDenied(SecurityException("denied")) to
                        (McpToolException.PermissionDenied::class.java to "Contacts permission is not granted"),
                    ContactsError.Failed(ContactsError.Failed.Reason.REFUSED, IllegalStateException("x")) to
                        (McpToolException.ActionFailed::class.java to "The contacts provider could not be read"),
                    ContactsError.NotFound(ContactsError.IdKind.CONTACT) to
                        (McpToolException.ActionFailed::class.java to "contact_id not found"),
                    ContactsError.Invalid("account_id", "matches more than one account") to
                        (McpToolException.InvalidParams::class.java to "account_id: matches more than one account"),
                )
            failures.forEach { (contactsError, expected) ->
                coEvery { tools.manager.getContact(7, false) } returns Result.failure(contactsError)

                val error = tools.failure(ContactToolNames.GET, buildJsonObject { put("contact_id", 7) })

                assertEquals(expected.second, assertInstanceOf(expected.first, error).message)
                assertNull(error?.cause)
            }
        }
}
