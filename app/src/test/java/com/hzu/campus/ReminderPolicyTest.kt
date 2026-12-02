package com.hzu.campus

import com.hzu.campus.data.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class ReminderPolicyTest {
    private fun slot(start: Int, end: Int = start, name: String = "课") =
        TimetableCache.Slot(name, "", "A", 1, start, end, listOf(1, 3))

    @Test fun ongoingCourseDoesNotHideUpcomingCourse() {
        val future = slot(2)
        assertEquals(listOf(future), ReminderPolicy.due(listOf(slot(1, 2), future), 1, 1, 535, 10))
    }
    @Test fun respectsWindowWeekAndDay() {
        val s = listOf(slot(1))
        assertTrue(ReminderPolicy.due(s, 1, 1, 484, 10).isEmpty())
        assertEquals(1, ReminderPolicy.due(s, 1, 1, 485, 10).size)
        assertEquals(1, ReminderPolicy.due(s, 1, 1, 494, 10).size)
        assertTrue(ReminderPolicy.due(s, 1, 1, 495, 10).isEmpty())
        assertTrue(ReminderPolicy.due(s, 1, 2, 490, 10).isEmpty())
        assertTrue(ReminderPolicy.due(s, 2, 1, 490, 10).isEmpty())
    }
    @Test fun overlappingCoursesAreDeliveredAndIdenticalRowsDeduplicated() {
        val a = slot(1); val b = slot(1, name = "另一门课")
        assertEquals(listOf(a, b), ReminderPolicy.due(listOf(a, b, a, slot(0), slot(13)), 1, 1, 490, 10))
    }
    @Test fun failureDoesNotMarkDeliveryAndCanRetry() {
        val gate = DeliveryGate(); var sent = false
        assertFalse(gate.deliver({ sent }, { throw SecurityException() }, { sent = true }))
        assertFalse(sent)
        assertTrue(gate.deliver({ sent }, {}, { sent = true }))
        assertFalse(gate.deliver({ sent }, { fail("duplicate") }, {}))
    }
    @Test fun concurrentEntryPointsDeliverOnlyOnce() {
        val gate = DeliveryGate(); var sent = false
        val count = AtomicInteger(); val start = CountDownLatch(1)
        val threads = (1..8).map { Thread {
            start.await()
            gate.deliver({ sent }, { count.incrementAndGet() }, { sent = true })
        }.also { it.start() } }
        start.countDown(); threads.forEach { it.join() }
        assertEquals(1, count.get())
    }
}
