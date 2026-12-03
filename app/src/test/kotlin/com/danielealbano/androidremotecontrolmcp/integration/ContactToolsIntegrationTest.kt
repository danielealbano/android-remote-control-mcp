package com.danielealbano.androidremotecontrolmcp.integration

import com.danielealbano.androidremotecontrolmcp.data.model.ContactAccount
import com.danielealbano.androidremotecontrolmcp.data.model.ContactDetail
import com.danielealbano.androidremotecontrolmcp.data.model.ContactEntryKind
import com.danielealbano.androidremotecontrolmcp.data.model.ContactSearchPage
import com.danielealbano.androidremotecontrolmcp.data.model.CreatedContact
import com.danielealbano.androidremotecontrolmcp.data.model.NewContact
import com.danielealbano.androidremotecontrolmcp.data.model.PlaceholderFormat
import com.danielealbano.androidremotecontrolmcp.data.model.PrivacyModeConfig
import com.danielealbano.androidremotecontrolmcp.data.model.UpdatedContact
import com.danielealbano.androidremotecontrolmcp.mcp.tools.McpToolUtils
import com.danielealbano.androidremotecontrolmcp.privacy.PiiCategory
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyModeStatus
import com.danielealbano.androidremotecontrolmcp.services.contacts.ContactsManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.slot
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("Contact tools integration tests")
class ContactToolsIntegrationTest {
    @BeforeEach
    fun setUp() {
        McpIntegrationTestHelper.mockAndroidLog()
    }

    @AfterEach
    fun tearDown() {
        McpIntegrationTestHelper.unmockAndroidLog()
    }

    private fun textOf(result: CallToolResult) = (result.content.first() as TextContent).text

    private fun keyed(
        key: String,
        build: JsonObjectBuilder.() -> Unit,
    ): JsonObject =
        buildJsonObject {
            put("idempotency_key", key)
            build()
        }

    /** Every contacts manager call the ten tools make, answered with a success. */
    private fun stubSuccesses(manager: ContactsManager) {
        coEvery { manager.listAccounts() } returns
            Result.success(listOf(ContactAccount("a1b2c3d4", "com.google", "a@example.com", false, true)))
        coEvery { manager.search(any(), any(), any(), any()) } returns
            Result.success(ContactSearchPage(emptyList(), 0, 0, false))
        coEvery { manager.getContact(7, false) } returns
            Result.success(ContactDetail(7, "Ann", 40, false, emptyList(), null))
        coEvery { manager.listGroups(null) } returns Result.success(emptyList())
        coEvery { manager.createContact(any(), any()) } returns Result.success(CreatedContact(7, 1))
        coEvery { manager.updateContact(any(), any(), any(), any()) } returns
            Result.success(UpdatedContact(7, 1, emptyList()))
        coEvery { manager.deleteContact(7) } returns Result.success(Unit)
        coEvery { manager.createGroup(any(), any(), any()) } returns Result.success(5L)
        coEvery { manager.renameGroup(5, any()) } returns Result.success(Unit)
        coEvery { manager.deleteGroup(5) } returns Result.success(Unit)
    }

    private val reads =
        mapOf(
            "list_contact_accounts" to buildJsonObject { },
            "search_contacts" to buildJsonObject { put("query", "ann") },
            "get_contact" to buildJsonObject { put("contact_id", 7) },
            "list_contact_groups" to buildJsonObject { },
        )

    private val writes =
        mapOf(
            "create_contact" to
                keyed("c1") {
                    put("account_id", "a1b2c3d4")
                    putJsonObject("name") { put("given", "Ann") }
                },
            "update_contact" to
                keyed("u1") {
                    put("contact_id", 7)
                    putJsonArray("operations") {
                        addJsonObject {
                            put("op", "set_starred")
                            put("starred", true)
                        }
                    }
                },
            "delete_contact" to
                buildJsonObject {
                    put("contact_id", 7)
                    put("confirm", true)
                },
            "create_contact_group" to
                keyed("g1") {
                    put("account_id", "a1b2c3d4")
                    put("title", "Team")
                },
            "rename_contact_group" to
                buildJsonObject {
                    put("group_id", 5)
                    put("title", "Pals")
                },
            "delete_contact_group" to
                buildJsonObject {
                    put("group_id", 5)
                    put("confirm", true)
                },
        )

    @Test
    fun `tools listed with the warning on read tools only`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            stubSuccesses(deps.contactsManager)

            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                val listed =
                    client
                        .listTools()
                        .tools
                        .map { it.name }
                        .toSet()
                assertTrue(listed.containsAll((reads.keys + writes.keys).map { "android_$it" }), "$listed")
                reads.forEach { (tool, arguments) ->
                    val result = client.callTool(name = "android_$tool", arguments = arguments)
                    assertNotEquals(true, result.isError, tool)
                    assertEquals(McpToolUtils.UNTRUSTED_CONTENT_WARNING, textOf(result).lines().first(), tool)
                }
                writes.forEach { (tool, arguments) ->
                    val result = client.callTool(name = "android_$tool", arguments = arguments)
                    assertNotEquals(true, result.isError, "$tool: ${textOf(result)}")
                    assertTrue(textOf(result).startsWith("{"), tool)
                }
            }
        }

    @Test
    fun `placeholders in arguments with Privacy Mode on`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            McpIntegrationTestHelper.setPrivacy(
                deps,
                PrivacyModeConfig(enabled = true),
                PrivacyModeStatus.Unavailable("none"),
            )
            val phone =
                deps.pseudonymStore.placeholderFor("+15555550100", PiiCategory.PHONE_NUMBERS, PlaceholderFormat.HASHED)
            val request = slot<NewContact>()
            coEvery { deps.contactsManager.createContact(capture(request), any()) } returns
                Result.success(CreatedContact(7, 1))

            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                val created =
                    client.callTool(
                        name = "android_create_contact",
                        arguments =
                            keyed("p1") {
                                put("account_id", "a1b2c3d4")
                                putJsonArray("phones") { addJsonObject { put("number", phone) } }
                            },
                    )
                assertNotEquals(true, created.isError, textOf(created))
                assertEquals(
                    "+15555550100",
                    request.captured.entries
                        .single()
                        .fields["number"],
                )

                val refused =
                    client.callTool(
                        name = "android_create_contact",
                        arguments =
                            keyed("p2") {
                                put("account_id", "a1b2c3d4")
                                putJsonObject("name") { put("given", "[NAME_9]") }
                                putJsonArray("emails") { addJsonObject { put("address", "[REDACTED:EMAIL]") } }
                            },
                    )
                assertEquals(true, refused.isError)
                val refusal = textOf(refused)
                assertTrue(refusal.contains("name.given, emails[0].address: unknown placeholder"), refusal)
                coVerify(exactly = 1) { deps.contactsManager.createContact(any(), any()) }
            }
        }

    @Test
    fun `placeholders in arguments with Privacy Mode off`() =
        runTest {
            val deps = McpIntegrationTestHelper.createMockDependencies()
            val phone =
                deps.pseudonymStore.placeholderFor("+15555550100", PiiCategory.PHONE_NUMBERS, PlaceholderFormat.HASHED)
            val request = slot<NewContact>()
            coEvery { deps.contactsManager.createContact(capture(request), any()) } returns
                Result.success(CreatedContact(7, 1))

            McpIntegrationTestHelper.withTestApplication(deps) { client, _ ->
                val created =
                    client.callTool(
                        name = "android_create_contact",
                        arguments =
                            keyed("p1") {
                                put("account_id", "a1b2c3d4")
                                putJsonObject("name") { put("given", "[NAME_9]") }
                                putJsonArray("phones") { addJsonObject { put("number", phone) } }
                                putJsonArray("emails") { addJsonObject { put("address", "[REDACTED:EMAIL]") } }
                            },
                    )
                assertNotEquals(true, created.isError, textOf(created))
                val fields = request.captured.entries.associate { it.kind to it.fields }
                assertEquals("[NAME_9]", fields.getValue(ContactEntryKind.NAME)["given"])
                assertEquals("+15555550100", fields.getValue(ContactEntryKind.PHONE)["number"])
                assertEquals("[REDACTED:EMAIL]", fields.getValue(ContactEntryKind.EMAIL)["address"])
            }
        }
}
