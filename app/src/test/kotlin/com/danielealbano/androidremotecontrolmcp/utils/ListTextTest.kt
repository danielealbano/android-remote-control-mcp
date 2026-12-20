package com.danielealbano.androidremotecontrolmcp.utils

import android.icu.text.ListFormatter
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.util.Locale

@DisplayName("formatList")
class ListTextTest {
    @Test
    fun `a single item or none stays as it is, more go through the list format of the language`() {
        mockkStatic(ListFormatter::class)
        try {
            val italian =
                mockk<ListFormatter> { every { format(listOf("Tunnels", "Database")) } returns "Tunnels e Database" }
            every { ListFormatter.getInstance(Locale.ITALIAN) } returns italian

            assertEquals("", formatList(emptyList(), Locale.ITALIAN))
            assertEquals("Tunnels", formatList(listOf("Tunnels"), Locale.ITALIAN))
            assertEquals("Tunnels e Database", formatList(listOf("Tunnels", "Database"), Locale.ITALIAN))
            verify(exactly = 1) { ListFormatter.getInstance(Locale.ITALIAN) }
        } finally {
            unmockkStatic(ListFormatter::class)
        }
    }
}
