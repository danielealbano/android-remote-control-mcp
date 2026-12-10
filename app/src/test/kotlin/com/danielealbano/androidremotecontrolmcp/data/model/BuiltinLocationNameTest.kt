package com.danielealbano.androidremotecontrolmcp.data.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("BuiltinLocationName")
class BuiltinLocationNameTest {
    @Test
    fun `the English name says what the AI agent can read, as MCP clients read it`() {
        assertEquals(
            "Downloads - Only owned files",
            BuiltinLocationName(BuiltinStorageLocation.DOWNLOADS, BuiltinReadAccess.OWNED_ONLY).english,
        )
        assertEquals(
            "Pictures - All files",
            BuiltinLocationName(BuiltinStorageLocation.PICTURES, BuiltinReadAccess.ALL_FILES).english,
        )
        assertEquals(
            "Pictures - Selected files only",
            BuiltinLocationName(BuiltinStorageLocation.PICTURES, BuiltinReadAccess.SELECTED_ONLY).english,
        )
        assertEquals(
            "Camera (DCIM) - All images, owned videos",
            BuiltinLocationName(
                BuiltinStorageLocation.DCIM,
                BuiltinReadAccess.MIXED,
                allKinds = listOf("images"),
                ownedKinds = listOf("videos"),
            ).english,
        )
    }
}
