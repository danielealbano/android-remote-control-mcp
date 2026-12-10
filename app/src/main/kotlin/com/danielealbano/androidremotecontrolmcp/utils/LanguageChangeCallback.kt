package com.danielealbano.androidremotecontrolmcp.utils

import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration

/**
 * Runs [onChange] on the main thread when the user's languages change while registered. Android keeps notification
 * channel names and posted notifications in the language they were made in: [onChange] makes them again.
 */
class LanguageChangeCallback(
    private val onChange: () -> Unit,
) : ComponentCallbacks {
    private var languages: LanguageChangeWatcher? = null

    /** Whether it follows the languages, between [register] and [unregister]. */
    val isRegistered: Boolean
        get() = languages != null

    /** Starts following the languages of [context], from the ones it has now; idempotent. */
    fun register(context: Context) {
        if (languages != null) return
        languages =
            LanguageChangeWatcher(
                context.resources.configuration.locales
                    .toLanguageTags(),
            )
        context.registerComponentCallbacks(this)
    }

    /** Stops following the languages of [context]; idempotent. */
    fun unregister(context: Context) {
        if (languages == null) return
        context.unregisterComponentCallbacks(this)
        languages = null
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        if (languages?.changedTo(newConfig.locales.toLanguageTags()) == true) onChange()
    }

    override fun onLowMemory() = Unit
}
