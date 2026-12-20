package com.danielealbano.androidremotecontrolmcp.data.repository

import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** The days with a successful tool call after which the GitHub star card shows. */
const val STAR_PROMPT_USAGE_DAYS = 3

/**
 * The GitHub star card's state, kept on the phone only: the days on which a tool call succeeded, at most
 * [STAR_PROMPT_USAGE_DAYS], and whether a button of the card was tapped. Part of [SettingsRepository] (which extends
 * this interface).
 */
interface StarPromptSettings {
    /** Emits whether the card is due: [STAR_PROMPT_USAGE_DAYS] days recorded and the card never answered. */
    val starPromptDue: Flow<Boolean>

    /**
     * Records [day] as a day with a successful tool call, unless the card was answered or [STAR_PROMPT_USAGE_DAYS]
     * days are recorded already; a day recorded before counts once. Returns whether days are still to be recorded.
     */
    suspend fun recordStarPromptUsageDay(day: LocalDate): Boolean

    /** Records that a button of the card was tapped, so the card never shows again. */
    suspend fun answerStarPrompt()
}
