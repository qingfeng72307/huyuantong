package com.hzu.campus

import com.hzu.campus.data.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class TimetableDataTest {
    private val course = """{"courseName":"数学","weekday":1,"start":1,"end":2,"weeks":[1,3]}"""
    @Test fun dateValidationAndMondayNormalization() {
        assertNull(TermCalendar.parse("2026-02-30"))
        assertNull(TermCalendar.parse("2026-2-02"))
        assertNull(TermCalendar.parse("2026-02-02suffix"))
        assertEquals("2026-09-07", TermCalendar.monday("2026-09-13"))
    }
    @Test fun weekBoundariesBeforeAndAfterTerm() {
        val start = "2026-09-07"
        assertEquals(0, TermCalendar.week(null))
        assertEquals(0, TermCalendar.week(start, TermCalendar.parse("2026-09-06")!!))
        assertEquals(-1, TermCalendar.week(start, TermCalendar.parse("2026-08-30")!!))
        assertEquals(1, TermCalendar.week(start, TermCalendar.parse("2026-09-13")!!))
        assertEquals(2, TermCalendar.week(start, TermCalendar.parse("2026-09-14")!!))
    }
    @Test fun computationUsesCampusTimeEvenWhenDeviceTravels() {
        val original = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/Los_Angeles"))
            assertEquals(2, TermCalendar.week("2026-09-07", TermCalendar.parse("2026-09-14")!!))
        } finally { java.util.TimeZone.setDefault(original) }
    }
    @Test fun refreshingOfficialDataPreservesCustomAndMetadata() {
        val official = """{"semester":"2026-3","student":{"name":"测试"},"slots":[$course]}"""
        val combined = CourseData.compose(official, "[$course]")
        assertEquals(2, CourseData.parse(combined).size)
        assertEquals("2026-3", Json.parseToJsonElement(combined).jsonObject["semester"]!!.jsonPrimitive.content)
        assertEquals(1, CourseData.parse(CourseData.compose("""{"slots":[]}""", "[$course]")).size)
    }
    @Test fun deletingLastCustomCourseClearsWidgetData() {
        assertEquals(1, CourseData.parse(CourseData.compose(null, "[$course]")).size)
        assertTrue(CourseData.parse(CourseData.compose(null, "[]")).isEmpty())
    }
    @Test fun legacyMixedCacheDoesNotResurrectDeletedCustomCourses() {
        val official = course.dropLast(1) + ",\"courseCode\":\"MATH\"}"
        val legacy = """{"customUpdated":1,"slots":[$official,$course]}"""
        val migrated = CourseData.migrateOfficial(legacy, "[$course]")
        assertEquals(1, CourseData.parse(CourseData.compose(migrated, "[]")).size)
        assertEquals(2, CourseData.parse(CourseData.compose(migrated, "[$course]")).size)
    }
    @Test fun migrationPreservesLegacyOfficialRowsWithoutCourseCode() {
        val custom = course.replace("数学", "手动课程")
        val legacy = """{"customUpdated":1,"slots":[$course,$custom]}"""
        val migrated = CourseData.migrateOfficial(legacy, "[$custom]")
        assertEquals("数学", CourseData.parse(migrated).single().courseName)
        assertEquals(2, CourseData.parse(CourseData.migrateOfficial(legacy, "[]")).size)
    }
    @Test fun malformedRowDoesNotHideOtherCourses() {
        assertEquals(1, CourseData.parse("""{"slots":[null,{},$course,{"start":13}]}""").size)
        assertTrue(CourseData.parse("broken").isEmpty())
    }
}
