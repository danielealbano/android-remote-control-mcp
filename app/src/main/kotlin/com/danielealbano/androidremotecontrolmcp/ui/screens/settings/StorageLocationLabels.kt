package com.danielealbano.androidremotecontrolmcp.ui.screens.settings

import android.content.res.Resources
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.BuiltinLocationName
import com.danielealbano.androidremotecontrolmcp.data.model.BuiltinReadAccess
import com.danielealbano.androidremotecontrolmcp.data.model.BuiltinStorageLocation
import com.danielealbano.androidremotecontrolmcp.data.model.StorageLocation
import com.danielealbano.androidremotecontrolmcp.utils.formatList

/** The name of [location] in the language of [resources]: a built-in location's from its parts, a user's as given. */
internal fun storageLocationLabel(
    location: StorageLocation,
    resources: Resources,
): String = location.builtinName?.let { builtinLocationLabel(it, resources) } ?: location.name

/** [name] in the language of [resources], such as "Camera (DCIM) - All images, owned videos" in English. */
internal fun builtinLocationLabel(
    name: BuiltinLocationName,
    resources: Resources,
): String {
    val base = resources.getString(BUILTIN_LOCATION_NAMES.getValue(name.location))
    return when (name.readAccess) {
        BuiltinReadAccess.OWNED_ONLY -> {
            resources.getString(R.string.storage_builtin_owned_only, base)
        }

        BuiltinReadAccess.ALL_FILES -> {
            resources.getString(R.string.storage_builtin_all_files, base)
        }

        BuiltinReadAccess.SELECTED_ONLY -> {
            resources.getString(R.string.storage_builtin_selected_only, base)
        }

        BuiltinReadAccess.MIXED -> {
            val all = fileKinds(name.allKinds, resources)
            resources.getString(R.string.storage_builtin_mixed, base, all, fileKinds(name.ownedKinds, resources))
        }
    }
}

// The kinds of files in the user's language, a kind without a translation as it is
private fun fileKinds(
    kinds: List<String>,
    resources: Resources,
): String =
    formatList(
        kinds.map { kind -> FILE_KIND_NAMES[kind]?.let(resources::getString) ?: kind },
        resources.configuration.locales[0],
    )

/** The name of each built-in location, in the user's language. */
internal val BUILTIN_LOCATION_NAMES: Map<BuiltinStorageLocation, Int> =
    mapOf(
        BuiltinStorageLocation.DOWNLOADS to R.string.storage_builtin_downloads,
        BuiltinStorageLocation.PICTURES to R.string.storage_builtin_pictures,
        BuiltinStorageLocation.MOVIES to R.string.storage_builtin_movies,
        BuiltinStorageLocation.MUSIC to R.string.storage_builtin_music,
        BuiltinStorageLocation.DCIM to R.string.storage_builtin_dcim,
        BuiltinStorageLocation.RECORDINGS to R.string.storage_builtin_recordings,
    )

/** The name of each kind of file ([com.danielealbano.androidremotecontrolmcp.data.model.MediaCollection.typeLabel]). */
internal val FILE_KIND_NAMES: Map<String, Int> =
    mapOf(
        "files" to R.string.storage_file_kind_files,
        "images" to R.string.storage_file_kind_images,
        "videos" to R.string.storage_file_kind_videos,
        "audio" to R.string.storage_file_kind_audio,
    )
