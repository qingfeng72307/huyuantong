package com.hzu.campus

import com.hzu.campus.net.CxClient
import com.hzu.campus.net.scanCourses
import org.junit.Assert.*
import org.junit.Test

class WorkScanTest {
    private val courses = (1..12).map { CxClient.Course("course", it.toString(), "", "班课 $it", "") }

    @Test fun scansMoreThanEightAndDeduplicatesByClass() {
        val report = scanCourses(courses + courses) { listOf(CxClient.WorkItem(it.name, "作业", "未交")) }
        assertEquals(courses, report.completed.keys.toList())
        assertEquals("班课 12", report.completed[courses.last()]!!.single().courseName)
        assertNull(report.reason)
    }

    @Test fun unreadableCourseIsNotASuccessfulEmptyCourse() {
        val report = scanCourses(courses) {
            if (it == courses.first()) throw CxClient.CxException(CxClient.CxException.Kind.PARSE, "未识别")
            emptyList()
        }
        assertEquals(11, report.completed.size)
        assertFalse(report.completed.containsKey(courses.first()))
        assertTrue(report.completed[courses.last()]!!.isEmpty())
    }

    @Test fun accessLimitStopsRequestsAndPreservesCompletedResults() {
        val visited = mutableListOf<CxClient.Course>()
        val report = scanCourses(courses) {
            visited += it
            if (visited.size == 2) throw CxClient.CxException(CxClient.CxException.Kind.RATE_LIMIT, "请稍后再试")
            listOf(CxClient.WorkItem(it.name, "预习", "未交"))
        }
        assertEquals(courses.take(2), visited)
        assertEquals(12, report.courses.size)
        assertEquals("预习", report.completed.values.single().single().title)
        assertEquals("请稍后再试", report.reason)
    }
}
