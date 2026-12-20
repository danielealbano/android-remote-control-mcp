package com.danielealbano.androidremotecontrolmcp.services.contacts

import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.DisplayNameSources
import com.danielealbano.androidremotecontrolmcp.data.model.ContactMatch

private val NUMBER_COLUMNS =
    listOf(Contacts._ID, Contacts.DISPLAY_NAME, Contacts.DISPLAY_NAME_SOURCE, Contacts.IN_DEFAULT_DIRECTORY)

/**
 * The contact a phone number belongs to, through `PhoneLookup` (which matches the number loosely and ignores
 * selections): among the contacts the stock Contacts app shows (`in_default_directory = 1`), the lowest id.
 */
internal class ContactNumberLookup(
    private val platform: ContactsPlatform,
) {
    suspend fun find(number: String): ContactMatch? =
        platform
            .rows(ContactsQuery.PhoneLookup(number), NUMBER_COLUMNS)
            .filter { it.flag(Contacts.IN_DEFAULT_DIRECTORY) }
            .mapNotNull { row ->
                row.long(Contacts._ID)?.let { id ->
                    ContactMatch(
                        contactId = id,
                        displayName = row.string(Contacts.DISPLAY_NAME),
                        displayNameSource = row.int(Contacts.DISPLAY_NAME_SOURCE) ?: DisplayNameSources.UNDEFINED,
                    )
                }
            }.minByOrNull { it.contactId }
}
