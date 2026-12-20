package com.danielealbano.androidremotecontrolmcp.data.model

import com.danielealbano.androidremotecontrolmcp.services.notifications.NotificationData
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

object ChannelEventFactory {
    /** The call events that carry the call's log row. */
    const val CALL_ENDED = "ended"
    const val CALL_MISSED = "missed"

    private fun nowIso8601(): String =
        java.time.Instant
            .now()
            .toString()

    fun notification(
        notification: NotificationData,
        eventType: String,
    ): ChannelEvent =
        ChannelEvent(
            type = "notification",
            timestamp = nowIso8601(),
            data =
                buildJsonObject {
                    put("eventType", eventType)
                    put("notificationId", notification.notificationId)
                    put("packageName", notification.packageName)
                    put("appName", notification.appName)
                    put("title", notification.title?.let { JsonPrimitive(it) } ?: JsonNull)
                    put("text", notification.text?.let { JsonPrimitive(it) } ?: JsonNull)
                    put("bigText", notification.bigText?.let { JsonPrimitive(it) } ?: JsonNull)
                    put("subText", notification.subText?.let { JsonPrimitive(it) } ?: JsonNull)
                    put("timestamp", notification.timestamp)
                    put("isOngoing", notification.isOngoing)
                    put("isClearable", notification.isClearable)
                    put("category", notification.category?.let { JsonPrimitive(it) } ?: JsonNull)
                    put("groupKey", notification.groupKey?.let { JsonPrimitive(it) } ?: JsonNull)
                    put(
                        "actions",
                        buildJsonArray {
                            for (action in notification.actions) {
                                add(
                                    buildJsonObject {
                                        put("actionId", action.actionId)
                                        put("index", action.index)
                                        put("title", action.title)
                                        put("acceptsText", action.acceptsText)
                                    },
                                )
                            }
                        },
                    )
                },
        )

    fun sms(
        number: String?,
        body: String,
        subscriptionId: Int?,
        simSlot: Int?,
    ): ChannelEvent =
        ChannelEvent(
            type = "sms",
            timestamp = nowIso8601(),
            data =
                buildJsonObject {
                    put("eventType", "received")
                    put("number", number)
                    put("body", body)
                    put("subscriptionId", subscriptionId)
                    put("simSlot", simSlot)
                },
        )

    fun wifi(
        ssid: String,
        eventType: String,
        bssid: String?,
    ): ChannelEvent =
        ChannelEvent(
            type = "wifi",
            timestamp = nowIso8601(),
            data =
                buildJsonObject {
                    put("ssid", ssid)
                    put("eventType", eventType)
                    put("bssid", bssid?.let { JsonPrimitive(it) } ?: JsonNull)
                },
        )

    /**
     * A call event: [eventType] `ringing`, `started`, `ended` or `missed`; [direction] `incoming`, `outgoing` or null
     * (a call already in progress when the listener started). `ended` and `missed` also carry the type and duration
     * of the call's log row ([row]), null when none was found.
     */
    fun call(
        eventType: String,
        direction: String?,
        party: CallParty,
        account: SimAccount?,
        row: CallLogEntry?,
    ): ChannelEvent =
        ChannelEvent(
            type = "call",
            timestamp = nowIso8601(),
            data =
                buildJsonObject {
                    put("eventType", eventType)
                    put("direction", direction)
                    put("number", party.number)
                    put("accountId", account?.accountId)
                    put("simSlot", account?.simSlot)
                    put(
                        "contact",
                        party.contact?.let { contact ->
                            buildJsonObject {
                                put("contactId", contact.contactId)
                                put("displayName", contact.displayName)
                            }
                        } ?: JsonNull,
                    )
                    if (eventType == CALL_ENDED || eventType == CALL_MISSED) {
                        put("callType", row?.type?.key)
                        put("durationSeconds", row?.durationSeconds)
                    }
                },
        )
}
