package com.danielealbano.androidremotecontrolmcp.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("StarPromptSettingsImpl")
class StarPromptSettingsImplTest {
    @TempDir
    lateinit var tempDir: File

    private val testScope = TestScope(UnconfinedTestDispatcher())

    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var settings: StarPromptSettingsImpl

    private val day1 = LocalDate.of(2026, 12, 1)
    private val day2 = LocalDate.of(2026, 12, 3)
    private val day3 = LocalDate.of(2026, 12, 9)
    private val day4 = LocalDate.of(2026, 12, 10)

    @BeforeEach
    fun setUp() {
        dataStore =
            PreferenceDataStoreFactory.create(
                scope = testScope.backgroundScope,
                produceFile = { File(tempDir, "star_prompt_settings.preferences_pb") },
            )
        settings = StarPromptSettingsImpl(dataStore)
    }

    private suspend fun recordedDays() = dataStore.data.first()[STAR_PROMPT_USAGE_DAYS_KEY].orEmpty()

    private suspend fun recordThreeDays() {
        listOf(day1, day2, day3).forEach { settings.recordStarPromptUsageDay(it) }
    }

    @Test
    fun `keeps the DataStore key names`() {
        assertEquals("star_prompt_usage_days", STAR_PROMPT_USAGE_DAYS_KEY.name)
        assertEquals("star_prompt_answered", STAR_PROMPT_ANSWERED_KEY.name)
    }

    @Test
    fun `is not due on a fresh install`() =
        testScope.runTest {
            assertFalse(settings.starPromptDue.first())
        }

    @Test
    fun `records days until three and then is due`() =
        testScope.runTest {
            assertTrue(settings.recordStarPromptUsageDay(day1))
            assertFalse(settings.starPromptDue.first())
            assertTrue(settings.recordStarPromptUsageDay(day2))
            assertFalse(settings.starPromptDue.first())
            assertFalse(settings.recordStarPromptUsageDay(day3))
            assertTrue(settings.starPromptDue.first())

            assertEquals(setOf("2026-12-01", "2026-12-03", "2026-12-09"), recordedDays())
        }

    @Test
    fun `a day recorded twice counts once`() =
        testScope.runTest {
            assertTrue(settings.recordStarPromptUsageDay(day1))
            assertTrue(settings.recordStarPromptUsageDay(day1))

            assertEquals(setOf("2026-12-01"), recordedDays())
            assertFalse(settings.starPromptDue.first())
        }

    @Test
    fun `records no fourth day`() =
        testScope.runTest {
            recordThreeDays()

            assertFalse(settings.recordStarPromptUsageDay(day4))

            assertEquals(setOf("2026-12-01", "2026-12-03", "2026-12-09"), recordedDays())
        }

    @Test
    fun `answering hides the card for good`() =
        testScope.runTest {
            recordThreeDays()
            assertTrue(settings.starPromptDue.first())

            settings.answerStarPrompt()

            assertFalse(settings.starPromptDue.first())
        }

    @Test
    fun `records nothing once answered`() =
        testScope.runTest {
            settings.recordStarPromptUsageDay(day1)
            settings.answerStarPrompt()

            assertFalse(settings.recordStarPromptUsageDay(day2))

            assertEquals(setOf("2026-12-01"), recordedDays())
            assertFalse(settings.starPromptDue.first())
        }

    @Test
    fun `answering twice is the same as once`() =
        testScope.runTest {
            recordThreeDays()

            settings.answerStarPrompt()
            settings.answerStarPrompt()

            assertEquals(true, dataStore.data.first()[STAR_PROMPT_ANSWERED_KEY])
            assertFalse(settings.starPromptDue.first())
        }
}
