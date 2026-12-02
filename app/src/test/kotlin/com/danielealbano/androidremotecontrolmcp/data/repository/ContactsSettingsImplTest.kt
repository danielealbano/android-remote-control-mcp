package com.danielealbano.androidremotecontrolmcp.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.Base64

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("ContactsSettingsImpl")
class ContactsSettingsImplTest {
    @TempDir
    lateinit var tempDir: File

    private val testScope = TestScope(UnconfinedTestDispatcher())

    private fun settings(fileName: String) =
        ContactsSettingsImpl(
            PreferenceDataStoreFactory.create(
                scope = testScope.backgroundScope,
                produceFile = { File(tempDir, "$fileName.preferences_pb") },
            ),
        )

    @Test
    fun `secret is created once`() =
        testScope.runTest {
            val settings = settings("contacts")

            val first = settings.getOrCreateContactsAccountIdSecret()
            val second = settings.getOrCreateContactsAccountIdSecret()

            assertEquals(first, second)
            assertEquals(32, Base64.getUrlDecoder().decode(first).size)
            assertNotEquals(first, settings("other").getOrCreateContactsAccountIdSecret())
        }
}
