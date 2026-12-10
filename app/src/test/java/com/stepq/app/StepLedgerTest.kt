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

    /** The reported bug: evening steps showed up the next morning, before any walking. */
    @Test fun eveningStepsStayOnTheEvening() {
        val l = StepLedger()
            .read(10_000, at(mon, 18))
            .read(16_000, at(mon, 23, 45)) // the background reading late in the evening
            .read(16_300, at(tue, 8, 30)) // a short walk to the metro
        // The 300 overnight steps are shared by time: 15 minutes of the 8¾ hours were Monday.
        val mondayShare = Math.round(300 * 15 / 525.0).toInt()
        assertEquals(6_000 + mondayShare, l.days[mon.toString()])
        assertEquals(300 - mondayShare, l.days[tue.toString()])
    }

    @Test fun aGapOverMidnightIsSharedByTime() {
        // 23:30 to 00:30: half the hour on each day.
        val l = StepLedger().read(1_000, at(mon, 23, 30)).read(1_600, at(tue, 0, 30))
        assertEquals(300, l.days[mon.toString()])
        assertEquals(300, l.days[tue.toString()])
    }

    @Test fun splitKeepsEveryStep() {
        val split = StepLedger.split(1_001, at(mon, 20), at(tue, 9), zone)
        assertEquals(1_001L, split.values.sum())
        assertEquals(setOf(mon, tue), split.keys)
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
