package com.stepq.app

import com.stepq.app.data.MyPlan
import com.stepq.app.data.retrying
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Loading my plan tries again before giving up, so one dropped request doesn't hide Pro. */
class PlanRetryTest {
    @Test fun secondTrySucceeds() = runBlocking {
        var tries = 0
        val result = retrying(listOf(0L, 0L)) {
            tries++
            if (tries == 1) error("offline") else MyPlan(plan = "pro", isPro = true)
        }
        assertEquals(2, tries)
        assertTrue(result.getOrThrow().isPro)
    }

    @Test fun givesUpAfterEveryTry() = runBlocking {
        var tries = 0
        val result = retrying(listOf(0L, 0L)) { tries++; error("offline") }
        assertEquals(3, tries)
        assertTrue(result.isFailure)
    }
}
