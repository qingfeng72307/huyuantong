package com.hzu.campus.data

import java.text.SimpleDateFormat
import java.text.ParsePosition
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** Campus wall time, independent of the phone's travel timezone and DST. */
object TermCalendar {
    val zone: TimeZone get() = TimeZone.getTimeZone("Asia/Shanghai")
    fun calendar(now: Long = System.currentTimeMillis()): Calendar =
        Calendar.getInstance(zone).apply { timeInMillis = now }
    private fun format() = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply {
        timeZone = zone; isLenient = false
    }
    fun parse(date: String?): Long? {
        if (date == null || !date.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) return null
        val pos = ParsePosition(0)
        return format().parse(date, pos)?.time?.takeIf { pos.index == date.length }
    }
    fun day(now: Long) = format().format(java.util.Date(now))
    fun monday(date: String): String {
        val cal = calendar(requireNotNull(parse(date)) { "请输入有效的开学日期" })
        cal.add(Calendar.DAY_OF_MONTH, -((cal.get(Calendar.DAY_OF_WEEK) + 5) % 7))
        return day(cal.timeInMillis)
    }
    fun week(start: String?, now: Long = System.currentTimeMillis()): Int {
        val first = parse(start) ?: return 0
        val today = parse(day(now)) ?: return 0
        return Math.floorDiv(today - first, 7 * 86_400_000L).toInt() + 1
    }
}
