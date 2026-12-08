package com.danielealbano.androidremotecontrolmcp.services.mcp

import com.danielealbano.androidremotecontrolmcp.mcp.IdempotencyStore
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyModeManager
import com.danielealbano.androidremotecontrolmcp.services.calendar.CalendarManager
import javax.inject.Inject

/** What the calendar tools act through: the calendars, the keyed-write store and the Privacy Mode config. */
class CalendarToolDeps
    @Inject
    constructor(
        val calendarManager: CalendarManager,
        val idempotencyStore: IdempotencyStore,
        val privacyModeManager: PrivacyModeManager,
    )
