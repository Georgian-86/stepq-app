package com.stepq.app.data

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.storage.storage
import io.github.jan.supabase.postgrest.query.Order
import com.stepq.app.data.Dates.minusDays
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.datetime.LocalDate

/** Everything A12 Home shows, read with the signed-in user's token (RLS applies). */
data class HomeData(
    val me: Profile,
    /** The user's own days, newest first, enough for the score and this week. */
    val myDays: List<DailySteps>,
    /** Friends with their steps today (0 when they have no row yet). */
    val friendsToday: List<Pair<PersonSummary, Int>>,
    /** My streak with each friend, by friend id. Null until the Nov 24 migration is applied. */
    val streaks: Map<String, FriendStreak>? = null,
    val score: Int? = null,
)

class HomeRepository(private val client: SupabaseClient?, private val profiles: ProfileRepository) {

    /**
     * Everything Home shows. The reads that don't depend on each other go out together, so
     * Home waits for about three round trips instead of seven.
     *
     * [historyDays] is how far back to read my own days. Home reads the full 400 once and
     * then only the last week on later refreshes, merging it into what it already has: the
     * older days don't change, and re-reading them on every resume was most of Home's traffic.
     */
    suspend fun load(today: LocalDate, historyDays: Int = HISTORY_DAYS): Result<HomeData?> = runCatching {
        val c = client ?: throw NotConfiguredException()
        val me = profiles.mine().getOrThrow() ?: return@runCatching null
        val db = c.postgrest
        coroutineScope {
            val myDays = async {
                db["daily_steps"].select(Cols.DAY) {
                    filter {
                        eq("user_id", me.id)
                        gte("day", today.minusDays(historyDays).toString())
                    }
                    order("day", Order.DESCENDING)
                }.decodeList<DailySteps>()
            }
            val streaks = async { StreakScore.friendStreaks(db, today) }
            val score = async { StreakScore.scores(db, listOf(me.id))?.let { it[me.id] ?: 0 } }
            val friendIds = db["friendships"].select(Cols.FRIENDSHIP) {
                filter { eq("status", "accepted") }
            }.decodeList<Friendship>()
                .map { if (it.requester == me.id) it.addressee else it.requester }
                .distinct()

            val friendsToday = if (friendIds.isEmpty()) emptyList() else {
                val people = async { db["profiles"].select(Cols.PERSON) { filter { isIn("id", friendIds) } }.decodeList<PersonSummary>() }
                val steps = async {
                    db["daily_steps"].select(Cols.DAY) {
                        filter {
                            isIn("user_id", friendIds)
                            eq("day", today.toString())
                        }
                    }.decodeList<DailySteps>().associate { it.userId to it.steps }
                }
                val byId = steps.await()
                people.await().map { it to (byId[it.id] ?: 0) }
            }
            HomeData(me, myDays.await(), friendsToday, streaks = streaks.await(), score = score.await())
        }
    }

    /** Home's banners that admins have switched on, in order (`app.home_banners`). */
    suspend fun banners(): Result<List<HomeBanner>> = runCatching {
        HomeBanners.active((client ?: throw NotConfiguredException()).postgrest)
    }

    /** My StepQ score alone (after saving steps), or null before the migration. */
    suspend fun myScore(meId: String): Int? =
        client?.postgrest?.let { db -> StreakScore.scores(db, listOf(meId))?.let { it[meId] ?: 0 } }

    /** Shares today's step count with friends; this keeps my streak with each of them going. */
    suspend fun shareSteps(friendIds: Collection<String>, steps: Int, day: LocalDate): Result<Pair<Int, Map<String, FriendStreak>?>> = runCatching {
        val db = (client ?: throw NotConfiguredException()).postgrest
        val sent = StreakScore.share(db, friendIds, steps, day)
        sent to StreakScore.friendStreaks(db, day)
    }

    /** The streak chat with one friend: every day either of us shared steps with the other. */
    suspend fun streakChat(friendId: String): Result<List<StepShare>> = runCatching {
        StreakScore.chat((client ?: throw NotConfiguredException()).postgrest, friendId)
    }

    /** Snaps between me and [friendId] from the last [StreakSnaps.DAYS] days, newest first. */
    suspend fun streakSnaps(friendId: String, today: LocalDate = Dates.today()): Result<List<Snap>> = runCatching {
        StreakSnaps.chat((client ?: throw NotConfiguredException()).postgrest, friendId, today.minusDays(StreakSnaps.DAYS))
    }

    /**
     * Sends a picture from the StepQ camera to [friendIds] as a snap: uploads it once, then
     * app.send_snap() delivers it to each friend and shares today's [steps] with them, which
     * keeps every one of those streaks going. Returns how many friends got it.
     */
    suspend fun sendSnap(friendIds: Collection<String>, jpeg: ByteArray, steps: Int, day: LocalDate = Dates.today()): Result<Int> = runCatching {
        val c = client ?: throw NotConfiguredException()
        val me = c.auth.currentUserOrNull()?.id ?: throw IllegalStateException("Not signed in")
        val path = "$me/snap-${nowMillis()}.jpg"
        val bucket = c.storage.from(StreakSnaps.BUCKET)
        bucket.upload(path, jpeg) { upsert = false }
        runCatching {
            c.postgrest.rpc(
                "send_snap",
                kotlinx.serialization.json.buildJsonObject {
                    put("p_friends", kotlinx.serialization.json.JsonArray(friendIds.map { kotlinx.serialization.json.JsonPrimitive(it) }))
                    put("p_image", kotlinx.serialization.json.JsonPrimitive(path))
                    put("p_steps", kotlinx.serialization.json.JsonPrimitive(steps))
                    put("p_day", kotlinx.serialization.json.JsonPrimitive(day.toString()))
                },
            ).decodeAs<Int>()
        }.onFailure { runCatching { bucket.delete(path) } }.getOrThrow()
    }

    /** Marks a snap sent to me as opened, so the sender sees "Opened". Best effort. */
    suspend fun openSnap(id: String) {
        runCatching {
            (client ?: return).postgrest.rpc("open_snap", kotlinx.serialization.json.buildJsonObject { put("p_id", kotlinx.serialization.json.JsonPrimitive(id)) })
        }
    }

    /** A snap's picture (RLS: only its sender and receiver). */
    suspend fun snapBytes(path: String): ByteArray =
        (client ?: throw NotConfiguredException()).storage.from(StreakSnaps.BUCKET).downloadAuthenticated(path)

    /** Before deleting the account: removes the snaps I sent from the bucket. Best effort. */
    suspend fun deleteAllMySnaps() {
        val c = client ?: return
        val me = c.auth.currentUserOrNull()?.id ?: return
        runCatching {
            val bucket = c.storage.from(StreakSnaps.BUCKET)
            val paths = bucket.list(me).map { "$me/${it.name}" }
            if (paths.isNotEmpty()) bucket.delete(paths)
        }
    }

    /** Saves days read from Health Connect. One upsert; RLS only lets the user write their own. */
    suspend fun saveDays(days: List<DailySteps>): Result<Unit> = runCatching {
        if (days.isEmpty()) return@runCatching
        val c = client ?: throw NotConfiguredException()
        val table = c.postgrest["daily_steps"]
        val upserted = runCatching { table.upsert(days) { onConflict = "user_id,day" } }
        if (upserted.isSuccess) return@runCatching
        // The upsert needs UPDATE on the key columns (migration 20261102010000). Until that is
        // applied, update each existing day and insert the new ones, which the base grants allow.
        logWarn("StepqHealth", "Upsert failed, saving day by day", upserted.exceptionOrNull())
        for (d in days) {
            val updated = table.update({
                set("steps", d.steps)
                set("distance_m", d.distanceM)
                set("active_minutes", d.activeMinutes)
                set("calories", d.calories)
            }) {
                select()
                filter {
                    eq("user_id", d.userId)
                    eq("day", d.day)
                }
            }.decodeList<DailySteps>()
            if (updated.isEmpty()) table.insert(d)
        }
    }

    companion object {
        /** How far back Home's week graph can page. */
        const val HISTORY_DAYS = 400
    }
}
