package com.danielealbano.androidremotecontrolmcp.services.shell

import android.os.DeadObjectException
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.utils.uiText
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import moe.shizuku.server.IRemoteProcess
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream

@DisplayName("ShizukuProcessShells")
class ShizukuProcessShellsTest {
    private class RecordingStdin : ByteArrayOutputStream() {
        @Volatile
        var closes = 0

        var failWrites = false

        override fun write(
            b: ByteArray,
            off: Int,
            len: Int,
        ) {
            if (failWrites) throw IOException("Broken pipe")
            super.write(b, off, len)
        }

        override fun close() {
            closes += 1
        }
    }

    private class ClosableInput(
        bytes: ByteArray,
    ) : ByteArrayInputStream(bytes) {
        var closed = false

        override fun close() {
            closed = true
        }
    }

    private class TrackedPipe(
        writer: PipedOutputStream,
    ) : PipedInputStream(writer) {
        var closed = false

        override fun close() {
            closed = true
            super.close()
        }
    }

    private inner class Launch {
        val remote = mockk<IRemoteProcess>()
        val stdoutPipe = mockk<ParcelFileDescriptor>()
        val stderrPipe = mockk<ParcelFileDescriptor>()
        val stdinPipe = mockk<ParcelFileDescriptor>()
        val stdout = ClosableInput("2000 2000\nout\n".toByteArray())
        val stderrWriter = PipedOutputStream()
        val stderr = TrackedPipe(stderrWriter)
        val stdin = RecordingStdin()

        init {
            every { remote.inputStream } returns stdoutPipe
            every { remote.errorStream } returns stderrPipe
            every { remote.outputStream } returns stdinPipe
            every { remote.waitFor() } returns EXIT_CODE
            every { remote.destroy() } just runs
            inputs[stdoutPipe] = stdout
            inputs[stderrPipe] = stderr
            outputs[stdinPipe] = stdin
            created.add(this)
        }

        fun endWrapper() = stderrWriter.close()
    }

    private val api = mockk<ShizukuApi>()
    private val inputs = mutableMapOf<ParcelFileDescriptor, InputStream>()
    private val outputs = mutableMapOf<ParcelFileDescriptor, RecordingStdin>()
    private val commands = mutableListOf<Array<String>>()
    private val launches = ArrayDeque<Launch>()
    private val created = mutableListOf<Launch>()
    private val shells = ShizukuProcessShells(api, { inputs.getValue(it) }, { outputs.getValue(it) })

    @BeforeEach
    fun setUp() {
        every { api.newProcess(any()) } answers {
            commands.add(firstArg())
            launches.removeFirst().remote
        }
    }

    @AfterEach
    fun tearDown() {
        created.forEach { runCatching { it.endWrapper() } }
    }

    private fun launch(): Launch = Launch().also(launches::addLast)

    @Test
    fun `spawn runs the launch script inside the wrapper through Shizuku`() {
        launch()

        shells.spawn(1, "the script")

        assertArrayEquals(
            arrayOf("/system/bin/sh", "-c", shizukuProcessWrapper("/system/bin/sh"), "sh", "the script"),
            commands.single(),
        )
    }

    @Test
    fun `spawn sends the go line, keeps stdin open and returns the command output`() {
        val launch = launch()

        val shell = shells.spawn(1, "a")

        assertEquals("\n", launch.stdin.toString())
        assertEquals(0, launch.stdin.closes)
        assertSame(launch.stdout, shell.output)
    }

    @Test
    fun `the exit code is read from Shizuku once the wrapper has ended`() =
        runBlocking {
            val launch = launch()
            val shell = shells.spawn(1, "a")
            Thread.sleep(SETTLE_MS)

            assertFalse(shell.exit.isCompleted)
            verify(exactly = 0) { launch.remote.waitFor() }

            launch.endWrapper()

            assertEquals(ShellExit(EXIT_CODE), withTimeout(WAIT_MS) { shell.exit.await() })
        }

    @Test
    fun `the wrapper's own error output does not end the process`() =
        runBlocking {
            val launch = launch()
            val shell = shells.spawn(1, "a")

            launch.stderrWriter.write("Killed\n".toByteArray())
            launch.stderrWriter.flush()
            Thread.sleep(SETTLE_MS)

            assertFalse(shell.exit.isCompleted)

            launch.endWrapper()

            assertEquals(ShellExit(EXIT_CODE), withTimeout(WAIT_MS) { shell.exit.await() })
        }

    @Test
    fun `Shizuku dying while the command runs reports Shizuku stopped`() =
        runBlocking {
            val launch = launch()
            every { launch.remote.waitFor() } throws DeadObjectException()
            val shell = shells.spawn(1, "a")

            launch.endWrapper()

            assertEquals(
                ShellExit(null, "Shizuku stopped", uiText(R.string.log_shell_exit_shizuku_stopped)),
                withTimeout(WAIT_MS) { shell.exit.await() },
            )
        }

    @Test
    fun `another failure to read the exit code is reported as it came`() =
        runBlocking {
            val launch = launch()
            every { launch.remote.waitFor() } throws IllegalStateException("interrupted")
            val shell = shells.spawn(1, "a")

            launch.endWrapper()

            assertEquals(ShellExit(null, "interrupted"), withTimeout(WAIT_MS) { shell.exit.await() })
        }

    @Test
    fun `kill closes stdin once, with or without a process group`() {
        val launch = launch()
        val shell = shells.spawn(1, "a")

        shell.kill(GROUP)
        shell.kill(null)

        assertEquals(1, launch.stdin.closes)
    }

    @Test
    fun `newProcess failing fails the spawn`() {
        every { api.newProcess(any()) } throws RemoteException()

        val error = assertThrows<IllegalStateException> { shells.spawn(1, "a") }

        assertEquals("Shizuku could not start the command: RemoteException", error.message)
    }

    @Test
    fun `a missing pipe destroys the process and closes the pipes already opened`() {
        val launch = launch()
        every { launch.remote.outputStream } returns null

        val error = assertThrows<IllegalStateException> { shells.spawn(1, "a") }

        assertEquals("Shizuku could not start the command: Shizuku returned no input pipe", error.message)
        verify(exactly = 1) { launch.remote.destroy() }
        assertTrue(launch.stdout.closed)
        assertTrue(launch.stderr.closed)
    }

    @Test
    fun `a go line that cannot be sent destroys the process and closes stdin`() {
        val launch = launch()
        launch.stdin.failWrites = true

        val error = assertThrows<IllegalStateException> { shells.spawn(1, "a") }

        assertEquals("Shizuku could not start the command: Broken pipe", error.message)
        verify(exactly = 1) { launch.remote.destroy() }
        assertEquals(1, launch.stdin.closes)
    }

    @Test
    fun `release closes stdin`() {
        val launch = launch()
        shells.spawn(1, "a")

        shells.release(1)
        shells.release(1)

        assertEquals(1, launch.stdin.closes)
    }

    @Test
    fun `releaseAll stops every process and ends it with the given exit`() =
        runBlocking {
            val first = launch()
            val second = launch()
            val one = shells.spawn(1, "a")
            val two = shells.spawn(2, "b")
            val stopped = ShellExit(null, "The server stopped", uiText(R.string.log_shell_exit_server_stopped))

            shells.releaseAll(stopped)

            assertEquals(1, first.stdin.closes)
            assertEquals(1, second.stdin.closes)
            assertEquals(stopped, withTimeout(WAIT_MS) { one.exit.await() })
            assertEquals(stopped, withTimeout(WAIT_MS) { two.exit.await() })
        }

    private companion object {
        const val EXIT_CODE = 7
        const val GROUP = 4242
        const val WAIT_MS = 5_000L
        const val SETTLE_MS = 100L
    }
}
