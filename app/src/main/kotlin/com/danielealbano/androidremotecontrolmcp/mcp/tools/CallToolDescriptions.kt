package com.danielealbano.androidremotecontrolmcp.mcp.tools

internal object CallToolNames {
    const val LIST_ACCOUNTS = "list_phone_accounts"
    const val SIM_NUMBERS = "get_sim_phone_numbers"
    const val CALL_STATE = "get_call_state"
    const val PLACE = "place_call"
    const val ANSWER = "answer_call"
    const val REJECT = "reject_call"
    const val END = "end_call"
    const val SEARCH_LOG = "search_call_log"
}

/** The call actions' `confirm`. */
internal const val CALL_CONFIRM_SENTENCE =
    "confirm: set it to true ONLY when the user explicitly asked for this call action."

/** `get_sim_phone_numbers`' `confirm`. */
internal const val SIM_NUMBERS_CONFIRM_SENTENCE =
    "confirm: set it to true ONLY when the user explicitly asked for the phone's own number."

/** The descriptions of the calls tools; `prefix` is the tool name prefix. */
internal object CallToolDescriptions {
    fun listAccounts(): String =
        "Lists the SIMs that can place calls: account_id (how the calls tools name a SIM), sim_slot (0-based), " +
            "display_name, carrier_name and default_for_calls."

    fun simNumbers(): String =
        "Returns each SIM's own phone number: account_id, sim_slot and phone_number (null when Android does not " +
            "expose it). The number is returned in clear, also with Privacy Mode on. $SIM_NUMBERS_CONFIRM_SENTENCE"

    fun callState(): String =
        "Returns the state of the SIM calls: state (ringing, in_call or idle), account_id and sim_slot of the SIM in " +
            "that state (null when idle), number (the caller while ringing; null when Android does not report it, " +
            "as during a call) and contact (contact_id and display_name of the matching contact, null when none or " +
            "without the Contacts permission)."

    fun place(prefix: String): String =
        "Calls 'number' as given (any number or code). 'account_id' picks the SIM " +
            "(${prefix}${CallToolNames.LIST_ACCOUNTS}); without it Android uses the default SIM or asks the user. " +
            "'speaker': true starts the call on speakerphone. Returns status: dialing when the call started within " +
            "3 seconds, or requested with a hint when Android took the request but no call started (it may be " +
            "waiting for the user, or a call was already in progress): check with " +
            "${prefix}${CallToolNames.CALL_STATE}. $CONTACT_CLEAR_TEXT_SENTENCE $CALL_CONFIRM_SENTENCE " +
            CONTACT_KEY_SENTENCE

    fun answer(prefix: String): String =
        "Answers the ringing call. Returns status: answered when the call is active within 3 seconds, or requested " +
            "with a hint when Android took the request but the call is not active yet: check with " +
            "${prefix}${CallToolNames.CALL_STATE}. Refused when no call rings. $CALL_CONFIRM_SENTENCE"

    fun reject(): String =
        "Rejects the ringing call. Refused when no call rings, and while another call is in progress (Android would " +
            "end that call instead). Returns status: rejected. $CALL_CONFIRM_SENTENCE"

    fun end(prefix: String): String =
        "Ends the call in progress. Refused while a call rings (use ${prefix}${CallToolNames.ANSWER} or " +
            "${prefix}${CallToolNames.REJECT}) and when there is no call. Emergency calls and calls of other apps " +
            "(for example VoIP apps) cannot be ended. Returns status: ended. $CALL_CONFIRM_SENTENCE"

    fun searchLog(): String =
        "Searches the call log, newest first: 'number' (any format of it matches), 'types' (any of incoming, " +
            "outgoing, missed, rejected, blocked, answered_elsewhere), 'from' (inclusive) and 'to' (exclusive) as " +
            "ISO-8601 date-times with offset, 'limit' 1 up to the page size limit set in the app (default 50) and " +
            "'offset' from 0. Returns calls " +
            "(call_id, number (null when hidden), type, date, duration_seconds, account_id, sim_slot, contact), " +
            "offset and has_more. Voicemail entries are not available. $CONTACT_CLEAR_TEXT_SENTENCE"
}
