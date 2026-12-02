package com.stepq.app.push

import android.content.Context
import com.stepq.app.R

/**
 * Which kinds of StepQ notifications this phone shows, switched in the app (Profile →
 * Notifications) instead of Android's settings. Every kind is on until turned off. The push
 * service, water and friend alerts and QRun reminders all check here before showing one.
 */
object NotificationPrefs {
    private const val FILE = "stepq_notifications"

    /** A kind the person can switch, with the Android channel it posts to. */
    data class Kind(val channel: String, val title: String, val detail: String)

    fun kinds(context: Context): List<Kind> = listOf(
        Kind(
            context.getString(R.string.notification_channel_default),
            "Friends and QRuns",
            "Water reminders and steps friends send you, friend requests, and QRun reminders an hour before",
        ),
        Kind(PushChannels.NUDGES, "Step nudges", context.getString(R.string.notification_channel_nudges_desc)),
        Kind(PushChannels.WATER, "Drink water", context.getString(R.string.notification_channel_water_desc)),
        Kind(PushChannels.NEWS, "News and challenges", context.getString(R.string.notification_channel_news_desc)),
    )

    fun isOn(context: Context, channel: String): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(channel, true)

    fun set(context: Context, channel: String, on: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(channel, on).apply()
    }
}
