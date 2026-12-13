package com.stepq.app.ui.first10k

import android.content.Context

/**
 * The First 10K lock (Figma A11a/A11b): after sign-up, StepQ shows only the First 10K screen
 * until the account has walked 10,000 steps in total. Home, friends, challenges and QRuns
 * open after that, and stay open.
 */
object First10k {
    const val TARGET = 10_000

    /** The dots on A11a. Each one gets a cheer from Piko when it's passed. */
    val MILESTONES = listOf(2_500, 5_000, 7_500, TARGET)

    fun toGo(total: Int): Int = (TARGET - total).coerceAtLeast(0)

    /** The next dot still ahead, or null once 10K is reached. */
    fun nextMilestone(total: Int): Int? = MILESTONES.firstOrNull { it > total }

    /** The biggest dot already passed, or 0. */
    fun lastMilestone(total: Int): Int = MILESTONES.lastOrNull { it <= total } ?: 0

    /** "2,500", "5,000", "7,500", then "10K" for the last one, as on the design. */
    fun milestoneLabel(m: Int): String = if (m == TARGET) "10K" else "%,d".format(java.util.Locale.US, m)

    /** What the shell does with what it knows so far. */
    enum class Decision {
        /** Steps are still loading: show the loading screen, never the tabs. */
        Wait,

        /** Under 10,000: the First 10K screen and no tab bar. */
        Lock,

        /** Already past 10,000 (or never seen locked and offline): straight to the tabs. */
        Open,

        /** Just reached 10,000 after being locked: A11b, then the tabs. */
        Celebrate,
    }

    /**
     * [loaded] is false until Home's data (from the phone's cache or the server) arrives.
     * [failed] means it couldn't load at all. [lockSeen] is whether this account has been
     * shown the lock on this phone. Someone who was already past 10K when this shipped goes
     * straight in without the celebration; someone who couldn't load and was never locked is
     * let in, as the rest of the app does when offline.
     */
    fun decide(loaded: Boolean, failed: Boolean, total: Int, lockSeen: Boolean): Decision = when {
        !loaded -> Decision.Wait
        failed -> if (lockSeen) Decision.Lock else Decision.Open
        total >= TARGET -> if (lockSeen) Decision.Celebrate else Decision.Open
        else -> Decision.Lock
    }
}

/** What the phone remembers about each account's First 10K, so the lock is decided instantly. */
class First10kStore(context: Context) {
    private val prefs = context.getSharedPreferences("first10k", Context.MODE_PRIVATE)

    fun unlocked(userId: String): Boolean = prefs.getBoolean("unlocked_$userId", false)
    fun setUnlocked(userId: String) = prefs.edit().putBoolean("unlocked_$userId", true).apply()

    fun lockSeen(userId: String): Boolean = prefs.getBoolean("lock_seen_$userId", false)
    fun setLockSeen(userId: String) = prefs.edit().putBoolean("lock_seen_$userId", true).apply()

    /** The last milestone Piko cheered for; -1 before the lock was first shown. */
    fun cheered(userId: String): Int = prefs.getInt("cheered_$userId", -1)
    fun setCheered(userId: String, milestone: Int) = prefs.edit().putInt("cheered_$userId", milestone).apply()
}
