package com.danielealbano.androidremotecontrolmcp.data.model

/** What the AI agent can read in a built-in location, as its name says. */
enum class BuiltinReadAccess {
    /** Only the files this app created. */
    OWNED_ONLY,

    /** Every file. */
    ALL_FILES,

    /** Only the photos and videos the user picked in Android's permission dialog. */
    SELECTED_ONLY,

    /** Every file of the kinds [BuiltinLocationName.allKinds], only owned ones of [BuiltinLocationName.ownedKinds]. */
    MIXED,
}

/**
 * The name of a built-in location, in parts, so the screens can write it in the user's language; [english] is the
 * name MCP clients read.
 *
 * @property location The built-in location.
 * @property readAccess What the AI agent can read in it.
 * @property allKinds For [BuiltinReadAccess.MIXED], the kinds of files ([MediaCollection.typeLabel]) it can read
 *   all of.
 * @property ownedKinds For [BuiltinReadAccess.MIXED], the kinds of files it can read only the owned ones of.
 */
data class BuiltinLocationName(
    val location: BuiltinStorageLocation,
    val readAccess: BuiltinReadAccess,
    val allKinds: List<String> = emptyList(),
    val ownedKinds: List<String> = emptyList(),
) {
    /** The name in English, such as "Camera (DCIM) - All images, owned videos". */
    val english: String
        get() {
            val base = location.displayBaseName
            return when (readAccess) {
                BuiltinReadAccess.OWNED_ONLY -> {
                    "$base - Only owned files"
                }

                BuiltinReadAccess.ALL_FILES -> {
                    "$base - All files"
                }

                BuiltinReadAccess.SELECTED_ONLY -> {
                    "$base - Selected files only"
                }

                BuiltinReadAccess.MIXED -> {
                    "$base - All ${allKinds.joinToString(", ")}, owned ${ownedKinds.joinToString(", ")}"
                }
            }
        }
}
