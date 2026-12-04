package com.danielealbano.androidremotecontrolmcp.services.calls

import android.provider.CallLog.Calls
import com.danielealbano.androidremotecontrolmcp.data.model.CallLogFilter
import com.danielealbano.androidremotecontrolmcp.data.model.CallType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("CallLogSearch")
class CallLogSearchTest {
    private val platform =
        FakeCallsPlatform().apply { sims = simData(listOf(SubscriptionData(1, 0, "Home", "A"))) }
    private val callLog = FakeCallLogPlatform()
    private val search = CallLogSearch(callLog, platform, SimAccounts(platform))

    private fun callRow(
        id: Long,
        type: Int,
        number: String? = "+15555550100",
        presentation: Int = Calls.PRESENTATION_ALLOWED,
        handleId: String? = "1",
    ) = logRow(
        Calls._ID to id,
        Calls.NUMBER to number,
        Calls.NUMBER_PRESENTATION to presentation.toLong(),
        Calls.TYPE to type.toLong(),
        Calls.DATE to 1_700_000_000_000L + id,
        Calls.DURATION to 42L,
        Calls.PHONE_ACCOUNT_ID to handleId,
        Calls.PHONE_ACCOUNT_COMPONENT_NAME to HANDLE_COMPONENT,
    )

    private val all = CallLogFilter(null, null, null, null)

    @Test
    fun `row for a call`() =
        runTest {
            callLog.latest = 41L
            assertEquals(41L, search.latestId())

            callLog.after = callRow(42, Calls.MISSED_TYPE)
            assertEquals(CallType.MISSED, search.rowFor("+15555550100", 41L)?.type)
            assertEquals(CallType.MISSED, search.rowFor(null, 41L)?.type)
            assertEquals(listOf("+15555550100" to 41L, null to 41L), callLog.afterQueries)

            callLog.after = null
            assertNull(search.rowFor("+15555550100", 42L))
        }

    @Test
    fun `query is never in a selection`() =
        runTest {
            val number = "50%' OR '1'='1"
            search.search(CallLogFilter(number, null, null, null), 10, 0)

            val query = callLog.queries.single()
            assertEquals(number, query.number)
            assertNull(query.selection)
            assertTrue(query.args.isEmpty())
        }

    @Test
    fun `filters and paging`() =
        runTest {
            callLog.rows = (1L..3L).map { callRow(it, Calls.INCOMING_TYPE) }
            val page =
                search.search(
                    CallLogFilter(null, setOf(CallType.MISSED, CallType.REJECTED), 1_000L, 2_000L),
                    2,
                    4,
                )

            val query = callLog.queries.single()
            assertEquals("${Calls.TYPE} IN (?,?) AND ${Calls.DATE} >= ? AND ${Calls.DATE} < ?", query.selection)
            assertEquals(listOf("3", "5", "1000", "2000"), query.args)
            assertEquals(3 to 4, query.limit to query.offset)
            assertEquals(2, page.calls.size)
            assertTrue(page.hasMore)
            assertEquals(4, page.offset)

            callLog.rows = listOf(callRow(1, Calls.INCOMING_TYPE))
            assertFalse(search.search(all, 2, 0).hasMore)
        }

    @Test
    fun `row mapping`() =
        runTest {
            val codes = (1..8).toList()
            callLog.rows = codes.map { callRow(it.toLong(), it) }
            val types = search.search(all, 10, 0).calls.map { it.type }
            assertEquals(
                listOf(
                    CallType.INCOMING,
                    CallType.OUTGOING,
                    CallType.MISSED,
                    CallType.VOICEMAIL,
                    CallType.REJECTED,
                    CallType.BLOCKED,
                    CallType.ANSWERED_ELSEWHERE,
                    CallType.UNKNOWN,
                ),
                types,
            )

            callLog.rows =
                listOf(
                    callRow(1, Calls.INCOMING_TYPE),
                    callRow(2, Calls.INCOMING_TYPE, presentation = Calls.PRESENTATION_RESTRICTED),
                    callRow(3, Calls.INCOMING_TYPE, handleId = "9"),
                )
            val calls = search.search(all, 10, 0).calls
            assertEquals("+15555550100", calls[0].number)
            assertEquals(1, calls[0].account?.accountId)
            assertEquals(42L, calls[0].durationSeconds)
            assertNull(calls[1].number)
            assertNull(calls[2].account)

            // Without the calling feature no row maps to an account, and no SIM data is read
            platform.calling = false
            platform.failure = IllegalStateException("no telephony")
            assertNull(search.search(all, 10, 0).calls[0].account)
        }
}
