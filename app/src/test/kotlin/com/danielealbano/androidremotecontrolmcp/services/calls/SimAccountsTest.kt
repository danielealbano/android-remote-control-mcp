package com.danielealbano.androidremotecontrolmcp.services.calls

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

@DisplayName("SimAccounts")
class SimAccountsTest {
    private val platform = FakeCallsPlatform()
    private val accounts = SimAccounts(platform)

    @Test
    fun accounts() =
        runTest {
            platform.sims =
                simData(
                    listOf(
                        SubscriptionData(3, 1, "Work", "Carrier B"),
                        SubscriptionData(2, 0, "Home", "Carrier A"),
                        SubscriptionData(5, 2, "Data only", "Carrier C"),
                    ),
                    withHandles = listOf(2, 3),
                    defaultVoice = 3,
                )

            val list = accounts.list()

            // Only subscriptions with a call-capable handle, by slot, with the default flag
            assertEquals(listOf(2, 3), list.map { it.accountId })
            assertEquals(listOf(0, 1), list.map { it.simSlot })
            assertEquals(listOf(false, true), list.map { it.defaultForCalls })
            assertEquals("Home" to "Carrier A", list[0].displayName to list[0].carrierName)
            assertEquals(3, accounts.find(list, 3L).accountId)
            assertThrows<CallsError.AccountNotFound> { accounts.find(list, 5L) }
            assertThrows<CallsError.AccountNotFound> { accounts.find(list, 3L + (1L shl 32)) }

            assertEquals(3, accounts.forHandle(list, "3", HANDLE_COMPONENT)?.accountId)
            assertNull(accounts.forHandle(list, "3", "other/Component"))
            assertNull(accounts.forHandle(list, "9", HANDLE_COMPONENT))
        }
}
