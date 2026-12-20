package com.danielealbano.androidremotecontrolmcp.mcp.tools

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("CallToolDescriptions")
class CallToolDescriptionsTest {
    @Test
    fun `required sentences`() {
        val place = CallToolDescriptions.place(PREFIX)
        val answer = CallToolDescriptions.answer(PREFIX)
        val end = CallToolDescriptions.end(PREFIX)

        listOf(place, answer, CallToolDescriptions.reject(), end).forEach {
            assertTrue(it.contains(CALL_CONFIRM_SENTENCE), it)
        }
        assertTrue(CallToolDescriptions.simNumbers().contains(SIM_NUMBERS_CONFIRM_SENTENCE))
        assertTrue(place.contains(CONTACT_KEY_SENTENCE))
        assertFalse(answer.contains(CONTACT_KEY_SENTENCE))
        listOf(place, answer).forEach {
            assertTrue(it.contains("requested") && it.contains("${PREFIX}get_call_state"), it)
        }
        assertTrue(end.contains("Emergency calls and calls of other apps"))
        listOf(place, CallToolDescriptions.searchLog()).forEach {
            assertTrue(it.contains(CONTACT_CLEAR_TEXT_SENTENCE), it)
        }
    }
}
