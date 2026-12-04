package com.danielealbano.androidremotecontrolmcp.e2e

import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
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
import java.time.Duration
import java.time.Instant
import java.util.UUID

private const val CALL_LOG_URI = "content://call_log/calls"
private const val TYPE_INCOMING = 1
private const val TYPE_OUTGOING = 2
private const val TYPE_MISSED = 3
private const val PREFIX = AndroidContainerSetup.TOOL_NAME_PREFIX
private val CALLING_TOOLS =
    listOf(
        "list_phone_accounts",
        "get_sim_phone_numbers",
        "get_call_state",
        "place_call",
        "answer_call",
        "reject_call",
        "end_call",
    )

/** The first call's date; the others are whole hours after it, so `from`, `to` and the date order can be asserted. */
private val BASE = Instant.parse("2026-01-01T10:00:00Z")

/**
 * The calls tools against redroid's real call log provider. Redroid has no telephony, so of the calls tools only
 * `search_call_log` is registered. Rows are inserted with `adb shell content`. The provider matches a number on its
 * last 7 digits, so every test uses its own made-up `+1 555-01xx` numbers; it deletes what it created and does not
 * depend on the order of the tests.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class E2ECallsTest {
    @BeforeAll
    fun setUp() {
        // The shared container boots on first use, and the rows are inserted with adb before any tool call
        SharedAndroidContainer.mcpClient
    }

    // ─── Helpers ─────────────────────────────────────────────────────────

    private suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): JsonObject {
        val result = SharedAndroidContainer.mcpClient.callTool("$PREFIX$tool", arguments)
        val text = (result.content.first() as TextContent).text
        check(result.isError != true) { "$tool failed: $text" }
        return Json.parseToJsonElement(stripUntrustedWarning(text)).jsonObject
    }

    private suspend fun search(build: JsonObjectBuilder.() -> Unit) = call("search_call_log", buildJsonObject(build))

    private fun at(hours: Long): Instant = BASE.plus(Duration.ofHours(hours))

    private fun insertCall(
        number: String,
        type: Int,
        date: Instant,
    ) {
        StorageE2E.shell(
            "content insert --uri $CALL_LOG_URI --bind number:s:$number --bind type:i:$type " +
                "--bind date:l:${date.toEpochMilli()} --bind duration:l:30",
        )
    }

    private fun deleteCalls(vararg numbers: String) {
        numbers.forEach { StorageE2E.shell("content delete --uri $CALL_LOG_URI --where \"number='$it'\"") }
    }

    private fun JsonObject.calls(): List<JsonObject> = getValue("calls").jsonArray.map { it.jsonObject }

    private fun JsonObject.text(name: String): String = getValue(name).jsonPrimitive.content

    private fun List<JsonObject>.texts(name: String): List<String> = map { it.text(name) }

    // ─── Tests ───────────────────────────────────────────────────────────

    @Test
    fun `calling tools hidden without telephony`() =
        runBlocking {
            val names =
                SharedAndroidContainer.mcpClient
                    .listTools()
                    .tools
                    .map { it.name }
                    .toSet()

            assertTrue("${PREFIX}search_call_log" in names)
            CALLING_TOOLS.forEach { assertFalse("$PREFIX$it" in names, it) }
        }

    @Test
    fun `search by number, type and time`() =
        runBlocking {
            val number = "+15550141"
            val other = "+15550142"
            try {
                insertCall(number, TYPE_INCOMING, at(0))
                insertCall(number, TYPE_MISSED, at(1))
                insertCall(number, TYPE_OUTGOING, at(2))
                insertCall(other, TYPE_INCOMING, at(1))

                // The local, E.164 and spaced forms find the same rows, newest first
                val forms =
                    listOf("5550141", number, "+1 555 0141").map { form -> search { put("number", form) }.calls() }
                forms.forEach { assertEquals(forms[0].texts("call_id"), it.texts("call_id")) }
                assertEquals(listOf("outgoing", "missed", "incoming"), forms[0].texts("type"))
                assertEquals(listOf(at(2), at(1), at(0)).map(Instant::toString), forms[0].texts("date"))
                assertEquals(listOf(number), forms[0].texts("number").distinct())
                assertEquals(listOf("30"), forms[0].texts("duration_seconds").distinct())

                val types =
                    search {
                        put("number", number)
                        putJsonArray("types") {
                            add("missed")
                            add("outgoing")
                        }
                    }.calls()
                assertEquals(listOf("outgoing", "missed"), types.texts("type"))

                // `from` is inclusive, `to` exclusive
                val window =
                    search {
                        put("number", number)
                        put("from", at(1).toString())
                        put("to", "2026-01-01T13:00:00+01:00")
                    }.calls()
                assertEquals(listOf("missed"), window.texts("type"))
            } finally {
                deleteCalls(number, other)
            }
        }

    @Test
    fun `paging`() =
        runBlocking {
            val number = "+15550143"
            try {
                (0L..2L).forEach { insertCall(number, TYPE_INCOMING, at(it)) }

                val first =
                    search {
                        put("number", number)
                        put("limit", 2)
                    }
                val second =
                    search {
                        put("number", number)
                        put("limit", 2)
                        put("offset", 2)
                    }

                assertEquals(2, first.calls().size)
                assertEquals(0, first.getValue("offset").jsonPrimitive.int)
                assertTrue(first.getValue("has_more").jsonPrimitive.boolean)
                assertEquals(1, second.calls().size)
                assertEquals(2, second.getValue("offset").jsonPrimitive.int)
                assertFalse(second.getValue("has_more").jsonPrimitive.boolean)
                assertEquals(
                    listOf(at(2), at(1), at(0)).map(Instant::toString),
                    (first.calls() + second.calls()).texts("date"),
                )
            } finally {
                deleteCalls(number)
            }
        }

    @Test
    fun `contact match`() =
        runBlocking {
            val known = "+15550144"
            val unknown = "+15550145"
            val name =
                "Zq" +
                    UUID
                        .randomUUID()
                        .toString()
                        .filter { it.isLetter() }
                        .take(8)
            val accountId =
                call("list_contact_accounts", buildJsonObject { })
                    .getValue("accounts")
                    .jsonArray
                    .map { it.jsonObject }
                    .first { it.getValue("local").jsonPrimitive.boolean }
                    .text("account_id")
            val contactId =
                call(
                    "create_contact",
                    buildJsonObject {
                        put("account_id", accountId)
                        put("idempotency_key", UUID.randomUUID().toString())
                        putJsonObject("name") { put("given", name) }
                        putJsonArray("phones") { addJsonObject { put("number", "+1 555-0144") } }
                    },
                ).getValue("contact_id").jsonPrimitive.long
            try {
                insertCall(known, TYPE_INCOMING, at(0))
                insertCall(unknown, TYPE_INCOMING, at(0))

                val contact =
                    search { put("number", known) }
                        .calls()
                        .single()
                        .getValue("contact")
                        .jsonObject
                assertEquals(contactId, contact.getValue("contact_id").jsonPrimitive.long)
                assertEquals(name, contact.text("display_name"))
                assertEquals(JsonNull, search { put("number", unknown) }.calls().single().getValue("contact"))
            } finally {
                call(
                    "delete_contact",
                    buildJsonObject {
                        put("contact_id", contactId)
                        put("confirm", true)
                    },
                )
                deleteCalls(known, unknown)
            }
        }
}
