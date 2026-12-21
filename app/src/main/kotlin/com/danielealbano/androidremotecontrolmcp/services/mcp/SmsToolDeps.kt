package com.danielealbano.androidremotecontrolmcp.services.mcp

import com.danielealbano.androidremotecontrolmcp.mcp.IdempotencyStore
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyModeManager
import com.danielealbano.androidremotecontrolmcp.services.calls.CallPartyResolver
import com.danielealbano.androidremotecontrolmcp.services.sms.SmsProvider
import javax.inject.Inject

class SmsToolDeps
    @Inject
    constructor(
        val provider: SmsProvider,
        val idempotencyStore: IdempotencyStore,
        val privacyModeManager: PrivacyModeManager,
        val callPartyResolver: CallPartyResolver,
    )
