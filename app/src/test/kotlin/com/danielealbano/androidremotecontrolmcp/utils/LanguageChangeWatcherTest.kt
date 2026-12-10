package com.danielealbano.androidremotecontrolmcp.utils

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("LanguageChangeWatcher")
class LanguageChangeWatcherTest {
    @Test
    fun `only a different language list is a change, and it becomes the one to compare with`() {
        val watcher = LanguageChangeWatcher("en-US")

        assertFalse(watcher.changedTo("en-US"))
        assertTrue(watcher.changedTo("it-IT,en-US"))
        assertFalse(watcher.changedTo("it-IT,en-US"))
        assertTrue(watcher.changedTo("en-US"))
    }
}
