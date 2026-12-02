package com.hzu.campus.data

/** A single future wakeup, recalculated from current data after every delivery/edit. */
object ReminderPlan {
    data class Event(val key: String, val startsAt: Long, val notifyAt: Long)
    fun key(slot: TimetableCache.Slot, day: String) = "reminder_sent_${day}_" + ReminderPolicy.identity(slot)

    fun next(slots: List<TimetableCache.Slot>, termStart: String?, termWeeks: Int,
             lead: Int, now: Long, sent: (String) -> Boolean): Event? {
        val start = TermCalendar.parse(termStart) ?: return null
        if (termWeeks !in 1..30 || lead !in 1..30) return null
        return slots.flatMap { slot ->
            if (slot.weekday !in 1..7 || slot.start !in 1..12 || slot.end !in slot.start..12) emptyList()
            else slot.weeks.filter { it in 1..termWeeks }.map { week ->
                val day = start + ((week - 1) * 7L + slot.weekday - 1) * 86_400_000L
                val at = day + NextClass.PERIOD_START_MIN[slot.start - 1] * 60_000L
                Event(key(slot, TermCalendar.day(day)), at, at - lead * 60_000L)
            }
        }.filter { it.startsAt > now && !sent(it.key) }.minByOrNull { it.notifyAt }
    }
}

/** Serializes local course mutations with notification delivery, never network I/O. */
object CourseState { val lock = Any() }
