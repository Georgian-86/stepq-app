package com.stepq.app

import com.stepq.app.health.StepLedger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class StepLedgerTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val mon = LocalDate.of(2026, 11, 2)
    private val tue = mon.plusDays(1)
    private val boot = at(mon.minusDays(3), 8, 0)

    private fun at(day: LocalDate, h: Int, m: Int = 0) = day.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
    private fun StepLedger.read(counter: Long, nowMs: Long, bootMs: Long = boot, bootCount: Int? = 7) =
        record(counter, bootMs, nowMs, zone, bootCount = bootCount)

    @Test fun firstReadingOnlySetsTheBaseline() {
        val l = StepLedger().read(5_000, at(mon, 9))
        assertNull(l.days[mon.toString()]?.takeIf { it > 0 })
        assertEquals(5_000L, l.lastValue)
    }

    @Test fun addsStepsSinceLastReading() {
        val l = StepLedger().read(5_000, at(mon, 9)).read(6_200, at(mon, 10)).read(7_000, at(mon, 11))
        assertEquals(2_000, l.days[mon.toString()])
    }

    /** The first reported bug: evening steps showed up the next morning, before any walking. */
    @Test fun eveningStepsStayOnTheEvening() {
        val l = StepLedger()
            .read(10_000, at(mon, 18))
            .read(16_000, at(mon, 23, 45)) // the late-evening reading
            .read(16_300, at(tue, 8, 30)) // a short walk to the metro
        assertEquals(6_000, l.days[mon.toString()])
        // After the late-evening reading, the gap is the new day's: the walk to the metro.
        assertEquals(300, l.days[tue.toString()])
    }

    /**
     * The tester's report: readings a day apart (the background reading held back by the
     * phone) put half of yesterday's steps on today. Today starts at 0 at midnight.
     */
    @Test fun yesterdaysStepsNeverCountToday() {
        val l = StepLedger().read(1_000, at(mon, 12)).read(9_000, at(tue, 12))
        assertEquals(8_000, l.days[mon.toString()])
        assertEquals(0, l.days[tue.toString()])
    }

    @Test fun anOvernightGapStaysOnTheEvening() {
        val l = StepLedger().read(1_000, at(mon, 18)).read(6_000, at(tue, 8))
        assertEquals(5_000, l.days[mon.toString()])
        assertEquals(0, l.days[tue.toString()])
    }

    @Test fun todayCountsFromItsFirstReading() {
        val l = StepLedger().read(1_000, at(mon, 18)).read(6_000, at(tue, 8)).read(6_900, at(tue, 9))
        assertEquals(900, l.days[tue.toString()])
    }

    @Test fun aGapFromTheLastHalfHourGoesToTheNewDay() {
        assertEquals(tue, StepLedger.dayFor(at(mon, 23, 30), at(tue, 0, 30), zone))
        assertEquals(mon, StepLedger.dayFor(at(mon, 23, 29), at(tue, 0, 30), zone))
        // Days apart: still the day it started.
        assertEquals(mon, StepLedger.dayFor(at(mon, 23, 45), at(tue.plusDays(1), 9), zone))
    }

    @Test fun midnightReadingIsLateInTheEvening() {
        val now = mon.atTime(9, 0).atZone(zone)
        assertEquals(mon.atTime(23, 45).atZone(zone), com.stepq.app.health.MidnightReading.nextTime(now))
        val after = mon.atTime(23, 46).atZone(zone)
        assertEquals(tue.atTime(23, 45).atZone(zone), com.stepq.app.health.MidnightReading.nextTime(after))
        assertEquals(false, com.stepq.app.health.MidnightReading.AT.isBefore(StepLedger.LATE_EVENING))
    }

    @Test fun rebootRestartsTheCounter() {
        val l = StepLedger().read(100, at(mon, 9)).read(9_000, at(mon, 12))
            .read(300, at(mon, 14), bootMs = at(mon, 13), bootCount = 8)
        assertEquals(9_200, l.days[mon.toString()])
    }

    @Test fun counterGoingBackwardsCountsAsReboot() {
        val l = StepLedger().read(8_000, at(mon, 9)).read(8_500, at(mon, 10)).read(200, at(mon, 11))
        assertEquals(700, l.days[mon.toString()])
    }

    /** The network correcting the clock moves "boot time"; that is not a reboot. */
    @Test fun clockCorrectionIsNotAReboot() {
        val counter = 52_000L // steps since the phone was switched on, days ago
        val noBootCount = StepLedger().read(counter, at(mon, 9), bootCount = null)
            .read(counter + 150, at(mon, 9, 20), bootMs = boot + 5 * 60_000, bootCount = null)
        assertEquals(150, noBootCount.days[mon.toString()])
        val withBootCount = StepLedger().read(counter, at(mon, 9))
            .read(counter + 150, at(mon, 9, 20), bootMs = boot + 5 * 60_000)
        assertEquals(150, withBootCount.days[mon.toString()])
    }

    @Test fun impossibleJumpsAreCapped() {
        // 50,000 steps in 10 minutes can't be walking.
        val l = StepLedger().read(1_000, at(mon, 9)).read(51_000, at(mon, 9, 10))
        assertEquals(StepLedger.plausibleMax(at(mon, 9), at(mon, 9, 10)).toInt(), l.days[mon.toString()])
    }

    @Test fun oldLedgersWithoutTimesStillCount() {
        val old = StepLedger(lastValue = 1_000, bootTimeMs = boot, days = mapOf(mon.toString() to 1_000))
        assertEquals(1_500, old.read(1_500, at(mon, 10)).days[mon.toString()])
    }

    @Test fun dropsOldDays() {
        var l = StepLedger().read(0, at(mon, 9))
        for (i in 1..20) l = l.read(i * 100L, at(mon.plusDays(i.toLong()), 9))
        assertEquals(14, l.days.size)
    }
}
