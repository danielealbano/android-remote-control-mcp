package com.danielealbano.androidremotecontrolmcp.ui.components

import android.content.res.Resources
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.InvalidSettingException
import com.danielealbano.androidremotecontrolmcp.data.model.SettingProblem
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("UiText")
class UiTextTest {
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
    fun `resolving with resources passes the args in order, and none when there are none`() {
        val resources = mockk<Resources>()
        every { resources.getString(R.string.port_error_out_of_range, 1, 65535) } returns "Porta tra 1 e 65535"
        // Formatted like stringResource, also without args
        every { resources.getString(R.string.port_error_required, *emptyArray()) } returns "La porta è obbligatoria"

        assertEquals(
            "Porta tra 1 e 65535",
            UiText(R.string.port_error_out_of_range, listOf(1, 65535)).resolve(resources),
        )
        assertEquals("La porta è obbligatoria", UiText(R.string.port_error_required).resolve(resources))
    }

    @Test
    fun `any other failure shows its English message as is`() {
        assertEquals(
            UiText(R.string.setting_error_untranslated, listOf("Something else")),
            IllegalArgumentException("Something else").toSettingErrorText(),
        )
        assertEquals(
            UiText(R.string.setting_error_untranslated, listOf("IllegalStateException")),
            IllegalStateException().toSettingErrorText(),
        )
    }
}
