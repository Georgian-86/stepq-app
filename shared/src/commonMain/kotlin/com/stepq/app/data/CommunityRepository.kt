package com.stepq.app.data

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.storage.storage
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.datetime.LocalDate

/**
 * One post as the community shows it: from app.community_feed() or app.post_thread().
 * Only the author's public fields come with it.
 */
@Serializable
data class Post(
    val id: String,
    @SerialName("author_id") val authorId: String,
    @SerialName("author_name") val authorName: String,
    @SerialName("author_username") val authorUsername: String,
    @SerialName("author_avatar") val authorAvatar: AvatarConfig = AvatarConfig(),
    @SerialName("parent_id") val parentId: String? = null,
    @SerialName("parent_username") val parentUsername: String? = null,
    val body: String = "",
    val kind: String = "thought",
    val day: String? = null,
    val steps: Int? = null,
    val goal: Int? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("like_count") val likeCount: Int = 0,
    @SerialName("reply_count") val replyCount: Int = 0,
    @SerialName("repost_count") val repostCount: Int = 0,
    val liked: Boolean = false,
    val reposted: Boolean = false,
    /** Feed only: when this entry went up (the repost time for reposts), for paging. */
    @SerialName("entry_at") val entryAt: String? = null,
    /** Feed only: who reposted it, when this entry is a repost. */
    @SerialName("reposted_by") val repostedBy: String? = null,
    /** Thread only: below 0 for the posts it replies to, 0 for the post, 1 for replies. */
    val depth: Int = 0,
    /** Mine and still waiting for an admin to approve it (from app.my_pending_posts()). */
    @kotlinx.serialization.Transient val pending: Boolean = false,
    /** A photo from the StepQ camera, in the `post-photos` bucket (from app.post_photos()). */
    @kotlinx.serialization.Transient val imagePath: String? = null,
) {
    val isAchievement: Boolean get() = kind == "achievement"
    val goalReached: Boolean get() = steps != null && goal != null && steps >= goal

    /** The same post with my like toggled, for an instant response before the server answers. */
    fun toggledLike(): Post = copy(liked = !liked, likeCount = (likeCount + if (liked) -1 else 1).coerceAtLeast(0))
    fun toggledRepost(): Post = copy(reposted = !reposted, repostCount = (repostCount + if (reposted) -1 else 1).coerceAtLeast(0))
}

/** Which posts the feed shows. */
enum class FeedScope(val value: String, val label: String) {
    Everyone("everyone", "For you"),
    Friends("friends", "Friends"),
    Mine("mine", "Your posts"),
}

@Serializable
private data class PhotoRow(val id: String, @SerialName("image_path") val imagePath: String)

@Serializable
private data class LikeRow(@SerialName("post_id") val postId: String, @SerialName("user_id") val userId: String)

@Serializable
private data class ReportRow(@SerialName("post_id") val postId: String, val reporter: String, val reason: String)

/** The community feed (Threads style). Reads go through RPCs; RLS limits writes to myself. */
class CommunityRepository(private val client: SupabaseClient?, private val profiles: ProfileRepository) {

    private fun c() = client ?: throw NotConfiguredException()
    private fun myId() = c().auth.currentUserOrNull()?.id ?: throw IllegalStateException("Not signed in")

    suspend fun me(): Result<Profile?> = profiles.mine()

    /** My steps today, to preview an achievement before posting it. Null without a row yet. */
    suspend fun myStepsToday(today: LocalDate = Dates.today()): Int? = runCatching {
        c().postgrest["daily_steps"].select {
            filter {
                eq("user_id", myId())
                eq("day", today.toString())
            }
        }.decodeList<DailySteps>().firstOrNull()?.steps
    }.getOrNull()

    /** A page of the feed, newest first. Pass the last entry's [Post.entryAt] for the next page. */
    suspend fun feed(scope: FeedScope, before: String? = null, limit: Int = PAGE): Result<List<Post>> = runCatching {
        c().postgrest.rpc(
            "community_feed",
            buildJsonObject {
                put("p_scope", scope.value)
                if (before != null) put("p_before", before) else put("p_before", JsonNull)
                put("p_limit", limit)
            },
        ).decodeList<Post>().markPending().withPhotos()
    }

    /** Adds each post's photo, if it has one. Before the photo migration there are none. */
    private suspend fun List<Post>.withPhotos(): List<Post> {
        if (isEmpty()) return this
        val photos = runCatching {
            c().postgrest.rpc(
                "post_photos",
                buildJsonObject { put("p_ids", kotlinx.serialization.json.JsonArray(map { kotlinx.serialization.json.JsonPrimitive(it.id) })) },
            ).decodeList<PhotoRow>().associate { it.id to it.imagePath }
        }.getOrDefault(emptyMap())
        return if (photos.isEmpty()) this else map { p -> photos[p.id]?.let { p.copy(imagePath = it) } ?: p }
    }

    /** A post photo's bytes (RLS: only people who can see the post). */
    suspend fun photoBytes(path: String): ByteArray = c().storage.from(PHOTO_BUCKET).downloadAuthenticated(path)

    /**
     * Posts a picture made with the StepQ camera, with today's steps. Only the camera calls
     * this: the community has no photo upload of its own. Returns the new post's id.
     */
    suspend fun createPhotoPost(jpeg: ByteArray, body: String = "", day: LocalDate = Dates.today()): Result<String> = runCatching {
        val me = myId()
        val path = "$me/post-${nowMillis()}.jpg"
        val bucket = c().storage.from(PHOTO_BUCKET)
        bucket.upload(path, jpeg) { upsert = false }
        runCatching {
            c().postgrest.rpc(
                "create_photo_post",
                buildJsonObject {
                    put("p_body", body.trim())
                    put("p_image", path)
                    put("p_share_day", day.toString())
                },
            ).decodeAs<String>()
        }.onFailure { runCatching { bucket.delete(path) } }.getOrThrow()
    }

    /** Before deleting the account: removes my post photos. Best effort. */
    suspend fun deleteAllMyPhotos() {
        val me = client?.auth?.currentUserOrNull()?.id ?: return
        runCatching {
            val bucket = c().storage.from(PHOTO_BUCKET)
            val paths = bucket.list(me).map { "$me/${it.name}" }
            if (paths.isNotEmpty()) bucket.delete(paths)
        }
    }

    /** Marks my posts that are waiting for approval. Before the approval migration there are none. */
    private suspend fun List<Post>.markPending(): List<Post> {
        if (none { it.parentId == null }) return this
        val waiting = runCatching { c().postgrest.rpc("my_pending_posts").decodeList<String>().toSet() }.getOrDefault(emptySet())
        return if (waiting.isEmpty()) this else map { if (it.id in waiting) it.copy(pending = true) else it }
    }

    /** A post with what it replies to above it and its replies below. */
    suspend fun thread(postId: String): Result<List<Post>> = runCatching {
        c().postgrest.rpc("post_thread", buildJsonObject { put("p_post", postId) }).decodeList<Post>().markPending().withPhotos()
    }

    /** Posts a thought, a reply ([parentId]) or, with [shareDay], my steps for that day. Returns its id. */
    suspend fun create(body: String, parentId: String? = null, shareDay: LocalDate? = null): Result<String> = runCatching {
        c().postgrest.rpc(
            "create_post",
            buildJsonObject {
                put("p_body", body.trim())
                if (parentId != null) put("p_parent", parentId) else put("p_parent", JsonNull)
                if (shareDay != null) put("p_share_day", shareDay.toString()) else put("p_share_day", JsonNull)
            },
        ).decodeAs<String>()
    }

    suspend fun setLiked(postId: String, liked: Boolean): Result<Unit> = runCatching {
        val table = c().postgrest["post_likes"]
        if (liked) {
            table.upsert(LikeRow(postId, myId())) { ignoreDuplicates = true }
        } else {
            table.delete { filter { eq("post_id", postId); eq("user_id", myId()) } }
        }
    }

    suspend fun setReposted(postId: String, reposted: Boolean): Result<Unit> = runCatching {
        val table = c().postgrest["post_reposts"]
        if (reposted) {
            table.upsert(LikeRow(postId, myId())) { ignoreDuplicates = true }
        } else {
            table.delete { filter { eq("post_id", postId); eq("user_id", myId()) } }
        }
    }

    /** Deletes my post, and with it its replies, likes and reposts. */
    suspend fun delete(postId: String): Result<Unit> = runCatching {
        c().postgrest["posts"].delete { filter { eq("id", postId); eq("author", myId()) } }
    }

    /** Reports a post. Three reports from different people hide it from everyone else. */
    suspend fun report(postId: String, reason: String): Result<Unit> = runCatching {
        c().postgrest["post_reports"].upsert(ReportRow(postId, myId(), reason.take(200))) {
            onConflict = "post_id,reporter"
            ignoreDuplicates = true
        }
    }

    /** Blocks [userId]: their posts leave my feed and threads, and mine leave theirs. */
    suspend fun block(userId: String): Result<Unit> = runCatching {
        c().postgrest["user_blocks"].upsert(buildJsonObject { put("blocker", myId()); put("blocked", userId) }) {
            onConflict = "blocker,blocked"
            ignoreDuplicates = true
        }
    }

    companion object {
        const val PAGE = 25
        const val MAX_LENGTH = 500
        const val PHOTO_BUCKET = "post-photos"
    }
}
