package com.danielealbano.androidremotecontrolmcp.services.apps

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AppListVisibilityTest {
    private val ownPackage = "com.example.arc"

    @Test
    fun `an empty list may be limited`() {
        assertEquals(AppListVisibility(0, true), summarizeAppListVisibility(ownPackage, emptyList()))
    }

    @Test
    fun `a self-only list may be limited`() {
        assertEquals(AppListVisibility(1, true), summarizeAppListVisibility(ownPackage, listOf(ownPackage)))
    }

    @Test
    fun `apps other than ARC are counted`() {
        assertEquals(
            AppListVisibility(2, false),
            summarizeAppListVisibility(ownPackage, listOf(ownPackage, "com.example.calculator")),
        )
    }

    @Test
    fun `a single visible app other than ARC is not a self-only result`() {
        assertEquals(
            AppListVisibility(1, false),
            summarizeAppListVisibility(ownPackage, listOf("com.example.calculator")),
        )
    }
}
