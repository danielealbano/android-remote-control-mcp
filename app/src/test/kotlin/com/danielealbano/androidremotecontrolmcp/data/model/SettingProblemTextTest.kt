package com.danielealbano.androidremotecontrolmcp.data.model

import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.utils.UiText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("SettingProblemText")
class SettingProblemTextTest {
    @Test
    fun `every setting problem has a text for the user`() {
        assertEquals(SettingProblem.Reason.entries.toSet(), SETTING_PROBLEM_TEXT.keys)
    }

    @Test
    fun `a setting problem becomes its text with its args`() {
        val problem = SettingProblem(SettingProblem.Reason.PORT_OUT_OF_RANGE, "Port out of range", listOf(1, 65535))

        assertEquals(UiText(R.string.port_error_out_of_range, listOf(1, 65535)), problem.toUiText())
        assertEquals(problem.toUiText(), InvalidSettingException(problem).toSettingErrorText())
    }

    @Test
    fun `any other failure shows its English message as is`() {
        assertEquals(
            UiText(R.string.text_as_received, listOf("Something else")),
            IllegalArgumentException("Something else").toSettingErrorText(),
        )
        assertEquals(
            UiText(R.string.text_as_received, listOf("IllegalStateException")),
            IllegalStateException().toSettingErrorText(),
        )
    }
}
