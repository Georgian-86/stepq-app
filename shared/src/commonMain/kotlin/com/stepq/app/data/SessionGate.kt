package com.stepq.app.data

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

/**
 * Makes every database call wait for a usable sign-in. Opening the app from Recents after hours
 * away means the saved access token has expired and the phone's network may only just be back,
 * so the first calls would otherwise go out with no user (empty results, "Couldn't load your
 * profile"). Calls wait here, up to [WAIT_MS], while the session loads from storage and the token
 * is refreshed; the screens show their skeletons meanwhile.
 */
object SessionGate {
    const val WAIT_MS = 12_000L
    private val refreshing = Mutex()

    /** A fresh access token for the signed-in user, or null when no one is signed in. */
    suspend fun freshToken(client: SupabaseClient): String? {
        val auth = client.auth
        auth.awaitInitialization()
        fun fresh() = auth.currentSessionOrNull()?.takeIf { it.expiresAt > Clock.System.now() + 30.seconds }
        fresh()?.let { return it.accessToken }
        if (auth.sessionStatus.value is SessionStatus.NotAuthenticated) return null
        val token = withTimeoutOrNull(WAIT_MS) {
            refreshing.withLock {
                var pause = 500L
                while (true) {
                    fresh()?.let { return@withLock it.accessToken }
                    if (auth.sessionStatus.value is SessionStatus.NotAuthenticated) return@withLock null
                    if (auth.currentSessionOrNull() != null) runCatching { auth.refreshCurrentSession() }
                    fresh()?.let { return@withLock it.accessToken }
                    // Offline or the refresh failed: wait for Supabase's own retry, then try again.
                    withTimeoutOrNull(pause) { auth.sessionStatus.first { it is SessionStatus.Authenticated && fresh() != null } }
                    pause = (pause * 2).coerceAtMost(3_000L)
                }
                @Suppress("UNREACHABLE_CODE") null
            }
        }
        return token ?: auth.currentSessionOrNull()?.accessToken
    }

    /**
     * Ktor plugin for the Supabase HTTP client: before each database, storage or function call,
     * waits for [freshToken] and sends it. Sign-in calls themselves (/auth/v1) pass straight through.
     */
    fun plugin(client: () -> SupabaseClient?) = createClientPlugin("StepqSessionGate") {
        onRequest { request, _ ->
            val path = request.url.buildString()
            if (path.contains("/auth/v1/")) return@onRequest
            if (!(path.contains("/rest/v1/") || path.contains("/storage/v1/") || path.contains("/functions/v1/"))) return@onRequest
            val c = client() ?: return@onRequest
            val token = freshToken(c) ?: return@onRequest
            request.headers[HttpHeaders.Authorization] = "Bearer $token"
        }
    }

    /** True when a signed-in session with an unexpired token is loaded (or no one is signed in). */
    fun isFresh(client: SupabaseClient): Boolean {
        val status = client.auth.sessionStatus.value
        if (status is SessionStatus.NotAuthenticated) return true
        val s = client.auth.currentSessionOrNull() ?: return false
        return s.expiresAt > Clock.System.now() + 30.seconds
    }
}
