package com.stepq.app.ui.selfie

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate
import java.time.LocalTime

/** What a step selfie's sticker shows: today's numbers, the week and my best streak. */
data class SelfieStats(
    val name: String = "",
    val steps: Int = 0,
    val goal: Int = 8000,
    val km: Double = 0.0,
    val kcal: Int = 0,
    val activeMinutes: Int = 0,
    /** Monday to Sunday; null for days still to come. */
    val week: List<Int?> = List(7) { null },
    /** My longest streak going with a friend, 0 for none. */
    val bestStreak: Int = 0,
    val day: LocalDate = LocalDate.now(),
    val time: LocalTime = LocalTime.now(),
) {
    val progress: Float get() = if (goal <= 0) 0f else (steps.toFloat() / goal).coerceIn(0f, 1f)
    val goalReached: Boolean get() = goal in 1..steps
}

/**
 * A selfie taken from a streak chat: the sticker carries our streak, and sharing or saving it
 * also shares today's steps with this friend, which keeps the streak going.
 */
data class SelfieFriend(
    val id: String,
    val name: String,
    val streak: Int,
    val onShared: () -> Unit,
    /** Everyone a snap from this chat can go to (this friend included), for the Send to list. */
    val everyone: List<SnapFriend> = emptyList(),
    /** After a snap was sent from this chat: reload the chat and the streaks. */
    val onSnapSent: () -> Unit = {},
)

/** A friend in the camera's Send to list. */
data class SnapFriend(
    val id: String,
    val name: String,
    val avatar: com.stepq.app.data.AvatarConfig,
    val streak: Int,
    val endsTonight: Boolean,
)

/**
 * The Send to list, Snapchat style: this chat's friend first, then streaks ending tonight, then
 * the longest streaks, then everyone else by name.
 */
fun sendToOrder(everyone: List<SnapFriend>, chatFriendId: String?): List<SnapFriend> =
    everyone.distinctBy { it.id }.sortedWith(
        compareByDescending<SnapFriend> { it.id == chatFriendId }
            .thenByDescending { it.endsTonight }
            .thenByDescending { it.streak }
            .thenBy { it.name.lowercase() },
    )

/** "Aman", "Aman and Meera", "Aman, Meera and Dev", "Aman, Meera and 3 others". */
fun namesLine(names: List<String>): String {
    val first = names.map { it.substringBefore(' ') }
    return when (first.size) {
        0 -> ""
        1 -> first[0]
        2 -> "${first[0]} and ${first[1]}"
        3 -> "${first[0]}, ${first[1]} and ${first[2]}"
        else -> "${first[0]}, ${first[1]} and ${first.size - 2} others"
    }
}

/**
 * The step selfie camera, opened from Home, Streaks, each streak chat and the Community feed and drawn over the whole app.
 * Home keeps [stats] up to date, so the sticker always shows the steps on screen.
 */
object StepSelfie {
    var open by mutableStateOf(false)
        private set

    private val _stats = MutableStateFlow(SelfieStats())
    val stats: StateFlow<SelfieStats> = _stats.asStateFlow()

    /**
     * Posts a finished picture to the Community feed (set once at start-up). The camera is the
     * only way to put a photo in a post: the community has no upload of its own. Only called
     * after the person has seen the picture, written an optional caption and tapped Post.
     */
    var poster: (suspend (jpeg: ByteArray, caption: String) -> Result<Unit>)? = null

    /**
     * Sends a finished picture as a snap to friends (set once at start-up). Returns how many got it.
     * It also shares today's steps with them, so each of those streaks is kept.
     */
    var snapSender: (suspend (jpeg: ByteArray, friendIds: Set<String>) -> Result<Int>)? = null

    /** What the last snap sent said ("Snap sent to Aman and Meera"), shown in the chat. */
    var snapSent by mutableStateOf<String?>(null)

    /** When a snap was last sent, so the streak chat reloads. */
    var snapSentAt by mutableStateOf(0L)
        private set

    fun snapDelivered(message: String) {
        snapSent = message
        snapSentAt = System.currentTimeMillis()
    }

    /** When a picture last went to the Community feed, so the feed can reload. */
    var postedAt by mutableStateOf(0L)
        private set

    fun posted() { postedAt = System.currentTimeMillis() }

    /** Opened from the Community feed: the picture is meant for a post. */
    var forCommunity by mutableStateOf(false)
        private set

    /** Set while the camera was opened from a streak chat. */
    var friend by mutableStateOf<SelfieFriend?>(null)
        private set

    /**
     * Opens the camera. [steps] is today's count where the caller knows it (Streaks reads it
     * itself), so the sticker never shows less than the screen it came from.
     */
    fun show(friend: SelfieFriend? = null, steps: Int? = null, forCommunity: Boolean = false) {
        this.friend = friend
        this.forCommunity = forCommunity
        if (steps != null && steps > _stats.value.steps) _stats.value = _stats.value.copy(steps = steps)
        open = true
    }

    fun close() {
        open = false
        friend = null
        forCommunity = false
    }

    fun update(stats: SelfieStats) {
        _stats.value = stats
    }
}

/** The sticker styles, swiped through on the camera like filters. */
enum class SelfieSticker(val label: String) {
    Classic("Classic"),
    Ring("Goal ring"),
    Pass("Step pass"),
    Piko("Piko"),
    Poster("Poster"),
}

/**
 * Why a snap didn't send, in words. Before the snaps migration (20261213000000) is applied the
 * `snaps` bucket and app.send_snap() don't exist yet, which is not a connection problem.
 */
fun snapErrorMessage(e: Throwable): String {
    val text = generateSequence(e) { it.cause }.mapNotNull { it.message }.joinToString(" ").lowercase()
    return when {
        "bucket not found" in text || "send_snap" in text || "pgrst202" in text || "snaps" in text && "not found" in text ->
            "Snaps aren't switched on yet. Ask the StepQ team to finish setting them up."
        "photo can't be sent" in text -> "That photo can't be sent. Take it again."
        "day can't be shared" in text -> "Today's steps can't be shared right now. Try again in a minute."
        "sign in" in text || "jwt" in text -> "Sign in again to send snaps."
        else -> "Couldn't send the snap. Check your connection and try again."
    }
}
