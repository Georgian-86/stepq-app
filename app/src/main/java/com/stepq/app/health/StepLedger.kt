package com.stepq.app.health

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Turns readings of the phone's step counter into steps per day.
 *
 * Android's step counter is a running total since the phone last booted, kept by the
 * phone's motion chip even while StepQ is closed. Each reading adds the steps since the
 * previous one. Readings come from Home while it's open and from [StepReadingWorker] about
 * every 15 minutes in the background, so the gap between two readings is usually short.
 *
 * When a gap crosses midnight, its steps are shared between the days by how much walking
 * usually happens in the part of the gap on each day ([HOUR_WEIGHTS]): an hour of the night
 * counts for far less than an hour of the afternoon. Sharing by plain time put half of a
 * day's steps on the next day when the readings were a day apart (the background reading
 * stopped by the phone's battery saver), and before any sharing everything walked after the
 * last reading of the evening landed on the next morning. [MidnightReading] also takes a
 * reading just before midnight, so most gaps don't cross it at all.
 *
 * @property lastValue the counter at the previous reading, or null before the first one.
 * @property bootTimeMs when the phone booted, at the previous reading.
 * @property lastAtMs when the previous reading was taken (epoch ms), or null in ledgers
 *   saved before this was kept.
 * @property bootCount the phone's boot count at the previous reading, when Android gives one.
 * @property days steps per ISO day.
 */
data class StepLedger(
    val lastValue: Long? = null,
    val bootTimeMs: Long = 0,
    val days: Map<String, Int> = emptyMap(),
    val lastAtMs: Long? = null,
    val bootCount: Int? = null,
) {
    /**
     * Adds a reading. [counter] is the sensor's total since boot, [bootTimeMs] is when this
     * boot started (wall clock minus uptime), [nowMs] is now. [bootCount] is
     * Settings.Global.BOOT_COUNT when known: the surest sign of a reboot. The first reading
     * only sets the baseline, since the total may include steps from earlier days, unless
     * [bootedToday].
     */
    fun record(
        counter: Long,
        bootTimeMs: Long,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        bootedToday: Boolean = false,
        bootCount: Int? = null,
    ): StepLedger {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val previous = lastValue
        val rebooted = previous != null && (counter < previous || rebootedSince(bootTimeMs, bootCount))
        val raw = when {
            // First reading: the total is all today's if the phone was switched on today.
            previous == null -> if (bootedToday) counter else 0L
            // After a reboot the counter starts again at 0, so everything it shows is new.
            rebooted -> counter
            else -> counter - previous
        }
        // Since when the new steps can have been walked: the previous reading, or the boot.
        val from = when {
            previous == null -> bootTimeMs
            // A real reboot comes after the previous reading; a counter that reset without one
            // can't have counted anything from before that reading either.
            rebooted -> maxOf(bootTimeMs, lastAtMs ?: bootTimeMs)
            else -> lastAtMs
        }
        val delta = raw.coerceIn(0L, plausibleMax(from, nowMs))
        val added = if (from == null) mapOf(today to delta) else split(delta, from, nowMs, zone)
        var updated = days + (today.toString() to (days[today.toString()] ?: 0))
        for ((day, steps) in added) {
            if (steps <= 0) continue
            val key = day.toString()
            updated = updated + (key to ((updated[key] ?: 0) + steps.toInt()))
        }
        val keepFrom = today.minusDays(KEEP_DAYS - 1).toString()
        return StepLedger(
            lastValue = counter,
            bootTimeMs = bootTimeMs,
            days = updated.filterKeys { it >= keepFrom },
            lastAtMs = nowMs,
            bootCount = bootCount ?: this.bootCount,
        )
    }

    /**
     * Whether the phone restarted since the previous reading. The boot count says so for sure.
     * Without it, the boot time is compared with the previous reading, not with the previous
     * boot time: the clock being corrected by a minute or two (common on the metro, when the
     * network sets the time) moves the computed boot time too, and used to count as a reboot,
     * adding every step since the phone was switched on.
     */
    private fun rebootedSince(bootTimeMs: Long, bootCount: Int?): Boolean {
        val before = this.bootCount
        if (bootCount != null && before != null) return bootCount != before
        val last = lastAtMs ?: return kotlin.math.abs(bootTimeMs - this.bootTimeMs) > BOOT_TOLERANCE_MS
        return bootTimeMs > last + BOOT_TOLERANCE_MS
    }

    companion object {
        /** Wall clock minus uptime jitters a little; a real reboot moves it by far more. */
        const val BOOT_TOLERANCE_MS = 60_000L
        const val MAX_STEPS_PER_READING = 200_000L
        const val KEEP_DAYS = 14L

        /** Faster than anyone keeps up for long (a sprint is ~200 a minute). */
        const val MAX_STEPS_PER_MINUTE = 300L

        /** Lets a short gap through whatever its length: the sensor can report late, in batches. */
        const val MIN_ALLOWANCE = 5_000L

        /** The most steps that can honestly have been walked between [fromMs] and [toMs]. */
        fun plausibleMax(fromMs: Long?, toMs: Long): Long {
            if (fromMs == null || toMs <= fromMs) return MAX_STEPS_PER_READING
            val minutes = (toMs - fromMs) / 60_000L
            return (MIN_ALLOWANCE + minutes * MAX_STEPS_PER_MINUTE).coerceAtMost(MAX_STEPS_PER_READING)
        }

        /**
         * How much walking usually happens in each hour of the day, relative to the others:
         * very little at night, most from the morning commute to the evening. Only the ratios
         * matter. It decides which day a gap's steps go to when a gap crosses midnight.
         */
        val HOUR_WEIGHTS = doubleArrayOf(
            0.3, 0.2, 0.1, 0.1, 0.2, 0.5, // 00-06
            2.0, 4.0, 6.0, 6.0, 6.0, 6.0, // 06-12
            7.0, 6.0, 6.0, 6.0, 6.0, 7.0, // 12-18
            7.0, 6.0, 5.0, 4.0, 2.5, 1.0, // 18-24
        )

        /** How much walking [HOUR_WEIGHTS] expects between [fromMs] and [toMs], local time. */
        fun usualWalking(fromMs: Long, toMs: Long, zone: ZoneId): Double {
            var total = 0.0
            var t = Instant.ofEpochMilli(fromMs).atZone(zone)
            val end = Instant.ofEpochMilli(toMs)
            while (t.toInstant().isBefore(end)) {
                val next = t.truncatedTo(java.time.temporal.ChronoUnit.HOURS).plusHours(1)
                val stop = if (next.toInstant().isBefore(end)) next.toInstant() else end
                total += HOUR_WEIGHTS[t.hour] * (stop.toEpochMilli() - t.toInstant().toEpochMilli()) / 3_600_000.0
                t = stop.atZone(zone)
            }
            return total
        }

        /**
         * Shares [steps] walked between [fromMs] and [toMs] between the days that gap covers,
         * by how much walking usually happens in the part of the gap on each ([usualWalking]).
         * Whole steps; the total is exactly [steps].
         */
        fun split(steps: Long, fromMs: Long, toMs: Long, zone: ZoneId): Map<LocalDate, Long> {
            val end = Instant.ofEpochMilli(toMs).atZone(zone)
            if (toMs <= fromMs) return mapOf(end.toLocalDate() to steps)
            val start = Instant.ofEpochMilli(fromMs).atZone(zone)
            if (start.toLocalDate() == end.toLocalDate() || steps == 0L) return mapOf(end.toLocalDate() to steps)
            val parts = linkedMapOf<LocalDate, Double>()
            var day = start.toLocalDate()
            while (!day.isAfter(end.toLocalDate())) {
                val a = maxOf(day.atStartOfDay(zone).toInstant().toEpochMilli(), fromMs)
                val b = minOf(day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), toMs)
                if (b > a) parts[day] = usualWalking(a, b, zone)
                day = day.plusDays(1)
            }
            val total = parts.values.sum()
            if (total <= 0.0) return mapOf(end.toLocalDate() to steps)
            val shares = parts.mapValues { steps * it.value / total }
            // Round down, then hand the leftover steps to the days with the biggest remainders.
            val whole = shares.mapValues { kotlin.math.floor(it.value).toLong() }.toMutableMap()
            var left = steps - whole.values.sum()
            for ((d, _) in shares.entries.sortedByDescending { it.value - kotlin.math.floor(it.value) }) {
                if (left <= 0) break
                whole[d] = whole.getValue(d) + 1
                left--
            }
            return whole
        }
    }
}
