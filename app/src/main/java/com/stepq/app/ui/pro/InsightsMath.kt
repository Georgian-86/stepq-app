package com.stepq.app.ui.pro

import com.stepq.app.data.HistoryDay
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.roundToInt

/** A landmark to measure distance walked against, Steps-app style. */
data class Landmark(val name: String, val km: Double, val emoji: String)

/** From short to long, so the biggest one walked so far is the most impressive true line. */
val LANDMARKS = listOf(
    Landmark("Marine Drive, end to end", 3.6, "🌊"),
    Landmark("a half marathon", 21.1, "🏃"),
    Landmark("a marathon", 42.2, "🏅"),
    Landmark("Mumbai to Pune", 150.0, "🚆"),
    Landmark("Delhi to Agra", 233.0, "🕌"),
    Landmark("Bengaluru to Chennai", 346.0, "🛣️"),
    Landmark("Mumbai to Goa", 590.0, "🏖️"),
    Landmark("Delhi to Mumbai", 1400.0, "✈️"),
    Landmark("Kashmir to Kanyakumari", 3600.0, "🇮🇳"),
)

/** Everything the Insights page shows for one range of days ([span]), up to [today]. */
data class Insights(
    val span: Int,
    val average: Int,
    /** Average of the [span] days before, when there's data for them; null otherwise. */
    val previousAverage: Int?,
    val total: Int,
    val km: Double,
    val goalDays: Int,
    val activeDays: Int,
    val best: HistoryDay?,
    /** Best 7 days in a row by steps, ending on [bestWeekEnd]. */
    val bestWeek: Int,
    val bestWeekEnd: LocalDate?,
    /** Days in a row at goal up to today (or yesterday, if today isn't there yet). */
    val goalStreak: Int,
    val longestGoalStreak: Int,
    /** Average steps for Monday..Sunday over the range. */
    val byWeekday: List<Int>,
    val strongestDay: DayOfWeek?,
    val quietestDay: DayOfWeek?,
    /** Weekend average minus weekday average, as a share of the weekday average. */
    val weekendLift: Double?,
    val landmark: Pair<Landmark, Double>?,
    /** Steps a year at this range's average. */
    val yearPace: Long,
    val kcal: Int,
) {
    /** Change against the previous range, as a percentage, or null without one. */
    val trendPct: Int? get() = previousAverage?.takeIf { it > 0 }?.let { ((average - it) * 100.0 / it).roundToInt() }
}

fun insights(history: List<HistoryDay>, goal: Int, span: Int, today: LocalDate): Insights {
    val byDay = history.associateBy { LocalDate.parse(it.day) }
    val from = today.minusDays((span - 1).toLong())
    val days = (0 until span).map { from.plusDays(it.toLong()) }
    val current = days.mapNotNull { byDay[it] }
    val prevDays = (1..span).map { from.minusDays(it.toLong()) }
    val prev = prevDays.mapNotNull { byDay[it] }
    val goalOf = { d: HistoryDay -> d.goal ?: goal }
    val total = current.sumOf { it.steps }
    val km = com.stepq.app.data.stepsToKm(current.sumOf { it.steps })

    // Best rolling 7 days within the range.
    var bestWeek = 0
    var bestWeekEnd: LocalDate? = null
    if (span >= 7) {
        for (i in 6 until days.size) {
            val sum = (i - 6..i).sumOf { byDay[days[it]]?.steps ?: 0 }
            if (sum > bestWeek) {
                bestWeek = sum
                bestWeekEnd = days[i]
            }
        }
    }

    // Goal streaks over every day we have.
    val hit = { d: LocalDate -> byDay[d]?.let { it.steps >= goalOf(it) } == true }
    var streakStart = if (hit(today)) today else today.minusDays(1)
    var goalStreak = 0
    while (hit(streakStart) && goalStreak < 1000) {
        goalStreak++
        streakStart = streakStart.minusDays(1)
    }
    var longest = 0
    var run = 0
    byDay.keys.sorted().let { sorted ->
        var last: LocalDate? = null
        sorted.forEach { d ->
            run = if (hit(d)) (if (last != null && last!!.plusDays(1) == d) run + 1 else 1) else 0
            last = if (hit(d)) d else null
            longest = maxOf(longest, run)
        }
    }

    val byWeekday = DayOfWeek.entries.map { dow ->
        val rows = days.filter { it.dayOfWeek == dow }.map { byDay[it]?.steps ?: 0 }
        if (rows.isEmpty()) 0 else rows.average().roundToInt()
    }
    val withData = DayOfWeek.entries.filter { dow -> days.any { it.dayOfWeek == dow && (byDay[it]?.steps ?: 0) > 0 } }
    val strongest = withData.maxByOrNull { byWeekday[it.ordinal] }
    val quietest = withData.minByOrNull { byWeekday[it.ordinal] }?.takeIf { it != strongest }
    val weekdayAvg = byWeekday.take(5).average()
    val weekendAvg = byWeekday.drop(5).average()
    val lift = if (span >= 7 && weekdayAvg > 0) (weekendAvg - weekdayAvg) / weekdayAvg else null

    val landmark = LANDMARKS.lastOrNull { it.km <= km }?.let { it to km / it.km }
    val average = if (span > 0) total / span else 0
    return Insights(
        span = span,
        average = average,
        previousAverage = if (prev.isEmpty()) null else prev.sumOf { it.steps } / span,
        total = total,
        km = km,
        goalDays = current.count { it.steps >= goalOf(it) },
        activeDays = current.count { it.steps > 0 },
        best = current.maxByOrNull { it.steps }?.takeIf { it.steps > 0 },
        bestWeek = bestWeek,
        bestWeekEnd = bestWeekEnd,
        goalStreak = goalStreak,
        longestGoalStreak = longest,
        byWeekday = byWeekday,
        strongestDay = strongest,
        quietestDay = quietest,
        weekendLift = lift,
        landmark = landmark,
        yearPace = average.toLong() * 365,
        kcal = (total * 0.04).roundToInt(),
    )
}

/** One friendly, true sentence to act on, from the range's numbers. */
fun coachLine(i: Insights, goal: Int): String = when {
    i.activeDays == 0 -> "No steps in this range yet. A 10-minute walk is about 1,000 steps."
    i.goalStreak >= 3 -> "You've hit your goal ${i.goalStreak} days running. Tomorrow makes ${i.goalStreak + 1}."
    (i.trendPct ?: 0) >= 10 -> "You're up ${i.trendPct}% on the ${periodName(i.span)} before."
    i.quietestDay != null && i.strongestDay != null ->
        "${dayName(i.quietestDay)}s are your quietest. A walk after lunch on ${dayName(i.quietestDay)} adds about ${formatK(goal / 4)} steps."
    i.average < goal -> "You average ${formatK(goal - i.average)} steps under your goal. Two short walks a day close it."
    else -> "You're averaging above your goal. Try raising it by 500 steps."
}

/** "Saturday is your strongest day. Weekends are 14% above weekdays." Null without data. */
fun weekRhythmLine(i: Insights): String? {
    val parts = mutableListOf<String>()
    i.strongestDay?.let { parts += "${dayName(it)} is your strongest day." }
    i.weekendLift?.let { l ->
        val pct = kotlin.math.abs((l * 100).toInt())
        if (pct != 0) parts += "Weekends are $pct% ${if (l > 0) "above" else "below"} weekdays."
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" ")
}

fun dayName(d: DayOfWeek): String = d.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)

fun periodName(span: Int): String = when (span) {
    7 -> "week"
    30 -> "30 days"
    90 -> "90 days"
    else -> "year"
}

private fun formatK(n: Int): String = com.stepq.app.ui.onboarding.formatSteps(n.coerceAtLeast(0))
