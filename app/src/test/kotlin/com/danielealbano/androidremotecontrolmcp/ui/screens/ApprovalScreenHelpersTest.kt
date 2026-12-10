package com.danielealbano.androidremotecontrolmcp.ui.screens

import android.content.res.Resources
import com.danielealbano.androidremotecontrolmcp.R
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.util.Locale

@DisplayName("ApprovalScreen helpers")
class ApprovalScreenHelpersTest {
    private val resources =
        mockk<Resources> {
            every { getString(R.string.approval_origin_city_country, "Milan", "Italia") } returns "Milan, Italia"
        }

    @Test
    fun `a request's place is its city and country in the user's language, either alone, or nothing`() {
        assertEquals("Milan, Italia", originPlace("Milan", "Italia", resources))
        assertEquals("Milan", originPlace("Milan", null, resources))
        assertEquals("Italia", originPlace(null, "Italia", resources))
        assertEquals("", originPlace(null, null, resources))
    }

    @Test
    fun `the expiry countdown is minutes and two-digit seconds`() {
        assertEquals("1:05", formatCountdown(65, Locale.ITALY))
        assertEquals("0:00", formatCountdown(0, Locale.ITALY))
        assertEquals("10:00", formatCountdown(600, Locale.ITALY))
        // The digits are those of the locale given
        assertEquals("١:٠٥", formatCountdown(65, Locale.forLanguageTag("it-u-nu-arab")))
    }
}
