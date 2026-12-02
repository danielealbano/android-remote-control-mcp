package com.danielealbano.androidremotecontrolmcp.integration

import android.util.Log
import com.danielealbano.androidremotecontrolmcp.data.model.ContactEntry
import com.danielealbano.androidremotecontrolmcp.data.model.ContactEntryKind
import com.danielealbano.androidremotecontrolmcp.data.model.ContactOperation
import com.danielealbano.androidremotecontrolmcp.data.model.ContactSearchPage
import com.danielealbano.androidremotecontrolmcp.data.model.ContactSearchRow
import com.danielealbano.androidremotecontrolmcp.data.model.PlaceholderFormat
import com.danielealbano.androidremotecontrolmcp.data.model.PrivacyModeConfig
import com.danielealbano.androidremotecontrolmcp.data.model.UpdatedContact
import com.danielealbano.androidremotecontrolmcp.privacy.PiiCategory
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyModeStatus
import com.danielealbano.androidremotecontrolmcp.services.contacts.ContactsError
import io.mockk.coEvery
import io.mockk.slot
import io.mockk.verify
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.util.Locale

private const val SECRET = "555-0199-secret"

@DisplayName("Contacts Privacy Mode integration tests")
class ContactsPrivacyIntegrationTest {
    private lateinit var originalLocale: Locale

    @BeforeEach
    fun setUp() {
        originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
        McpIntegrationTestHelper.mockAndroidLog()
    }

    @AfterEach
    fun tearDown() {
        Locale.setDefault(originalLocale)
        McpIntegrationTestHelper.unmockAndroidLog()
    }

    private fun textOf(result: CallToolResult) = (result.content.first() as TextContent).text

    private fun JsonObject.text(field: String): String = getValue(field).jsonPrimitive.content

    private fun JsonObject.first(kind: String): JsonObject = getValue(kind).jsonArray[0].jsonObject

    @Test
    fun `search pseudonymizes and round trips into update`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            // No model: structured contact values still get their placeholders
            McpIntegrationTestHelper.setPrivacy(
                deps,
                PrivacyModeConfig(enabled = true),
                PrivacyModeStatus.Unavailable("none"),
            )
            val row =
                ContactSearchRow(
                    contactId = 7,
                    displayName = "Ann Lee",
                    displayNameSource = 40,
                    starred = false,
                    phones = listOf(ContactEntry(ContactEntryKind.PHONE, 2, mapOf("number" to "+1 650-253-0000"))),
                    emails = listOf(ContactEntry(ContactEntryKind.EMAIL, 3, mapOf("address" to "ann@example.com"))),
                )
            coEvery { deps.contactsManager.search("Ann", 50, 0, true) } returns
                Result.success(ContactSearchPage(listOf(row), 1, 0, false))
            val operations = slot<List<ContactOperation>>()
            coEvery { deps.contactsManager.updateContact(7, null, capture(operations), any()) } returns
                Result.success(UpdatedContact(7, 1, listOf(10)))

            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                val search = client.callTool(name = "android_search_contacts", arguments = mapOf("query" to "Ann"))
                val found = textOf(search)
                listOf("Ann Lee", "650-253-0000", "ann@example.com").forEach { assertFalse(found.contains(it), found) }
                val page = Json.parseToJsonElement(found.substringAfter('\n')).jsonObject
                val contact = page.first("contacts")
                assertTrue(contact.text("display_name").startsWith("NAME#"))
                val email = contact.first("emails").text("address")
                assertTrue(email.startsWith("EMAIL#"), email)

                val updated =
                    client.callTool(
                        name = "android_update_contact",
                        arguments =
                            buildJsonObject {
                                put("contact_id", 7)
                                put("idempotency_key", "r1")
                                putJsonArray("operations") {
                                    addJsonObject {
                                        put("op", "add_email")
                                        put("address", email)
                                    }
                                }
                            },
                    )
                assertFalse(updated.isError == true, textOf(updated))
                val added = operations.captured.single() as ContactOperation.AddEmail
                assertEquals("ann@example.com", added.entry.fields["address"])
            }
        }

    @Test
    fun `no contact data in logs or errors`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            val cause = IllegalStateException("content://com.android.contacts/data/filter/$SECRET")
            coEvery { deps.contactsManager.getContact(7, false) } returns
                Result.failure(ContactsError.Failed(ContactsError.Failed.Reason.REFUSED, cause))
            val date =
                deps.pseudonymStore.placeholderFor("not-a-date-$SECRET", PiiCategory.NAMES, PlaceholderFormat.HASHED)

            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                val read = client.callTool(name = "android_get_contact", arguments = mapOf("contact_id" to 7))
                assertTrue(read.isError == true)
                assertTrue(textOf(read).contains("The contacts provider could not be read"), textOf(read))
                assertFalse(textOf(read).contains(SECRET))

                val bad =
                    client.callTool(
                        name = "android_update_contact",
                        arguments =
                            buildJsonObject {
                                put("contact_id", 7)
                                put("idempotency_key", "b1")
                                putJsonArray("operations") {
                                    addJsonObject {
                                        put("op", "add_event")
                                        put("date", date)
                                    }
                                }
                            },
                    )
                assertTrue(bad.isError == true)
                assertTrue(textOf(bad).contains("operations[0].date: expected YYYY-MM-DD or --MM-DD"), textOf(bad))
                assertFalse(textOf(bad).contains(SECRET))
            }

            deps.serverLog.entries.forEach { assertFalse(it.message.contains(SECRET), it.message) }
            verify(exactly = 0) { Log.d(any(), match { it.contains(SECRET) }) }
            verify(exactly = 0) { Log.i(any(), match { it.contains(SECRET) }) }
            verify(exactly = 0) { Log.w(any<String>(), match<String> { it.contains(SECRET) }) }
            verify(exactly = 0) { Log.w(any<String>(), match<Throwable> { it.message.orEmpty().contains(SECRET) }) }
            verify(exactly = 0) { Log.e(any(), match { it.contains(SECRET) }) }
            verify(exactly = 0) { Log.e(any(), any(), match { it.message.orEmpty().contains(SECRET) }) }
        }
}
