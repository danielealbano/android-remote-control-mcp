package com.danielealbano.androidremotecontrolmcp.geo

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.util.Locale

@DisplayName("CountryDisplay")
class CountryDisplayTest {
    @Test
    @DisplayName("maps a 2-letter code to its regional-indicator flag emoji")
    fun flag() {
        assertEquals("🇩🇪", CountryDisplay.flag("DE")) // 🇩🇪
        assertEquals("🇺🇸", CountryDisplay.flag("us")) // case-insensitive -> 🇺🇸
    }

    @Test
    @DisplayName("returns no flag for missing or non-letter codes")
    fun flagRejects() {
        assertNull(CountryDisplay.flag(null))
        assertNull(CountryDisplay.flag(""))
        assertNull(CountryDisplay.flag("X")) // wrong length
        assertNull(CountryDisplay.flag("U1")) // not two letters
    }

    @Test
    @DisplayName("names the country in the language given and rejects non-country codes")
    fun name() {
        assertEquals("Germany", CountryDisplay.name("DE", Locale.US))
        assertEquals("Germania", CountryDisplay.name("de", Locale.ITALY))
        assertNull(CountryDisplay.name(null, Locale.US))
        assertNull(CountryDisplay.name("U1", Locale.US))
    }
}
