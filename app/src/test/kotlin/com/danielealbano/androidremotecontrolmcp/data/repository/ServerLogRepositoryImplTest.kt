package com.danielealbano.androidremotecontrolmcp.data.repository

import android.content.res.Resources
import android.util.Log
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.ServerLogEntry
import com.danielealbano.androidremotecontrolmcp.testutil.EnglishStrings
import com.danielealbano.androidremotecontrolmcp.utils.textAsReceived
import com.danielealbano.androidremotecontrolmcp.utils.uiText
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.util.MissingFormatArgumentException
import java.util.UnknownFormatConversionException

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("ServerLogRepositoryImpl")
class ServerLogRepositoryImplTest {
    @TempDir
    lateinit var tempDir: File

    @BeforeEach
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(Log::class)
    }

    private fun repo(dispatcher: CoroutineDispatcher): ServerLogRepositoryImpl =
        ServerLogRepositoryImpl(
            ServerLogSegmentedStore(File(tempDir, "logs")),
            dispatcher,
            EnglishStrings::format,
            EnglishStrings::format,
        )

    @Test
    fun `log persists entry and bumps revision`() =
        runTest {
            val repo = repo(StandardTestDispatcher(testScheduler))
            repo.log(ServerLogEntry.Type.SERVER, textAsReceived("started"))
            advanceUntilIdle()

            assertEquals(1L, repo.revision.value)
            val index = repo.readIndex()
            assertEquals(1, index.size)
            assertEquals("started", repo.readEntry(index.first()).message)
        }

    @Test
    fun `an entry is written in the language of the moment it is logged, not when it is saved`() =
        runTest {
            var language = "it"
            val repo =
                ServerLogRepositoryImpl(
                    ServerLogSegmentedStore(File(tempDir, "logs")),
                    StandardTestDispatcher(testScheduler),
                    { "$language: ${EnglishStrings.format(it)}" },
                    EnglishStrings::format,
                )
            repo.log(ServerLogEntry.Type.SERVER, R.string.log_server_stopped)
            language = "en"
            advanceUntilIdle()

            assertEquals("it: Server stopped", repo.readEntry(repo.readIndex().single()).message)
        }

    @Test
    fun `a translation that does not fit its values is written in English, never stopping the caller`() =
        runTest {
            every { Log.e(any<String>(), any<String>(), any()) } returns 0
            val repo =
                ServerLogRepositoryImpl(
                    ServerLogSegmentedStore(File(tempDir, "logs")),
                    StandardTestDispatcher(testScheduler),
                    { throw MissingFormatArgumentException("%2\$s") },
                    EnglishStrings::format,
                )
            repo.log(ServerLogEntry.Type.SERVER, R.string.log_tunnel_connected, "https://a.example.com")
            advanceUntilIdle()

            assertEquals("Tunnel connected: https://a.example.com", repo.readEntry(repo.readIndex().single()).message)
        }

    @Test
    fun `a text that cannot be written even in English keeps its values`() =
        runTest {
            every { Log.e(any<String>(), any<String>(), any()) } returns 0
            val repo =
                ServerLogRepositoryImpl(
                    ServerLogSegmentedStore(File(tempDir, "logs")),
                    StandardTestDispatcher(testScheduler),
                    { throw UnknownFormatConversionException("q") },
                    { text ->
                        if (text.args.isNotEmpty()) throw Resources.NotFoundException()
                        EnglishStrings.format(text)
                    },
                )
            val exited = uiText(R.string.log_shell_state_exited)
            repo.log(ServerLogEntry.Type.SHELL, R.string.log_shell_ended, "7", exited, "0")
            advanceUntilIdle()

            assertEquals("7, exited, 0", repo.readEntry(repo.readIndex().single()).message)
        }

    @Test
    fun `no message is stored as an empty one`() =
        runTest {
            val repo = repo(StandardTestDispatcher(testScheduler))
            repo.log(ServerLogEntry.Type.TOOL_CALL, null, toolName = "tap", durationMs = 5)
            advanceUntilIdle()

            assertEquals("", repo.readEntry(repo.readIndex().single()).message)
        }

    @Test
    fun `log sanitizes uuid tokens in message and toolName`() =
        runTest {
            val repo = repo(StandardTestDispatcher(testScheduler))
            val uuid = "12345678-1234-1234-1234-123456789012"
            repo.log(ServerLogEntry.Type.SERVER, textAsReceived("token is $uuid"), toolName = uuid)
            advanceUntilIdle()

            val entry = repo.readEntry(repo.readIndex().first())
            assertTrue(entry.message.contains("[REDACTED]"))
            assertEquals("[REDACTED]", entry.toolName)
        }

    @Test
    fun `recent returns newest first capped at count`() =
        runTest {
            val repo = repo(StandardTestDispatcher(testScheduler))
            repeat(8) { i -> repo.log(ServerLogEntry.Type.SERVER, textAsReceived("m$i")) }
            advanceUntilIdle()

            val recent = repo.recent(5)
            assertEquals(listOf("m7", "m6", "m5", "m4", "m3"), recent.map { it.message })
        }

    @Test
    fun `clear empties log and bumps revision`() =
        runTest {
            val repo = repo(StandardTestDispatcher(testScheduler))
            repo.log(ServerLogEntry.Type.SERVER, textAsReceived("a"))
            advanceUntilIdle()
            val revisionBefore = repo.revision.value

            repo.clear()
            advanceUntilIdle()

            assertTrue(repo.readIndex().isEmpty())
            assertTrue(repo.revision.value > revisionBefore)
        }

    @Test
    fun `writes are ordered`() =
        runTest {
            val repo = repo(StandardTestDispatcher(testScheduler))
            repeat(50) { i -> repo.log(ServerLogEntry.Type.SERVER, textAsReceived("m$i")) }
            advanceUntilIdle()

            val messages = repo.readIndex().map { repo.readEntry(it).message }
            assertEquals((0 until 50).map { "m$it" }, messages)
        }

    @Test
    fun `readIndex is served from the in-memory cache`() =
        runTest {
            val repo = repo(StandardTestDispatcher(testScheduler))
            repo.log(ServerLogEntry.Type.SERVER, textAsReceived("a"))
            repo.log(ServerLogEntry.Type.SERVER, textAsReceived("b"))
            advanceUntilIdle()
            assertEquals(2, repo.readIndex().size)

            File(tempDir, "logs").listFiles { f -> f.name.endsWith(".idx") }?.forEach { it.delete() }

            assertEquals(2, repo.readIndex().size)
        }

    @Test
    fun `index cache stays consistent across rotation`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val store = ServerLogSegmentedStore(File(tempDir, "logs"), 3, 2)
            val repo = ServerLogRepositoryImpl(store, dispatcher, EnglishStrings::format, EnglishStrings::format)
            repeat(7) { i -> repo.log(ServerLogEntry.Type.SERVER, textAsReceived("m$i")) }
            advanceUntilIdle()

            val index = repo.readIndex()
            assertEquals(4, index.size)
            assertEquals(
                listOf("m3", "m4", "m5", "m6"),
                index.map { repo.readEntry(it).message },
            )
        }

    @Test
    fun `writer survives an IOException and keeps draining`() =
        runTest {
            val store = mockk<ServerLogSegmentedStore>()
            val validResult =
                AppendResult(
                    entry = ServerLogIndexEntry(1, 0, 0L, ServerLogEntry.Type.SERVER, null, 0, 0, 0),
                    removedSegmentSeqs = emptyList(),
                )
            val diskFull = IOException("disk full")
            coEvery { store.append(any(), any(), any(), any(), any()) } throws diskFull andThen validResult

            val repo =
                ServerLogRepositoryImpl(
                    store,
                    StandardTestDispatcher(testScheduler),
                    EnglishStrings::format,
                    EnglishStrings::format,
                )
            repo.log(ServerLogEntry.Type.SERVER, textAsReceived("fails"))
            repo.log(ServerLogEntry.Type.SERVER, textAsReceived("ok1"))
            repo.log(ServerLogEntry.Type.SERVER, textAsReceived("ok2"))
            advanceUntilIdle()

            assertEquals(2L, repo.revision.value)
        }
}
