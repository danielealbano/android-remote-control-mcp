package com.danielealbano.androidremotecontrolmcp.services.calls

import android.provider.ContactsContract.DisplayNameSources
import com.danielealbano.androidremotecontrolmcp.data.model.ContactMatch
import com.danielealbano.androidremotecontrolmcp.data.model.PrivacyModeConfig
import com.danielealbano.androidremotecontrolmcp.integration.McpIntegrationTestHelper
import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyModeStatus
import com.danielealbano.androidremotecontrolmcp.services.contacts.ContactsError
import com.danielealbano.androidremotecontrolmcp.services.contacts.ContactsManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.spyk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

private const val ANN = "+15555550100"
private const val ACME = "+15555550101"
private const val NOBODY = "+15555550102"

@DisplayName("CallPartyResolver")
class CallPartyResolverTest {
    private val deps = McpIntegrationTestHelper.createMockDependencies()
    private val contacts = mockk<ContactsManager>()
    private val gate = spyk(deps.privacyToolGate)
    private val resolver = CallPartyResolver(contacts, deps.privacyModeManager, gate)

    @BeforeEach
    fun setUp() {
        McpIntegrationTestHelper.mockAndroidLog()
        coEvery { contacts.findByNumber(ANN) } returns
            Result.success(ContactMatch(7, "Ann Lee", DisplayNameSources.STRUCTURED_NAME))
        coEvery { contacts.findByNumber(ACME) } returns
            Result.success(ContactMatch(8, "Acme", DisplayNameSources.ORGANIZATION))
        coEvery { contacts.findByNumber(NOBODY) } returns Result.success(null)
    }

    @AfterEach
    fun tearDown() {
        McpIntegrationTestHelper.unmockAndroidLog()
    }

    @Test
    fun `contacts and privacy`() =
        runTest {
            // Privacy Mode off: everything as read, one lookup per distinct number, the gate never called
            val clear = resolver.resolve(listOf(ANN, ANN, null, ACME, NOBODY), omitModelNames = false)
            assertEquals(listOf(ANN, ANN, null, ACME, NOBODY), clear.map { it.number })
            assertEquals(listOf("Ann Lee", "Ann Lee", null, "Acme", null), clear.map { it.contact?.displayName })
            assertEquals(listOf(7L, 7L, null, 8L, null), clear.map { it.contact?.contactId })
            coVerify(exactly = 1) { contacts.findByNumber(ANN) }
            coVerify(exactly = 0) { gate.fields(any()) }
            coVerify(exactly = 0) { gate.texts(any()) }

            // Privacy Mode on, model unavailable: numbers and names by field, the organization name needs the model
            McpIntegrationTestHelper.setPrivacy(
                deps,
                PrivacyModeConfig(enabled = true),
                PrivacyModeStatus.Unavailable("x"),
            )
            val ann = resolver.resolve(listOf(ANN), omitModelNames = false).single()
            assertTrue(ann.number.orEmpty().startsWith("PHONE#"), ann.number)
            assertTrue(
                ann.contact
                    ?.displayName
                    .orEmpty()
                    .startsWith("NAME#"),
                ann.contact?.displayName,
            )
            val acme = resolver.resolve(listOf(ACME, ANN), omitModelNames = true)
            assertEquals(8L, acme[0].contact?.contactId)
            assertNull(acme[0].contact?.displayName)
            assertTrue(
                acme[1]
                    .contact
                    ?.displayName
                    .orEmpty()
                    .startsWith("NAME#"),
            )
            coVerify(exactly = 2) { contacts.findByNumber(ACME) }
            assertInstanceOf(
                McpToolException.PrivacyModeUnavailable::class.java,
                runCatching { resolver.resolve(listOf(ACME), omitModelNames = false) }.exceptionOrNull(),
            )
        }

    @Test
    fun `missing contacts permission and other failures`() =
        runTest {
            coEvery { contacts.findByNumber(ACME) } returns
                Result.failure(ContactsError.Failed(ContactsError.Failed.Reason.REFUSED, null))
            val partial = resolver.resolve(listOf(ANN, ACME), omitModelNames = false)
            assertEquals(7L, partial[0].contact?.contactId)
            assertNull(partial[1].contact)

            coEvery { contacts.findByNumber(any()) } returns Result.failure(ContactsError.PermissionDenied(null))
            val none = resolver.resolve(listOf(ANN, ACME), omitModelNames = false)
            assertEquals(listOf(ANN, ACME), none.map { it.number })
            assertEquals(listOf(null, null), none.map { it.contact })
        }
}
