package com.stepq.app.data

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import com.stepq.app.data.Dates.minusDays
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

    suspend fun load(today: LocalDate): Result<HomeData?> = runCatching {
        val c = client ?: throw NotConfiguredException()
        val me = profiles.mine().getOrThrow() ?: return@runCatching null
        val db = c.postgrest

        val myDays = db["daily_steps"].select {
            filter {
                eq("user_id", me.id)
                gte("day", today.minusDays(400).toString())
            }
            order("day", Order.DESCENDING)
        }.decodeList<DailySteps>()

        val friendIds = db["friendships"].select { filter { eq("status", "accepted") } }
            .decodeList<Friendship>()
            .map { if (it.requester == me.id) it.addressee else it.requester }
            .distinct()

        val friendsToday = if (friendIds.isEmpty()) emptyList() else {
            val people = db["profiles"].select { filter { isIn("id", friendIds) } }.decodeList<PersonSummary>()
            val steps = db["daily_steps"].select {
                filter {
                    isIn("user_id", friendIds)
                    eq("day", today.toString())
                }
            }.decodeList<DailySteps>().associate { it.userId to it.steps }
            people.map { it to (steps[it.id] ?: 0) }
        }
        HomeData(
            me, myDays, friendsToday,
            streaks = StreakScore.friendStreaks(db, today),
            score = StreakScore.scores(db, listOf(me.id))?.let { it[me.id] ?: 0 },
        )
    }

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
}
