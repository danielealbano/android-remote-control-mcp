package com.danielealbano.androidremotecontrolmcp.services.accessibility

import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("AccessibilityToolCallIndicator")
class AccessibilityToolCallIndicatorTest {
    private val indicator = AccessibilityToolCallIndicator(waitSeconds = WAIT_SECONDS)

    @BeforeEach
    fun setUp() {
        mockkObject(McpAccessibilityService.Companion)
        every { McpAccessibilityService.setToolCallIndicatorEnabled(any(), any()) } just Runs
        every { McpAccessibilityService.showToolCallIndicator(any()) } just Runs
        every { McpAccessibilityService.finishToolCallIndicator() } just Runs
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(McpAccessibilityService.Companion)
    }

    @Test
    fun `turning it on tells the accessibility service`() {
        indicator.setEnabled(true)

        verify(exactly = 1) { McpAccessibilityService.setToolCallIndicatorEnabled(true, WAIT_SECONDS) }
    }

    @Test
    fun `turning it off tells the accessibility service`() {
        indicator.setEnabled(false)

        verify(exactly = 1) { McpAccessibilityService.setToolCallIndicatorEnabled(false, WAIT_SECONDS) }
    }

    @Test
    fun `a call shows the indicator while it is on`() {
        indicator.setEnabled(true)

        indicator.onToolCallStarted("tap")

        verify(exactly = 1) { McpAccessibilityService.showToolCallIndicator("tap") }
    }

    @Test
    fun `a call shows nothing while it is off`() {
        indicator.setEnabled(false)

        indicator.onToolCallStarted("tap")

        verify(exactly = 0) { McpAccessibilityService.showToolCallIndicator(any()) }
    }

    @Test
    fun `the end of a call tells the indicator that it finished`() {
        indicator.onToolCallFinished("tap")

        verify(exactly = 1) { McpAccessibilityService.finishToolCallIndicator() }
    }

    private companion object {
        const val WAIT_SECONDS = 15
    }
}
