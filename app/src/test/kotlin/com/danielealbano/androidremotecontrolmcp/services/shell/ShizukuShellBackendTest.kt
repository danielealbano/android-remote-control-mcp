package com.danielealbano.androidremotecontrolmcp.services.shell

import android.content.Context
import android.content.ServiceConnection
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.repository.ShellSettings
import com.danielealbano.androidremotecontrolmcp.utils.uiText
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.junit.jupiter.api.assertThrows
import rikka.shizuku.Shizuku
import java.io.ByteArrayInputStream
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@DisplayName("ShizukuShellBackend")
class ShizukuShellBackendTest {
    private inner class Helper {
        val binder = mockk<IBinder>()
        val service = mockk<IShellService>()

        @Volatile
        var alive = true

        init {
            every { binder.pingBinder() } answers { alive }
            every { service.asBinder() } returns binder
            every { service.start(any(), any(), any()) } answers {
                callbacks.add(thirdArg())
                onStart()
                descriptor
            }
            every { service.kill(any()) } just runs
        }
    }

    private val api = mockk<ShizukuApi>(relaxed = true)
    private val shizukuServer = mockk<IBinder>()
    private val processShells = mockk<ShizukuProcessShells>(relaxed = true)
    private val shellSettings = mockk<ShellSettings>()
    private var storedFailure: Long? = null
    private var shizukuAppVersion: Long? = null
    private val processShell = SpawnedShell(ByteArrayInputStream(ByteArray(0)), CompletableDeferred()) { _ -> }
    private val descriptor = mockk<ParcelFileDescriptor>()
    private val args = CopyOnWriteArrayList<Shizuku.UserServiceArgs>()
    private val connections = CopyOnWriteArrayList<ServiceConnection>()
    private val callbacks = CopyOnWriteArrayList<IShellProcessCallback>()
    private var autoConnect = true
    private var onStart: () -> Unit = {}
    private val helpers = List(MAX_BINDINGS) { Helper() }

    private fun backend(bindTimeout: Duration = 200.milliseconds): ShizukuShellBackend =
        ShizukuShellBackend(
            "com.example",
            api,
            { ByteArrayInputStream(ByteArray(0)) },
            bindTimeout,
            processShells,
            ShizukuHelperFailures(shellSettings, api::binder) { shizukuAppVersion },
        )

    private fun connect(index: Int) {
        connections[index].onServiceConnected(null, helpers[index].binder)
    }

    @BeforeEach
    fun setUp() {
        mockkStatic(IShellService.Stub::class)
        every { IShellService.Stub.asInterface(any()) } answers {
            helpers.first { it.binder === firstArg<IBinder>() }.service
        }
        coEvery { api.bindUserService(any(), any()) } answers { recordBind(firstArg(), secondArg()) }
        every { api.binder() } returns shizukuServer
        every { processShells.spawn(any(), any()) } returns processShell
        coEvery { shellSettings.getShizukuHelperFailedVersion() } answers { storedFailure }
        coEvery { shellSettings.setShizukuHelperFailedVersion(any()) } answers { storedFailure = firstArg() }
    }

    private fun recordBind(
        bindArgs: Shizuku.UserServiceArgs,
        connection: ServiceConnection,
    ) {
        args.add(bindArgs)
        connections.add(connection)
        if (autoConnect) connect(connections.size - 1)
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(IShellService.Stub::class)
    }

    @Test
    fun `binds on first spawn and reuses the binding`() =
        runBlocking {
            val backend = backend()

            backend.spawn(1, "a")
            backend.spawn(2, "b")

            assertEquals(1, connections.size)
        }

    @Test
    fun `a bind timeout unbinds and runs the command through Shizuku's process API`() =
        runBlocking {
            autoConnect = false
            val backend = backend()
            val started = System.nanoTime()

            val shell = backend.spawn(1, "a")
            val elapsedMs = (System.nanoTime() - started) / NANOS_PER_MS

            assertTrue(elapsedMs in 150..WAIT_MS, "took $elapsedMs ms")
            verify(exactly = 1) { api.unbindUserService(args[0], connections[0]) }
            verify(exactly = 1) { processShells.spawn(1, "a") }
            assertSame(processShell, shell)
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `the app's backend waits 10 seconds for the helper before Shizuku's process API`() =
        runTest {
            autoConnect = false
            every { api.newProcess(any()) } throws RemoteException()
            val context = mockk<Context> { every { packageName } returns "com.example" }
            val backend = ShizukuShellBackend(context, api, mockk(relaxed = true))

            val error = runCatching { backend.spawn(1, "a") }.exceptionOrNull()

            assertEquals(BIND_TIMEOUT_MS, currentTime)
            verify(exactly = 1) { api.newProcess(any()) }
            assertEquals("Shizuku could not start the command: RemoteException", error?.message)
        }

    @Test
    fun `after a bind timeout the same Shizuku server runs commands without the helper`() =
        runBlocking {
            autoConnect = false
            val backend = backend()
            backend.spawn(1, "a")

            val shell = backend.spawn(2, "b")

            coVerify(exactly = 1) { api.bindUserService(any(), any()) }
            verify(exactly = 1) { processShells.spawn(2, "b") }
            assertSame(processShell, shell)
        }

    @Test
    fun `a restarted Shizuku server gets the helper again`() =
        runBlocking {
            autoConnect = false
            val backend = backend()
            backend.spawn(1, "a")
            every { api.binder() } returns mockk<IBinder>()
            autoConnect = true

            backend.spawn(2, "b")

            assertEquals(2, connections.size)
            verify(exactly = 0) { processShells.spawn(2, any()) }
        }

    @Test
    fun `a bind timeout with Shizuku gone is not remembered`() =
        runBlocking {
            autoConnect = false
            every { api.binder() } returns null
            val backend = backend()
            backend.spawn(1, "a")
            autoConnect = true

            backend.spawn(2, "b")

            assertEquals(2, connections.size)
            verify(exactly = 0) { processShells.spawn(2, any()) }
        }

    @Test
    fun `a Shizuku restart during the wait is not remembered as a failed server`() =
        runBlocking {
            autoConnect = false
            val restarted = mockk<IBinder>()
            every { api.binder() } returnsMany listOf(shizukuServer, restarted)
            val backend = backend()
            backend.spawn(1, "a")
            autoConnect = true

            backend.spawn(2, "b")

            assertEquals(2, connections.size)
            verify(exactly = 0) { processShells.spawn(2, any()) }
        }

    @Test
    fun `with a readable Shizuku version the failure outlives the app and the helper is skipped at once`() =
        runBlocking {
            autoConnect = false
            shizukuAppVersion = SHIZUKU_VERSION
            backend().spawn(1, "a")

            val shell = backend().spawn(2, "b")

            assertEquals(SHIZUKU_VERSION, storedFailure)
            coVerify(exactly = 1) { api.bindUserService(any(), any()) }
            verify(exactly = 1) { processShells.spawn(2, "b") }
            assertSame(processShell, shell)
        }

    @Test
    fun `an updated Shizuku app tries the helper again`() =
        runBlocking {
            storedFailure = SHIZUKU_VERSION
            shizukuAppVersion = SHIZUKU_VERSION + 1

            backend().spawn(1, "a")

            assertEquals(1, connections.size)
            verify(exactly = 0) { processShells.spawn(any(), any()) }
            assertEquals(null, storedFailure)
        }

    @Test
    fun `release and releaseAll reach the processes run without the helper`() =
        runBlocking {
            val backend = backend()

            backend.release(3)
            backend.releaseAll()

            verify(exactly = 1) { processShells.release(3) }
            verify(exactly = 1) {
                processShells.releaseAll(
                    ShellExit(null, "The server stopped", uiText(R.string.log_shell_exit_server_stopped)),
                )
            }
        }

    @Test
    fun `releaseAll while the helper is starting fails the spawn at once and the next spawn binds again`() =
        runBlocking {
            autoConnect = false
            val backend = backend(bindTimeout = 60.seconds)
            val spawn = async { runCatching { backend.spawn(1, "a") } }
            withTimeout(WAIT_MS) { while (connections.isEmpty()) delay(POLL_MS) }

            backend.releaseAll()
            val error = withTimeout(WAIT_MS) { spawn.await() }.exceptionOrNull()
            autoConnect = true
            backend.spawn(2, "b")

            assertTrue(error?.message.orEmpty().contains("stopped while it was starting"), error?.message)
            verify(exactly = 1) { api.unbindUserService(args[0], connections[0]) }
            assertEquals(2, connections.size)
            verify(exactly = 0) { processShells.spawn(any(), any()) }
        }

    @Test
    fun `releaseAll before the bind returns unbinds after the bind`() =
        runBlocking {
            autoConnect = false
            val backend = backend(bindTimeout = 60.seconds)
            coEvery { api.bindUserService(any(), any()) } answers {
                backend.releaseAll()
                recordBind(firstArg(), secondArg())
            }

            val error = assertThrows<IllegalStateException> { runBlocking { backend.spawn(1, "a") } }

            assertTrue(error.message.orEmpty().contains("stopped while it was starting"), error.message)
            verify(exactly = 2) { api.unbindUserService(args[0], connections[0]) }
        }

    @Test
    fun `bind throwing does not escape and the next spawn binds again`() =
        runBlocking {
            val backend = backend()
            coEvery { api.bindUserService(any(), any()) } throws IllegalStateException("binder not received")

            val error = assertThrows<IllegalStateException> { runBlocking { backend.spawn(1, "a") } }
            assertTrue(error.message.orEmpty().contains("could not start the shell helper"), error.message)
            verify(exactly = 0) { processShells.spawn(any(), any()) }

            coEvery { api.bindUserService(any(), any()) } answers { recordBind(firstArg(), secondArg()) }
            backend.spawn(2, "b")

            coVerify(exactly = 2) { api.bindUserService(any(), any()) }
        }

    @Test
    fun `exit callback completes the process exit`() =
        runBlocking {
            val shell = backend().spawn(1, "a")

            callbacks.single().onExit(1, 5)

            assertEquals(ShellExit(5), withTimeout(WAIT_MS) { shell.exit.await() })
        }

    @Test
    fun `an exit does not release the helper before the manager does`() =
        runBlocking {
            val backend = backend()
            backend.spawn(1, "a")
            backend.spawn(2, "b")

            callbacks.first().onExit(2, 0)
            backend.release(1)

            verify(exactly = 0) { api.unbindUserService(any(), any()) }

            backend.release(2)

            verify(exactly = 1) { api.unbindUserService(args[0], connections[0]) }
        }

    @Test
    fun `release unbinds when the last process is released`() =
        runBlocking {
            val backend = backend()
            backend.spawn(1, "a")
            backend.spawn(2, "b")

            backend.release(1)

            verify(exactly = 0) { api.unbindUserService(any(), any()) }

            backend.release(2)

            verify(exactly = 1) { api.unbindUserService(any(), any()) }
        }

    @Test
    fun `each binding uses new service args`() =
        runBlocking {
            val backend = backend()

            backend.spawn(1, "a")
            backend.release(1)
            backend.spawn(2, "b")

            assertEquals(2, args.size)
            assertNotSame(args[0], args[1])
        }

    @Test
    fun `a dropped binding's disconnect does not fail newer processes`() =
        runBlocking {
            val backend = backend()
            backend.spawn(1, "a")
            backend.release(1)
            val newer = backend.spawn(2, "b")

            connections[0].onServiceDisconnected(null)

            assertFalse(newer.exit.isCompleted)
        }

    @Test
    fun `losing the current binding fails pending processes`() =
        runBlocking {
            val shell = backend().spawn(1, "a")

            connections.single().onServiceDisconnected(null)

            assertEquals(
                ShellExit(null, "Shizuku stopped", uiText(R.string.log_shell_exit_shizuku_stopped)),
                withTimeout(WAIT_MS) {
                    shell.exit.await()
                },
            )
        }

    @Test
    fun `a helper that died before its disconnect fails its processes at the next spawn`() =
        runBlocking {
            val backend = backend()
            val first = backend.spawn(1, "a")
            helpers[0].alive = false

            val second = backend.spawn(2, "b")

            assertEquals(
                ShellExit(null, "Shizuku stopped", uiText(R.string.log_shell_exit_shizuku_stopped)),
                withTimeout(WAIT_MS) {
                    first.exit.await()
                },
            )
            verify(exactly = 1) { api.unbindUserService(args[0], connections[0]) }
            assertEquals(2, connections.size)
            assertFalse(second.exit.isCompleted)
        }

    @Test
    fun `unbind throwing does not escape`() =
        runBlocking {
            every { api.unbindUserService(any(), any()) } throws RuntimeException("binder died")
            val backend = backend()
            backend.spawn(1, "a")

            assertDoesNotThrow { runBlocking { backend.release(1) } }
        }

    @Test
    fun `releaseAll unbinds and fails pending`() =
        runBlocking {
            val backend = backend()
            val shell = backend.spawn(1, "a")

            backend.releaseAll()

            verify(exactly = 1) { api.unbindUserService(args[0], connections[0]) }
            assertEquals(
                ShellExit(null, "The server stopped", uiText(R.string.log_shell_exit_server_stopped)),
                withTimeout(WAIT_MS) {
                    shell.exit.await()
                },
            )
        }

    @Test
    fun `releaseAll while the helper starts a command fails that process`() =
        runBlocking {
            val backend = backend()
            onStart = { backend.releaseAll() }

            val shell = backend.spawn(1, "a")

            assertEquals(
                ShellExit(null, "The server stopped", uiText(R.string.log_shell_exit_server_stopped)),
                withTimeout(WAIT_MS) {
                    shell.exit.await()
                },
            )
        }

    @Test
    fun `a helper lost before its spawn resumes is unbound and fails the spawn`() =
        runBlocking {
            autoConnect = false
            val backend = backend(bindTimeout = 5.seconds)
            val spawn = async { runCatching { backend.spawn(1, "a") } }
            withTimeout(WAIT_MS) { while (connections.isEmpty()) delay(POLL_MS) }

            connect(0)
            connections[0].onServiceDisconnected(null)
            val error = spawn.await().exceptionOrNull()

            assertTrue(error is IllegalStateException, error.toString())
            assertTrue(error?.message.orEmpty().contains("stopped while it was starting"), error?.message)
            verify(exactly = 1) { api.unbindUserService(args[0], connections[0]) }
        }

    @Test
    fun `RemoteException on start becomes IllegalStateException`() =
        runBlocking {
            val backend = backend()
            onStart = { throw RemoteException("helper died") }

            val error = assertThrows<IllegalStateException> { runBlocking { backend.spawn(1, "a") } }

            assertTrue(error.message.orEmpty().startsWith("Shizuku could not start the command"), error.message)
        }

    private companion object {
        const val BIND_TIMEOUT_MS = 10_000L
        const val WAIT_MS = 5_000L
        const val POLL_MS = 5L
        const val NANOS_PER_MS = 1_000_000L
        const val MAX_BINDINGS = 4
        const val SHIZUKU_VERSION = 1086L
    }
}
