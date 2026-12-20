package com.danielealbano.androidremotecontrolmcp.services.star

import android.util.Log
import com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.io.IOException
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("StarPromptUsageRecorder")
class StarPromptUsageRecorderTest {
    private val settingsRepository = mockk<SettingsRepository>()
    private val day1 = LocalDate.of(2026, 12, 1)
    private val day2 = LocalDate.of(2026, 12, 2)
    private val day3 = LocalDate.of(2026, 12, 3)
    private var today = day1

    @BeforeEach
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>()) } returns 0
        coEvery { settingsRepository.recordStarPromptUsageDay(any()) } returns true
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(Log::class)
    }

    private fun recorder(dispatcher: CoroutineDispatcher = UnconfinedTestDispatcher()) =
        StarPromptUsageRecorder(settingsRepository, dispatcher).also { it.today = { today } }

    @Test
    fun `records the day of the first successful call`() {
        recorder().onToolCallSucceeded()

        coVerify(exactly = 1) { settingsRepository.recordStarPromptUsageDay(day1) }
    }

    @Test
    fun `records a day once per process`() {
        val recorder = recorder()

        repeat(3) { recorder.onToolCallSucceeded() }

        coVerify(exactly = 1) { settingsRepository.recordStarPromptUsageDay(any()) }
    }

    @Test
    fun `calls while the day's write runs start no other write`() {
        val scheduler = TestCoroutineScheduler()
        val recorder = recorder(StandardTestDispatcher(scheduler))

        repeat(3) { recorder.onToolCallSucceeded() }
        scheduler.advanceUntilIdle()

        coVerify(exactly = 1) { settingsRepository.recordStarPromptUsageDay(day1) }
    }

    @Test
    fun `records each new day`() {
        val recorder = recorder()

        recorder.onToolCallSucceeded()
        today = day2
        recorder.onToolCallSucceeded()

        coVerify(exactly = 1) { settingsRepository.recordStarPromptUsageDay(day1) }
        coVerify(exactly = 1) { settingsRepository.recordStarPromptUsageDay(day2) }
    }

    @Test
    fun `stops once nothing is left to record`() {
        coEvery { settingsRepository.recordStarPromptUsageDay(any()) } returns false
        val recorder = recorder()

        recorder.onToolCallSucceeded()
        today = day2
        recorder.onToolCallSucceeded()
        today = day3
        recorder.onToolCallSucceeded()

        coVerify(exactly = 1) { settingsRepository.recordStarPromptUsageDay(any()) }
    }

    @Test
    fun `a failed write is logged once and not tried again that day`() {
        coEvery { settingsRepository.recordStarPromptUsageDay(any()) } throws IOException("disk detail")
        val recorder = recorder()

        repeat(3) { recorder.onToolCallSucceeded() }

        coVerify(exactly = 1) { settingsRepository.recordStarPromptUsageDay(day1) }
        verify(exactly = 1) { Log.w("MCP:StarPrompt", "Could not record a day of use: IOException") }
    }

    @Test
    fun `records the next day after a failed write`() {
        coEvery { settingsRepository.recordStarPromptUsageDay(day1) } throws IOException("disk detail")
        val recorder = recorder()

        recorder.onToolCallSucceeded()
        today = day2
        recorder.onToolCallSucceeded()

        coVerify(exactly = 1) { settingsRepository.recordStarPromptUsageDay(day2) }
    }

    @Test
    fun `never blocks the caller`() {
        val scheduler = TestCoroutineScheduler()
        val recorder = recorder(StandardTestDispatcher(scheduler))

        recorder.onToolCallSucceeded()

        coVerify(exactly = 0) { settingsRepository.recordStarPromptUsageDay(any()) }
        scheduler.advanceUntilIdle()
        coVerify(exactly = 1) { settingsRepository.recordStarPromptUsageDay(day1) }
    }
}
