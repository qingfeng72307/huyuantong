package com.hzu.campus.data

import kotlinx.serialization.json.*

/**
 * 课表缓存：把同步到的课表存成 JSON，供小组件离线读取。
 * 存的是 Bridge 输出的 UI JSON（含 weeks 展开数组），解析简单。
 */
object TimetableCache {

    data class Slot(
        val courseName: String,
        val teacher: String,
        val classroom: String,
        val weekday: Int,
        val start: Int,
        val end: Int,
        val weeks: List<Int>,
        val note: String = "",
        val id: String = ""
    )

    /** Only a successful official fetch advances the synchronization timestamp. */
    @Synchronized
    fun save(json: String) {
        CredStore.timetableCache = json
        CredStore.timetableCacheAt = System.currentTimeMillis()
    }

    fun combined(): String = CourseData.compose(CredStore.timetableCache, CredStore.customCourses)

    fun load(): Pair<List<Slot>, Long> = CourseData.parse(combined()) to CredStore.timetableCacheAt

    fun slotsForDay(weekday: Int, week: Int): List<Slot> = load().first
        .filter { CredStore.termConfirmed && week in 1..CredStore.termWeeks && it.weekday == weekday && week in it.weeks }.sortedBy { it.start }

    fun currentWeek(termStart: String?): Int =
        if (CredStore.termConfirmed) TermCalendar.week(termStart) else 0
}
