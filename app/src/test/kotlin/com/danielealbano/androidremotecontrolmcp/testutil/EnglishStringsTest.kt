package com.danielealbano.androidremotecontrolmcp.testutil

import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.utils.UiText
import com.danielealbano.androidremotecontrolmcp.utils.pluralText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("EnglishStrings")
class EnglishStringsTest {
    @Test
    fun `it reads the English strings as Android shows them`() {
        val warning = EnglishStrings.text("network_warning_message")

        assertTrue(warning.startsWith("Binding to 0.0.0.0"), warning)
        assertTrue("\n\n\u2022 All devices" in warning, warning)
        assertEquals("Don't bother me", EnglishStrings.text("star_card_decline"))
    }

    @Test
    fun `it turns every escape Android knows into its character`() {
        val raw = """a\nb\tc\u2022d\'e\"f\\g"""

        assertEquals("a\nb\tc\u2022d'e\"f\\g", EnglishStrings.unescapeForTest(raw))
    }

    @Test
    fun `it formats a text with its args, and names a resource`() {
        val outOfRange = UiText(R.string.port_error_out_of_range, listOf(1, 65535))

        assertEquals("Port must be between 1 and 65535", EnglishStrings.format(outOfRange))
        assertEquals("port_error_out_of_range", EnglishStrings.nameOf(R.string.port_error_out_of_range))
    }

    @Test
    fun `it formats a plural in its English form, one for 1 and other for any other number`() {
        assertEquals("1 app", EnglishStrings.format(pluralText(R.plurals.log_count_apps, 1, 1)))
        assertEquals("0 apps", EnglishStrings.format(pluralText(R.plurals.log_count_apps, 0, 0)))
        assertEquals("2 apps", EnglishStrings.format(pluralText(R.plurals.log_count_apps, 2, 2)))
    }
}
