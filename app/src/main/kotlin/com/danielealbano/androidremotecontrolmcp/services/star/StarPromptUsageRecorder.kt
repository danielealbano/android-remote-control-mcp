package com.danielealbano.androidremotecontrolmcp.services.star

import android.util.Log
import com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepository
import com.danielealbano.androidremotecontrolmcp.di.IoDispatcher
import com.danielealbano.androidremotecontrolmcp.mcp.tools.ToolUsageRecorder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Records, on the phone only, the days on which a tool call succeeded, until the GitHub star card is due or answered
 * ([SettingsRepository.recordStarPromptUsageDay]). A day is the phone's local date. It tries at most one write per day
 * and process, off the calling thread, and stops for the process once nothing is left to record, so a tool call never
 * waits for it. A failed write is logged and not tried again that day in this process, so a storage that keeps failing
 * costs one attempt a day; the day may be lost, which only delays the card.
 */
@Singleton
class StarPromptUsageRecorder
    @Inject
    constructor(
        private val settingsRepository: SettingsRepository,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : ToolUsageRecorder {
        // Overridable for tests; production reads the phone's local date
        internal var today: () -> LocalDate = { LocalDate.now() }

        // Lives as long as the process, like this singleton
        private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

        // The last day this process recorded, is recording, or failed to record
        private val lastDay = AtomicReference<LocalDate?>(null)

        @Volatile
        private var finished = false

        override fun onToolCallSucceeded() {
            if (finished) return
            val day = today()
            if (lastDay.getAndSet(day) == day) return
            scope.launch {
                runCatching { settingsRepository.recordStarPromptUsageDay(day) }
                    .onSuccess { stillToRecord -> if (!stillToRecord) finished = true }
                    .onFailure { e -> Log.w(TAG, "Could not record a day of use: ${e.javaClass.simpleName}") }
            }
        }

        private companion object {
            const val TAG = "MCP:StarPrompt"
        }
    }
