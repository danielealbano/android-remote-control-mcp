package com.danielealbano.androidremotecontrolmcp.utils

import android.content.res.Resources
import com.danielealbano.androidremotecontrolmcp.R
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("UiText")
class UiTextTest {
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
    fun `an argument that is text is resolved in the same language first`() {
        val resources = mockk<Resources>()
        every { resources.getString(R.string.log_setting_enabled, "Avvio automatico") } returns
            "Avvio automatico: attivato"
        every { resources.getString(R.string.log_subject_auto_start, *emptyArray()) } returns "Avvio automatico"

        assertEquals(
            "Avvio automatico: attivato",
            uiText(R.string.log_setting_enabled, uiText(R.string.log_subject_auto_start)).resolve(resources),
        )
    }

    @Test
    fun `a plural is the form of its quantity in the language of the resources, a nested text resolved first`() {
        val resources = mockk<Resources>()
        every { resources.getQuantityString(R.plurals.log_shell_blocklist_updated, 2, 2) } returns
            "Blocklist della shell aggiornata (2 pattern)"
        every { resources.getQuantityString(R.plurals.log_count_apps, 3, 3) } returns "3 app"
        every { resources.getString(R.string.log_notification_filter_apps_changed, "3 app", "3 app") } returns
            "App del filtro delle notifiche modificate 3 app → 3 app"

        assertEquals(
            "Blocklist della shell aggiornata (2 pattern)",
            pluralText(R.plurals.log_shell_blocklist_updated, 2, 2).resolve(resources),
        )
        val apps = pluralText(R.plurals.log_count_apps, 3, 3)
        assertEquals(
            "App del filtro delle notifiche modificate 3 app → 3 app",
            uiText(R.string.log_notification_filter_apps_changed, apps, apps).resolve(resources),
        )
    }

    @Test
    fun `pluralText keeps its quantity apart from its args`() {
        assertEquals(UiText(R.plurals.log_count_apps, listOf(5), 5), pluralText(R.plurals.log_count_apps, 5, 5))
    }

    @Test
    fun `uiText keeps the args in order`() {
        assertEquals(
            UiText(R.string.port_error_out_of_range, listOf(1, 65535)),
            uiText(R.string.port_error_out_of_range, 1, 65535),
        )
    }
}
