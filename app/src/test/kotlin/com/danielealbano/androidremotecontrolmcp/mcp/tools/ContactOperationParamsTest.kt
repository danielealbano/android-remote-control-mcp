package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.ContactEntryKind
import com.danielealbano.androidremotecontrolmcp.data.model.ContactOperation
import com.danielealbano.androidremotecontrolmcp.data.model.NewEntry
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

private const val SECRET = "s3cr3t-value"

@DisplayName("Contact operation and create params")
class ContactOperationParamsTest {
    /** One operation object from its `op` and its fields (strings, numbers, booleans or JSON elements). */
    private fun op(
        name: String,
        vararg fields: Pair<String, Any?>,
    ): JsonObject =
        buildJsonObject {
            put("op", name)
            fields.forEach { (key, value) ->
                when (value) {
                    is String -> put(key, value)
                    is Number -> put(key, value)
                    is Boolean -> put(key, value)
                    is JsonElement -> put(key, value)
                }
            }
        }

    private fun operations(vararg operations: JsonObject): JsonObject =
        buildJsonObject { putJsonArray("operations") { operations.forEach { add(it) } } }

    private fun parse(arguments: JsonObject) = ContactOperationParams.parse(ContactArgumentReader(arguments))

    private fun refusal(arguments: JsonObject): String =
        assertThrows<McpToolException.InvalidParams> { parse(arguments) }.message.orEmpty()

    @Test
    fun `valid input`() {
        val parsed =
            parse(
                operations(
                    op("add_phone", "number" to "555", "type" to "work"),
                    op("add_email", "address" to "a@example.com"),
                    op("add_address", "city" to "Town"),
                    op("add_nickname", "name" to "Annie"),
                    op("add_organization", "department" to "R&D"),
                    op("add_event", "date" to "2020-02-29", "type" to "birthday"),
                    op("add_event", "date" to "--05-17"),
                    op("add_website", "url" to "https://example.com"),
                    op("add_im", "handle" to "ann", "protocol" to "Signal"),
                    op("add_relation", "name" to "Bo", "type" to "custom", "label" to "mentor"),
                    op("remove_entry", "entry_id" to 3),
                    op("set_name", "given" to "Ann", "family" to "Lee"),
                    op("set_note", "text" to ""),
                    op("set_starred", "starred" to true),
                    op("add_to_group", "group_id" to 5),
                    op("remove_from_group", "group_id" to 6),
                ),
            )

        assertEquals(
            listOf(
                ContactOperation.AddPhone(NewEntry(ContactEntryKind.PHONE, mapOf("number" to "555", "type" to "work"))),
                ContactOperation.AddEmail(NewEntry(ContactEntryKind.EMAIL, mapOf("address" to "a@example.com"))),
                ContactOperation.AddAddress(NewEntry(ContactEntryKind.ADDRESS, mapOf("city" to "Town"))),
                ContactOperation.AddNickname(NewEntry(ContactEntryKind.NICKNAME, mapOf("name" to "Annie"))),
                ContactOperation.AddOrganization(NewEntry(ContactEntryKind.ORGANIZATION, mapOf("department" to "R&D"))),
                ContactOperation.AddEvent(
                    NewEntry(ContactEntryKind.EVENT, mapOf("date" to "2020-02-29", "type" to "birthday")),
                ),
                ContactOperation.AddEvent(NewEntry(ContactEntryKind.EVENT, mapOf("date" to "--05-17"))),
                ContactOperation.AddWebsite(NewEntry(ContactEntryKind.WEBSITE, mapOf("url" to "https://example.com"))),
                ContactOperation.AddIm(NewEntry(ContactEntryKind.IM, mapOf("handle" to "ann", "protocol" to "Signal"))),
                ContactOperation.AddRelation(
                    NewEntry(ContactEntryKind.RELATION, mapOf("name" to "Bo", "type" to "custom", "label" to "mentor")),
                ),
                ContactOperation.RemoveEntry(3),
                ContactOperation.SetName(NewEntry(ContactEntryKind.NAME, mapOf("given" to "Ann", "family" to "Lee"))),
                ContactOperation.SetNote(""),
                ContactOperation.SetStarred(true),
                ContactOperation.AddToGroup(5),
                ContactOperation.RemoveFromGroup(6),
            ),
            parsed,
        )

        // No size caps: many operations and long values pass
        val many = parse(operations(*Array(1000) { op("set_note", "text" to "x".repeat(10_000)) }))
        assertEquals(1000, many.size)

        val created =
            ContactCreateParams.parse(
                ContactArgumentReader(
                    buildJsonObject {
                        put("account_id", "a1b2c3d4")
                        putJsonObject("note") { put("text", "hello") }
                        putJsonArray("emails") { addJsonObject { put("address", "a@example.com") } }
                        put("starred", false)
                        putJsonArray("group_ids") { add(5) }
                    },
                ),
            )
        assertEquals(
            listOf(ContactEntryKind.EMAIL, ContactEntryKind.NOTE),
            created.entries.map { it.kind },
        )
        assertEquals(false to listOf(5L), created.starred to created.groupIds)
    }

    @Test
    fun `invalid input names the path only`() {
        listOf(
            operations(op("fly")) to "operations[0].op: unknown operation",
            buildJsonObject { putJsonArray("operations") { } } to "operations: at least one operation is required",
            operations(op("add_phone", "number" to SECRET, "type" to "custom")) to
                "operations[0].label: required when type is custom",
            operations(op("add_phone", "number" to SECRET, "type" to SECRET)) to
                "operations[0].type: unknown type",
            operations(op("add_event", "date" to "2021-02-29")) to
                "operations[0].date: expected YYYY-MM-DD or --MM-DD",
            operations(op("add_event", "date" to "2020-2-3")) to
                "operations[0].date: expected YYYY-MM-DD or --MM-DD",
            operations(op("remove_entry", "entry_id" to 0)) to
                "operations[0].entry_id: expected an integer greater than 0",
            operations(op("remove_entry", "entry_id" to "5")) to
                "operations[0].entry_id: expected an integer greater than 0",
            operations(op("remove_entry", "entry_id" to 5.5)) to
                "operations[0].entry_id: expected an integer greater than 0",
            Json.parseToJsonElement("""{"operations":[{"op":"remove_entry","entry_id":99999999999999999999}]}""")
                .jsonObject to "operations[0].entry_id: expected an integer greater than 0",
            operations(op("add_phone", "number" to 555)) to "operations[0].number: expected a string",
            operations(op("add_phone")) to "operations[0].number: required",
            operations(op("add_phone", "number" to " ")) to "operations[0].number: required",
            operations(op("add_organization")) to
                "operations[0].company|title|department: at least one is required",
            operations(op("set_starred", "starred" to JsonNull)) to
                "operations[0].starred: must not be null",
            operations(op("set_starred", "starred" to "true")) to "operations[0].starred: expected a boolean",
            buildJsonObject { put("operations", SECRET) } to "operations: expected an array",
        ).forEach { (arguments, message) ->
            val refused = refusal(arguments)
            assertEquals(message, refused)
            assertFalse(refused.contains(SECRET), refused)
        }

        val noIdentity =
            assertThrows<McpToolException.InvalidParams> {
                ContactCreateParams.parse(
                    ContactArgumentReader(
                        buildJsonObject {
                            put("account_id", "a1b2c3d4")
                            putJsonObject("note") { put("text", SECRET) }
                        },
                    ),
                )
            }
        assertEquals("name|phones|emails: at least one is required", noIdentity.message)
    }
}
