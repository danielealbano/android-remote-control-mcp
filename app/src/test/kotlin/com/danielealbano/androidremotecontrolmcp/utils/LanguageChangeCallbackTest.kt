package com.danielealbano.androidremotecontrolmcp.utils

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("LanguageChangeCallback")
class LanguageChangeCallbackTest {
    private fun configurationIn(languageTags: String): Configuration {
        val locales = mockk<LocaleList> { every { toLanguageTags() } returns languageTags }
        return mockk { every { getLocales() } returns locales }
    }

    private val context =
        mockk<Context>(relaxed = true) {
            every { resources.configuration } returns configurationIn("en-US")
        }

    @Test
    fun `it runs only when the languages change while registered, and registers once`() {
        var changes = 0
        val callback =
            LanguageChangeCallback { followed ->
                assertSame(context, followed)
                changes++
            }

        callback.onConfigurationChanged(configurationIn("it-IT"))
        assertEquals(0, changes, "not registered yet")

        callback.register(context)
        callback.register(context)
        verify(exactly = 1) { context.registerComponentCallbacks(callback) }

        callback.onConfigurationChanged(configurationIn("en-US"))
        assertEquals(0, changes, "same languages, another change such as a rotation")
        callback.onConfigurationChanged(configurationIn("it-IT"))
        assertEquals(1, changes)

        callback.unregister(context)
        callback.unregister(context)
        verify(exactly = 1) { context.unregisterComponentCallbacks(callback) }
        callback.onConfigurationChanged(configurationIn("fr-FR"))
        assertEquals(1, changes, "not registered any more")
    }
}
