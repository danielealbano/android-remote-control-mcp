package com.danielealbano.androidremotecontrolmcp.services.calendar

import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import com.danielealbano.androidremotecontrolmcp.data.model.AttendeeInput
import com.danielealbano.androidremotecontrolmcp.data.model.DeletedEvent
import com.danielealbano.androidremotecontrolmcp.data.model.EventOperation
import com.danielealbano.androidremotecontrolmcp.data.model.EventScope
import com.danielealbano.androidremotecontrolmcp.data.model.EventTarget
import com.danielealbano.androidremotecontrolmcp.data.model.EventTimeInput
import com.danielealbano.androidremotecontrolmcp.data.model.ReminderInput
import com.danielealbano.androidremotecontrolmcp.data.model.UpdatedEvent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("EventUpdatePlanner")
class EventUpdatePlannerTest {
    private val logic = CalendarLogic()
    private val platform = logic.platform

    // Series 7: daily from Monday 2026-12-07 09:00 in Zurich (08:00Z), ten occurrences, synced; the occurrences of
    // days 1 and 5 excluded, day 2 moved (exception 70), day 4 cancelled (71), day 6 moved (72)
    private val start = ms("2026-12-07T09:00+01:00")
    private val seriesExdate = "20261208T080000Z,20261212T080000Z"
    private val seriesRow =
        eventRow(
            7,
            start,
            duration = "P3600S",
            rrule = "FREQ=DAILY;COUNT=10",
            exdate = seriesExdate,
            syncId = "sid7",
            lastDate = day(9) + HOUR_MS,
        )
    private val self = attendeeRow(31, 7, "me@example.com", relationship = Attendees.RELATIONSHIP_ORGANIZER.toLong())
    private val guest = attendeeRow(32, 7, "a@x.com", status = Attendees.ATTENDEE_STATUS_DECLINED.toLong())
    private val seriesAssert =
        CalendarWrite(
            CalendarWrite.Kind.ASSERT,
            CalendarQuery.Events(7),
            mapOf(
                Events.DTSTART to start,
                Events.DURATION to "P3600S",
                Events.RRULE to "FREQ=DAILY;COUNT=10",
                Events.RDATE to null,
                Events.EXDATE to seriesExdate,
            ),
            expectedCount = 1,
        )

    // Series 17: series 7 on the LOCAL calendar 2, with exceptions 170, 171 (cancelled) and 172 on the same days. Only
    // a LOCAL calendar's exceptions and EXDATE are handled by a split or a move (a synced account decides about them)
    private val localRow = seriesRow + mapOf(Events._ID to 17L, Events.CALENDAR_ID to 2L, Events._SYNC_ID to null)
    private val localAssert = seriesAssert.copy(target = CalendarQuery.Events(17))

    // A Tuesday at 10:00 in Zurich, for single events
    private val begin = ms("2026-12-08T10:00+01:00")
    private val ann = AttendeeInput("a@x.com", "Ann", Attendees.TYPE_REQUIRED)

    private fun day(n: Int) = start + n * DAY_MS

    private fun exception(
        id: Long,
        day: Int,
        status: Long = Events.STATUS_CONFIRMED.toLong(),
        seriesId: Long = 7,
    ) = eventRow(
        id,
        day(day) + HOUR_MS,
        calendarId = if (seriesId == 7L) 1 else 2,
        dtend = day(day) + 2 * HOUR_MS,
        originalId = seriesId,
        originalSyncId = "sid7".takeIf { seriesId == 7L },
        originalInstanceTime = day(day),
        status = status,
    )

    private fun timed(
        startMs: Long,
        endMs: Long,
    ) = EventOperation.SetTime(EventTimeInput.Timed(startMs, endMs, ZURICH))

    private fun seriesTime(
        startMs: Long,
        rrule: String?,
        exdate: String?,
        durationText: String = "P3600S",
        rdate: String? = null,
    ) = mapOf(
        Events.DTSTART to startMs,
        Events.DTEND to null,
        Events.DURATION to durationText,
        Events.EVENT_TIMEZONE to ZURICH,
        Events.ALL_DAY to 0,
        Events.RRULE to rrule,
        Events.RDATE to rdate,
        Events.EXRULE to null,
        Events.EXDATE to exdate,
    )

    private fun singleTime(
        startMs: Long,
        endMs: Long,
    ) = mapOf(
        Events.DTSTART to startMs,
        Events.DTEND to endMs,
        Events.DURATION to null,
        Events.EVENT_TIMEZONE to ZURICH,
        Events.ALL_DAY to 0,
    )

    private fun update(
        eventId: Long,
        values: Map<String, Any?>,
    ) = CalendarWrite(CalendarWrite.Kind.UPDATE, CalendarQuery.Events(eventId), values, expectedCount = 1)

    private fun delete(eventId: Long) =
        CalendarWrite(
            CalendarWrite.Kind.DELETE,
            CalendarQuery.Events(eventId),
            expectedCount = 1,
        )

    private fun insert(values: Map<String, Any?>) =
        CalendarWrite(
            CalendarWrite.Kind.INSERT,
            CalendarQuery.Events(),
            values,
        )

    private fun noException(occurrenceMs: Long) =
        CalendarWrite(
            CalendarWrite.Kind.ASSERT,
            CalendarQuery.Events(),
            selection = "original_id=7 AND originalInstanceTime=$occurrenceMs AND deleted=0",
            expectedCount = 0,
        )

    /** The kept attendees and reminder of series 7, copied to the event inserted at [index]. */
    private fun copiedRows(index: Int): List<CalendarWrite> {
        val event = EventRef.Inserted(index)
        return listOf(
            attendeeWrite(
                event,
                "me@example.com",
                "Name 31",
                Attendees.RELATIONSHIP_ORGANIZER,
                Attendees.ATTENDEE_STATUS_ACCEPTED,
            ),
            attendeeWrite(event, "a@x.com", "Name 32", status = Attendees.ATTENDEE_STATUS_DECLINED),
            reminderWrite(event, 10),
        )
    }

    private suspend fun update(
        target: EventTarget,
        vararg operations: EventOperation,
    ) = logic.updates.update(target, operations.toList()) { true }

    private suspend fun delete(target: EventTarget) = logic.deletes.delete(target) { true }

    @BeforeEach
    fun setUp() {
        platform.calendar(calendarRow(1))
        platform.calendar(calendarRow(2, local = true, owner = "Phone"))
        platform.event(seriesRow, listOf(self, guest), listOf(reminderRow(41, 7, 10)))
        platform.occurrences(7, listOf(0, 3, 7, 8, 9).map { day(it) to day(it) + HOUR_MS })
        val exceptions =
            listOf(exception(70, 2), exception(71, 4, Events.STATUS_CANCELED.toLong()), exception(72, 6))
        exceptions.forEach { platform.event(it) }
        platform.exceptions(7, exceptions)
        platform.event(localRow)
        platform.occurrences(17, listOf(0, 3, 7, 8, 9).map { day(it) to day(it) + HOUR_MS })
        val localExceptions =
            listOf(
                exception(170, 2, seriesId = 17),
                exception(171, 4, Events.STATUS_CANCELED.toLong(), seriesId = 17),
                exception(172, 6, seriesId = 17),
            )
        localExceptions.forEach { platform.event(it) }
        platform.exceptions(17, localExceptions)
    }

    @Test
    fun `single and exception`() =
        runTest {
            platform.event(eventRow(5, begin, dtend = begin + HOUR_MS))
            val updated =
                update(
                    EventTarget(5),
                    EventOperation.SetTitle("Review"),
                    EventOperation.SetLocation(""),
                    EventOperation.SetDescription("Agenda"),
                )
            assertEquals(UpdatedEvent(5, emptyList(), emptyList()), updated)
            val scalars = mapOf(Events.TITLE to "Review", Events.EVENT_LOCATION to null, Events.DESCRIPTION to "Agenda")
            assertEquals(listOf(update(5, scalars)), logic.batch)
            val title = EventOperation.SetTitle("x")
            val withScope = EventTarget(5, EventScope.ALL)
            assertEquals("scope: only for repeating events", invalidOf { update(withScope, title) })
            val withOccurrence = EventTarget(5, occurrenceId = begin)
            assertEquals("occurrence_id: only with scope", invalidOf { update(withOccurrence, title) })

            update(EventTarget(5), timed(begin + HOUR_MS, begin + 3 * HOUR_MS))
            assertEquals(listOf(update(5, singleTime(begin + HOUR_MS, begin + 3 * HOUR_MS))), platform.applied.last())
            // Stopping a single event from repeating changes nothing
            val batches = platform.applied.size
            val unchanged = update(EventTarget(5), EventOperation.SetRecurrence(null))
            assertEquals(UpdatedEvent(5, emptyList(), emptyList()), unchanged)
            assertEquals(batches, platform.applied.size)
            update(EventTarget(5), EventOperation.SetRecurrence("FREQ=WEEKLY;BYDAY=TU"))
            val repeating = seriesTime(begin, "FREQ=WEEKLY;BYDAY=TU", null)
            assertEquals(listOf(update(5, repeating)), platform.applied.last())
            assertEquals(
                "operations[0].recurrence: not a valid RRULE (BYDAY must include the start day)",
                invalidOf { update(EventTarget(5), EventOperation.SetRecurrence("FREQ=WEEKLY;BYDAY=MO")) },
            )

            update(EventTarget(70), EventOperation.SetTitle("Moved"))
            assertEquals(listOf(update(70, mapOf(Events.TITLE to "Moved"))), platform.applied.last())
            assertEquals(
                "operations[1].recurrence: a single occurrence cannot repeat",
                invalidOf { update(EventTarget(70), title, EventOperation.SetRecurrence("FREQ=DAILY")) },
            )
            assertEquals(
                "scope: only for repeating events",
                invalidOf { update(EventTarget(70, EventScope.THIS, day(2)), title) },
            )

            // A synced exception is cancelled; an unsynced one and a single event are deleted
            assertEquals(DeletedEvent(70, null), delete(EventTarget(70)))
            val cancel = mapOf(Events.STATUS to Events.STATUS_CANCELED)
            assertEquals(listOf(update(70, cancel)), platform.applied.last())
            val unsynced = eventRow(73, day(3), dtend = day(3) + HOUR_MS, originalId = 7, originalInstanceTime = day(3))
            platform.event(unsynced)
            delete(EventTarget(73))
            assertEquals(listOf(delete(73)), platform.applied.last())
            delete(EventTarget(5))
            assertEquals(listOf(delete(5)), platform.applied.last())
            platform.assertIdTargetsOnly()
        }

    @Test
    fun `series this`() =
        runTest {
            val occurrence = day(3)
            val updated =
                update(
                    EventTarget(7, EventScope.THIS, occurrence),
                    EventOperation.SetTitle("Moved"),
                    timed(occurrence + HOUR_MS, occurrence + 2 * HOUR_MS),
                    EventOperation.AddAttendee(AttendeeInput("b@x.com", "Bo", Attendees.TYPE_REQUIRED)),
                    EventOperation.RemoveReminder(41),
                    EventOperation.AddReminder(ReminderInput(30, Reminders.METHOD_EMAIL)),
                )
            assertEquals(UpdatedEvent(901, listOf(904), listOf(905)), updated)
            val exceptionValues =
                copiedRowValues() + singleTime(occurrence + HOUR_MS, occurrence + 2 * HOUR_MS) +
                    mapOf(
                        Events.TITLE to "Moved",
                        Events.HAS_ATTENDEE_DATA to 1,
                        Events.STATUS to Events.STATUS_CONFIRMED,
                        Events.ORIGINAL_SYNC_ID to "sid7",
                        Events.ORIGINAL_INSTANCE_TIME to occurrence,
                        Events.ORIGINAL_ALL_DAY to 0,
                    )
            assertEquals(
                listOf(noException(occurrence), insert(exceptionValues)) + copiedRows(1).dropLast(1) +
                    listOf(
                        attendeeWrite(EventRef.Inserted(1), "b@x.com", "Bo"),
                        reminderWrite(EventRef.Inserted(1), 30, Reminders.METHOD_EMAIL),
                    ),
                logic.batch,
            )
            assertCancelAndRefusals(occurrence)
            assertLocalOccurrence(occurrence)
        }

    private suspend fun assertCancelAndRefusals(occurrence: Long) {
        assertEquals(DeletedEvent(7, occurrence), delete(EventTarget(7, EventScope.THIS, occurrence)))
        val cancelValues =
            copiedRowValues() + singleTime(occurrence, occurrence + HOUR_MS) +
                mapOf(
                    Events.ORIGINAL_SYNC_ID to "sid7",
                    Events.ORIGINAL_INSTANCE_TIME to occurrence,
                    Events.ORIGINAL_ALL_DAY to 0,
                    Events.STATUS to Events.STATUS_CANCELED,
                )
        assertEquals(listOf(noException(occurrence), insert(cancelValues)), platform.applied.last())

        val title = EventOperation.SetTitle("x")
        val noOccurrence = EventTarget(7, EventScope.THIS)
        assertEquals("occurrence_id: required with scope this", invalidOf { update(noOccurrence, title) })
        assertEquals(
            "scope: required for a repeating event: this, this_and_following or all",
            invalidOf { update(EventTarget(7), title) },
        )
        // Day 2 has its own exception row: search returns that row's event_id for it
        failureOf<CalendarError.NotAnOccurrence> { update(EventTarget(7, EventScope.THIS, day(2)), title) }
        assertEquals(
            "operations[1].recurrence: a single occurrence cannot repeat",
            invalidOf {
                update(EventTarget(7, EventScope.THIS, occurrence), title, EventOperation.SetRecurrence(null))
            },
        )

        // Not synced yet on a synced account
        platform.event(eventRow(8, start, duration = "P3600S", rrule = "FREQ=DAILY"))
        platform.occurrences(8, listOf(occurrence to occurrence + HOUR_MS))
        failureOf<CalendarError.NotSynced> { update(EventTarget(8, EventScope.THIS, occurrence), title) }
        failureOf<CalendarError.NotSynced> { delete(EventTarget(8, EventScope.THIS, occurrence)) }
        // An empty sync id is none
        platform.event(eventRow(18, start, duration = "P3600S", rrule = "FREQ=DAILY", syncId = ""))
        platform.occurrences(18, listOf(occurrence to occurrence + HOUR_MS))
        failureOf<CalendarError.NotSynced> { update(EventTarget(18, EventScope.THIS, occurrence), title) }
        failureOf<CalendarError.NotSynced> { delete(EventTarget(18, EventScope.THIS, occurrence)) }
    }

    private suspend fun assertLocalOccurrence(occurrence: Long) {
        // LOCAL: the occurrence excluded, a single event in its place; no organizer row
        val localRow =
            eventRow(9, start, 2, duration = "P3600S", rrule = "FREQ=DAILY", exdate = "20261208T080000Z")
        platform.event(localRow, listOf(attendeeRow(91, 9, "a@x.com")))
        platform.occurrences(9, listOf(occurrence to occurrence + HOUR_MS))
        val local =
            update(
                EventTarget(9, EventScope.THIS, occurrence),
                EventOperation.SetTitle("Moved"),
                EventOperation.AddAttendee(AttendeeInput("c@x.com", null, Attendees.TYPE_REQUIRED)),
            )
        assertEquals(UpdatedEvent(902, listOf(904), emptyList()), local)
        val localAssert =
            CalendarWrite(
                CalendarWrite.Kind.ASSERT,
                CalendarQuery.Events(9),
                mapOf(
                    Events.DTSTART to start,
                    Events.DURATION to "P3600S",
                    Events.RRULE to "FREQ=DAILY",
                    Events.RDATE to null,
                    Events.EXDATE to "20261208T080000Z",
                ),
                expectedCount = 1,
            )
        val excluded = update(9, seriesTime(start, "FREQ=DAILY", "20261208T080000Z\n20261210T080000Z"))
        val standalone =
            copiedRowValues(2) + singleTime(occurrence, occurrence + HOUR_MS) +
                mapOf(
                    Events.TITLE to "Moved",
                    Events.HAS_ATTENDEE_DATA to 1,
                    Events.STATUS to Events.STATUS_CONFIRMED,
                )
        assertEquals(
            listOf(
                localAssert,
                excluded,
                insert(standalone),
                attendeeWrite(
                    EventRef.Inserted(2),
                    "a@x.com",
                    "Name 91",
                    status = Attendees.ATTENDEE_STATUS_ACCEPTED,
                ),
                attendeeWrite(EventRef.Inserted(2), "c@x.com", null),
            ),
            platform.applied.last(),
        )
        assertEquals(DeletedEvent(9, occurrence), delete(EventTarget(9, EventScope.THIS, occurrence)))
        assertEquals(listOf(localAssert, excluded), platform.applied.last())
        platform.assertIdTargetsOnly()
    }

    @Test
    fun `series this and following`() =
        runTest {
            val from = day(3)
            // A synced series keeps its EXDATE as read and its exceptions, which its account decides about
            val cut = update(7, seriesTime(start, "FREQ=DAILY;UNTIL=20261210T075959Z", seriesExdate))
            val updated = update(EventTarget(7, EventScope.THIS_AND_FOLLOWING, from), EventOperation.SetTitle("Later"))
            assertEquals(UpdatedEvent(902, emptyList(), emptyList()), updated)
            // COUNT becomes the old last start; the new series gets no EXDATE
            val continued = seriesTime(from, "FREQ=DAILY;UNTIL=20261216T080000Z", null)
            val newSeries =
                copiedRowValues() + continued + mapOf(Events.TITLE to "Later", Events.STATUS to Events.STATUS_CONFIRMED)
            assertEquals(listOf(seriesAssert, cut, insert(newSeries)) + copiedRows(2), logic.batch)
            assertTrue(platform.queries.none { it.selection == "original_id=7 AND deleted=0" })

            // From the first occurrence it is all
            update(EventTarget(7, EventScope.THIS_AND_FOLLOWING, start), EventOperation.SetTitle("All"))
            val whole = mapOf(Events.TITLE to "All") + seriesTime(start, "FREQ=DAILY;COUNT=10", seriesExdate)
            assertEquals(listOf(seriesAssert, update(7, whole)), platform.applied.last())

            // From a cancelled occurrence, known by its exception
            update(EventTarget(7, EventScope.THIS_AND_FOLLOWING, day(4)), EventOperation.SetTitle("Later"))
            val split = platform.applied.last()
            assertEquals("FREQ=DAILY;UNTIL=20261211T075959Z", split[1].values[Events.RRULE])
            assertEquals(day(4), split[2].values[Events.DTSTART])
            assertEquals(null, split[2].values[Events.EXDATE])
            assertLocalSplit(from)
            assertUnsplittable(from)
            assertSplitRules(from)
            assertSplitEnds(from, cut)
        }

    private suspend fun assertSplitRules(from: Long) {
        // set_recurrence gives the new series its rule; null keeps the occurrence as a single event
        val following = EventTarget(7, EventScope.THIS_AND_FOLLOWING, from)
        update(following, EventOperation.SetRecurrence("FREQ=WEEKLY;BYDAY=TH"))
        assertEquals("FREQ=WEEKLY;BYDAY=TH", platform.applied.last()[2].values[Events.RRULE])
        update(following, EventOperation.SetRecurrence(null))
        val single = copiedRowValues() + singleTime(from, from + HOUR_MS) + (Events.STATUS to Events.STATUS_CONFIRMED)
        assertEquals(insert(single), platform.applied.last()[2])

        // A series of RDATE values only (its start is no occurrence) split at its first value keeps nothing before
        // the split: the row is deleted, after its exceptions from there, and the new series holds every value
        val rdates = "20261209T080000Z,20261211T080000Z"
        val onlyDates = eventRow(86, start, calendarId = 2, duration = "P3600S", rdate = rdates)
        val changed =
            eventRow(
                87,
                day(4),
                calendarId = 2,
                dtend = day(4) + HOUR_MS,
                originalId = 86,
                originalInstanceTime = day(4),
            )
        platform.event(onlyDates)
        platform.exceptions(86, listOf(changed))
        platform.occurrences(86, listOf(day(2) to day(2) + HOUR_MS))
        val firstValue = EventTarget(86, EventScope.THIS_AND_FOLLOWING, day(2))
        update(firstValue, EventOperation.SetTitle("Later"))
        val kinds = platform.applied.last().map { it.kind to it.target }
        assertEquals(
            listOf(
                CalendarWrite.Kind.ASSERT to CalendarQuery.Events(86),
                CalendarWrite.Kind.DELETE to CalendarQuery.Events(87),
                CalendarWrite.Kind.DELETE to CalendarQuery.Events(86),
                CalendarWrite.Kind.INSERT to CalendarQuery.Events(),
            ),
            kinds,
        )
        assertEquals(rdates, platform.applied.last()[3].values[Events.RDATE])
        assertEquals(DeletedEvent(86, null), delete(firstValue))
        assertEquals(listOf(delete(87), delete(86)), platform.applied.last().drop(1))
    }

    private suspend fun assertLocalSplit(from: Long) {
        // A LOCAL series: the EXDATE values split at the occurrence, the cancelled exception from there becomes one of
        // the new series, and the exceptions from there are deleted
        val following = EventTarget(17, EventScope.THIS_AND_FOLLOWING, from)
        update(following, EventOperation.SetTitle("Later"))
        val cut = update(17, seriesTime(start, "FREQ=DAILY;UNTIL=20261210T075959Z", "20261208T080000Z"))
        val continued = seriesTime(from, "FREQ=DAILY;UNTIL=20261216T080000Z", "20261212T080000Z,20261211T080000Z")
        val newSeries =
            copiedRowValues(2) + continued + mapOf(Events.TITLE to "Later", Events.STATUS to Events.STATUS_CONFIRMED)
        assertEquals(listOf(localAssert, cut, delete(171), delete(172), insert(newSeries)), platform.applied.last())
        assertEquals(DeletedEvent(17, null), delete(following))
        assertEquals(listOf(localAssert, cut, delete(171), delete(172)), platform.applied.last())
    }

    private suspend fun assertUnsplittable(from: Long) {
        val cannotSplit = "scope: this series cannot be split, change this or all occurrences"
        val atRdate = from + HOUR_MS / 2
        listOf(
            eventRow(80, start, duration = "P3600S", rrule = "FREQ=DAILY\nFREQ=WEEKLY;BYDAY=MO") to from,
            eventRow(
                81,
                start,
                duration = "P3600S",
                rrule = "FREQ=DAILY;COUNT=9",
                rdate = "20261220T080000Z",
                lastDate = day(9),
            ) to from,
            eventRow(82, start, duration = "P3600S", rrule = "FREQ=DAILY;COUNT=9") to from,
            eventRow(83, start, duration = "P3600S", rrule = "FREQ=DAILY", rdate = "20261210T083000Z") to atRdate,
        ).forEach { (row, occurrence) ->
            val id = row[Events._ID] as Long
            platform.event(row)
            platform.occurrences(id, listOf(occurrence to occurrence + HOUR_MS))
            val target = EventTarget(id, EventScope.THIS_AND_FOLLOWING, occurrence)
            assertEquals(cannotSplit, invalidOf { update(target, EventOperation.SetTitle("x")) }, "$id")
            assertEquals(cannotSplit, invalidOf { delete(target) }, "$id")
        }
    }

    private suspend fun assertSplitEnds(
        from: Long,
        cut: CalendarWrite,
    ) {
        // An UNTIL moves with the start; RDATE values split at the occurrence and move with it; a synced series keeps
        // its EXDATE as read and the new one gets none
        val untilRow =
            eventRow(
                84,
                start,
                duration = "P3600S",
                rrule = "FREQ=DAILY;UNTIL=20261220T080000Z",
                rdate = "20261209T120000Z,20261225T080000Z",
                exdate = "20261208T080000Z,20261213T080000Z",
            )
        platform.event(untilRow)
        platform.occurrences(84, listOf(from to from + HOUR_MS))
        update(EventTarget(84, EventScope.THIS_AND_FOLLOWING, from), timed(from + 2 * HOUR_MS, from + 3 * HOUR_MS))
        val moved = platform.applied.last()
        val kept =
            seriesTime(
                start,
                "FREQ=DAILY;UNTIL=20261210T075959Z",
                "20261208T080000Z,20261213T080000Z",
                rdate = "20261209T120000Z",
            )
        assertEquals(update(84, kept), moved[1])
        val movedOn =
            seriesTime(
                from + 2 * HOUR_MS,
                "FREQ=DAILY;UNTIL=20261220T100000Z",
                null,
                rdate = "20261225T100000Z",
            )
        assertEquals(insert(copiedRowValues() + movedOn + (Events.STATUS to 1)), moved[2])

        // No end stays no end
        platform.event(eventRow(85, start, duration = "P3600S", rrule = "FREQ=DAILY"))
        platform.occurrences(85, listOf(from to from + HOUR_MS))
        update(EventTarget(85, EventScope.THIS_AND_FOLLOWING, from), EventOperation.SetTitle("Later"))
        assertEquals("FREQ=DAILY", platform.applied.last()[2].values[Events.RRULE])

        // A delete only cuts
        assertEquals(DeletedEvent(7, null), delete(EventTarget(7, EventScope.THIS_AND_FOLLOWING, from)))
        assertEquals(listOf(seriesAssert, cut), platform.applied.last())
        platform.assertIdTargetsOnly()
    }

    @Test
    fun `series all`() =
        runTest {
            update(EventTarget(7, EventScope.ALL), EventOperation.SetTitle("All"))
            val whole = mapOf(Events.TITLE to "All") + seriesTime(start, "FREQ=DAILY;COUNT=10", seriesExdate)
            assertEquals(listOf(seriesAssert, update(7, whole)), logic.batch)

            // A LOCAL series moved three days on from its first occurrence across the change to summer time: the values
            // keep their wall-clock time (a fixed shift would put them an hour early)
            val spring = ms("2027-03-26T09:00+01:00")
            val springRow =
                eventRow(
                    60,
                    spring,
                    calendarId = 2,
                    duration = "P3600S",
                    rrule = "FREQ=DAILY;UNTIL=20270415T070000Z",
                    rdate = "20270420T070000Z",
                    exdate = "20270405T070000Z",
                )
            platform.event(springRow)
            val newStart = ms("2027-03-29T09:00+02:00")
            assertEquals(
                UpdatedEvent(60, emptyList(), emptyList()),
                update(EventTarget(60, EventScope.ALL), timed(newStart, newStart + 90 * 60_000L)),
            )
            val shifted =
                seriesTime(
                    newStart,
                    "FREQ=DAILY;UNTIL=20270418T070000Z",
                    "20270408T070000Z",
                    durationText = "P5400S",
                    rdate = "20270423T070000Z",
                )
            assertEquals(update(60, shifted), platform.applied.last()[1])

            assertMoveFromOccurrence()

            assertStopRepeating()

            assertEquals(DeletedEvent(7, null), delete(EventTarget(7, EventScope.ALL)))
            assertEquals(listOf(delete(7)), platform.applied.last())
            platform.assertIdTargetsOnly()
        }

    private suspend fun assertMoveFromOccurrence() {
        // From a given occurrence the series moves by the same shift. A LOCAL one leaves every exception behind, the
        // cancelled one becoming an EXDATE value, all moved
        update(EventTarget(17, EventScope.ALL, day(3)), timed(day(3) + HOUR_MS, day(3) + 2 * HOUR_MS))
        val laterExdate = "20261208T090000Z,20261212T090000Z,20261211T090000Z"
        val later = seriesTime(start + HOUR_MS, "FREQ=DAILY;COUNT=10", laterExdate)
        assertEquals(
            listOf(localAssert, update(17, later), delete(170), delete(171), delete(172)),
            platform.applied.last(),
        )
        // A synced one keeps its EXDATE as read and its exceptions
        val queries = platform.queries.size
        update(EventTarget(7, EventScope.ALL, day(3)), timed(day(3) + HOUR_MS, day(3) + 2 * HOUR_MS))
        val synced = seriesTime(start + HOUR_MS, "FREQ=DAILY;COUNT=10", seriesExdate)
        assertEquals(listOf(seriesAssert, update(7, synced)), platform.applied.last())
        assertTrue(platform.queries.drop(queries).none { it.selection == "original_id=7 AND deleted=0" })
    }

    private suspend fun assertStopRepeating() {
        // Stop repeating: the series replaced by a single event, its exceptions left to the provider
        val exceptionQueries = platform.queries.size
        val single = update(EventTarget(7, EventScope.ALL), EventOperation.SetRecurrence(null))
        assertEquals(UpdatedEvent(902, emptyList(), emptyList()), single)
        val replacement =
            copiedRowValues() + singleTime(start, start + HOUR_MS) + (Events.STATUS to Events.STATUS_CONFIRMED)
        assertEquals(
            listOf(seriesAssert, delete(7), insert(replacement)) + copiedRows(2),
            platform.applied.last(),
        )
        val laterQueries = platform.queries.drop(exceptionQueries)
        assertTrue(laterQueries.none { it.selection == "original_id=7 AND deleted=0" })

        // With set_time from a given occurrence, the single event is the first occurrence moved by the same shift
        update(
            EventTarget(7, EventScope.ALL, day(3)),
            timed(day(3) + HOUR_MS, day(3) + 2 * HOUR_MS),
            EventOperation.SetRecurrence(null),
        )
        val moved =
            copiedRowValues() + singleTime(start + HOUR_MS, start + 2 * HOUR_MS) +
                (Events.STATUS to Events.STATUS_CONFIRMED)
        assertEquals(insert(moved), platform.applied.last()[2])

        // A set_time under an unchanged rule still needs the start day (R9)
        platform.event(eventRow(88, start, duration = "P3600S", rrule = "FREQ=WEEKLY;BYDAY=MO"))
        assertEquals(
            "operations[0]: not a valid RRULE (BYDAY must include the start day)",
            invalidOf { update(EventTarget(88, EventScope.ALL), timed(day(1), day(1) + HOUR_MS)) },
        )
    }

    @Test
    fun `operations`() =
        runTest {
            // A new rule leaves every exception of a LOCAL series behind: the cancelled one becomes an EXDATE value;
            // all are deleted. A synced series keeps both
            update(EventTarget(17, EventScope.ALL), EventOperation.SetRecurrence("FREQ=DAILY;COUNT=5"))
            val rule = seriesTime(start, "FREQ=DAILY;COUNT=5", "$seriesExdate,20261211T080000Z")
            assertEquals(
                listOf(localAssert, update(17, rule), delete(170), delete(171), delete(172)),
                logic.batch,
            )
            update(EventTarget(7, EventScope.ALL), EventOperation.SetRecurrence("FREQ=DAILY;COUNT=5"))
            val syncedRule = seriesTime(start, "FREQ=DAILY;COUNT=5", seriesExdate)
            assertEquals(listOf(seriesAssert, update(7, syncedRule)), platform.applied.last())
            assertOrganizerRows()
            assertOperationRefusals()
        }

    private suspend fun assertOrganizerRows() {
        // The organizer row comes with the first attendees, not on LOCAL calendars nor when the owner has a row
        platform.event(eventRow(5, begin, dtend = begin + HOUR_MS) + (Events.HAS_ATTENDEE_DATA to 0L))
        val added =
            update(
                EventTarget(5),
                EventOperation.AddAttendee(ann),
                EventOperation.AddReminder(ReminderInput(5, Reminders.METHOD_ALERT)),
            )
        assertEquals(UpdatedEvent(5, listOf(901), listOf(903)), added)
        val existing = EventRef.Existing(5)
        val organizer =
            attendeeWrite(
                existing,
                OWNER,
                null,
                Attendees.RELATIONSHIP_ORGANIZER,
                Attendees.ATTENDEE_STATUS_ACCEPTED,
            )
        assertEquals(
            listOf(
                update(5, mapOf(Events.HAS_ATTENDEE_DATA to 1)),
                attendeeWrite(existing, "a@x.com", "Ann"),
                organizer,
                reminderWrite(existing, 5),
            ),
            platform.applied.last(),
        )
        update(EventTarget(7, EventScope.ALL), EventOperation.AddAttendee(ann.copy(email = "b@x.com")))
        val withOwner = platform.applied.last()
        assertEquals(listOf("b@x.com"), withOwner.mapNotNull { it.values[Attendees.ATTENDEE_EMAIL] })
        assertEquals(1, withOwner[1].values[Events.HAS_ATTENDEE_DATA])
        platform.event(eventRow(6, begin, calendarId = 2, dtend = begin + HOUR_MS))
        update(EventTarget(6), EventOperation.AddAttendee(ann))
        assertEquals(listOf("a@x.com"), platform.applied.last().mapNotNull { it.values[Attendees.ATTENDEE_EMAIL] })
    }

    private suspend fun assertOperationRefusals() {
        val all = EventTarget(7, EventScope.ALL)
        val title = EventOperation.SetTitle("x")
        val repeats = "repeats an earlier operation"
        assertEquals("operations[1]: $repeats", invalidOf { update(all, title, title) })
        assertEquals(
            "operations[2]: $repeats",
            invalidOf { update(all, EventOperation.RemoveAttendee(32), title, EventOperation.RemoveAttendee(32)) },
        )
        assertEquals(
            "operations[1]: $repeats",
            invalidOf {
                update(all, EventOperation.SetRecurrence("FREQ=DAILY"), EventOperation.SetRecurrence(null))
            },
        )
        assertEquals(
            "operations[0].email: already an attendee",
            invalidOf { update(all, EventOperation.AddAttendee(ann.copy(email = "A@X.com"))) },
        )
        assertEquals(
            "operations[1].email: already an attendee",
            invalidOf {
                update(
                    all,
                    EventOperation.AddAttendee(ann.copy(email = "c@x.com")),
                    EventOperation.AddAttendee(ann.copy(email = "C@x.com")),
                )
            },
        )
        // Removed first, the same e-mail can be added back
        update(all, EventOperation.RemoveAttendee(32), EventOperation.AddAttendee(ann))
        assertEquals(
            CalendarError.IdKind.ATTENDEE,
            failureOf<CalendarError.NotFound> { update(all, EventOperation.RemoveAttendee(51)) }.kind,
        )
        assertEquals(
            CalendarError.IdKind.REMINDER,
            failureOf<CalendarError.NotFound> { update(all, EventOperation.RemoveReminder(99)) }.kind,
        )
        platform.calendar(calendarRow(3, maxReminders = 1) + (Calendars.ALLOWED_ATTENDEE_TYPES to "1"))
        val limited = eventRow(10, begin, calendarId = 3, dtend = begin + HOUR_MS)
        platform.event(limited, reminders = listOf(reminderRow(42, 10)))
        assertEquals(
            "operations[0].type: not allowed by this calendar",
            invalidOf {
                update(EventTarget(10), EventOperation.AddAttendee(ann.copy(type = Attendees.TYPE_OPTIONAL)))
            },
        )
        assertEquals(
            "operations[0]: not allowed by this calendar",
            invalidOf {
                update(EventTarget(10), EventOperation.AddReminder(ReminderInput(5, Reminders.METHOD_ALERT)))
            },
        )
        platform.assertIdTargetsOnly()
    }
}
