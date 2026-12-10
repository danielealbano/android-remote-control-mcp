package com.danielealbano.androidremotecontrolmcp.utils

import android.content.res.Resources
import androidx.annotation.AnyRes
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.danielealbano.androidremotecontrolmcp.R

/**
 * Text for the user held without a [android.content.Context]: a string resource and its format arguments, resolved
 * in the user's language when shown, or when written for text that is stored, such as the server log.
 *
 * @property resId The string resource, or the plurals resource when [quantity] is set.
 * @property args The format arguments of [resId], in order; an argument that is itself a [UiText] is resolved first.
 * @property quantity The number that picks the plural form of a plurals resource, or null for a string resource.
 */
data class UiText(
    @AnyRes val resId: Int,
    val args: List<Any> = emptyList(),
    val quantity: Int? = null,
) {
    /** This text in the user's language. */
    @Composable
    fun resolve(): String {
        val resolved = args.map { if (it is UiText) it.resolve() else it }.toTypedArray()
        return if (quantity == null) {
            stringResource(resId, *resolved)
        } else {
            pluralStringResource(resId, quantity, *resolved)
        }
    }

    /** This text in the language of [resources]. */
    fun resolve(resources: Resources): String {
        val resolved = args.map { if (it is UiText) it.resolve(resources) else it }.toTypedArray()
        return if (quantity == null) {
            resources.getString(resId, *resolved)
        } else {
            resources.getQuantityString(resId, quantity, *resolved)
        }
    }
}

/** The string resource [resId] formatted with [args]. */
fun uiText(
    @StringRes resId: Int,
    vararg args: Any,
): UiText = UiText(resId, args.toList())

/** The plural form of [resId] for [quantity], formatted with [args] (which usually include the quantity itself). */
fun pluralText(
    @PluralsRes resId: Int,
    quantity: Int,
    vararg args: Any,
): UiText = UiText(resId, args.toList(), quantity)

/** [text] from elsewhere, such as an error from another app or server, shown as received. */
fun textAsReceived(text: String): UiText = uiText(R.string.text_as_received, text)
