package com.danielealbano.androidremotecontrolmcp.services.mcp

import com.danielealbano.androidremotecontrolmcp.mcp.IdempotencyStore
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyModeManager
import com.danielealbano.androidremotecontrolmcp.services.contacts.ContactsManager
import javax.inject.Inject

/** What the contacts tools act through: the contacts, the keyed-write store and the Privacy Mode config. */
class ContactsToolDeps
    @Inject
    constructor(
        val contactsManager: ContactsManager,
        val idempotencyStore: IdempotencyStore,
        val privacyModeManager: PrivacyModeManager,
    )
