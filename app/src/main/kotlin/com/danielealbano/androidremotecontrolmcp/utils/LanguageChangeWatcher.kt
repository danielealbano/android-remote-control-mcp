package com.danielealbano.androidremotecontrolmcp.utils

/**
 * Tells whether the user's languages changed, from the language tags of a configuration
 * (`configuration.locales.toLanguageTags()`). Android keeps notification channel names and posted notifications in
 * the language they were made in, so on a change they must be made again. Not thread-safe: use it from the main
 * thread, where configuration changes arrive.
 *
 * @param languageTags The language tags of the configuration the texts were made in.
 */
class LanguageChangeWatcher(
    private var languageTags: String,
) {
    /** Whether [newLanguageTags] differ from the tags seen last, which they then become. */
    fun changedTo(newLanguageTags: String): Boolean {
        val changed = newLanguageTags != languageTags
        languageTags = newLanguageTags
        return changed
    }
}
