package com.danielealbano.androidremotecontrolmcp.e2e

import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.ImageContent
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.util.UUID

private const val READ_ONLY_TYPE = "com.example.e2e.readonly"
private const val CONTACTS_URI = "content://com.android.contacts"
private const val PHOTO_RECEIVER =
    "${AndroidContainerSetup.APP_PACKAGE}/com.danielealbano.androidremotecontrolmcp.debug.E2EContactPhotoReceiver"
private const val PHOTO_ACTION = "com.danielealbano.androidremotecontrolmcp.debug.E2E_CONTACT_PHOTO"
private const val PHOTO_TIMEOUT_MS = 30_000L
private const val POLL_MS = 500L

/**
 * The contacts tools against redroid's real contacts provider, in the device's local account. A read-only source is a
 * raw contact of a made-up account type with no authenticator, inserted with `adb shell content` right before use:
 * the provider purges such accounts whenever it restarts. Every test uses its own name prefix (the container is
 * shared), deletes what it created and does not depend on the order of the tests. `normalized` is never asserted,
 * as libphonenumber may not validate the test numbers.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class E2EContactsTest {
    private lateinit var localAccountId: String

    @BeforeAll
    fun setUp() =
        runBlocking {
            val accounts = call("list_contact_accounts").getValue("accounts").jsonArray.map { it.jsonObject }
            val local = accounts.first { it.getValue("local").jsonPrimitive.boolean }
            localAccountId = local.getValue("account_id").jsonPrimitive.content
        }

    // ─── Helpers ─────────────────────────────────────────────────────────

    private suspend fun raw(
        tool: String,
        arguments: JsonObject,
    ): CallToolResult =
        SharedAndroidContainer.mcpClient.callTool(
            "${AndroidContainerSetup.TOOL_NAME_PREFIX}$tool",
            arguments,
        )

    private fun textOf(result: CallToolResult): String = (result.content.first() as TextContent).text

    private suspend fun call(
        tool: String,
        arguments: JsonObject = buildJsonObject { },
    ): JsonObject {
        val result = raw(tool, arguments)
        check(result.isError != true) { "$tool failed: ${textOf(result)}" }
        return Json.parseToJsonElement(stripUntrustedWarning(textOf(result))).jsonObject
    }

    private suspend fun callError(
        tool: String,
        arguments: JsonObject,
    ): String {
        val result = raw(tool, arguments)
        check(result.isError == true) { "$tool unexpectedly succeeded: ${textOf(result)}" }
        return textOf(result)
    }

    private fun prefix(): String =
        "Zq" +
            UUID
                .randomUUID()
                .toString()
                .filter { it.isLetter() }
                .take(8)

    private fun key(): String = UUID.randomUUID().toString()

    private suspend fun create(
        name: String,
        build: JsonObjectBuilder.() -> Unit = {},
    ): JsonObject =
        call(
            "create_contact",
            buildJsonObject {
                put("account_id", localAccountId)
                put("idempotency_key", key())
                putJsonObject("name") { put("given", name) }
                build()
            },
        )

    private suspend fun contact(contactId: Long): JsonObject =
        call(
            "get_contact",
            buildJsonObject { put("contact_id", contactId) },
        )

    private suspend fun delete(contactId: Long) {
        call(
            "delete_contact",
            buildJsonObject {
                put("contact_id", contactId)
                put("confirm", true)
            },
        )
    }

    private suspend fun search(
        query: String,
        limit: Int = 50,
        offset: Int = 0,
    ): JsonObject =
        call(
            "search_contacts",
            buildJsonObject {
                put("query", query)
                put("limit", limit)
                put("offset", offset)
            },
        )

    private suspend fun update(
        contactId: Long,
        accountId: String? = null,
        vararg operations: JsonObject,
    ): CallToolResult =
        raw(
            "update_contact",
            buildJsonObject {
                put("contact_id", contactId)
                put("idempotency_key", key())
                accountId?.let { put("account_id", it) }
                putJsonArray("operations") { operations.forEach { add(it) } }
            },
        )

    private fun op(
        name: String,
        vararg fields: Pair<String, Any>,
    ): JsonObject =
        buildJsonObject {
            put("op", name)
            fields.forEach { (field, value) ->
                when (value) {
                    is String -> put(field, value)
                    is Number -> put(field, value)
                    is Boolean -> put(field, value)
                }
            }
        }

    private fun JsonObject.id(name: String): Long = getValue(name).jsonPrimitive.long

    private fun JsonObject.text(name: String): String? =
        get(name)
            ?.takeUnless { it is JsonNull }
            ?.jsonPrimitive
            ?.content

    private fun JsonObject.parts(): List<JsonObject> = getValue("parts").jsonArray.map { it.jsonObject }

    /** The single part of the contact [contactId]. */
    private suspend fun onlyPart(contactId: Long): JsonObject = contact(contactId).parts().single()

    private fun JsonObject.entries(kind: String): List<JsonObject> = (getValue(kind) as JsonArray).map { it.jsonObject }

    /** Two fields of each entry of [kind]. */
    private fun JsonObject.pairs(
        kind: String,
        first: String,
        second: String,
    ): List<Pair<String?, String?>> = entries(kind).map { it.text(first) to it.text(second) }

    private fun contactIds(page: JsonObject): List<Long> =
        page
            .getValue("contacts")
            .jsonArray
            .map { it.jsonObject.id("contact_id") }

    private fun shell(command: String): String = StorageE2E.shell(command)

    /** Inserts a named raw contact of the made-up read-only account type; returns its raw contact and contact ids. */
    private fun insertReadOnly(name: String): Pair<Long, Long> {
        shell(
            "content insert --uri $CONTACTS_URI/raw_contacts --bind account_type:s:$READ_ONLY_TYPE " +
                "--bind account_name:s:$name",
        )
        val rawContactId =
            checkNotNull(firstNumber("_id", "raw_contacts", "account_name='$name' AND deleted=0")) {
                "The read-only raw contact was not inserted"
            }
        shell(
            "content insert --uri $CONTACTS_URI/data --bind raw_contact_id:l:$rawContactId " +
                "--bind mimetype:s:vnd.android.cursor.item/name --bind data1:s:$name",
        )
        val contactId =
            checkNotNull(firstNumber("contact_id", "raw_contacts", "_id=$rawContactId")) {
                "The read-only raw contact has no contact"
            }
        return rawContactId to contactId
    }

    /** The first value of [column] in the rows of the contacts provider [table] that match [where]; null for none. */
    private fun firstNumber(
        column: String,
        table: String,
        where: String,
    ): Long? =
        Regex("$column=(\\d+)")
            .find(shell("content query --uri $CONTACTS_URI/$table --projection $column --where \"$where\""))
            ?.groupValues
            ?.get(1)
            ?.toLong()

    private suspend fun createGroup(title: String): Long =
        call(
            "create_contact_group",
            buildJsonObject {
                put("account_id", localAccountId)
                put("title", title)
                put("idempotency_key", key())
            },
        ).id("group_id")

    private suspend fun deleteGroup(groupId: Long) {
        call(
            "delete_contact_group",
            buildJsonObject {
                put("group_id", groupId)
                put("confirm", true)
            },
        )
    }

    /** `create_contact` arguments with every entry kind, named [name]. */
    private fun everyEntryArguments(name: String): JsonObject =
        buildJsonObject {
            put("account_id", localAccountId)
            put("idempotency_key", key())
            putJsonObject("name") {
                put("given", name)
                put("family", "Rossi")
            }
            putJsonObject("note") { put("text", "met at the fair") }
            putJsonArray("nicknames") { addJsonObject { put("name", "${name}nick") } }
            putJsonArray("phones") {
                addJsonObject { put("number", "+1 650-555-0100") }
                addJsonObject {
                    put("number", "+1 650-555-0101")
                    put("type", "custom")
                    put("label", "boat")
                }
            }
            putJsonArray("emails") { addJsonObject { put("address", "$name@example.com") } }
            putJsonArray("addresses") {
                addJsonObject {
                    put("street", "1 Main St")
                    put("city", "Springfield")
                    put("type", "work")
                }
            }
            putJsonArray("organizations") {
                addJsonObject {
                    put("company", "Acme")
                    put("title", "CEO")
                }
            }
            putJsonArray("events") {
                addJsonObject {
                    put("date", "1990-05-17")
                    put("type", "birthday")
                }
                addJsonObject { put("date", "--12-25") }
            }
            putJsonArray("websites") { addJsonObject { put("url", "https://example.com/$name") } }
            putJsonArray("ims") {
                addJsonObject {
                    put("handle", "${name}im")
                    put("protocol", "Signal")
                }
            }
            putJsonArray("relations") {
                addJsonObject {
                    put("name", "Bo")
                    put("type", "spouse")
                }
            }
        }

    /** The [part] created from [everyEntryArguments] for [name], with the default types filled in. */
    private fun assertEveryEntry(
        part: JsonObject,
        name: String,
    ) {
        assertEquals(localAccountId, part.text("account_id"))
        assertEquals(name, part.getValue("name").jsonObject.text("given"))
        assertEquals("Rossi", part.getValue("name").jsonObject.text("family"))
        assertEquals("met at the fair", part.getValue("note").jsonObject.text("text"))
        assertEquals(listOf("${name}nick"), part.entries("nicknames").map { it.text("name") })
        assertEquals(
            listOf("+1 650-555-0100" to "mobile", "+1 650-555-0101" to "custom"),
            part.pairs("phones", "number", "type"),
        )
        assertEquals("boat", part.entries("phones")[1].text("label"))
        assertEquals(listOf("$name@example.com" to "home"), part.pairs("emails", "address", "type"))
        assertEquals(listOf("Springfield" to "work"), part.pairs("addresses", "city", "type"))
        assertEquals(listOf("Acme" to "CEO"), part.pairs("organizations", "company", "title"))
        assertEquals(
            listOf("1990-05-17" to "birthday", "--12-25" to "other"),
            part.pairs("events", "date", "type"),
        )
        assertEquals(listOf("https://example.com/$name"), part.entries("websites").map { it.text("url") })
        assertEquals(listOf("${name}im" to "Signal"), part.pairs("ims", "handle", "protocol"))
        assertEquals(listOf("Bo" to "spouse"), part.pairs("relations", "name", "type"))
    }

    /** Every `update_contact` operation: it removes the email [emailId] and adds the contact to [group]. */
    private fun everyUpdateOperation(
        name: String,
        emailId: Long,
        group: Long,
    ): Array<JsonObject> =
        arrayOf(
            op("add_phone", "number" to "+1 650-555-0199", "type" to "work"),
            op("add_email", "address" to "$name.new@example.com"),
            op("add_address", "city" to "Shelbyville"),
            op("add_nickname", "name" to "${name}nick"),
            op("add_organization", "company" to "Globex"),
            op("add_event", "date" to "--07-04", "type" to "anniversary"),
            op("add_website", "url" to "https://example.org"),
            op("add_im", "handle" to "${name}im", "protocol" to "Matrix"),
            op("add_relation", "name" to "Cy", "type" to "friend"),
            op("remove_entry", "entry_id" to emailId),
            op("set_name", "given" to name, "family" to "Bianchi"),
            op("set_note", "text" to "new note"),
            op("set_starred", "starred" to true),
            op("add_to_group", "group_id" to group),
        )

    /** The contact [updated] by [everyUpdateOperation] for [name] and [group]. */
    private fun assertEveryUpdate(
        updated: JsonObject,
        name: String,
        group: Long,
    ) {
        val part = updated.parts().single()
        assertTrue(updated.getValue("starred").jsonPrimitive.boolean)
        assertEquals("Bianchi", part.getValue("name").jsonObject.text("family"))
        assertEquals("new note", part.getValue("note").jsonObject.text("text"))
        assertEquals(listOf("$name.new@example.com"), part.entries("emails").map { it.text("address") })
        assertEquals(listOf("+1 650-555-0199"), part.entries("phones").map { it.text("number") })
        assertEquals(listOf("Shelbyville"), part.entries("addresses").map { it.text("city") })
        assertEquals(listOf("${name}nick"), part.entries("nicknames").map { it.text("name") })
        assertEquals(listOf("Globex"), part.entries("organizations").map { it.text("company") })
        assertEquals(listOf("--07-04" to "anniversary"), part.pairs("events", "date", "type"))
        assertEquals(listOf("https://example.org"), part.entries("websites").map { it.text("url") })
        assertEquals(listOf("Matrix"), part.entries("ims").map { it.text("protocol") })
        assertEquals(listOf("Cy" to "friend"), part.pairs("relations", "name", "type"))
        assertEquals(listOf(group), part.entries("groups").map { it.id("group_id") })
    }

    // ─── Tests ───────────────────────────────────────────────────────────

    @Test
    fun `accounts`() =
        runBlocking {
            val name = prefix()
            val (_, contactId) = insertReadOnly(name)

            val accounts = call("list_contact_accounts").getValue("accounts").jsonArray.map { it.jsonObject }

            val local = accounts.first { it.text("account_id") == localAccountId }
            assertTrue(local.getValue("writable").jsonPrimitive.boolean)
            val readOnly =
                accounts.single { it.text("account_type") == READ_ONLY_TYPE && it.text("account_name") == name }
            assertFalse(readOnly.getValue("writable").jsonPrimitive.boolean)
            assertFalse(readOnly.getValue("local").jsonPrimitive.boolean)
            delete(contactId)
        }

    @Test
    fun `create and get`() =
        runBlocking {
            val name = prefix()
            val arguments = everyEntryArguments(name)

            val created = call("create_contact", arguments)
            val contactId = created.id("contact_id")

            assertEveryEntry(onlyPart(contactId), name)
            // A retry with the same key creates nothing
            assertEquals(created, call("create_contact", arguments))
            assertEquals(listOf(contactId), contactIds(search(name)))
            delete(contactId)
        }

    @Test
    fun `search`() =
        runBlocking {
            val name = prefix()
            val alpha =
                create("$name Alpha") {
                    putJsonArray("nicknames") { addJsonObject { put("name", "${name}nick") } }
                    putJsonArray("emails") { addJsonObject { put("address", "$name.alpha@example.com") } }
                    putJsonArray("phones") { addJsonObject { put("number", "+1 650-555-0123") } }
                }.id("contact_id")
            val percent = create("$name 50% Off").id("contact_id")
            val quote = create("$name O'Brien").id("contact_id")

            assertEquals(listOf(alpha), contactIds(search("$name Alpha")))
            assertEquals(listOf(alpha), contactIds(search("${name}nick")))
            assertEquals(listOf(alpha), contactIds(search("$name.alpha@example.com")))
            assertTrue(alpha in contactIds(search("6505550123")))
            assertTrue(alpha in contactIds(search("+1 (650) 555-0123")))
            assertEquals(listOf(percent), contactIds(search("$name 50%")))
            assertEquals(listOf(quote), contactIds(search("$name O'Brien")))
            // % and _ are text, never wildcards
            assertFalse(alpha in contactIds(search("%")))

            val first = search(name, limit = 2)
            assertEquals(3, first.getValue("total").jsonPrimitive.int)
            assertEquals(2, contactIds(first).size)
            assertTrue(first.getValue("has_more").jsonPrimitive.boolean)
            val last = search(name, limit = 2, offset = 2)
            assertEquals(1, contactIds(last).size)
            assertFalse(last.getValue("has_more").jsonPrimitive.boolean)
            assertEquals(setOf(alpha, percent, quote), (contactIds(first) + contactIds(last)).toSet())
            listOf(alpha, percent, quote).forEach { delete(it) }
        }

    @Test
    fun `update`() =
        runBlocking {
            val name = prefix()
            val created =
                create(name) {
                    putJsonArray("emails") { addJsonObject { put("address", "$name@example.com") } }
                    putJsonObject("note") { put("text", "old note") }
                }
            val contactId = created.id("contact_id")
            val emailId = onlyPart(contactId).entries("emails").single().id("entry_id")
            val group = createGroup("$name Team")

            val result = update(contactId, null, *everyUpdateOperation(name, emailId, group))
            check(result.isError != true) { "update_contact failed: ${textOf(result)}" }

            assertEveryUpdate(contact(contactId), name, group)

            val left = update(contactId, null, op("remove_from_group", "group_id" to group))
            check(left.isError != true) { textOf(left) }
            assertTrue(onlyPart(contactId).entries("groups").isEmpty())

            // One invalid entry id refuses the whole call: nothing is written
            val refused =
                update(
                    contactId,
                    null,
                    op("add_phone", "number" to "+1 650-555-0188"),
                    op("remove_entry", "entry_id" to 999_999_999),
                )
            assertEquals(true, refused.isError)
            assertTrue(textOf(refused).contains("entry_id not found"), textOf(refused))
            assertEquals(1, onlyPart(contactId).entries("phones").size)

            // A read-only contact gets a linked part in the local account, and its own part stays as it was
            val readOnlyName = prefix()
            val (readOnlyRawId, readOnlyContactId) = insertReadOnly(readOnlyName)
            val linked = update(readOnlyContactId, localAccountId, op("add_phone", "number" to "+1 650-555-0177"))
            check(linked.isError != true) { textOf(linked) }
            val parts = contact(readOnlyContactId).parts()
            assertEquals(2, parts.size)
            val readOnlyPart = parts.single { it.id("raw_contact_id") == readOnlyRawId }
            assertFalse(readOnlyPart.getValue("writable").jsonPrimitive.boolean)
            assertTrue(readOnlyPart.entries("phones").isEmpty())
            val localPart = parts.single { it.id("raw_contact_id") != readOnlyRawId }
            assertEquals(localAccountId, localPart.text("account_id"))
            assertEquals(listOf("+1 650-555-0177"), localPart.entries("phones").map { it.text("number") })

            delete(contactId)
            delete(readOnlyContactId)
            deleteGroup(group)
        }

    @Test
    fun `groups and delete`() =
        runBlocking {
            val name = prefix()
            val group = createGroup("$name Team")
            val contactId = create(name) { putJsonArray("group_ids") { add(group) } }.id("contact_id")

            suspend fun listed(): JsonObject? =
                call("list_contact_groups", buildJsonObject { put("account_id", localAccountId) })
                    .getValue("groups")
                    .jsonArray
                    .map { it.jsonObject }
                    .firstOrNull { it.id("group_id") == group }

            assertEquals("$name Team", listed()?.text("title"))
            assertEquals(1, listed()?.getValue("member_count")?.jsonPrimitive?.int)
            call(
                "rename_contact_group",
                buildJsonObject {
                    put("group_id", group)
                    put("title", "$name Crew")
                },
            )
            assertEquals("$name Crew", listed()?.text("title"))

            callError("delete_contact_group", buildJsonObject { put("group_id", group) })
            deleteGroup(group)
            assertEquals(null, listed())
            // The contact survives its group
            assertTrue(onlyPart(contactId).entries("groups").isEmpty())

            val noConfirm = callError("delete_contact", buildJsonObject { put("contact_id", contactId) })
            assertTrue(noConfirm.contains("confirm"), noConfirm)
            delete(contactId)
            val gone = callError("get_contact", buildJsonObject { put("contact_id", contactId) })
            assertTrue(gone.contains("contact_id not found"), gone)
        }

    @Test
    fun `photo`() =
        runBlocking {
            val created = create(prefix())
            val contactId = created.id("contact_id")
            val rawContactId = created.id("raw_contact_id")

            AndroidContainerSetup.execAdb(
                "shell",
                "am",
                "broadcast",
                "-a",
                PHOTO_ACTION,
                "-n",
                PHOTO_RECEIVER,
                "--el",
                "raw_contact_id",
                rawContactId.toString(),
            )
            val deadline = System.currentTimeMillis() + PHOTO_TIMEOUT_MS
            while (System.currentTimeMillis() < deadline && !hasPhoto(contactId)) Thread.sleep(POLL_MS)
            assertTrue(hasPhoto(contactId), "The contact got no photo")

            val result =
                raw(
                    "get_contact",
                    buildJsonObject {
                        put("contact_id", contactId)
                        put("include_photo", true)
                    },
                )
            val json = Json.parseToJsonElement(stripUntrustedWarning(textOf(result))).jsonObject
            assertEquals("attached", json.text("photo"))
            val image = result.content[1] as ImageContent
            assertEquals("image/jpeg", image.mimeType)
            assertTrue(image.data.isNotEmpty())
            delete(contactId)
        }

    private fun hasPhoto(contactId: Long): Boolean = firstNumber("photo_id", "contacts", "_id=$contactId") != null
}
