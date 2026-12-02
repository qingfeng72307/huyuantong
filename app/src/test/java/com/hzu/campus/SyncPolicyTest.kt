package com.hzu.campus

import com.hzu.campus.data.*
import org.junit.Assert.*
import org.junit.Test

class SyncPolicyTest {
    @Test fun selectsSpringAndAutumnAcrossYearBoundary() {
        fun term(date: String) = SyncPolicy.term(TermCalendar.parse(date)!!)
        assertEquals(SyncPolicy.Term("2025", "3"), term("2026-01-31"))
        assertEquals(SyncPolicy.Term("2025", "12"), term("2026-02-01"))
        assertEquals(SyncPolicy.Term("2025", "12"), term("2026-07-31"))
        assertEquals(SyncPolicy.Term("2026", "3"), term("2026-08-01"))
    }
    @Test fun openOnlyModeNeverFetchesInBackground() {
        assertFalse(SyncPolicy.due(0, 0, 10_000, true))
        assertTrue(SyncPolicy.due(0, 9_999, 10_000, false))
    }
    @Test fun intervalUsesLastSuccessAndRecoversAfterClockRollback() {
        assertFalse(SyncPolicy.due(30, 1, 1_800_000, true))
        assertTrue(SyncPolicy.due(30, 1, 1_800_001, true))
        assertTrue(SyncPolicy.due(30, 0, 1, true))
        assertTrue(SyncPolicy.due(30, 1_000, 1, true))
    }
}
