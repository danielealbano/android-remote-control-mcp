package com.danielealbano.androidremotecontrolmcp.ui.screens.settings

import android.content.res.Resources
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.BuiltinLocationName
import com.danielealbano.androidremotecontrolmcp.data.model.BuiltinReadAccess
import com.danielealbano.androidremotecontrolmcp.data.model.BuiltinStorageLocation
import com.danielealbano.androidremotecontrolmcp.data.model.StorageLocation
import com.danielealbano.androidremotecontrolmcp.testutil.EnglishStrings
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.util.Locale

@DisplayName("Storage location labels")
class StorageLocationLabelsTest {
    @Test
    fun `every built-in location and kind of file has a name, the same in English as MCP clients read`() {
        BuiltinStorageLocation.entries.forEach { location ->
            val name = EnglishStrings.nameOf(BUILTIN_LOCATION_NAMES.getValue(location))
            assertEquals(location.displayBaseName, EnglishStrings.text(name))
        }
        val kinds = BuiltinStorageLocation.entries.flatMap { location -> location.collections.map { it.typeLabel } }
        kinds.forEach { kind ->
            assertEquals(kind, EnglishStrings.text(EnglishStrings.nameOf(FILE_KIND_NAMES.getValue(kind))))
        }
    }

    @Test
    fun `the English formats of what the agent can read match the names MCP clients read`() {
        val base = "Pictures"
        val formats =
            mapOf(
                BuiltinReadAccess.OWNED_ONLY to R.string.storage_builtin_owned_only,
                BuiltinReadAccess.ALL_FILES to R.string.storage_builtin_all_files,
                BuiltinReadAccess.SELECTED_ONLY to R.string.storage_builtin_selected_only,
            )
        formats.forEach { (access, format) ->
            val english = EnglishStrings.text(EnglishStrings.nameOf(format)).format(base)
            assertEquals(BuiltinLocationName(BuiltinStorageLocation.PICTURES, access).english, english, access.name)
        }
        val mixed =
            BuiltinLocationName(
                BuiltinStorageLocation.PICTURES,
                BuiltinReadAccess.MIXED,
                allKinds = listOf("images"),
                ownedKinds = listOf("videos"),
            )
        assertEquals(mixed.english, EnglishStrings.text("storage_builtin_mixed").format(base, "images", "videos"))
    }

    @Test
    fun `a built-in location is named from its parts in the user's language, a folder the user added as given`() {
        val resources = mockk<Resources>()
        every { resources.configuration } returns
            mockk { every { locales } returns mockk { every { get(0) } returns Locale.ITALIAN } }
        every { resources.getString(R.string.storage_builtin_dcim) } returns "Fotocamera (DCIM)"
        every { resources.getString(R.string.storage_file_kind_images) } returns "immagini"
        every { resources.getString(R.string.storage_file_kind_videos) } returns "video"
        every { resources.getString(R.string.storage_builtin_mixed, "Fotocamera (DCIM)", "immagini", "video") } returns
            "Fotocamera (DCIM) - Tutte le immagini, video propri"
        every { resources.getString(R.string.storage_builtin_all_files, "Fotocamera (DCIM)") } returns
            "Fotocamera (DCIM) - Tutti i file"
        val mixed =
            BuiltinLocationName(
                BuiltinStorageLocation.DCIM,
                BuiltinReadAccess.MIXED,
                allKinds = listOf("images"),
                ownedKinds = listOf("videos"),
            )
        val all = BuiltinLocationName(BuiltinStorageLocation.DCIM, BuiltinReadAccess.ALL_FILES)

        assertEquals("Fotocamera (DCIM) - Tutte le immagini, video propri", builtinLocationLabel(mixed, resources))
        assertEquals("Fotocamera (DCIM) - Tutti i file", storageLocationLabel(location(all), resources))
        assertEquals("Progetti", storageLocationLabel(location(null).copy(name = "Progetti"), resources))
    }

    private fun location(builtinName: BuiltinLocationName?) =
        StorageLocation(
            id = "builtin:dcim",
            name = builtinName?.english.orEmpty(),
            path = "/DCIM",
            description = "",
            treeUri = "",
            availableBytes = null,
            builtinName = builtinName,
        )
}
