package com.hzu.campus.data

/** Pure reminder rules, independent of Android services and wall-clock reads. */
object ReminderPolicy {
    fun due(slots: List<TimetableCache.Slot>, weekday: Int, week: Int,
            nowMinute: Int, lead: Int): List<TimetableCache.Slot> = slots.filter {
        it.weekday == weekday && week in it.weeks &&
            it.start in 1..12 && it.end in it.start..12 &&
            NextClass.PERIOD_START_MIN[it.start - 1] - nowMinute in 1..lead
    }.distinctBy { identity(it) }.sortedBy { it.start }

    fun identity(slot: TimetableCache.Slot): String = listOf(
        slot.id.ifBlank { slot.courseName }, slot.teacher, slot.weekday.toString(), slot.start.toString(),
        slot.end.toString()
    ).joinToString("|") { "${it.length}:$it" }
}

/** All entry points share this gate; failed deliveries remain retryable. */
class DeliveryGate {
    @Synchronized
    fun deliver(alreadySent: () -> Boolean, send: () -> Unit, markSent: () -> Unit): Boolean {
        if (alreadySent()) return false
        return try {
            send()
            markSent()
            true
        } catch (_: Exception) { false }
    }
}
