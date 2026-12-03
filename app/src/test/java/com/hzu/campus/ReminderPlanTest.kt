package com.hzu.campus

import com.hzu.campus.data.*
import org.junit.Assert.*
import org.junit.Test

class ReminderPlanTest {
    private val start = "2026-09-07"
    private val day = TermCalendar.parse(start)!!
    private val slot = TimetableCache.Slot("数学", "", "A", 1, 1, 2, listOf(1, 3))
    private fun next(now: Long, rows: List<TimetableCache.Slot> = listOf(slot), lead: Int = 10,
                     sent: (String) -> Boolean = { false }) =
        ReminderPlan.next(rows, start, 20, lead, now, sent)

    @Test fun schedulesAtCourseStartMinusLead() {
        assertEquals(day + 485 * 60_000L, next(day)!!.notifyAt)
        assertEquals(day + 495 * 60_000L, next(day)!!.startsAt)
    }
    @Test fun handlesSundayToMondayAndOddWeekGaps() {
        assertEquals(day + 485 * 60_000L, next(day - 1)!!.notifyAt)
        assertEquals(day + 14 * 86_400_000L + 485 * 60_000L, next(day + 495 * 60_000L)!!.notifyAt)
    }
    @Test fun editingLeadOrDeletingCourseReplacesThePlan() {
        assertEquals(day + 465 * 60_000L, next(day, lead = 30)!!.notifyAt)
        assertNull(next(day, emptyList()))
    }
    @Test fun deliveredOccurrenceDoesNotSuppressNextWeek() {
        val first = next(day)!!
        assertEquals(day + 14 * 86_400_000L + 485 * 60_000L, next(day, sent = { it == first.key })!!.notifyAt)
    }
    @Test fun roomOrWeekListEditsDoNotRepeatDeliveredOccurrence() {
        val first = next(day)!!
        val edited = slot.copy(classroom = "B", weeks = listOf(1, 2))
        assertEquals(day + 7 * 86_400_000L + 485 * 60_000L,
            next(day, listOf(edited), sent = { it == first.key })!!.notifyAt)
    }
    @Test fun lateWakeupSkipsStartedCoursesButKeepsUpcomingOne() {
        val second = slot.copy(courseName = "物理", start = 2, end = 2)
        assertEquals(day + 540 * 60_000L, next(day + 535 * 60_000L, listOf(slot, second))!!.startsAt)
    }
    @Test fun noAlarmWithoutValidCalendarOrAfterTerm() {
        assertNull(ReminderPlan.next(listOf(slot), null, 20, 10, day) { false })
        assertNull(next(day + 150 * 86_400_000L))
        assertNull(ReminderPlan.next(listOf(slot), start, 0, 10, day) { false })
    }
}
