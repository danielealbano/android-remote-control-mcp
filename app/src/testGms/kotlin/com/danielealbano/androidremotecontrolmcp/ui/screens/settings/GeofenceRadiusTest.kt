package com.danielealbano.androidremotecontrolmcp.ui.screens.settings

import android.content.res.Resources
import com.danielealbano.androidremotecontrolmcp.R
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/** A geofence radius in the units of the user's region, with Italian texts, the language the tests use. */
@DisplayName("formatRadius")
class GeofenceRadiusTest {
    private val resources =
        mockk<Resources> {
            every { getString(R.string.geofence_radius_meters, 500) } returns "500 m"
            every { getString(R.string.geofence_radius_kilometers, 1.5f) } returns "1,5 km"
            every { getString(R.string.geofence_radius_feet, 328) } returns "328 ft"
            every { getString(R.string.geofence_radius_miles, any<Float>()) } answers { "miglia" }
        }

    @Test
    fun `meters below a kilometer, kilometers from one`() {
        assertEquals("500 m", formatRadius(500f, resources, imperial = false))
        assertEquals("1,5 km", formatRadius(1500f, resources, imperial = false))
    }

    @Test
    fun `feet below a mile, miles from one`() {
        assertEquals("328 ft", formatRadius(100f, resources, imperial = true))
        // 2000 m is about 6562 ft, more than the 5280 ft of a mile
        assertEquals("miglia", formatRadius(2000f, resources, imperial = true))
    }
}
