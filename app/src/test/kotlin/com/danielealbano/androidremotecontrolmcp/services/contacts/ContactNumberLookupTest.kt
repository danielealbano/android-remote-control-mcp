package com.danielealbano.androidremotecontrolmcp.services.contacts

import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.DisplayNameSources
import com.danielealbano.androidremotecontrolmcp.data.model.ContactMatch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("ContactNumberLookup")
class ContactNumberLookupTest {
    private val platform = FakeContactsPlatform()
    private val lookup = ContactNumberLookup(platform)

    private fun contact(
        id: Long,
        inDefaultDirectory: Long,
    ) = row(
        Contacts._ID to id,
        Contacts.DISPLAY_NAME to "Contact $id",
        Contacts.DISPLAY_NAME_SOURCE to DisplayNameSources.STRUCTURED_NAME.toLong(),
        Contacts.IN_DEFAULT_DIRECTORY to inDefaultDirectory,
    )

    @Test
    fun `default directory, lowest id, no match`() =
        runTest {
            platform.on(ContactsQuery.PhoneLookup("+15555550100")) {
                listOf(contact(9, 1), contact(3, 0), contact(7, 1))
            }

            assertEquals(
                ContactMatch(7, "Contact 7", DisplayNameSources.STRUCTURED_NAME),
                lookup.find("+15555550100"),
            )
            assertNull(lookup.find("+15555550199"))
        }
}
