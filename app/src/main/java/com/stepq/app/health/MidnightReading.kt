package com.stepq.app.health

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * One phone step reading late each evening, so the day's steps are counted on that day before
 * midnight. The 15-minute background reading ([StepReadingWorker]) can stop for hours: overnight
 * the phone saves battery, and some phones hold back apps in the background. Then the next
 * reading came the next morning or later, and all its steps stay on yesterday
 * ([StepLedger.dayFor]), including any walked this morning before it.
 *
 * An inexact alarm allowed while the phone is idle: no exact-alarm permission is needed, and
 * Android may deliver it a little late, which still leaves a short gap over midnight.
 */
object MidnightReading {
    /**
     * When the alarm is asked for: after [StepLedger.LATE_EVENING], so the gap that follows
     * counts on the new day, and early enough for Android to deliver it around midnight.
     */
    val AT: LocalTime = LocalTime.of(23, 45)

    private const val ACTION = "com.stepq.app.MIDNIGHT_STEP_READING"

    /** The next time the alarm should go off after [now]. */
    fun nextTime(now: ZonedDateTime): ZonedDateTime {
        val today = now.toLocalDate().atTime(AT).atZone(now.zone)
        return if (today.isAfter(now)) today else now.toLocalDate().plusDays(1).atTime(AT).atZone(now.zone)
    }

    /** Sets the next alarm, replacing any set before. Cheap: called on every start and reading. */
    fun schedule(context: Context, now: ZonedDateTime = ZonedDateTime.now(ZoneId.systemDefault())) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextTime(now).toInstant().toEpochMilli(), pending(context))
        }
    }

    private fun pending(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        ACTION.hashCode(),
        Intent(context, MidnightReadingReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

class MidnightReadingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val done = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                runCatching { StepReadingWorker.readNow(app) }
                // Tomorrow's: asked for after this one so it isn't today's again.
                MidnightReading.schedule(app, ZonedDateTime.now(ZoneId.systemDefault()).plusMinutes(1))
            } finally {
                done.finish()
            }
        }
    }
}
