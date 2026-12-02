package com.hzu.campus.data

import java.util.Calendar

object SyncPolicy {
    data class Term(val year: String, val code: String)
    fun term(now: Long): Term {
        val cal = TermCalendar.calendar(now)
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH) + 1
        return Term((if (month >= 8) year else year - 1).toString(), if (month >= 8 || month == 1) "3" else "12")
    }
    fun due(intervalMin: Int, lastSuccess: Long, now: Long, background: Boolean): Boolean {
        if (intervalMin == 0) return !background
        return lastSuccess <= 0 || now < lastSuccess || now - lastSuccess >= intervalMin * 60_000L
    }
}
