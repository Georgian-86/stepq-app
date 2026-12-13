package com.stepq.app.ui.first10k

import com.stepq.app.ui.first10k.First10k.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class First10kTest {
    @Test fun milestones() {
        assertEquals(2_500, First10k.nextMilestone(0))
        assertEquals(7_500, First10k.nextMilestone(6_240))
        assertEquals(10_000, First10k.nextMilestone(7_500))
        assertNull(First10k.nextMilestone(10_000))
        assertEquals(0, First10k.lastMilestone(2_499))
        assertEquals(5_000, First10k.lastMilestone(6_240))
        assertEquals(3_760, First10k.toGo(6_240))
        assertEquals(0, First10k.toGo(12_000))
        assertEquals("10K", First10k.milestoneLabel(10_000))
        assertEquals("2,500", First10k.milestoneLabel(2_500))
    }

    @Test fun waitsForSteps() {
        assertEquals(Decision.Wait, First10k.decide(loaded = false, failed = false, total = 0, lockSeen = false))
    }

    @Test fun locksUnder10k() {
        assertEquals(Decision.Lock, First10k.decide(loaded = true, failed = false, total = 9_999, lockSeen = false))
        assertEquals(Decision.Lock, First10k.decide(loaded = true, failed = false, total = 0, lockSeen = true))
    }

    @Test fun alreadyPastGoesStraightIn() {
        assertEquals(Decision.Open, First10k.decide(loaded = true, failed = false, total = 25_000, lockSeen = false))
    }

    @Test fun reachingItAfterTheLockCelebrates() {
        assertEquals(Decision.Celebrate, First10k.decide(loaded = true, failed = false, total = 10_000, lockSeen = true))
    }

    @Test fun offline() {
        // Never locked on this phone: let them in, as the rest of the app does offline.
        assertEquals(Decision.Open, First10k.decide(loaded = true, failed = true, total = 0, lockSeen = false))
        // Known to be locked: stay locked.
        assertEquals(Decision.Lock, First10k.decide(loaded = true, failed = true, total = 0, lockSeen = true))
    }
}
