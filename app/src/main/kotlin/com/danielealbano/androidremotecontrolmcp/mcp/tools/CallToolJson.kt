package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.CallActionStatus
import com.danielealbano.androidremotecontrolmcp.data.model.CallContact
import com.danielealbano.androidremotecontrolmcp.data.model.CallLogPage
import com.danielealbano.androidremotecontrolmcp.data.model.CallStateSnapshot
import com.danielealbano.androidremotecontrolmcp.data.model.SimAccount
import com.danielealbano.androidremotecontrolmcp.data.model.SimNumber
import com.danielealbano.androidremotecontrolmcp.services.calls.CallPartyResolver
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.time.Instant

/**
 * The JSON of the calls tools. Numbers and contact names go through the [CallPartyResolver] in one batch per result
 * (Privacy Mode on only); the SIM fields and the phone's own number are returned as read.
 */
internal object CallToolJson {
    fun accounts(accounts: List<SimAccount>): JsonObject =
        buildJsonObject {
            putJsonArray("accounts") {
                accounts.forEach { account ->
                    addJsonObject {
                        put("account_id", account.accountId)
                        put("sim_slot", account.simSlot)
                        put("display_name", account.displayName)
                        put("carrier_name", account.carrierName)
                        put("default_for_calls", account.defaultForCalls)
                    }
                }
            }
        }

    fun simNumbers(numbers: List<SimNumber>): JsonObject =
        buildJsonObject {
            putJsonArray("sims") {
                numbers.forEach { sim ->
                    addJsonObject {
                        put("account_id", sim.accountId)
                        put("sim_slot", sim.simSlot)
                        put("phone_number", sim.phoneNumber)
                    }
                }
            }
        }

    suspend fun callState(
        snapshot: CallStateSnapshot,
        resolver: CallPartyResolver,
    ): JsonObject {
        val party = resolver.resolve(listOf(snapshot.number), omitModelNames = false).single()
        return buildJsonObject {
            put("state", snapshot.state.key)
            put("account_id", snapshot.account?.accountId)
            put("sim_slot", snapshot.account?.simSlot)
            put("number", party.number)
            put("contact", contactOf(party.contact))
        }
    }

    suspend fun callLog(
        page: CallLogPage,
        resolver: CallPartyResolver,
    ): JsonObject {
        val parties = resolver.resolve(page.calls.map { it.number }, omitModelNames = false)
        return buildJsonObject {
            putJsonArray("calls") {
                page.calls.forEachIndexed { index, call ->
                    addJsonObject {
                        put("call_id", call.callId)
                        put("number", parties[index].number)
                        put("type", call.type.key)
                        put("date", Instant.ofEpochMilli(call.dateMillis).toString())
                        put("duration_seconds", call.durationSeconds)
                        put("account_id", call.account?.accountId)
                        put("sim_slot", call.account?.simSlot)
                        put("contact", contactOf(parties[index].contact))
                    }
                }
            }
            put("offset", page.offset)
            put("has_more", page.hasMore)
        }
    }

    /** A call action's `status`, with the hint of a `requested` variant; tool names carry [prefix]. */
    fun status(
        status: CallActionStatus,
        prefix: String,
    ): JsonObject =
        buildJsonObject {
            put("status", status.key)
            hintOf(status, "$prefix${CallToolNames.CALL_STATE}")?.let { put("hint", it) }
        }

    private fun hintOf(
        status: CallActionStatus,
        callState: String,
    ): String? =
        when (status) {
            CallActionStatus.REQUESTED_BUSY -> {
                "A call was already in progress: Android may have held, refused or queued the new call. Check " +
                    "with $callState."
            }

            CallActionStatus.REQUESTED_NO_START -> {
                "Android accepted the request but no call started: the phone may be waiting for the user (for " +
                    "example the SIM choice or an emergency number) or the call failed. Check with $callState."
            }

            CallActionStatus.REQUESTED_NOT_ACTIVE -> {
                "Android accepted the request but the call is not active yet. Check with $callState."
            }

            else -> {
                null
            }
        }

    private fun contactOf(contact: CallContact?): JsonElement =
        contact?.let {
            buildJsonObject {
                put("contact_id", it.contactId)
                put("display_name", it.displayName)
            }
        } ?: JsonNull
}
