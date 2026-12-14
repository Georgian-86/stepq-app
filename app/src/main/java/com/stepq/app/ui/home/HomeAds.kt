package com.stepq.app.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.outlined.DirectionsRun
import androidx.compose.material.icons.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.LocalDrink
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import android.content.Context
import com.stepq.app.data.HomeBanner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.stepq.app.ui.components.LocalMotionEnabled
import com.stepq.app.ui.theme.StepqColors
import com.stepq.app.ui.theme.StepqDimens
import com.stepq.app.ui.theme.StepqType

/** How a [HomeBanner] looks: its colour and icon names, drawn by the app. */
internal data class BannerLook(val background: Color, val accent: Color, val icon: ImageVector)

private val colors = mapOf(
    "blue" to (Color(0xFFEAF2FF) to Color(0xFF1D4ED8)),
    "teal" to (Color(0xFFE6F7F6) to Color(0xFF0F766E)),
    "gold" to (Color(0xFFFFF3D6) to Color(0xFF8A5A00)),
    "red" to (Color(0xFFFDE6E1) to Color(0xFFB8321C)),
    "purple" to (Color(0xFFF3F0FC) to Color(0xFF5B3BA8)),
    "green" to (Color(0xFFEEF6F0) to Color(0xFF0A7F3F)),
)

private val icons = mapOf(
    "trophy" to Icons.Outlined.EmojiEvents,
    "friends" to Icons.Outlined.GroupAdd,
    "camera" to Icons.Outlined.PhotoCamera,
    "fire" to Icons.Outlined.LocalFireDepartment,
    "walk" to Icons.Outlined.DirectionsWalk,
    "run" to Icons.Outlined.DirectionsRun,
    "heart" to Icons.Outlined.FavoriteBorder,
    "gift" to Icons.Outlined.CardGiftcard,
    "star" to Icons.Outlined.StarOutline,
    "water" to Icons.Outlined.LocalDrink,
)

/** Unknown names (a newer admin panel, say) fall back to blue and the walker. */
internal fun lookOf(b: HomeBanner): BannerLook {
    val (bg, accent) = colors[b.color] ?: colors.getValue("blue")
    return BannerLook(bg, accent, icons[b.icon] ?: Icons.Outlined.DirectionsWalk)
}

/**
 * The banners the app shows until it has loaded the admin panel's ones (first launch with no
 * connection, or before the banners migration is applied). Same as the migration's starting five.
 */
val defaultHomeBanners: List<HomeBanner> = listOf(
    HomeBanner("b0000000-0000-4000-8000-000000000001", 1, "StepQ challenges", "Monthly challenge",
        "Climb the leaderboard with every walk.", "Join now", "stepq://challenges", "blue", "trophy"),
    HomeBanner("b0000000-0000-4000-8000-000000000002", 2, "Better together", "Walk with friends",
        "Invite friends and start a streak together.", "Invite", "stepq://friends", "teal", "friends"),
    HomeBanner("b0000000-0000-4000-8000-000000000003", 3, "Step selfie", "Show off your steps",
        "Snap a selfie with your steps on a sticker.", "Try it", "stepq://selfie", "gold", "camera"),
    HomeBanner("b0000000-0000-4000-8000-000000000004", 4, "Streaks", "Keep streaks alive",
        "Share your steps every day to keep them going.", "Share", "stepq://streaks", "red", "fire"),
    HomeBanner("b0000000-0000-4000-8000-000000000005", 5, "Daily tip", "Walk 10K today",
        "A 20-minute walk after dinner gets you close.", "Let's go", null, "purple", "walk"),
)

/** The last banners loaded, so Home shows them at once next time. */
object BannerCache {
    private const val KEY = "home_banners"
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private val serializer = kotlinx.serialization.builtins.ListSerializer(HomeBanner.serializer())

    fun read(context: Context): List<HomeBanner>? = runCatching {
        prefs(context).getString(KEY, null)?.let { json.decodeFromString(serializer, it) }
    }.getOrNull()

    fun write(context: Context, banners: List<HomeBanner>) {
        runCatching { prefs(context).edit().putString(KEY, json.encodeToString(serializer, banners)).apply() }
    }

    private fun prefs(context: Context) = context.getSharedPreferences("stepq", Context.MODE_PRIVATE)
}

private const val AutoAdvanceMs = 4_000L

/**
 * A swipeable row of banners, like the offer carousels in food and grocery apps: the
 * next banner peeks in from the right, it moves on by itself every few seconds (not while
 * the user is swiping), and dots underneath show where you are.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AdCarousel(banners: List<HomeBanner>, onOpen: (HomeBanner) -> Unit, modifier: Modifier = Modifier) {
    if (banners.isEmpty()) return
    val pager = rememberPagerState(pageCount = { banners.size })
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    val motion = LocalMotionEnabled.current
    LaunchedEffect(pager, dragged, motion) {
        if (!motion || dragged || banners.size < 2) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(AutoAdvanceMs)
            pager.animateScrollToPage((pager.currentPage + 1) % banners.size)
        }
    }
    Column(modifier.fillMaxWidth()) {
        HorizontalPager(
            state = pager,
            // The next banner peeks in, so it reads as something to swipe.
            contentPadding = PaddingValues(end = 28.dp),
            pageSpacing = 10.dp,
            modifier = Modifier.fillMaxWidth(),
        ) { page ->
            val ad = banners[page]
            AdCard(ad, onClick = { onOpen(ad) })
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().semantics { contentDescription = "Banner ${pager.currentPage + 1} of ${banners.size}" },
            horizontalArrangement = Arrangement.Center,
        ) {
            banners.indices.forEach { i ->
                val on = i == pager.currentPage
                Box(
                    Modifier
                        .padding(horizontal = 3.dp)
                        .height(6.dp)
                        .width(if (on) 18.dp else 6.dp)
                        .clip(CircleShape)
                        .background(if (on) StepqColors.Deep else StepqColors.Line),
                )
            }
        }
    }
}

@Composable
internal fun AdCard(ad: HomeBanner, onClick: () -> Unit) {
    val look = lookOf(ad)
    Box(
        Modifier
            .fillMaxWidth()
            .height(148.dp)
            .clip(RoundedCornerShape(StepqDimens.RadiusM))
            .background(look.background)
            .clickable(enabled = ad.link != null, role = Role.Button, onClickLabel = ad.cta.ifBlank { null }, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "${ad.title}. ${ad.subtitle}" },
    ) {
        // Big soft circle with the product icon on the right, like a product shot.
        Box(
            Modifier
                .size(120.dp)
                .align(Alignment.CenterEnd)
                .offset(x = 24.dp)
                .clip(CircleShape)
                .background(look.accent.copy(alpha = 0.12f)),
        )
        Icon(
            look.icon,
            contentDescription = null,
            tint = look.accent,
            modifier = Modifier.size(56.dp).align(Alignment.CenterEnd).offset(x = (-14).dp),
        )
        // Top to bottom: label, title, subtitle, button. The button always keeps its full
        // size at the bottom; if a big font or a narrow phone leaves less room, the subtitle
        // gives way (fewer lines, then an ellipsis) instead of the button being squashed.
        Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 92.dp, top = 12.dp, bottom = 12.dp)) {
            if (ad.label.isNotBlank()) Text(ad.label, style = StepqType.Small, color = StepqColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                ad.title, style = StepqType.Subheading, color = look.accent,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Box(Modifier.weight(1f).fillMaxWidth().padding(top = 2.dp)) {
                Text(
                    ad.subtitle, style = StepqType.Small, color = StepqColors.Ink,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            if (ad.cta.isNotBlank()) Box(
                Modifier
                    .height(32.dp)
                    .clip(CircleShape)
                    .background(look.accent)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(ad.cta.uppercase(), style = StepqType.SmallStrong, color = StepqColors.White, maxLines = 1, softWrap = false)
            }
        }
    }
}
