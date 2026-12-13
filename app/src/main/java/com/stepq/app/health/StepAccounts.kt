package com.stepq.app.health

import android.content.Context
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Which StepQ accounts have counted steps on this phone, and from when.
 *
 * The phone's step counter and Health Connect belong to the phone, not to a StepQ account, and
 * hold steps walked before StepQ was set up. Every account counts from the moment it first
 * counted steps here: nothing walked before that, by them or by anyone else on the phone, is
 * added. (Accounts set up before this rule may still have 0, "everything", stored; they keep it.)
 *
 * Health Connect also counts from the moment it was connected ([healthConnectSince]), so
 * connecting it later doesn't pull in the weeks it already holds.
 */
class StepAccounts(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("step_accounts", Context.MODE_PRIVATE)

    /** When [userId] started counting on this phone, in epoch ms. 0 means all steps count. */
    @Synchronized
    fun since(userId: String, nowMs: Long = System.currentTimeMillis()): Long {
        val known = prefs.all.mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }.toMap()
        val claimed = claim(known, userId, nowMs)
        if (userId !in known) prefs.edit().putLong(userId, claimed.getValue(userId)).apply()
        return claimed.getValue(userId)
    }

    /** Whether no account other than [userId] has counted steps on this phone. */
    fun noOtherAccount(userId: String): Boolean = prefs.all.keys.none { it != userId }

    /** Whether [userId] has counted steps on this phone before. */
    fun knows(userId: String): Boolean = prefs.contains(userId)

    /**
     * When [userId] connected Health Connect on this phone, in epoch ms, recorded the first time
     * it is asked for. [alreadyReading] means the account was reading Health Connect before
     * this was kept (an earlier version): it keeps what it had, from [since].
     */
    @Synchronized
    fun healthConnectSince(userId: String, alreadyReading: Boolean, nowMs: Long = System.currentTimeMillis()): Long {
        val key = "$HC_PREFIX$userId"
        if (sources.contains(key)) return sources.getLong(key, nowMs)
        val start = if (alreadyReading) since(userId, nowMs) else nowMs
        sources.edit().putLong(key, start).apply()
        return start
    }

    private val sources = context.applicationContext.getSharedPreferences("step_sources", Context.MODE_PRIVATE)

    companion object {
        private const val HC_PREFIX = "hc_"

        /** Adds [userId] to [known], counting from [nowMs]. Accounts already known keep their start. */
        fun claim(known: Map<String, Long>, userId: String, nowMs: Long): Map<String, Long> =
            if (userId in known) known else known + (userId to nowMs)
    }
}

/**
 * The Health Connect ranges to read for the last [days] days when the account only counts
 * from [sinceMs]: whole days from [wholeDaysFrom], plus [partial] for the day it started
 * (from the moment it started to midnight). Days before that are left out, so they read as 0.
 */
data class HealthWindows(
    val wholeDaysFrom: LocalDateTime?,
    val end: LocalDateTime,
    val partial: Pair<LocalDateTime, LocalDateTime>?,
) {
    companion object {
        fun of(today: LocalDate, days: Int, sinceMs: Long, zone: ZoneId = ZoneId.systemDefault()): HealthWindows {
            val start = today.minusDays((days - 1).toLong()).atStartOfDay()
            val end = today.plusDays(1).atStartOfDay()
            val since = Instant.ofEpochMilli(sinceMs).atZone(zone).toLocalDateTime()
            if (!since.isAfter(start)) return HealthWindows(start, end, null)
            if (!since.isBefore(end)) return HealthWindows(null, end, null)
            val nextMidnight = since.toLocalDate().plusDays(1).atStartOfDay()
            return HealthWindows(
                wholeDaysFrom = nextMidnight.takeIf { it.isBefore(end) },
                end = end,
                partial = since to nextMidnight,
            )
        }
    }
}
