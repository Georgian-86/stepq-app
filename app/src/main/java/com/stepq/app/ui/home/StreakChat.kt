package com.stepq.app.ui.home

import com.stepq.app.data.Snap
import com.stepq.app.data.StepShare
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * One day in a streak chat: what I shared with my friend and what they shared with me.
 * [streakDay] is how many days in a row I had shared with them by then; [milestone] marks the
 * days that reached one of [STREAK_MILESTONES].
 */
data class ChatDay(
    val day: LocalDate,
    val mine: Int?,
    val theirs: Int?,
    val streakDay: Int = 0,
    val milestone: Int? = null,
    /** Snaps they sent me that day, oldest first. */
    val theirSnaps: List<Snap> = emptyList(),
    /** Snaps I sent them that day, oldest first. */
    val mySnaps: List<Snap> = emptyList(),
)

/** Snapchat-style milestones a streak celebrates on the day it reaches them. */
val STREAK_MILESTONES = listOf(3, 7, 14, 30, 50, 100, 150, 200, 365, 500, 1000)

/** The streak chat, newest day first, from shares and snaps in either direction. */
fun chatDays(shares: List<StepShare>, friendId: String, snaps: List<Snap> = emptyList()): List<ChatDay> {
    val mine = shares.filter { it.toUser == friendId }.associate { LocalDate.parse(it.day) to it.steps }
    val theirs = shares.filter { it.fromUser == friendId }.associate { LocalDate.parse(it.day) to it.steps }
    val sorted = snaps.sortedBy { it.createdAt }
    val mySnaps = sorted.filter { it.toUser == friendId }.groupBy { LocalDate.parse(it.day) }
    val theirSnaps = sorted.filter { it.fromUser == friendId }.groupBy { LocalDate.parse(it.day) }
    val days = (mine.keys + theirs.keys + mySnaps.keys + theirSnaps.keys).sortedDescending()
    // Days in a row I'd shared with them, counted oldest first.
    val run = mutableMapOf<LocalDate, Int>()
    mine.keys.sorted().forEach { d -> run[d] = (run[d.minusDays(1)] ?: 0) + 1 }
    return days.map { d ->
        val n = run[d] ?: 0
        ChatDay(
            d, mine[d], theirs[d], n, n.takeIf { it in STREAK_MILESTONES && mine[d] != null },
            theirSnaps = theirSnaps[d].orEmpty(), mySnaps = mySnaps[d].orEmpty(),
        )
    }
}

/** The next milestone above [streak], or null past the last one. */
fun nextMilestone(streak: Int): Int? = STREAK_MILESTONES.firstOrNull { it > streak }

/** A name and badge for how long a streak has gone, shown on the chat's header. */
fun streakTier(streak: Int): Pair<String, String> = when {
    streak >= 365 -> "Year of steps" to "🏔️"
    streak >= 100 -> "Centurions" to "💯"
    streak >= 30 -> "Month marchers" to "🏅"
    streak >= 7 -> "Week warriors" to "⚡"
    streak >= 3 -> "Warming up" to "🌱"
    streak > 0 -> "Just started" to "👟"
    else -> "No streak yet" to "👋"
}

/** Time left before midnight, as "5h 12m" or "38m": when an unshared streak ends. */
fun timeLeftToday(now: LocalDateTime): String {
    val left = Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay()).coerceAtLeast(Duration.ZERO)
    val h = left.toHours()
    val m = left.toMinutes() % 60
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}

/** Snapchat's ⌛ moment: the last four hours of the day with no share yet. */
fun endsSoon(now: LocalTime): Boolean = now.hour >= 20

/** The day the current streak began, or null without one. */
fun streakStart(today: LocalDate, streak: Int, sharedToday: Boolean): LocalDate? =
    if (streak <= 0) null else (if (sharedToday) today else today.minusDays(1)).minusDays((streak - 1).toLong())

/** "Today", "Yesterday", then "Mon 30 Nov". */
fun chatDayLabel(day: LocalDate, today: LocalDate): String = when (day) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> day.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.ENGLISH))
}

/** A line under a day both of us shared: who walked more, and by how much. */
fun versusLine(day: ChatDay, friendFirstName: String): String? {
    val a = day.mine ?: return null
    val b = day.theirs ?: return null
    return when {
        a == b -> "Dead heat"
        a > b -> "You out-walked $friendFirstName by ${com.stepq.app.ui.onboarding.formatSteps(a - b)}"
        else -> "$friendFirstName out-walked you by ${com.stepq.app.ui.onboarding.formatSteps(b - a)}"
    }
}

/** A snap's line under its title: "Tap to view", "Opened · 7:42 pm", "Delivered". */
fun snapStatus(snap: Snap, mine: Boolean): String {
    val opened = snap.openedAt?.let { clockTime(it) }
    return when {
        mine && opened != null -> "Opened · $opened"
        mine -> "Delivered · ${clockTime(snap.createdAt) ?: ""}".trimEnd(' ', '·')
        opened != null -> "Opened · $opened"
        else -> "Tap to view"
    }
}

/** "7:42 pm" in the phone's time zone, from a Postgres timestamp; null if it can't be read. */
fun clockTime(timestamp: String): String? = runCatching {
    java.time.OffsetDateTime.parse(timestamp.replace(' ', 'T'))
        .atZoneSameInstant(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH))
        .lowercase()
}.getOrNull()
