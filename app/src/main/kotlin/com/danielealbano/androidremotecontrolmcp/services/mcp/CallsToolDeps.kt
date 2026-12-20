package com.danielealbano.androidremotecontrolmcp.services.mcp

import com.danielealbano.androidremotecontrolmcp.mcp.IdempotencyStore
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyModeManager
import com.danielealbano.androidremotecontrolmcp.services.calls.CallPartyResolver
import com.danielealbano.androidremotecontrolmcp.services.calls.CallsManager
import javax.inject.Inject

/** What the calls tools act through: the calls, the keyed-call store, the Privacy Mode config and the call parties. */
class CallsToolDeps
    @Inject
    constructor(
        val callsManager: CallsManager,
        val idempotencyStore: IdempotencyStore,
        val privacyModeManager: PrivacyModeManager,
        val callPartyResolver: CallPartyResolver,
    )
