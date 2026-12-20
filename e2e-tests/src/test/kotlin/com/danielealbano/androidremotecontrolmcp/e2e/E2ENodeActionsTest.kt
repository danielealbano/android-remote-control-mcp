package com.danielealbano.androidremotecontrolmcp.e2e

import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.McpException
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.io.IOException

/**
 * E2E test: node accessibility actions
 *
 * The compose test app's vote bar is one node whose only semantics are the custom actions "Upvote" and "Downvote",
 * with no text, content description, test tag or click, as on Reddit's vote bar. It must be listed under
 * "Nodes with actions" only thanks to its actions, `find_nodes` and `get_node_details` must show the actions, and
 * `perform_node_action` must run them: the "Votes: <n>" counter beside the bar changes.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class E2ENodeActionsTest {
    private val mcpClient = SharedAndroidContainer.mcpClient

    /** The container's window and transition animation scales before this class turned them off. */
    private var savedAnimationScales: Map<String, String> = emptyMap()

    /** The vote bar's id as last read: [onBar] reads it again when the device moved the content. */
    private var barId = ""

    /** The vote bar's row in the read that gave [barId], printed when a call misses it. */
    private var barRow = ""

    companion object {
        private const val TOOL_PREFIX = AndroidContainerSetup.TOOL_NAME_PREFIX
        private const val TIMEOUT_MS = 30_000L
        private const val POLL_INTERVAL_MS = 500L

        /** Reads in a row, each at least POLL_INTERVAL_MS after the previous one, listing the vote bar with one id. */
        private const val STABLE_READS = 3

        /** The moves of the content after the bar's id settled that a call follows before it gives up. */
        private const val MOVE_RETRIES = 3

        /** The vote bar's line in the actions section. */
        private val VOTE_BAR_LINE = Regex("^\\* (node_[0-9a-f]+): Upvote¦Downvote$", RegexOption.MULTILINE)
    }

    /** Turns the window animations off while this class runs: see [WindowAnimations] and [waitForSettledVoteBar]. */
    @BeforeAll
    fun turnOffWindowAnimations() {
        savedAnimationScales = WindowAnimations.turnOff()
    }

    /** Restores the scales [turnOffWindowAnimations] saved. */
    @AfterAll
    fun restoreWindowAnimations() {
        WindowAnimations.restore(savedAnimationScales)
    }

    @BeforeEach
    fun ensureAccessibility() {
        SharedAndroidContainer.ensureAccessibilityService()
    }

    @Test
    fun `a node listed only for its actions shows them and perform_node_action runs them`() =
        runBlocking {
            mcpClient.callTool("${TOOL_PREFIX}press_home")
            Thread.sleep(1_000)
            E2ETestApps.launchCustomActionsTestApp()

            val screen = waitForSettledVoteBar(votes = 0)
            assertNotNull(
                screen,
                "the vote bar should be listed under 'Nodes with actions', with one id in $STABLE_READS reads " +
                    "in a row, within ${TIMEOUT_MS}ms",
            )
            barId = VOTE_BAR_LINE.find(screen!!)!!.groupValues[1]
            barRow = rowOf(screen, barId)

            // Listed only for its actions: no text, description or resource id, and not clickable.
            val columns = barRow.split('\t')
            assertEquals(listOf("-", "-", "-"), columns.subList(2, 5), "row: $columns")
            assertFalse(columns[6].split(',').contains("clk"), "row: $columns")
            assertTrue(columns[6].startsWith("on"), "row: $columns")

            val details =
                onBar(
                    votes = 0,
                    call = { id ->
                        textOf(mcpClient.callTool("${TOOL_PREFIX}get_node_details", mapOf("node_ids" to listOf(id))))
                    },
                    missed = { id, text -> text.lines()[1].startsWith("$id\tnot_found") },
                )
            assertEquals("$barId\t-\t-\tfalse\tUpvote¦Downvote", details.lines()[1])

            val bar =
                onBar(
                    votes = 0,
                    call = { id ->
                        viewNodes().singleOrNull { it.jsonObject["node_id"]!!.jsonPrimitive.content == id }
                    },
                    missed = { _, node -> node == null },
                )
            assertNotNull(bar, "find_nodes should list the vote bar $barId")
            assertEquals(
                listOf("Upvote", "Downvote"),
                bar!!.jsonObject["actions"]!!.jsonArray.map { it.jsonPrimitive.content },
            )

            val upvote = performOnBar(votes = 0, action = "Upvote")
            assertTrue(upvote.isError != true, textOf(upvote))
            assertEquals("Action 'Upvote' performed on node '$barId'", textOf(upvote))
            assertNotNull(waitForScreenState { it.contains("Votes: 1") }, "Upvote should raise the counter to 1")

            val downvote = performOnBar(votes = 1, action = "Downvote")
            assertTrue(downvote.isError != true, textOf(downvote))
            assertNotNull(waitForScreenState { it.contains("Votes: 0") }, "Downvote should bring the counter to 0")

            val unknown = performOnBar(votes = 0, action = "Repost")
            assertEquals(true, unknown.isError)
            assertTrue(textOf(unknown).endsWith("Its actions: Upvote¦Downvote"), textOf(unknown))
        }

    private fun textOf(result: CallToolResult): String = stripUntrustedWarning((result.content[0] as TextContent).text)

    /** The row of [id] in the node table of [screen], or a note when it has none. */
    private fun rowOf(
        screen: String,
        id: String,
    ): String = screen.lines().firstOrNull { it.startsWith("$id\t") } ?: "(no row for $id)"

    /** The `android.view.View` nodes `find_nodes` lists. */
    private suspend fun viewNodes(): JsonArray {
        val found =
            mcpClient.callTool(
                "${TOOL_PREFIX}find_nodes",
                mapOf("by" to "class_name", "value" to "android.view.View", "exact_match" to true),
            )
        return Json.parseToJsonElement(textOf(found)).jsonObject["nodes"]!!.jsonArray
    }

    /** Runs the vote bar's [action] with `perform_node_action`, the counter at [votes] ([onBar]). */
    private suspend fun performOnBar(
        votes: Int,
        action: String,
    ): CallToolResult =
        onBar(
            votes = votes,
            call = { id ->
                mcpClient.callTool("${TOOL_PREFIX}perform_node_action", mapOf("node_id" to id, "action" to action))
            },
            missed = { id, result -> result.isError == true && textOf(result).contains("Node '$id' not found") },
        )

    /**
     * Runs [call] with the vote bar's id ([barId]). Node ids hash the bounds of the node and of its ancestors, and the
     * device can still move the content after the id held for [STABLE_READS] reads. When [missed] says the call did not
     * find the id it was given, a new settled read, the counter at [votes], tells why: the bar listed under another id
     * means the content moved, which is printed, and the call runs again with the new id, up to [MOVE_RETRIES] times;
     * the bar listed under the same id, or not settling, means the tool missed it, and the result is returned as it is
     * for the test to fail on.
     */
    private suspend fun <T> onBar(
        votes: Int,
        call: suspend (String) -> T,
        missed: (String, T) -> Boolean,
    ): T {
        var moves = 0
        while (true) {
            val result = call(barId)
            if (moves == MOVE_RETRIES || !missed(barId, result)) return result
            val screen = waitForSettledVoteBar(votes)
            val id = screen?.let { VOTE_BAR_LINE.find(it)?.groupValues?.get(1) }
            println(
                "[E2E] a call did not find the vote bar $barId, row before: $barRow; " +
                    "row in a new read: ${if (screen != null && id != null) rowOf(screen, id) else "none"}",
            )
            if (screen == null || id == null || id == barId) return result
            println("[E2E] the content moved after the vote bar's id settled, calling again (move ${moves + 1})")
            barId = id
            barRow = rowOf(screen, id)
            moves++
        }
    }

    /**
     * Polls `get_screen_state` until "Votes: [votes]" shows and the vote bar is listed with the same id in
     * [STABLE_READS] reads in a row, returning the last of them, or null after [TIMEOUT_MS]. Node ids hash the bounds
     * of the node and of its ancestors, and after a launch the window keeps moving for a while: the first read that
     * lists the bar can give an id that is gone by the next call (the loop of E2EScrollToNodeTest).
     */
    private suspend fun waitForSettledVoteBar(votes: Int): String? {
        var previousId: String? = null
        var stableReads = 0
        return waitForScreenState { screen ->
            val id = if (screen.contains("Votes: $votes")) VOTE_BAR_LINE.find(screen)?.groupValues?.get(1) else null
            stableReads =
                when {
                    id == null -> 0
                    id == previousId -> stableReads + 1
                    else -> 1
                }
            previousId = id
            stableReads == STABLE_READS
        }
    }

    /** Polls `get_screen_state` until [condition] holds, returning that output, or null after [TIMEOUT_MS]. */
    private suspend fun waitForScreenState(condition: (String) -> Boolean): String? {
        val startTime = System.currentTimeMillis()
        while (System.currentTimeMillis() - startTime < TIMEOUT_MS) {
            try {
                val result = mcpClient.callTool("${TOOL_PREFIX}get_screen_state")
                if (result.isError != true) {
                    val text = textOf(result)
                    if (condition(text)) return text
                }
            } catch (_: IOException) {
                // Transport hiccup, retry
            } catch (_: McpException) {
                // Protocol error while the app starts, retry
            }
            Thread.sleep(POLL_INTERVAL_MS)
        }
        return null
    }
}
