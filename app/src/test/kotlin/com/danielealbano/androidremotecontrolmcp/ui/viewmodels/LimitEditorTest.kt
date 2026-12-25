package com.danielealbano.androidremotecontrolmcp.ui.viewmodels

import com.danielealbano.androidremotecontrolmcp.data.model.Limit
import com.danielealbano.androidremotecontrolmcp.data.model.LimitsConfig
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("LimitEditor")
class LimitEditorTest {
    private val stores = mutableListOf<Pair<Limit, Int>>()
    private val unlimitedStores = mutableListOf<Pair<Limit, Boolean>>()
    private var answer: suspend (Limit, Int) -> Boolean = { _, _ -> true }
    private var unlimitedAnswer: suspend (Limit, Boolean) -> Boolean = { _, _ -> true }

    private val editor =
        LimitEditor(
            store = { limit, value ->
                stores += limit to value
                answer(limit, value)
            },
            storeUnlimited = { limit, unlimited ->
                unlimitedStores += limit to unlimited
                unlimitedAnswer(limit, unlimited)
            },
        )

    private fun error(limit: Limit): LimitInputError? = editor.fields.value[limit]?.error

    private fun text(limit: Limit): String? = editor.fields.value[limit]?.text

    private fun unlimited(limit: Limit): Boolean? = editor.fields.value[limit]?.unlimited

    @Test
    fun `load fills every field with its value and unlimited switch`() {
        val config = LimitsConfig(values = mapOf(Limit.PAGE_SIZE to 300), unlimited = setOf(Limit.SMS_BODY_CHARS))

        editor.load(config)

        Limit.entries.forEach { limit ->
            val expected = config.limit(limit) ?: limit.defaultValue
            assertEquals(expected.toString(), text(limit), limit.key)
            assertNull(error(limit), limit.key)
            assertEquals(limit in config.unlimited, unlimited(limit), limit.key)
        }
        assertEquals("300", text(Limit.PAGE_SIZE))
        assertEquals(true, unlimited(Limit.SMS_BODY_CHARS))
    }

    @Test
    fun `invalid input is reported and not returned`() {
        val limit = Limit.PAGE_SIZE

        assertNull(editor.edit(limit, " "))
        assertEquals(LimitInputError.REQUIRED, error(limit))
        assertNull(editor.edit(limit, "abc"))
        assertEquals(LimitInputError.NOT_A_NUMBER, error(limit))
        assertNull(editor.edit(limit, "0"))
        assertEquals(LimitInputError.OUT_OF_RANGE, error(limit))
    }

    @Test
    fun `valid input is returned for saving`() {
        assertEquals(300, editor.edit(Limit.PAGE_SIZE, " 300 "))
        assertNull(error(Limit.PAGE_SIZE))
    }

    @Test
    fun `saving a value clears the unlimited mark and stores it`() =
        runTest {
            editor.load(LimitsConfig(unlimited = setOf(Limit.PAGE_SIZE)))
            editor.edit(Limit.PAGE_SIZE, "150")

            editor.save(Limit.PAGE_SIZE, 150)

            assertEquals(listOf(Limit.PAGE_SIZE to 150), stores)
            assertEquals(false, unlimited(Limit.PAGE_SIZE))
            assertNull(error(Limit.PAGE_SIZE))
        }

    @Test
    fun `a refused value shows out of range and keeps the field`() =
        runTest {
            answer = { _, _ -> false }
            editor.load(LimitsConfig())
            editor.edit(Limit.PAGE_SIZE, "0")
            editor.edit(Limit.PAGE_SIZE, "1")

            editor.save(Limit.PAGE_SIZE, 1)

            assertEquals(LimitInputError.OUT_OF_RANGE, error(Limit.PAGE_SIZE))
            assertEquals("1", text(Limit.PAGE_SIZE))
        }

    @Test
    fun `switching a limit to unlimited stores the switch and marks the field`() =
        runTest {
            editor.load(LimitsConfig())

            editor.setUnlimited(Limit.PAGE_SIZE, true)

            assertEquals(listOf(Limit.PAGE_SIZE to true), unlimitedStores)
            assertEquals(true, unlimited(Limit.PAGE_SIZE))
            assertNull(error(Limit.PAGE_SIZE))
        }

    @Test
    fun `a refused unlimited switch shows an error and leaves the switch off`() =
        runTest {
            unlimitedAnswer = { _, _ -> false }
            editor.load(LimitsConfig())

            editor.setUnlimited(Limit.PAGE_SIZE, true)

            assertEquals(false, unlimited(Limit.PAGE_SIZE))
            assertEquals(LimitInputError.OUT_OF_RANGE, error(Limit.PAGE_SIZE))
        }
}
