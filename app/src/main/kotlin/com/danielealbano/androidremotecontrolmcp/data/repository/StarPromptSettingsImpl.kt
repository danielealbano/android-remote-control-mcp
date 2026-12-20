package com.danielealbano.androidremotecontrolmcp.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject

internal val STAR_PROMPT_USAGE_DAYS_KEY = stringSetPreferencesKey("star_prompt_usage_days")
internal val STAR_PROMPT_ANSWERED_KEY = booleanPreferencesKey("star_prompt_answered")

/** [StarPromptSettings] backed by the same Preferences DataStore as [SettingsRepositoryImpl] (which delegates here). */
class StarPromptSettingsImpl
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
    ) : StarPromptSettings {
        override val starPromptDue: Flow<Boolean> =
            dataStore.data
                .map { prefs ->
                    prefs[STAR_PROMPT_ANSWERED_KEY] != true &&
                        prefs[STAR_PROMPT_USAGE_DAYS_KEY].orEmpty().size >= STAR_PROMPT_USAGE_DAYS
                }.distinctUntilChanged()

        override suspend fun recordStarPromptUsageDay(day: LocalDate): Boolean {
            var stillToRecord = false
            dataStore.edit { prefs ->
                val days = prefs[STAR_PROMPT_USAGE_DAYS_KEY].orEmpty()
                if (prefs[STAR_PROMPT_ANSWERED_KEY] != true && days.size < STAR_PROMPT_USAGE_DAYS) {
                    val updated = days + day.toString()
                    prefs[STAR_PROMPT_USAGE_DAYS_KEY] = updated
                    stillToRecord = updated.size < STAR_PROMPT_USAGE_DAYS
                }
            }
            return stillToRecord
        }

        override suspend fun answerStarPrompt() {
            dataStore.edit { prefs -> prefs[STAR_PROMPT_ANSWERED_KEY] = true }
        }
    }
