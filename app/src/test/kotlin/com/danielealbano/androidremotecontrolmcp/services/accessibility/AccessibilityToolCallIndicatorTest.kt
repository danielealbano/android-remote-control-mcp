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
    private val indicator = AccessibilityToolCallIndicator()

    @BeforeEach
    fun setUp() {
        mockkObject(McpAccessibilityService.Companion)
        every { McpAccessibilityService.setToolCallIndicatorEnabled(any()) } just Runs
        every { McpAccessibilityService.showToolCallIndicator(any()) } just Runs
        every { McpAccessibilityService.hideToolCallIndicator() } just Runs
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(McpAccessibilityService.Companion)
    }

    @Test
    fun `turning it on tells the accessibility service`() {
        indicator.setEnabled(true)

        verify(exactly = 1) { McpAccessibilityService.setToolCallIndicatorEnabled(true) }
    }

    @Test
    fun `turning it off tells the accessibility service`() {
        indicator.setEnabled(false)

        verify(exactly = 1) { McpAccessibilityService.setToolCallIndicatorEnabled(false) }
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
    fun `the end of a call hides the indicator`() {
        indicator.onToolCallFinished("tap")

        verify(exactly = 1) { McpAccessibilityService.hideToolCallIndicator() }
    }
}
