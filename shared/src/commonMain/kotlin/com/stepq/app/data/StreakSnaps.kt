package com.stepq.app.data

import io.github.jan.supabase.postgrest.Postgrest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A snap: a photo from the StepQ camera sent to a friend from a streak chat (app.snaps).
 * The picture is in the private `snaps` bucket; only the sender and the receiver can read it.
 */
@Serializable
data class Snap(
    val id: String,
    @SerialName("from_user") val fromUser: String,
    @SerialName("to_user") val toUser: String,
    @SerialName("image_path") val imagePath: String,
    val day: String,
    val steps: Int,
    @SerialName("created_at") val createdAt: String,
    @SerialName("opened_at") val openedAt: String? = null,
)

/** Streak snaps (migration 20261213000000). Calls fail until it's applied. */
object StreakSnaps {
    const val BUCKET = "snaps"

    /** How far back the chat shows snaps. */
    const val DAYS = 30

    /** Snaps between me and [friendId], both ways, newest first. RLS only returns mine. */
    suspend fun chat(db: Postgrest, friendId: String, since: kotlinx.datetime.LocalDate): List<Snap> =
        db["snaps"].select {
            filter {
                or {
                    eq("from_user", friendId)
                    eq("to_user", friendId)
                }
                gte("day", since.toString())
            }
            order("created_at", io.github.jan.supabase.postgrest.query.Order.DESCENDING)
            limit(200)
        }.decodeList<Snap>()
}
