package com.danielealbano.androidremotecontrolmcp.data.repository

import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.testutil.EnglishStrings
import com.danielealbano.androidremotecontrolmcp.utils.uiText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("Settings change texts")
class SettingsChangeTextsTest {
    @Test
    fun `an empty value is shown as none, any other as is`() {
        assertEquals("(none)", EnglishStrings.format(uiText(R.string.text_as_received, "".orNone())))
        assertEquals("https://example.com", "https://example.com".orNone())
    }

    @Test
    fun `a change shows both values, a secret one none`() {
        val port = changed(R.string.log_port_changed)("8080", "9090")
        val token = changedSecret(R.string.log_bearer_token_changed)("old-secret", "new-secret")

        assertEquals("Port changed 8080 → 9090", EnglishStrings.format(port))
        assertEquals("Bearer token changed", EnglishStrings.format(token))
        assertEquals(emptyList<Any>(), token.args)
    }

    @Test
    fun `storage access is written for write and delete, granted and taken away`() {
        assertEquals(
            listOf(
                "Storage location 'Downloads' write access allowed",
                "Storage location 'Downloads' write access revoked",
                "Storage location 'Downloads' delete access allowed",
                "Storage location 'Downloads' delete access revoked",
            ),
            listOf(true to true, true to false, false to true, false to false).map { (write, allowed) ->
                EnglishStrings.format(storageAccessText("Downloads", write, allowed))
            },
        )
    }
}
