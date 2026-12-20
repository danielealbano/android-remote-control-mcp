package com.danielealbano.androidremotecontrolmcp.services.shell

import android.os.IBinder
import com.danielealbano.androidremotecontrolmcp.data.repository.ShellSettings
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.io.IOException

@DisplayName("ShizukuHelperFailures")
class ShizukuHelperFailuresTest {
    private val settings = mockk<ShellSettings>()
    private val firstServer = mockk<IBinder>()
    private val secondServer = mockk<IBinder>()
    private var stored: Long? = null
    private var server: IBinder? = firstServer
    private var version: Long? = VERSION

    private fun failures() = ShizukuHelperFailures(settings, { server }, { version })

    @BeforeEach
    fun setUp() {
        coEvery { settings.getShizukuHelperFailedVersion() } answers { stored }
        coEvery { settings.setShizukuHelperFailedVersion(any()) } answers { stored = firstArg() }
    }

    @Test
    fun `a failure with a readable Shizuku version is stored and known after an app restart`() =
        runBlocking {
            val failures = failures()

            assertEquals(HelperFailureMemory.SHIZUKU_VERSION, failures.remember(failures.current()))

            assertEquals(VERSION, stored)
            server = secondServer
            assertTrue(failures().knownToFail(failures.current()), "a new run and a new Shizuku server")
        }

    @Test
    fun `a changed Shizuku version forgets the stored failure`() =
        runBlocking {
            stored = VERSION
            version = VERSION + 1
            val failures = failures()

            assertFalse(failures.knownToFail(failures.current()))
            assertNull(stored)
        }

    @Test
    fun `a Shizuku version change while the app runs forgets the failure seen on the same server`() =
        runBlocking {
            val failures = failures()
            failures.remember(failures.current())
            version = VERSION + 1

            assertFalse(failures.knownToFail(failures.current()))
            assertNull(stored)
        }

    @Test
    fun `an unreadable Shizuku version is neither read nor stored and lasts until Shizuku restarts`() =
        runBlocking {
            version = null
            val failures = failures()

            assertEquals(HelperFailureMemory.THIS_RUN, failures.remember(failures.current()))
            assertTrue(failures.knownToFail(failures.current()))

            server = secondServer

            assertFalse(failures.knownToFail(failures.current()))
            assertFalse(failures().knownToFail(failures.current()), "a new run")
            coVerify(exactly = 0) { settings.getShizukuHelperFailedVersion() }
            coVerify(exactly = 0) { settings.setShizukuHelperFailedVersion(any()) }
        }

    @Test
    fun `a Shizuku server or version change during the wait is not remembered`() =
        runBlocking {
            val failures = failures()
            val before = failures.current()
            server = secondServer

            assertEquals(HelperFailureMemory.NONE, failures.remember(before))

            server = firstServer
            version = VERSION + 1
            assertEquals(HelperFailureMemory.NONE, failures.remember(before))
            assertNull(stored)
            assertFalse(failures.knownToFail(failures.current()))
        }

    @Test
    fun `no Shizuku server is never remembered`() =
        runBlocking {
            server = null
            val failures = failures()

            assertEquals(HelperFailureMemory.NONE, failures.remember(failures.current()))
            assertNull(stored)
        }

    @Test
    fun `a settings error falls back to the failure seen in this run`() =
        runBlocking {
            coEvery { settings.getShizukuHelperFailedVersion() } throws IOException("disk")
            coEvery { settings.setShizukuHelperFailedVersion(any()) } throws IOException("disk")
            val failures = failures()

            failures.remember(failures.current())

            assertTrue(failures.knownToFail(failures.current()))
        }

    private companion object {
        const val VERSION = 1086L
    }
}
