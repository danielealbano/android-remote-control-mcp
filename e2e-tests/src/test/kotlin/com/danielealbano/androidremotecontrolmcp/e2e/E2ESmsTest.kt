package com.danielealbano.androidremotecontrolmcp.e2e

import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Only synthetic rows in the redroid SMS provider. No outgoing SMS is submitted. */
class E2ESmsTest {
    private val prefix = AndroidContainerSetup.TOOL_NAME_PREFIX
    private val number = "+15555550167"
    private val body = "redroidSmsFixture"

    private suspend fun call(
        name: String,
        args: JsonObject,
    ): JsonObject {
        val result = SharedAndroidContainer.mcpClient.callTool("$prefix$name", args)
        val text = (result.content.first() as TextContent).text
        check(result.isError != true) { "$name failed: $text" }
        return Json.parseToJsonElement(stripUntrustedWarning(text)).jsonObject
    }

    // Android can silently ignore shell writes even though content insert exits successfully.
    // Grant the fixture writer access only for the insert or delete, never to the app under test.
    private fun writeFixture(command: String) {
        val op = "com.android.shell WRITE_SMS"
        val current = StorageE2E.shell("cmd appops get $op")
        val mode = Regex("""(?m)^WRITE_SMS: (allow|deny|ignore|default|foreground)\b""").find(current)
        val previous = mode?.groupValues?.get(1) ?: "default"
        try {
            if (previous != "allow") StorageE2E.shell("cmd appops set $op allow")
            // Redroid runs adbd as root. Only the shell UID holds the WRITE_SMS grant above.
            val writer = if (StorageE2E.shell("id -u") == "0") "su shell " else ""
            StorageE2E.shell("$writer$command")
        } finally {
            if (previous != "allow") StorageE2E.shell("cmd appops set $op $previous")
        }
    }

    private fun unreadFrom(sender: String): JsonObject =
        buildJsonObject {
            put("number", sender)
            put("mailbox", "inbox")
            put("unread_only", true)
        }

    private suspend fun unreadMessage(filter: JsonObject): JsonObject {
        val messages = call("list_sms", filter).getValue("messages").jsonArray
        assertEquals(1, messages.size, "Expected one unread SMS matching the redroid fixture")
        return messages.single().jsonObject
    }

    @Test
    fun `redroid lists and peeks at unread SMS without changing the read state`() =
        runBlocking {
            val tools =
                SharedAndroidContainer.mcpClient
                    .listTools()
                    .tools
                    .map { it.name }
            assertTrue("${prefix}list_sms" in tools)
            assertTrue("${prefix}peek_sms" in tools)
            val features = StorageE2E.shell("pm list features").lines()
            assertEquals("feature:android.hardware.telephony.messaging" in features, "${prefix}send_sms" in tools)
            val filter = unreadFrom("+1 (555) 555-0167")
            try {
                writeFixture(
                    "content insert --uri content://sms/inbox --bind address:s:$number " +
                        "--bind body:s:$body --bind read:i:0 --bind status:i:-1",
                )
                val entry = unreadMessage(filter)
                assertFalse("body" in entry)
                assertFalse(entry.getValue("read").jsonPrimitive.boolean)
                assertEquals("none", entry.getValue("delivery").jsonPrimitive.content)
                val id = entry.getValue("id").jsonPrimitive.long
                val peek = call("peek_sms", buildJsonObject { put("id", id) })
                assertEquals(body, peek.getValue("body").jsonPrimitive.content)
                assertEquals(id, unreadMessage(filter).getValue("id").jsonPrimitive.long)
                // The local form is read with the phone's country, which without a SIM is the one of its locale, en-US
                assertEquals(id, unreadMessage(unreadFrom("(555) 555-0167")).getValue("id").jsonPrimitive.long)
            } finally {
                writeFixture("content delete --uri content://sms --where \"address='$number' AND body='$body'\"")
            }
            assertTrue(call("list_sms", filter).getValue("messages").jsonArray.isEmpty(), "SMS fixture was not removed")
        }
}
