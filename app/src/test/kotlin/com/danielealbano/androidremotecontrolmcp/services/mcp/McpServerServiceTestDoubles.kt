package com.danielealbano.androidremotecontrolmcp.services.mcp

import io.mockk.mockk

/** An [McpServerService] whose every dependency a start, a stop or a teardown touches is a relaxed mock. */
internal fun relaxedMcpServerService(): McpServerService =
    McpServerService().apply {
        settingsRepository = mockk(relaxed = true)
        certificateManager = mockk(relaxed = true)
        tunnelManager = mockk(relaxed = true)
        toolRegistration = mockk(relaxed = true)
        inFlightToolCalls = mockk(relaxed = true)
        listenerRules = mockk(relaxed = true)
        screenStateSnapshotCache = mockk(relaxed = true)
        ephemeralFileLinkService = mockk(relaxed = true)
        jwtTokenService = mockk(relaxed = true)
        oauthClientRepository = mockk(relaxed = true)
        authorizationCodeStore = mockk(relaxed = true)
        approvalCoordinator = mockk(relaxed = true)
        geoIpResolver = mockk(relaxed = true)
        oauthHttpFetcher = mockk(relaxed = true)
        serverLogRepository = mockk(relaxed = true)
        privacyModeManager = mockk(relaxed = true)
        pseudonymStore = mockk(relaxed = true)
        nerCache = mockk(relaxed = true)
        shellLifecycle = mockk(relaxed = true)
        idempotencyStore = mockk(relaxed = true)
        inactivityTimer = mockk(relaxed = true)
    }
