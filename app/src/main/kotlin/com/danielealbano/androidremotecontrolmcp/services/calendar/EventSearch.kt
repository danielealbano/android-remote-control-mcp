package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarOccurrence
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarSearchFilter
import com.danielealbano.androidremotecontrolmcp.data.model.CalendarSearchPage
import com.danielealbano.androidremotecontrolmcp.data.model.EventTime
import com.danielealbano.androidremotecontrolmcp.services.contacts.flag
import com.danielealbano.androidremotecontrolmcp.services.contacts.int
import com.danielealbano.androidremotecontrolmcp.services.contacts.long
import com.danielealbano.androidremotecontrolmcp.services.contacts.string
import java.time.ZoneId

private const val MS_PER_DAY = 86_400_000L
private const val DEFAULT_WINDOW_DAYS = 7L
private const val DEFAULT_MAX_WINDOW_DAYS = 366L

private val OCCURRENCE_COLUMNS =
    listOf(
        Instances.EVENT_ID,
        Instances.BEGIN,
        Instances.END,
        Events.TITLE,
        Events.EVENT_LOCATION,
        Events.ALL_DAY,
        Events.STATUS,
        Events.CALENDAR_ID,
        Events.RRULE,
        Events.RDATE,
        Events.ORIGINAL_ID,
        Events.ORIGINAL_SYNC_ID,
        Events.ORIGINAL_INSTANCE_TIME,
    )

/**
 * R13: the search window, `from` defaulting to [nowMs] and `to` to `from` + 7 days (or the limit, when that is
 * shorter); `to` must be after `from` and at most [maxWindowDays] days later, or any distance when [maxWindowDays] is
 * null (unlimited).
 */
internal fun searchWindowOf(
    fromMs: Long?,
    toMs: Long?,
    nowMs: Long,
    maxWindowDays: Long? = DEFAULT_MAX_WINDOW_DAYS,
): Pair<Long, Long> {
    val from = fromMs ?: nowMs
    val defaultDays = minOf(DEFAULT_WINDOW_DAYS, maxWindowDays ?: DEFAULT_WINDOW_DAYS)
    val to = toMs ?: (from + defaultDays * MS_PER_DAY)
    if (to <= from) calendarInvalid("to", "must be after from")
    if (maxWindowDays != null && to - from > maxWindowDays * MS_PER_DAY) {
        calendarInvalid("to", "must be at most $maxWindowDays days after from")
    }
    return from to to
}

/**
 * `search_calendar_events` (plan 73 R13): the provider expands the occurrences of a window one day wider on each side
 * (all-day occurrences are UTC days); timed ones are kept when they overlap the window, all-day ones when their dates
 * overlap its dates in the phone's zone. Instances take no limit, so they are sorted and paged here. The selection is
 * built from fixed fragments and integer literals only; the query reaches the provider only as a search URI segment.
 */
internal class EventSearch(
    private val platform: CalendarPlatform,
) {
    suspend fun search(
        filter: CalendarSearchFilter,
        limit: Int,
        offset: Int,
    ): CalendarSearchPage {
        val begin = filter.fromMs - MS_PER_DAY
        val end = filter.toMs + MS_PER_DAY
        val query =
            filter.query?.let { CalendarQuery.InstancesSearch(begin, end, it) } ?: CalendarQuery.Instances(begin, end)
        val zone = ZoneId.of(filter.zoneId)
        val kept =
            platform
                .rows(query, OCCURRENCE_COLUMNS, selectionOf(filter))
                .map(::occurrenceOf)
                .filter { keeps(it.time, filter, zone) }
                .sortedWith(compareBy({ startOf(it.time, zone) }, { it.eventId }, { it.occurrenceId ?: 0L }))
        val page = kept.drop(offset).take(limit)
        return CalendarSearchPage(page, kept.size, offset, offset + page.size < kept.size)
    }

    private fun selectionOf(filter: CalendarSearchFilter): String =
        buildList {
            if (!filter.includeHidden) add("${Instances.VISIBLE}=1")
            if (filter.calendarIds.isNotEmpty()) {
                add("${Events.CALENDAR_ID} IN (${filter.calendarIds.joinToString(",")})")
            }
            add("(${Events.STATUS} IS NULL OR ${Events.STATUS}!=${Events.STATUS_CANCELED})")
            add("${Events.DELETED}=0")
        }.joinToString(" AND ")

    private fun occurrenceOf(row: CalendarRow): CalendarOccurrence {
        val begin = row.long(Instances.BEGIN) ?: 0L
        // An empty value is none, as the provider decides whether a row repeats (`isRecurrenceEvent`)
        val exception = row[Events.ORIGINAL_ID] != null || !row.string(Events.ORIGINAL_SYNC_ID).isNullOrEmpty()
        val series = !row.string(Events.RRULE).isNullOrEmpty() || !row.string(Events.RDATE).isNullOrEmpty()
        return CalendarOccurrence(
            eventId = row.long(Instances.EVENT_ID) ?: 0L,
            occurrenceId =
                when {
                    exception -> row.long(Events.ORIGINAL_INSTANCE_TIME)
                    series -> begin
                    else -> null
                },
            calendarId = row.long(Events.CALENDAR_ID) ?: 0L,
            title = row.string(Events.TITLE),
            location = row.string(Events.EVENT_LOCATION),
            time = eventTimeOf(begin, row.long(Instances.END) ?: begin, row.flag(Events.ALL_DAY)),
            repeating = exception || series,
            status = row.int(Events.STATUS),
        )
    }

    private fun keeps(
        time: EventTime,
        filter: CalendarSearchFilter,
        zone: ZoneId,
    ): Boolean =
        when (time) {
            is EventTime.Timed -> time.startMs < filter.toMs && time.endMs > filter.fromMs
            is EventTime.AllDay -> allDayOverlaps(time, filter.fromMs, filter.toMs, zone)
        }

    /** The sort start: a timed occurrence's start, an all-day one's start date at midnight in the phone's zone. */
    private fun startOf(
        time: EventTime,
        zone: ZoneId,
    ): Long =
        when (time) {
            is EventTime.Timed -> {
                time.startMs
            }

            is EventTime.AllDay -> {
                time.startDate
                    .atStartOfDay(zone)
                    .toInstant()
                    .toEpochMilli()
            }
        }
}
