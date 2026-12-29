package com.danielealbano.androidremotecontrolmcp.services.location

import android.location.Address
import android.location.Geocoder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** The Android 13+ asynchronous Geocoder callback path of [reverseGeocode]. */
class ReverseGeocoderTest {
    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `the API 33 path delivers the address line through the callback`() =
        runTest {
            mockkStatic(Geocoder::class)
            every { Geocoder.isPresent() } returns true
            val listenerSlot = slot<Geocoder.GeocodeListener>()
            mockkConstructor(Geocoder::class)
            every {
                anyConstructed<Geocoder>().getFromLocation(any(), any(), 1, capture(listenerSlot))
            } answers {
                val address = mockk<Address> { every { getAddressLine(0) } returns "Main St" }
                listenerSlot.captured.onGeocode(listOf(address))
            }

            val street = reverseGeocode(mockk(relaxed = true), 0.0, 0.0, sdkInt = 33)

            assertEquals("Main St", street)
        }
}
