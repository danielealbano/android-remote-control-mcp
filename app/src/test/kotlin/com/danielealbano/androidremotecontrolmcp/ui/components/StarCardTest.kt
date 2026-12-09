package com.danielealbano.androidremotecontrolmcp.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("openAndAnswer")
class StarCardTest {
    private lateinit var context: Context
    private var answers = 0

    @BeforeEach
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>()) } returns 0
        mockkStatic(Uri::class)
        every { Uri.parse(any()) } returns mockk(relaxed = true)
        mockkConstructor(Intent::class)
        context = mockk(relaxed = true)
    }

    @AfterEach
    fun tearDown() = unmockkAll()

    @Test
    fun `opens the repository, then answers the card`() {
        val events = mutableListOf<String>()
        every { context.startActivity(any()) } answers { events += "open" }

        openAndAnswer(context, REPOSITORY_URL) { events += "answer" }

        verify { Uri.parse(REPOSITORY_URL) }
        assertEquals(listOf("open", "answer"), events)
    }

    @Test
    fun `answers the card even when no app opens the link`() {
        every { context.startActivity(any()) } throws ActivityNotFoundException("no browser")

        openAndAnswer(context, REPOSITORY_URL) { answers++ }

        assertEquals(1, answers)
        verify { Log.w("MCP:StarCard", "No app opens the repository link: ActivityNotFoundException") }
    }

    private companion object {
        const val REPOSITORY_URL = "https://github.com/danielealbano/android-remote-control-mcp"
    }
}
