package com.danielealbano.androidremotecontrolmcp.services.shell

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import java.io.BufferedReader
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit

/** Runs [shizukuProcessWrapper] on the host shell with separate pipes, as the Shizuku server runs it. */
@EnabledOnOs(OS.LINUX)
@DisplayName("shizukuProcessWrapper")
class ShizukuProcessWrapperTest {
    @TempDir
    lateinit var tempDir: File

    private val scripts = ShellScriptBuilder("/bin/sh", "/usr/bin/setsid", "/usr/bin/id")
    private val started = ConcurrentLinkedQueue<Process>()
    private val groups = ConcurrentLinkedQueue<Int>()

    private inner class Wrapper(
        command: String,
        launchScript: String = script(command),
    ) {
        private val pidFile = File(tempDir, "wrapper-${System.nanoTime()}.pid")

        // Records the pid, then execs the wrapper in the same process.
        val process: Process =
            ProcessBuilder(
                "/bin/sh",
                "-c",
                "echo \$\$ > ${pidFile.absolutePath}; exec /bin/sh -c \"\$0\" sh \"\$1\"",
                shizukuProcessWrapper("/bin/sh"),
                launchScript,
            ).start().also(started::add)
        val stdout: BufferedReader = process.inputStream.bufferedReader()

        val pid: Long by lazy {
            assertTrue(gone { pidFile.length() > 0 }, "the wrapper pid was not recorded")
            pidFile.readText().trim().toLong()
        }

        fun go() {
            process.outputStream.write('\n'.code)
            process.outputStream.flush()
        }

        fun closeStdin() = process.outputStream.close()

        fun header(): ShellHeader {
            val parts = stdout.readLine().split(' ')
            return ShellHeader(parts[0].toInt(), parts[1].toInt()).also { groups.add(it.pgid) }
        }

        fun exitCode(): Int {
            assertTrue(process.waitFor(WAIT_MS, TimeUnit.MILLISECONDS), "the wrapper did not exit")
            return process.exitValue()
        }

        fun wrapperErrors(): String = process.errorStream.readBytes().toString(Charsets.UTF_8)
    }

    @AfterEach
    fun tearDown() {
        started.forEach { it.destroyForcibly() }
        groups.forEach { ProcessBuilder("kill", "-9", "--", "-$it").start().waitFor() }
    }

    private fun script(command: String): String = scripts.build(command, tempDir.absolutePath, emptyMap())

    private fun gone(check: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (!check() && System.currentTimeMillis() < deadline) Thread.sleep(POLL_MS)
        return check()
    }

    private fun pidGone(pid: String): Boolean = ProcessBuilder("kill", "-0", pid).start().waitFor() != 0

    private fun groupEmpty(pgid: Int): Boolean =
        ProcessBuilder("pgrep", "-g", pgid.toString())
            .start()
            .inputStream
            .readBytes()
            .isEmpty()

    @Test
    fun `nothing runs before the go line, and without it the wrapper exits 125`() {
        val marker = File(tempDir, "ran")
        val wrapper = Wrapper("touch ${marker.absolutePath}")

        wrapper.closeStdin()

        assertEquals(EXIT_NO_GO, wrapper.exitCode())
        assertFalse(marker.exists())
    }

    @Test
    fun `the command gets empty stdin, its stderr merged into stdout and its exit code passed on`() {
        val wrapper = Wrapper("echo out; echo err >&2; cat; echo cat-ended; exit 3")

        wrapper.go()
        wrapper.header()

        assertEquals("out\nerr\ncat-ended\n", wrapper.stdout.readText())
        assertEquals(EXIT_COMMAND, wrapper.exitCode())
        assertEquals("", wrapper.wrapperErrors())
    }

    @Test
    fun `the command runs in a process of its own, a child of the wrapper`() {
        val wrapper = Wrapper("echo \"\$\$ \$PPID\"")
        wrapper.go()
        val header = wrapper.header()

        val (self, parent) =
            wrapper.stdout
                .readLine()
                .split(' ')
                .map(String::toLong)

        assertEquals(wrapper.pid, parent)
        assertTrue(self != wrapper.pid, "the command must not run in the wrapper's own process")
        assertEquals(header.pgid.toLong(), self)
        assertEquals(0, wrapper.exitCode())
    }

    @Test
    fun `the command keeps the signals a foreground command has, SIGINT and SIGQUIT included`() {
        val foreground =
            ProcessBuilder("/bin/sh", "-c", SIGNALS_IGNORED)
                .start()
                .inputStream
                .bufferedReader()
                .readText()
        val wrapper = Wrapper(SIGNALS_IGNORED)
        wrapper.go()
        wrapper.header()

        assertEquals(foreground, wrapper.stdout.readText())
        assertEquals(0, wrapper.exitCode())
    }

    @Test
    fun `closing stdin kills the command's whole process group`() {
        val wrapper = Wrapper("sleep 300 & echo \$!; sleep 301")
        wrapper.go()
        val header = wrapper.header()
        val background = wrapper.stdout.readLine().trim()

        wrapper.closeStdin()

        assertEquals(EXIT_KILLED, wrapper.exitCode())
        assertTrue(gone { pidGone(background) }, "background process $background still alive")
        assertTrue(gone { groupEmpty(header.pgid) }, "group ${header.pgid} still has processes")
    }

    @Test
    fun `a stop before the launch script has made its process group still kills it`() {
        val marker = File(tempDir, "after-the-wait")
        val wrapper = Wrapper("", "sleep 2; touch ${marker.absolutePath}; ${script("true")}")
        wrapper.go()
        Thread.sleep(EARLY_STOP_MS)
        val stoppedAt = System.currentTimeMillis()

        wrapper.closeStdin()

        assertEquals(EXIT_KILLED, wrapper.exitCode())
        assertTrue(System.currentTimeMillis() - stoppedAt < LAUNCH_WAIT_MS, "the stop must not wait for the script")
        Thread.sleep(LAUNCH_WAIT_MS)
        assertFalse(marker.exists())
    }

    @Test
    fun `a command that kills its own children cannot escape a stop`() {
        val wrapper = Wrapper("pkill -P \$\$; echo cleaned; sleep 300")
        wrapper.go()
        val header = wrapper.header()
        assertEquals("cleaned", wrapper.stdout.readLine())

        wrapper.closeStdin()

        assertEquals(EXIT_KILLED, wrapper.exitCode())
        assertTrue(gone { groupEmpty(header.pgid) }, "group ${header.pgid} still has processes")
    }

    @Test
    fun `a pkill -f matching the command's own text cannot spare its background jobs`() {
        val selfMatching = "pkill -f 'shizuku-wrapper-self-[t]oken'; sleep 301 # shizuku-wrapper-self-token"
        val wrapper = Wrapper("sleep 300 & echo \$!; $selfMatching")
        wrapper.go()
        val header = wrapper.header()
        val background = wrapper.stdout.readLine().trim()

        wrapper.closeStdin()

        assertTrue(gone { pidGone(background) }, "background process $background still alive")
        assertTrue(gone { groupEmpty(header.pgid) }, "group ${header.pgid} still has processes")
    }

    @Test
    fun `leftovers are killed when the command exits`() {
        val wrapper = Wrapper("sleep 300 & echo \$!; echo done")
        wrapper.go()
        wrapper.header()
        val background = wrapper.stdout.readLine().trim()

        assertEquals("done", wrapper.stdout.readLine())
        assertEquals(0, wrapper.exitCode())
        assertTrue(gone { pidGone(background) }, "background process $background still alive")
    }

    @Test
    fun `killing the wrapper itself, as Shizuku does when the app dies, still kills the command`() {
        val wrapper = Wrapper("sleep 300 & sleep 301")
        wrapper.go()
        val header = wrapper.header()

        wrapper.process.destroyForcibly()

        assertTrue(gone { groupEmpty(header.pgid) }, "group ${header.pgid} still has processes")
    }

    private companion object {
        const val WAIT_MS = 5_000L
        const val POLL_MS = 50L
        const val EXIT_NO_GO = 125
        const val EXIT_COMMAND = 3
        const val EXIT_KILLED = 137
        const val EARLY_STOP_MS = 300L
        const val LAUNCH_WAIT_MS = 2_000L
        const val SIGNALS_IGNORED = "grep SigIgn /proc/self/status"
    }
}
