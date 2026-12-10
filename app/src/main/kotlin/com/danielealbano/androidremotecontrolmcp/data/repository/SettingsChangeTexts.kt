package com.danielealbano.androidremotecontrolmcp.data.repository

import androidx.annotation.StringRes
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.utils.UiText
import com.danielealbano.androidremotecontrolmcp.utils.uiText

/** A value shown in a settings-change entry, or "(none)" when it is empty. */
internal fun String.orNone(): Any = ifEmpty { uiText(R.string.log_value_none) }

/** The entry for a storage location's write or delete access, granted or taken away. */
internal fun storageAccessText(
    location: String,
    write: Boolean,
    allowed: Boolean,
): UiText =
    uiText(
        when {
            write && allowed -> R.string.log_storage_write_allowed
            write -> R.string.log_storage_write_revoked
            allowed -> R.string.log_storage_delete_allowed
            else -> R.string.log_storage_delete_revoked
        },
        location,
    )

/** Renders a settings change as [text], formatted with the old and the new value. */
internal fun changed(
    @StringRes text: Int,
): (String, String) -> UiText = { old, new -> uiText(text, old, new) }

/** Renders a change of a secret setting as [text], which never shows its values. */
internal fun changedSecret(
    @StringRes text: Int,
): (String, String) -> UiText = { _, _ -> uiText(text) }
