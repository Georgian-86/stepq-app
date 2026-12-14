package com.stepq.app.data

import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.serialization.Serializable

/**
 * One banner on Home, as admins set it in the stepq.in admin panel (`app.home_banners`).
 * [color] and [icon] are names (see the migration for the allowed ones); the app draws them.
 * [link] is a web page (https://...), a screen in the app ([BannerLink.screen]) or null.
 */
@Serializable
data class HomeBanner(
    val id: String,
    val position: Int = 0,
    val label: String = "",
    val title: String,
    val subtitle: String = "",
    val cta: String = "",
    val link: String? = null,
    val color: String = "blue",
    val icon: String = "walk",
)

/** Where a banner's link goes. */
object BannerLink {
    const val APP_PREFIX = "stepq://"

    /** The app screen a `stepq://` link names (challenges, friends, streaks, selfie), else null. */
    fun screen(link: String?): String? =
        link?.takeIf { it.startsWith(APP_PREFIX) }?.removePrefix(APP_PREFIX)?.takeIf { it.isNotBlank() }

    /** The web page a link opens, if it is one. Only https links are opened. */
    fun web(link: String?): String? = link?.takeIf { it.startsWith("https://") }
}

internal object HomeBanners {
    private val COLS = Columns.list("id", "position", "label", "title", "subtitle", "cta", "link", "color", "icon")

    /** The banners that are switched on, in order. */
    suspend fun active(db: Postgrest): List<HomeBanner> =
        db["home_banners"].select(COLS) {
            filter { eq("active", true) }
            order("position", Order.ASCENDING)
            order("created_at", Order.ASCENDING)
        }.decodeList<HomeBanner>()
}
