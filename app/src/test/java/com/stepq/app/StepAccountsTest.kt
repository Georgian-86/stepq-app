package com.stepq.app

import com.stepq.app.health.HealthWindows
import com.stepq.app.health.StepAccounts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class StepAccountsTest {
    @Test fun firstAccountOnThePhoneCountsFromWhenItStarted() {
        assertEquals(mapOf("a" to 123L), StepAccounts.claim(emptyMap(), "a", 123L))
    }

    @Test fun laterAccountsCountFromWhenTheyFirstSignedIn() {
        val known = mapOf("a" to 0L)
        assertEquals(mapOf("a" to 0L, "b" to 500L), StepAccounts.claim(known, "b", 500L))
        // Signing in again doesn't move the start.
        assertEquals(known, StepAccounts.claim(known, "a", 900L))
    }

    private val today = LocalDate.of(2026, 11, 22)
    private val utc = ZoneOffset.UTC
    private fun ms(t: java.time.LocalDateTime) = t.toInstant(utc).toEpochMilli()

    @Test fun legacyAccountReadsTheWholeWeek() {
        val w = HealthWindows.of(today, 7, 0L, listOf(0L to null), utc)
        assertEquals(listOf(LocalDate.of(2026, 11, 16).atStartOfDay() to today.plusDays(1).atStartOfDay()), w.wholeDays)
        assertEquals(emptyList<Any>(), w.partial)
    }

    @Test fun accountThatStartedTodayOnlyReadsFromThatMoment() {
        val since = ms(today.atTime(14, 30))
        val w = HealthWindows.of(today, 7, since, listOf(since to null), utc)
        assertEquals(emptyList<Any>(), w.wholeDays)
        assertEquals(listOf(today.atTime(14, 30) to today.plusDays(1).atStartOfDay()), w.partial)
    }

    @Test fun connectingLaterSkipsWhatHealthConnectAlreadyHeld() {
        // Signed in three days ago, connected Health Connect today at 11:10.
        val w = HealthWindows.of(today, 7, ms(today.atTime(11, 10)), listOf(ms(today.minusDays(3).atTime(9, 0)) to null), utc)
        assertEquals(emptyList<Any>(), w.wholeDays)
        assertEquals(listOf(today.atTime(11, 10) to today.plusDays(1).atStartOfDay()), w.partial)
    }

    @Test fun timeWithAnotherAccountSignedInIsLeftOut() {
        // Signed in Wednesday 9:00, another account from Thursday 18:00 to Saturday 8:00, back since.
        val sessions = listOf(
            ms(today.minusDays(4).atTime(9, 0)) to ms(today.minusDays(3).atTime(18, 0)),
            ms(today.minusDays(1).atTime(8, 0)) to null,
        )
        val w = HealthWindows.of(today, 7, 0L, sessions, utc)
        assertEquals(listOf(today.atStartOfDay() to today.plusDays(1).atStartOfDay()), w.wholeDays)
        assertEquals(
            listOf(
                today.minusDays(4).atTime(9, 0) to today.minusDays(3).atStartOfDay(),
                today.minusDays(3).atStartOfDay() to today.minusDays(3).atTime(18, 0),
                today.minusDays(1).atTime(8, 0) to today.atStartOfDay(),
            ),
            w.partial,
        )
    }
}
