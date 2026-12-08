package com.danielealbano.androidremotecontrolmcp.mcp.tools

import com.danielealbano.androidremotecontrolmcp.data.model.CalendarAttendee
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarEventDetail
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarInfo
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarOccurrence
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarReminder
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarSearchPage
import com.danielealbano.androidremotecontrolmcp.data.model.EventTime
import com.danielealbano.androidremotecontrolmcp.privacy.PiiCategory
import com.danielealbano.androidremotecontrolmcp.privacy.PrivacyToolGate
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// R7: the free texts, by the field name the detection gets, and the attendee names
private val TITLE = ContactValuePrivacy(textField = "event_title")
private val DESCRIPTION = ContactValuePrivacy(textField = "description")
private val LOCATION = ContactValuePrivacy(textField = "location")
private val ATTENDEE_NAME = ContactValuePrivacy(category = PiiCategory.NAMES)

private const val RGB_MASK = 0xFFFFFF

/**
 * The JSON of the calendar read tools, with Privacy Mode applied per plan 73 R7: the values of one result in ONE
 * [ContactPrivacyBatch]. Titles, descriptions and locations are free text; attendee names are names; e-mail addresses,
 * the organizer, account names and calendar names are e-mail addresses or phone numbers when the detector finds all of
 * them, else free text. Times, ids, codes and flags are returned as read. With Privacy Mode off (`privacyEnabled`
 * false) every value is returned as read. Timed occurrences are in [ZoneId] `zone`, the phone's.
 */
internal object CalendarToolJson {
    suspend fun calendars(
        calendars: List<CalendarInfo>,
        gate: PrivacyToolGate,
        privacyEnabled: Boolean,
    ): JsonObject {
        val batch = ContactPrivacyBatch(privacyEnabled)
        val names = calendars.map { batch.accountName(it.displayName) to batch.accountName(it.accountName) }
        batch.resolve(gate)
        return buildJsonObject {
            putJsonArray("calendars") {
                calendars.forEachIndexed { index, calendar ->
                    addJsonObject {
                        put("calendar_id", calendar.calendarId)
                        put("display_name", names[index].first())
                        put("account_name", names[index].second())
                        put("account_type", calendar.accountType)
                        put("local", calendar.local)
                        put("writable", calendar.writable)
                        put("visible", calendar.visible)
                        put("primary", calendar.primary)
                        put("color", colorText(calendar.color))
                    }
                }
            }
        }
    }

    suspend fun searchPage(
        page: CalendarSearchPage,
        zone: ZoneId,
        gate: PrivacyToolGate,
        privacyEnabled: Boolean,
    ): JsonObject {
        val batch = ContactPrivacyBatch(privacyEnabled)
        val events = page.occurrences.map { occurrenceJson(it, zone, batch) }
        batch.resolve(gate)
        return buildJsonObject {
            putJsonArray("events") { events.forEach { add(it()) } }
            put("total", page.total)
            put("offset", page.offset)
            put("has_more", page.hasMore)
        }
    }

    suspend fun event(
        detail: CalendarEventDetail,
        zone: ZoneId,
        gate: PrivacyToolGate,
        privacyEnabled: Boolean,
    ): JsonObject {
        val batch = ContactPrivacyBatch(privacyEnabled)
        val title = batch.register(detail.title, TITLE)
        val description = batch.register(detail.description, DESCRIPTION)
        val location = batch.register(detail.location, LOCATION)
        val organizer = batch.accountName(detail.organizer)
        val attendees = detail.attendees.map { attendeeJson(it, batch) }
        batch.resolve(gate)
        return buildJsonObject {
            put("event_id", detail.eventId)
            put("calendar_id", detail.calendarId)
            put("title", title())
            put("description", description())
            put("location", location())
            putTime(detail.time, zone)
            put("time_zone", detail.timeZone)
            put("recurrence", detail.recurrence)
            detail.occurrenceId?.let {
                put("original_event_id", detail.originalEventId)
                put("occurrence_id", it)
            }
            put("status", CalendarToolCodes.nameOf(detail.status, CalendarToolCodes.EVENT_STATUS_NAMES, "status"))
            put(
                "availability",
                CalendarToolCodes.nameOf(detail.availability, CalendarToolCodes.AVAILABILITY_NAMES, "availability"),
            )
            put("access", CalendarToolCodes.nameOf(detail.access, CalendarToolCodes.ACCESS_NAMES, "access"))
            put("organizer", organizer())
            put("self_status", CalendarToolCodes.nameOf(detail.selfStatus, CalendarToolCodes.STATUS_NAMES, "status"))
            putJsonArray("attendees") { attendees.forEach { add(it()) } }
            putJsonArray("reminders") { detail.reminders.forEach { add(reminderJson(it)) } }
        }
    }

    private fun occurrenceJson(
        occurrence: CalendarOccurrence,
        zone: ZoneId,
        batch: ContactPrivacyBatch,
    ): () -> JsonObject {
        val title = batch.register(occurrence.title, TITLE)
        val location = batch.register(occurrence.location, LOCATION)
        return {
            buildJsonObject {
                put("event_id", occurrence.eventId)
                put("occurrence_id", occurrence.occurrenceId)
                put("calendar_id", occurrence.calendarId)
                put("title", title())
                put("location", location())
                putTime(occurrence.time, zone)
                put("repeating", occurrence.repeating)
                put(
                    "status",
                    CalendarToolCodes.nameOf(occurrence.status, CalendarToolCodes.EVENT_STATUS_NAMES, "status"),
                )
            }
        }
    }

    private fun attendeeJson(
        attendee: CalendarAttendee,
        batch: ContactPrivacyBatch,
    ): () -> JsonObject {
        val name = batch.register(attendee.name, ATTENDEE_NAME)
        val email = batch.accountName(attendee.email)
        return {
            buildJsonObject {
                put("attendee_id", attendee.attendeeId)
                put("name", name())
                put("email", email())
                val relationships = CalendarToolCodes.RELATIONSHIP_NAMES
                put("relationship", CalendarToolCodes.nameOf(attendee.relationship, relationships, "relationship"))
                put("type", CalendarToolCodes.nameOf(attendee.type, CalendarToolCodes.TYPE_NAMES, "type"))
                put("status", CalendarToolCodes.nameOf(attendee.status, CalendarToolCodes.STATUS_NAMES, "status"))
            }
        }
    }

    private fun reminderJson(reminder: CalendarReminder): JsonObject =
        buildJsonObject {
            put("reminder_id", reminder.reminderId)
            put("minutes", reminder.minutes)
            put("method", CalendarToolCodes.nameOf(reminder.method, CalendarToolCodes.METHOD_NAMES, "method"))
        }

    /** R8: `all_day`, then `start` and `end` in [zone], or the inclusive `start_date` and `end_date`. */
    private fun JsonObjectBuilder.putTime(
        time: EventTime,
        zone: ZoneId,
    ) {
        when (time) {
            is EventTime.Timed -> {
                put("all_day", false)
                put("start", dateTimeText(time.startMs, zone))
                put("end", dateTimeText(time.endMs, zone))
            }

            is EventTime.AllDay -> {
                put("all_day", true)
                put("start_date", time.startDate.toString())
                put("end_date", time.endDate.toString())
            }
        }
    }

    private fun dateTimeText(
        ms: Long,
        zone: ZoneId,
    ): String = Instant.ofEpochMilli(ms).atZone(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)

    private fun colorText(color: Int?): String? = color?.let { String.format(Locale.ROOT, "#%06X", it and RGB_MASK) }
}
