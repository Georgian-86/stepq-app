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
import androidx.compose.material.icons.outlined.DirectionsWalk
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.stepq.app.ui.components.LocalMotionEnabled
import com.stepq.app.ui.theme.StepqColors
import com.stepq.app.ui.theme.StepqDimens
import com.stepq.app.ui.theme.StepqType

/**
 * One banner on Home: StepQ's own for now, ads maybe later. [sponsor] is the small line above the title. [url] is where a tap goes; a banner without one
 * (the placeholders below) does nothing when tapped.
 */
data class AdBanner(
    val id: String,
    val sponsor: String,
    val title: String,
    val subtitle: String,
    val cta: String,
    val background: Color,
    val accent: Color,
    val icon: ImageVector,
    val url: String? = null,
)

/**
 * The five banners Home shows. For now they're StepQ's own banners (no third-party ads);
 * edit them here, and give one a [AdBanner.url] to make a tap open it.
 */
val homeAdBanners: List<AdBanner> = listOf(
    AdBanner(
        "challenge", "StepQ challenges", "Monthly challenge", "Climb the leaderboard with every walk.",
        "Join now", Color(0xFFEAF2FF), Color(0xFF1D4ED8), Icons.Outlined.EmojiEvents,
    ),
    AdBanner(
        "invite", "Better together", "Walk with friends", "Invite friends and start a streak together.",
        "Invite", Color(0xFFE6F7F6), Color(0xFF0F766E), Icons.Outlined.GroupAdd,
    ),
    AdBanner(
        "selfie", "Step selfie", "Show off your steps", "Snap a selfie with your steps on a sticker.",
        "Try it", Color(0xFFFFF3D6), Color(0xFF8A5A00), Icons.Outlined.PhotoCamera,
    ),
    AdBanner(
        "streaks", "Streaks", "Keep streaks alive", "Share your steps every day to keep them going.",
        "Share", Color(0xFFFDE6E1), Color(0xFFB8321C), Icons.Outlined.LocalFireDepartment,
    ),
    AdBanner(
        "10k", "Daily tip", "Walk 10K today", "A 20-minute walk after dinner gets you close.",
        "Let's go", Color(0xFFF3F0FC), Color(0xFF5B3BA8), Icons.Outlined.DirectionsWalk,
    ),
)

private const val AutoAdvanceMs = 4_000L

/**
 * A swipeable row of banners, like the offer carousels in food and grocery apps: the
 * next banner peeks in from the right, it moves on by itself every few seconds (not while
 * the user is swiping), and dots underneath show where you are.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AdCarousel(banners: List<AdBanner>, modifier: Modifier = Modifier) {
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
    val uri = LocalUriHandler.current
    Column(modifier.fillMaxWidth()) {
        HorizontalPager(
            state = pager,
            // The next banner peeks in, so it reads as something to swipe.
            contentPadding = PaddingValues(end = 28.dp),
            pageSpacing = 10.dp,
            modifier = Modifier.fillMaxWidth(),
        ) { page ->
            val ad = banners[page]
            AdCard(ad, onClick = { ad.url?.let { runCatching { uri.openUri(it) } } })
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
internal fun AdCard(ad: AdBanner, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(148.dp)
            .clip(RoundedCornerShape(StepqDimens.RadiusM))
            .background(ad.background)
            .clickable(role = Role.Button, onClickLabel = ad.cta, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "${ad.title}. ${ad.subtitle}" },
    ) {
        // Big soft circle with the product icon on the right, like a product shot.
        Box(
            Modifier
                .size(120.dp)
                .align(Alignment.CenterEnd)
                .offset(x = 24.dp)
                .clip(CircleShape)
                .background(ad.accent.copy(alpha = 0.12f)),
        )
        Icon(
            ad.icon,
            contentDescription = null,
            tint = ad.accent,
            modifier = Modifier.size(56.dp).align(Alignment.CenterEnd).offset(x = (-14).dp),
        )
        // Top to bottom: label, title, subtitle, button. The button always keeps its full
        // size at the bottom; if a big font or a narrow phone leaves less room, the subtitle
        // gives way (fewer lines, then an ellipsis) instead of the button being squashed.
        Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 92.dp, top = 12.dp, bottom = 12.dp)) {
            Text(ad.sponsor, style = StepqType.Small, color = StepqColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                ad.title, style = StepqType.Subheading, color = ad.accent,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Box(Modifier.weight(1f).fillMaxWidth().padding(top = 2.dp)) {
                Text(
                    ad.subtitle, style = StepqType.Small, color = StepqColors.Ink,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                Modifier
                    .height(32.dp)
                    .clip(CircleShape)
                    .background(ad.accent)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(ad.cta.uppercase(), style = StepqType.SmallStrong, color = StepqColors.White, maxLines = 1, softWrap = false)
            }
        }
    }
}
