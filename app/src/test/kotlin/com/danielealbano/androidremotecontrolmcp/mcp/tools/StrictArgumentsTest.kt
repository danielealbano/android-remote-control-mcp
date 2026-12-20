package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.PlaceholderFormat
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.privacy.PiiCategory
import com.danielealbano.androidremotecontrolmcp.privacy.PlaceholderSubstitutor
import com.danielealbano.androidremotecontrolmcp.privacy.PseudonymStore
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

@DisplayName("StrictArguments")
class StrictArgumentsTest {
    private val store = PseudonymStore()
    private val substitutor = PlaceholderSubstitutor(store)

    private fun arguments(
        given: String,
        number: String,
        address: String,
        note: String,
    ): JsonObject =
        buildJsonObject {
            put("contact_id", 12)
            put("confirm", true)
            put("label", JsonNull)
            putJsonObject("name") { put("given", given) }
            putJsonArray("operations") {
                add(
                    buildJsonObject {
                        put("op", "add_phone")
                        put("number", number)
                    },
                )
                add(
                    buildJsonObject {
                        put("op", "add_email")
                        put("address", address)
                    },
                )
            }
            putJsonArray("notes") {
                add("clear")
                add(note)
            }
        }

    @Test
    fun `nested strings are substituted and failures name paths only`() {
        val name = store.placeholderFor("Ann Lee", PiiCategory.NAMES, PlaceholderFormat.NUMBERED)
        val phone = store.placeholderFor("+15555550100", PiiCategory.PHONE_NUMBERS, PlaceholderFormat.HASHED)

        assertEquals(
            arguments("Ann Lee", "+15555550100", "ann@example.com", "met at PAID#a1b2c"),
            StrictArguments.substitute(
                arguments(name, phone, "ann@example.com", "met at PAID#a1b2c"),
                substitutor,
                refuseUnresolved = true,
            ),
        )

        val error =
            assertThrows<McpToolException.InvalidParams> {
                StrictArguments.substitute(
                    arguments(name, phone, "[REDACTED:EMAIL]", "call [NAME_7]"),
                    substitutor,
                    refuseUnresolved = true,
                )
            }
        assertEquals(
            "operations[1].address, notes[1]: unknown placeholder, the value must be in clear text",
            error.message,
        )
        listOf("[REDACTED:EMAIL]", "[NAME_7]", "Ann Lee", "+15555550100").forEach { value ->
            assertFalse(error.message.orEmpty().contains(value), value)
        }
    }

    @Test
    fun `without refusal known placeholders resolve and unresolved ones stay as given`() {
        val name = store.placeholderFor("Ann Lee", PiiCategory.NAMES, PlaceholderFormat.NUMBERED)
        val phone = store.placeholderFor("+15555550100", PiiCategory.PHONE_NUMBERS, PlaceholderFormat.HASHED)

        assertEquals(
            arguments("Ann Lee", "+15555550100", "[REDACTED:EMAIL]", "call [NAME_7] or ID#a1b2c"),
            StrictArguments.substitute(
                arguments(name, phone, "[REDACTED:EMAIL]", "call [NAME_7] or ID#a1b2c"),
                substitutor,
                refuseUnresolved = false,
            ),
        )
    }
}
