package com.stepq.app.ui.inapp

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.platform.UriHandler
import com.stepq.app.data.HelpTopic
import com.stepq.app.ui.components.Legal

/**
 * Everything StepQ links to opens inside the app: stepq.in pages in [InAppWebPage], emails to
 * StepQ in the Help form, and permissions on the Permissions page. Pages stack above whatever
 * is on screen (MainActivity draws them with [InAppHost]); back closes the top one.
 */
object InApp {
    sealed interface Page {
        data class Web(val url: String) : Page
        data class Help(val topic: HelpTopic = HelpTopic.Help) : Page
        data object Permissions : Page
    }

    val stack = mutableStateListOf<Page>()

    fun open(page: Page) {
        // The same page twice in a row (a double tap) opens once.
        if (stack.lastOrNull() != page) stack.add(page)
    }

    fun back() {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
    }

    /** Opens [uri] inside the app when it can. Returns false only when nothing could open it. */
    fun openUri(context: Context, uri: String): Boolean {
        when (val page = pageFor(uri)) {
            null -> Unit
            else -> { open(page); return true }
        }
        // Not a web page or an email to StepQ (e.g. tel:): hand it to the phone.
        return runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
    }

    /** The in-app page for [uri], or null when it isn't one StepQ shows itself. */
    fun pageFor(uri: String): Page? {
        val lower = uri.trim().lowercase()
        return when {
            lower.startsWith("http://") || lower.startsWith("https://") ->
                if (InAppLinks.isContactForm(uri)) Page.Help(HelpTopic.Privacy) else Page.Web(uri.trim())
            lower.startsWith("mailto:") -> Page.Help(InAppLinks.topicForEmail(uri))
            else -> null
        }
    }
}

/** Compose's link handler (Terms and Privacy links in sentences) pointed at [InApp]. */
class InAppUriHandler(private val context: Context) : UriHandler {
    override fun openUri(uri: String) {
        InApp.openUri(context, uri)
    }
}

/** Pure URL rules for the in-app browser, kept apart so they can be unit tested. */
object InAppLinks {
    private val HOSTS = setOf("stepq.in", "www.stepq.in")

    /** stepq.in pages that have an app version without the site's menu, footer and pop-ups. */
    private val LEGAL_PATHS = setOf("/privacy", "/terms", "/grievance", "/cookies", "/delete-account")
    const val IN_APP_PREFIX = "/in-app"

    private fun parse(url: String): java.net.URI? = runCatching { java.net.URI(url.trim()) }.getOrNull()

    fun isStepq(url: String): Boolean = parse(url)?.host?.lowercase() in HOSTS

    /**
     * stepq.in/privacy → stepq.in/in-app/privacy (same query and #section), so a policy reads like
     * a page of the app. Anything else is returned unchanged.
     */
    fun inAppUrl(url: String): String {
        val u = parse(url) ?: return url
        val path = (u.path ?: "").trimEnd('/').ifEmpty { "/" }
        if (u.host?.lowercase() !in HOSTS || path !in LEGAL_PATHS) return url
        return buildString {
            append("https://stepq.in").append(IN_APP_PREFIX).append(path)
            u.rawQuery?.let { append('?').append(it) }
            u.rawFragment?.let { append('#').append(it) }
        }
    }

    /** The full-site page for an in-app one, used if the app version isn't there (yet). */
    fun siteUrl(url: String): String? {
        val u = parse(url) ?: return null
        val path = u.path ?: return null
        if (u.host?.lowercase() !in HOSTS || !path.startsWith("$IN_APP_PREFIX/")) return null
        return buildString {
            append("https://stepq.in").append(path.removePrefix(IN_APP_PREFIX))
            u.rawQuery?.let { append('?').append(it) }
            u.rawFragment?.let { append('#').append(it) }
        }
    }

    /** The site's "Connect with the founder" form: in the app, the Help form does that job. */
    fun isContactForm(url: String): Boolean {
        val u = parse(url) ?: return false
        return u.host?.lowercase() in HOSTS && (u.rawQuery ?: "").split('&').any { it == "modal=founder" }
    }

    /** What an email link is about, from its address and subject. */
    fun topicForEmail(mailto: String): HelpTopic {
        val m = runCatching { java.net.URLDecoder.decode(mailto, "UTF-8") }.getOrDefault(mailto).lowercase()
        return when {
            "grievance" in m -> HelpTopic.Grievance
            "data" in m || "privacy" in m -> HelpTopic.Privacy
            "feedback" in m -> HelpTopic.Idea
            else -> HelpTopic.Help
        }
    }

    /** A page title without the site's " · StepQ" ending. */
    fun cleanTitle(title: String?): String? = title?.substringBefore(" · StepQ")?.trim()?.takeIf {
        it.isNotEmpty() && !it.startsWith("http") && !it.contains("stepq.in")
    }
}

/** The legal pages, as the in-app browser shows them. */
object LegalPages {
    fun privacy() = InApp.Page.Web(Legal.PRIVACY_URL)
    fun healthData() = InApp.Page.Web(Legal.HEALTH_DATA_URL)
    fun terms() = InApp.Page.Web(Legal.TERMS_URL)
    fun communityRules() = InApp.Page.Web(Legal.COMMUNITY_RULES_URL)
    fun grievance() = InApp.Page.Web(Legal.GRIEVANCE_URL)
}
