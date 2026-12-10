package com.stepq.app.ui.home

import android.content.Context
import com.stepq.app.data.DailySteps
import com.stepq.app.data.FriendStreak
import com.stepq.app.data.HomeData
import com.stepq.app.data.PersonSummary
import com.stepq.app.data.Profile
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * The last Home the user saw, kept in the app's private storage, so opening the app shows it
 * straight away while fresh numbers load. Deleted on log-out and account deletion.
 */
object HomeCache {
    private const val FILE = "home_cache.json"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Serializable
    private data class Snapshot(
        val me: Profile,
        val myDays: List<DailySteps>,
        val friends: List<PersonSummary>,
        val friendSteps: List<Int>,
        val streaks: Map<String, FriendStreak>? = null,
        val score: Int? = null,
    )

    fun read(context: Context): HomeData? = runCatching {
        val f = File(context.filesDir, FILE)
        if (!f.exists()) return null
        val s = json.decodeFromString(Snapshot.serializer(), f.readText())
        HomeData(s.me, s.myDays, s.friends.zip(s.friendSteps), s.streaks, s.score)
    }.getOrNull()

    fun write(context: Context, data: HomeData) {
        runCatching {
            val s = Snapshot(
                data.me, data.myDays, data.friendsToday.map { it.first }, data.friendsToday.map { it.second },
                data.streaks, data.score,
            )
            val tmp = File(context.filesDir, "$FILE.tmp")
            tmp.writeText(json.encodeToString(Snapshot.serializer(), s))
            tmp.renameTo(File(context.filesDir, FILE))
        }
    }

    fun clear(context: Context) {
        runCatching { File(context.filesDir, FILE).delete() }
    }
}

/**
 * Which days were last saved to the server, and with what numbers, per account. Home only
 * sends days that changed since, instead of the whole week (or five weeks) on every resume.
 */
class StepUploads(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("step_uploads", Context.MODE_PRIVATE)

    /** The rows of [rows] the server doesn't have yet. */
    fun changed(rows: List<DailySteps>): List<DailySteps> {
        val userId = rows.firstOrNull()?.userId ?: return emptyList()
        val sent = sent(userId)
        return rows.filter { sent[it.day] != it.hashCode() }
    }

    /** Remembers [rows] as saved. */
    fun saved(rows: List<DailySteps>) {
        val userId = rows.firstOrNull()?.userId ?: return
        val oldest = java.time.LocalDate.now().minusDays(KEEP_DAYS).toString()
        val all = (sent(userId) + rows.associate { it.day to it.hashCode() }).filterKeys { it >= oldest }
        prefs.edit().putString(userId, all.entries.joinToString(";") { "${it.key}=${it.value}" }).apply()
    }

    private fun sent(userId: String): Map<String, Int> =
        prefs.getString(userId, null).orEmpty().split(';').mapNotNull { e ->
            val (day, hash) = e.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
            hash.toIntOrNull()?.let { day to it }
        }.toMap()

    private companion object {
        const val KEEP_DAYS = 40L
    }
}

/** [fresh] (the last few days from the server) over [older], for a refresh that skips history. */
fun mergeHistory(older: List<DailySteps>, fresh: List<DailySteps>, freshFrom: String): List<DailySteps> =
    (fresh + older.filter { it.day < freshFrom }).sortedByDescending { it.day }
