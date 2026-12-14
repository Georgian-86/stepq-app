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

    /**
     * When each account was the one signed in on this phone: (start, end) in epoch ms, end null
     * while it still is. Steps only count inside these, so time spent logged out, or with
     * another account signed in, never goes to anyone.
     */
    private val sessions = context.applicationContext.getSharedPreferences("step_sessions", Context.MODE_PRIVATE)

    /** [userId]'s signed-in periods on this phone, oldest first. */
    fun sessions(userId: String): List<Pair<Long, Long?>> = parse(sessions.getString("$SESSION_PREFIX$userId", null))

    /**
     * [userId] is counting steps now. Ends any other account's period and starts one for
     * [userId] if it wasn't already in one. Returns true when a new period started after an
     * earlier one ended, so a running counter must start again from here. An account seen for
     * the first time starts its first period at [startMs] (when it started counting here).
     */
    @Synchronized
    fun activate(userId: String, startMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
        val edit = sessions.edit()
        for ((key, value) in sessions.all) {
            if (!key.startsWith(SESSION_PREFIX) || key == "$SESSION_PREFIX$userId") continue
            val closed = close(parse(value as? String), nowMs)
            edit.putString(key, format(closed))
        }
        val mine = sessions(userId)
        val restarted = mine.isNotEmpty() && mine.last().second != null
        val updated = when {
            mine.isEmpty() -> listOf(startMs to null)
            restarted -> mine + (nowMs to null)
            else -> mine
        }
        edit.putString("$SESSION_PREFIX$userId", format(updated.takeLast(MAX_SESSIONS))).apply()
        return restarted
    }

    /** Nobody is signed in any more (log-out): every open period ends now. */
    @Synchronized
    fun deactivate(nowMs: Long = System.currentTimeMillis()) {
        val edit = sessions.edit()
        for ((key, value) in sessions.all) {
            if (key.startsWith(SESSION_PREFIX)) edit.putString(key, format(close(parse(value as? String), nowMs)))
        }
        edit.apply()
    }

    companion object {
        private const val HC_PREFIX = "hc_"
        private const val SESSION_PREFIX = "s_"
        private const val MAX_SESSIONS = 50

        private fun close(list: List<Pair<Long, Long?>>, nowMs: Long) =
            list.map { (a, b) -> a to (b ?: maxOf(a, nowMs)) }

        private fun parse(raw: String?): List<Pair<Long, Long?>> =
            raw.orEmpty().split(';').mapNotNull { e ->
                val parts = e.split('-')
                if (parts.size != 2) return@mapNotNull null
                val a = parts[0].toLongOrNull() ?: return@mapNotNull null
                a to parts[1].toLongOrNull()
            }

        private fun format(list: List<Pair<Long, Long?>>) =
            list.joinToString(";") { (a, b) -> "$a-${b ?: ""}" }

        /** Adds [userId] to [known], counting from [nowMs]. Accounts already known keep their start. */
        fun claim(known: Map<String, Long>, userId: String, nowMs: Long): Map<String, Long> =
            if (userId in known) known else known + (userId to nowMs)
    }
}

/**
 * The Health Connect ranges to read for the last [days] days, given when the account was
 * signed in on this phone ([sessions], end null for "still") and when it connected Health
 * Connect ([sinceMs]). Whole days go in [wholeDays] (read a day at a time); the rest, parts of
 * a day, in [partial]. Anything outside reads as 0.
 */
data class HealthWindows(
    val wholeDays: List<Pair<LocalDateTime, LocalDateTime>>,
    val partial: List<Pair<LocalDateTime, LocalDateTime>>,
) {
    companion object {
        fun of(
            today: LocalDate,
            days: Int,
            sinceMs: Long,
            sessions: List<Pair<Long, Long?>> = listOf(0L to null),
            zone: ZoneId = ZoneId.systemDefault(),
        ): HealthWindows {
            val start = today.minusDays((days - 1).toLong()).atStartOfDay()
            val end = today.plusDays(1).atStartOfDay()
            fun local(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDateTime()
            // Each signed-in period, cut to the days asked for and to after the connection.
            val ranges = sessions.mapNotNull { (a, b) ->
                val from = maxOf(local(maxOf(a, sinceMs)), start)
                val to = minOf(b?.let(::local) ?: end, end)
                (from to to).takeIf { to.isAfter(from) }
            }.sortedBy { it.first }
            // Merge overlaps, so no step is read twice.
            val merged = mutableListOf<Pair<LocalDateTime, LocalDateTime>>()
            for (r in ranges) {
                val last = merged.lastOrNull()
                if (last != null && !r.first.isAfter(last.second)) merged[merged.size - 1] = last.first to maxOf(last.second, r.second)
                else merged += r
            }
            val whole = mutableListOf<Pair<LocalDateTime, LocalDateTime>>()
            val partial = mutableListOf<Pair<LocalDateTime, LocalDateTime>>()
            for ((from, to) in merged) {
                val firstMidnight = if (from == from.toLocalDate().atStartOfDay()) from else from.toLocalDate().plusDays(1).atStartOfDay()
                val lastMidnight = to.toLocalDate().atStartOfDay()
                if (!firstMidnight.isBefore(lastMidnight)) {
                    // No whole day inside: at most two pieces, split at midnight.
                    if (from.toLocalDate() == to.toLocalDate() || to == lastMidnight) partial += from to to
                    else { partial += from to lastMidnight; partial += lastMidnight to to }
                    continue
                }
                if (from.isBefore(firstMidnight)) partial += from to firstMidnight
                whole += firstMidnight to lastMidnight
                if (to.isAfter(lastMidnight)) partial += lastMidnight to to
            }
            return HealthWindows(whole, partial)
        }
    }
}
