package com.stepq.app.ui.friends

import com.stepq.app.data.isValidUsername
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A shareable link to someone's profile: https://stepq.in/u/<username>. Tapping it on a phone
 * with StepQ opens the app straight on that person (App Links, see AndroidManifest and the
 * site's /.well-known/assetlinks.json); without the app, the site shows the person's
 * username and an "Open in StepQ" button. stepq://u/<username> is the same link for the app.
 */
object ProfileLink {
    const val HOST = "stepq.in"

    /** The username from a tapped link, waiting for the Friends tab to show it. */
    val pending = MutableStateFlow<String?>(null)

    fun url(username: String): String = "https://$HOST/u/$username"

    /** "@riya.walks" → the username, or null if [link] isn't a valid profile link. */
    fun usernameFrom(link: String?): String? {
        if (link.isNullOrBlank()) return null
        val match = LINK.matchEntire(link.trim()) ?: return null
        val name = match.groupValues[1].removePrefix("@").lowercase()
        return name.takeIf { isValidUsername(it) }
    }

    private val LINK = Regex(
        "^(?:https?://(?:www\\.)?stepq\\.in|stepq:/)/u/([^/?#]+)/?(?:[?#].*)?$",
        RegexOption.IGNORE_CASE,
    )
}

/** The text sent with "Share my profile". */
fun profileShareText(username: String?): String =
    if (username.isNullOrBlank()) {
        "Walk with me on StepQ. Get the app at https://stepq.in"
    } else {
        "Walk with me on StepQ. Tap to add me as a friend: ${ProfileLink.url(username)}"
    }
