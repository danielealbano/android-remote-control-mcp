package com.danielealbano.androidremotecontrolmcp.e2e

import com.danielealbano.androidremotecontrolmcp.e2e.AndroidContainerSetup.execAdb
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.io.File

/**
 * Temporary investigation: loops read-then-call cycles and records node ids a call misses. Named to run after the
 * suite, whose IdDebug lines it saves first. Never merged.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ZzIdMissStressTest {
    private val mcpClient = SharedAndroidContainer.mcpClient
    private var savedAnimationScales: Map<String, String> = emptyMap()
    private val out = File(OUT_DIR).apply { mkdirs() }
    private val summary = StringBuilder()
    private var misses = 0
    private var calls = 0
    private val mode = System.getenv("IDDEBUG_INDICATOR_MODE")?.toIntOrNull() ?: 0

    @BeforeAll
    fun setUp() {
        SharedAndroidContainer.ensureAccessibilityService()
        savedAnimationScales = WindowAnimations.turnOff()
        val suiteLog = execAdb("logcat", "-d", "-v", "threadtime", "-s", "IdDebug:*")
        File(out, "suite-logcat.txt").writeText(suiteLog)
        println("[IDSTRESS] suite IdDebug lines: ${suiteLog.lines().size}, MISS: ${Regex("MISS tool=").findAll(suiteLog).count()}")
        execAdb("logcat", "-c")
        // One argument: adb shell joins its arguments, so the redirect must stay inside the run-as sh -c
        execAdb(
            "shell",
            "run-as ${AndroidContainerSetup.APP_PACKAGE} sh -c 'mkdir -p files && echo $mode > files/iddebug_mode'",
        )
        val written =
            execAdb("shell", "run-as ${AndroidContainerSetup.APP_PACKAGE} cat files/iddebug_mode").trim()
        check(written == mode.toString()) { "mode file holds '$written', expected $mode" }
        println("[IDSTRESS] indicator mode $mode")
    }

    @AfterAll
    fun tearDown() {
        WindowAnimations.restore(savedAnimationScales)
        flushLogcat("final")
        val text = "mode=$mode calls=$calls misses=$misses\n$summary"
        File(out, "summary.txt").writeText(text)
        println("[IDSTRESS] $text")
    }

    private fun textOf(result: io.modelcontextprotocol.kotlin.sdk.types.CallToolResult): String =
        stripUntrustedWarning((result.content.firstOrNull() as? TextContent)?.text.orEmpty())

    private fun JsonObject.nodeId(): String = getValue("node_id").jsonPrimitive.content

    private fun JsonObject.edge(name: String): Int =
        getValue("bounds")
            .jsonObject
            .getValue(name)
            .jsonPrimitive.int

    private suspend fun findByDesc(
        desc: String,
        exact: Boolean = true,
    ): List<JsonObject> {
        val result =
            mcpClient.callTool(
                "${TOOL_PREFIX}find_nodes",
                mapOf("by" to "content_desc", "value" to desc, "exact_match" to exact),
            )
        val nodes = Json.parseToJsonElement(textOf(result)).jsonObject["nodes"]?.jsonArray
        return nodes?.map { it.jsonObject }.orEmpty()
    }

    /** The row cut by the list's bottom edge, as E2ENodeScreenshotsTest finds it. */
    private suspend fun cutRow(): JsonObject? {
        val list = findByDesc("shot_list").firstOrNull() ?: return null
        val listBottom = list.edge("bottom")
        return findByDesc("shot_row_", exact = false).firstOrNull {
            it.getValue("visible").jsonPrimitive.boolean &&
                it.edge("top") < it.edge("bottom") &&
                it.edge("bottom") == listBottom
        }
    }

    private suspend fun settledCutRow(): JsonObject {
        var previous: String? = null
        var stable = 0
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            val row = cutRow()
            val id = row?.nodeId()
            stable = if (id != null && id == previous) stable + 1 else if (id != null) 1 else 0
            previous = id
            if (row != null && stable == STABLE_READS) return row
            Thread.sleep(POLL_MS)
        }
        error("cut row did not settle")
    }

    private fun flushLogcat(label: String) {
        val log = execAdb("logcat", "-d", "-v", "threadtime", "-s", "IdDebug:*")
        File(out, "logcat-all.txt").appendText("===== $label\n$log\n")
        execAdb("logcat", "-c")
    }

    private fun recordMiss(
        loop: String,
        iteration: Int,
        id: String,
        before: String,
        after: String,
        result: String,
    ) {
        misses++
        val line =
            "MISS loop=$loop it=$iteration id=$id t=${System.currentTimeMillis()}\n  result=$result\n" +
                "  before=$before\n  after=$after\n  sameIdAfter=${after.contains(id)}"
        summary.append(line).append('\n')
        println("[IDSTRESS] $line")
        val log = execAdb("logcat", "-d", "-v", "threadtime", "-s", "IdDebug:*")
        File(out, "miss-$misses-$loop-$iteration.txt").writeText("$line\n\n$log")
    }

    private suspend fun shootCut(
        loop: String,
        iteration: Int,
        row: JsonObject,
    ) {
        val id = row.nodeId()
        calls++
        val result =
            mcpClient.callTool(
                "${TOOL_PREFIX}get_node_screenshots",
                mapOf("node_ids" to listOf(id), "allow_scroll" to false),
            )
        val lines = textOf(result).lines()
        if (lines.contains("$id: not found")) {
            val after = cutRow()
            recordMiss(loop, iteration, id, row.toString(), after.toString(), lines.joinToString(" | "))
        }
    }

    @Test
    fun `A relaunch then shoot the cut row`() =
        runBlocking {
            repeat(RELAUNCH_ITERATIONS) { i ->
                E2ETestApps.launchNodeScreenshotTestApp()
                shootCut("A", i, settledCutRow())
                if (i % FLUSH_EVERY == 0) flushLogcat("A-$i")
            }
        }

    @Test
    fun `B shoot the cut row without relaunch`() =
        runBlocking {
            E2ETestApps.launchNodeScreenshotTestApp()
            settledCutRow()
            repeat(STEADY_ITERATIONS) { i ->
                val row = cutRow() ?: return@repeat
                shootCut("B", i, row)
                if (i % FLUSH_EVERY == 0) flushLogcat("B-$i")
            }
        }

    private suspend fun screen(): String = textOf(mcpClient.callTool("${TOOL_PREFIX}get_screen_state"))

    private suspend fun settledBar(): String {
        var previous: String? = null
        var stable = 0
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            val id = VOTE_BAR_LINE.find(screen())?.groupValues?.get(1)
            stable = if (id != null && id == previous) stable + 1 else if (id != null) 1 else 0
            previous = id
            if (id != null && stable == STABLE_READS) return id
            Thread.sleep(POLL_MS)
        }
        error("vote bar did not settle")
    }

    @Test
    fun `C perform_node_action on the vote bar`() =
        runBlocking {
            var id = ""
            repeat(VOTE_ITERATIONS) { i ->
                if (i % RELAUNCH_VOTE_EVERY == 0) {
                    mcpClient.callTool("${TOOL_PREFIX}press_home")
                    E2ETestApps.launchCustomActionsTestApp()
                    id = settledBar()
                }
                val action = if (i % 2 == 0) "Upvote" else "Downvote"
                calls++
                val result =
                    mcpClient.callTool("${TOOL_PREFIX}perform_node_action", mapOf("node_id" to id, "action" to action))
                val text = textOf(result)
                if (result.isError == true && text.contains("Node '$id' not found")) {
                    val after = VOTE_BAR_LINE.find(screen())?.groupValues?.get(1)
                    recordMiss("C", i, id, id, after.toString(), text)
                    if (after != null) id = after
                }
                if (i % FLUSH_EVERY == 0) flushLogcat("C-$i")
            }
        }

    companion object {
        private const val TOOL_PREFIX = AndroidContainerSetup.TOOL_NAME_PREFIX
        private const val OUT_DIR = "build/reports/tests/idstress"
        private const val TIMEOUT_MS = 30_000L
        private const val POLL_MS = 500L
        private const val STABLE_READS = 3
        private const val RELAUNCH_ITERATIONS = 250
        private const val STEADY_ITERATIONS = 600
        private const val VOTE_ITERATIONS = 400
        private const val RELAUNCH_VOTE_EVERY = 10
        private const val FLUSH_EVERY = 25
        private val VOTE_BAR_LINE = Regex("^\\* (node_[0-9a-f]+): Upvote¦Downvote$", RegexOption.MULTILINE)
    }
}
