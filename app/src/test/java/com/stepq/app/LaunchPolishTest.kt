package com.stepq.app

import com.stepq.app.data.DailySteps
import com.stepq.app.data.HistoryDay
import com.stepq.app.data.StepShare
import com.stepq.app.data.defaultAvatar
import com.stepq.app.ui.components.AvatarPart
import com.stepq.app.ui.home.chatDays
import com.stepq.app.ui.home.nextMilestone
import com.stepq.app.ui.home.streakStart
import com.stepq.app.ui.home.streakTier
import com.stepq.app.ui.home.timeLeftToday
import com.stepq.app.ui.home.versusLine
import com.stepq.app.ui.home.weekBars
import com.stepq.app.ui.home.weekLabel
import com.stepq.app.ui.home.weeksOfHistory
import com.stepq.app.ui.pro.coachLine
import com.stepq.app.ui.pro.insights
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

class LaunchPolishTest {
    private val today = LocalDate.of(2026, 12, 8) // a Tuesday

    // Avatar --------------------------------------------------------------------------------

    @Test fun maleAndFemaleGetNoBodyTab() {
        assertFalse(AvatarPart.Body in AvatarPart.tabsFor("male"))
        assertFalse(AvatarPart.Body in AvatarPart.tabsFor("female"))
        assertTrue(AvatarPart.Body in AvatarPart.tabsFor("non_binary"))
        assertTrue(AvatarPart.Body in AvatarPart.tabsFor(null))
    }

    @Test fun femaleFaceHasNoFacialHair() {
        assertEquals(listOf("Glasses"), AvatarPart.Face.choicesFor("female").map { it.label })
        assertEquals(listOf("Glasses", "Facial hair"), AvatarPart.Face.choicesFor("male").map { it.label })
        assertEquals(0, defaultAvatar("male").copy(facialHair = 2).forGender("female").facialHair)
        assertTrue(defaultAvatar("female").isFemale)
        assertFalse(defaultAvatar("male").isFemale)
    }

    // Week graph ----------------------------------------------------------------------------

    @Test fun earlierWeeksPageBack() {
        val days = listOf(
            DailySteps("me", "2026-12-01", 9000), // last Tuesday
            DailySteps("me", "2026-11-24", 4000), // two weeks back
        )
        assertEquals(listOf(0, 9000, 0, 0, 0, 0, 0), weekBars(days, today, 1))
        assertEquals(listOf(0, 4000, 0, 0, 0, 0, 0), weekBars(days, today, 2))
        assertEquals("This week", weekLabel(today, 0))
        assertEquals("Last week", weekLabel(today, 1))
        assertEquals("23 – 29 Nov", weekLabel(today, 2))
        assertEquals("26 Oct – 1 Nov", weekLabel(today, 6))
        val byDay = days.associate { LocalDate.parse(it.day) to it.steps }
        assertEquals(4, weeksOfHistory(byDay, today))
        assertEquals(10, weeksOfHistory(byDay + (today.minusWeeks(9) to 100), today))
    }

    // Streak chat ---------------------------------------------------------------------------

    @Test fun chatDaysMergeBothSidesAndMarkMilestones() {
        val shares = (0L..6L).map { StepShare("me", "a", today.minusDays(it).toString(), 5000 + it.toInt()) } +
            StepShare("a", "me", today.minusDays(1).toString(), 9000)
        val days = chatDays(shares, "a")
        assertEquals(today, days.first().day)
        assertEquals(7, days.first().streakDay)
        assertEquals(7, days.first().milestone)
        val yesterday = days[1]
        assertEquals(9000, yesterday.theirs)
        assertEquals(5001, yesterday.mine)
        assertEquals("Meera out-walked you by 3,999", versusLine(yesterday, "Meera"))
        assertEquals(3, days.first { it.streakDay == 3 }.milestone)
    }

    @Test fun streakTiersAndMilestones() {
        assertEquals("Warming up" to "🌱", streakTier(3))
        assertEquals("Centurions" to "💯", streakTier(104))
        assertEquals(7, nextMilestone(3))
        assertEquals(30, nextMilestone(14))
        assertNull(nextMilestone(1000))
        assertEquals(today.minusDays(11), streakStart(today, 12, sharedToday = true))
        assertEquals(today.minusDays(12), streakStart(today, 12, sharedToday = false))
        assertEquals("3h 15m", timeLeftToday(LocalDateTime.of(2026, 12, 8, 20, 45)))
        assertEquals("5m", timeLeftToday(LocalDateTime.of(2026, 12, 8, 23, 55)))
    }

    // Insights ------------------------------------------------------------------------------

    @Test fun insightsCompareRecordsAndRhythm() {
        // 14 days: last week averaged 5,000, this week 8,000 with every day at goal.
        val history = (0L..13L).map { back ->
            val d = today.minusDays(back)
            HistoryDay(d.toString(), steps = if (back < 7) 8000 + (if (d.dayOfWeek == DayOfWeek.SATURDAY) 4000 else 0) else 5000, goal = 8000, distanceM = 6000)
        }
        val i = insights(history, 8000, 7, today)
        assertEquals(8571, i.average)
        assertEquals(5000, i.previousAverage)
        assertEquals(71, i.trendPct)
        assertEquals(7, i.goalDays)
        assertEquals(7, i.goalStreak)
        assertEquals(DayOfWeek.SATURDAY, i.strongestDay)
        // Distance comes from steps (60,000 at 0.762 m), not the stored distance_m.
        assertEquals(45.72, i.km, 0.01)
        assertEquals("a marathon", i.landmark?.first?.name)
        assertEquals(60000, i.bestWeek)
        assertTrue(coachLine(i, 8000).startsWith("You've hit your goal 7 days running"))
    }

    @Test fun insightsWithNoData() {
        val i = insights(emptyList(), 8000, 30, today)
        assertEquals(0, i.average)
        assertNull(i.trendPct)
        assertNull(i.landmark)
        assertEquals(0, i.goalStreak)
        assertTrue(coachLine(i, 8000).startsWith("No steps"))
    }
}
