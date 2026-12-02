package com.hzu.campus.data

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * "下一节课"计算：给上课提醒和小组件共用。
 * 基于 PERIODS（与 H5 一致的湖州学院作息）+ 课表缓存。
 */
object NextClass {

    /** 与 app.js 的 PERIODS 严格一致（分钟数，2026-11-26 用户确认版） */
    val PERIOD_START_MIN = intArrayOf(
        8 * 60 + 15, 9 * 60, 10 * 60, 10 * 60 + 45, 11 * 60 + 30,
        13 * 60 + 30, 14 * 60 + 15, 15 * 60 + 15, 16 * 60,
        18 * 60, 18 * 60 + 45, 19 * 60 + 30
    )
    val PERIOD_END_MIN = intArrayOf(
        8 * 60 + 55, 9 * 60 + 40, 10 * 60 + 40, 11 * 60 + 25, 12 * 60 + 10,
        14 * 60 + 10, 14 * 60 + 55, 15 * 60 + 55, 16 * 60 + 40,
        18 * 60 + 40, 19 * 60 + 25, 20 * 60 + 10
    )

    data class Next(
        val courseName: String,
        val classroom: String,
        val startMinOfDay: Int,   // 今天几点几分上课（分钟数）
        val minutesUntil: Int,    // 还有多少分钟
        val period: Int
    )

    /** 找今天下一节课（含正在上的），找不到返回 null */
    fun find(cacheJson: String?, termStart: String?): Next? {
        if (!CredStore.termConfirmed) return null
        val cal = TermCalendar.calendar()
        val dow = when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.SUNDAY -> 7
            else -> cal.get(Calendar.DAY_OF_WEEK) - 1
        }
        val week = currentWeekOf(termStart)
        if (week !in 1..CredStore.termWeeks) return null
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)

        val slots = CourseData.parse(cacheJson).filter { it.weekday == dow && week in it.weeks }
        var best: Next? = null
        for (s in slots) {
            val startIdx = s.start - 1
            if (startIdx !in PERIOD_START_MIN.indices) continue
            val startMin = PERIOD_START_MIN[startIdx]
            // 正在上的也算（还剩多久下课）；已经过了结束时间的跳过
            val endIdx = (s.end - 1).coerceIn(0, PERIOD_END_MIN.size - 1)
            if (nowMin >= PERIOD_END_MIN[endIdx]) continue
            val until = startMin - nowMin
            if (best == null || startMin < best.startMinOfDay) {
                best = Next(s.courseName, s.classroom, startMin, until, s.start)
            }
        }
        return best
    }

    fun currentWeekOf(termStart: String?): Int = TermCalendar.week(termStart)
}
