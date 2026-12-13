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
import androidx.compose.material.icons.outlined.DirectionsRun
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.LocalDrink
import androidx.compose.material.icons.outlined.SelfImprovement
import androidx.compose.material.icons.outlined.Watch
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
 * One advertisement banner on Home. [url] is where a tap goes; a banner without one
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
 * The five banners Home shows. These are placeholders with made-up sponsors until real
 * partners and creatives are in; swap them here (or load them from the backend later).
 */
val homeAdBanners: List<AdBanner> = listOf(
    AdBanner(
        "shoes", "Sponsored", "Running shoes, 30% off", "Light, cushioned pairs for your daily 10K.",
        "Shop now", Color(0xFFEAF2FF), Color(0xFF1D4ED8), Icons.Outlined.DirectionsRun,
    ),
    AdBanner(
        "hydration", "Sponsored", "Stay hydrated on the go", "Electrolyte drinks from ₹29, delivered in minutes.",
        "Order now", Color(0xFFE6F7F6), Color(0xFF0F766E), Icons.Outlined.LocalDrink,
    ),
    AdBanner(
        "band", "Sponsored", "Fitness bands from ₹1,499", "Track steps, sleep and heart rate all day.",
        "Explore", Color(0xFFFFF3D6), Color(0xFF8A5A00), Icons.Outlined.Watch,
    ),
    AdBanner(
        "protein", "Sponsored", "Protein snacks, buy 2 get 1", "Bars and shakes for after your walk.",
        "Grab deal", Color(0xFFFDE6E1), Color(0xFFB8321C), Icons.Outlined.FitnessCenter,
    ),
    AdBanner(
        "yoga", "Sponsored", "Yoga mats starting ₹399", "Stretch it out on rest days.",
        "Shop now", Color(0xFFF3F0FC), Color(0xFF5B3BA8), Icons.Outlined.SelfImprovement,
    ),
)

private const val AutoAdvanceMs = 4_000L

/**
 * A swipeable row of ad banners, like the offer carousels in food and grocery apps: the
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
private fun AdCard(ad: AdBanner, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(132.dp)
            .clip(RoundedCornerShape(StepqDimens.RadiusM))
            .background(ad.background)
            .clickable(role = Role.Button, onClickLabel = ad.cta, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "Ad: ${ad.title}. ${ad.subtitle}" },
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
        Column(
            Modifier.fillMaxSize().padding(start = 16.dp, end = 96.dp, top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(ad.sponsor, style = StepqType.Small, color = StepqColors.Muted, maxLines = 1)
                Text(
                    ad.title, style = StepqType.Subheading, color = ad.accent,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    ad.subtitle, style = StepqType.Small, color = StepqColors.Ink,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(ad.accent)
                    .padding(horizontal = 14.dp, vertical = 5.dp),
            ) {
                Text(ad.cta.uppercase(), style = StepqType.SmallStrong, color = StepqColors.White)
            }
        }
        // The "AD" tag, top right, so it's never mistaken for StepQ's own content.
        Text(
            "AD",
            style = StepqType.Label,
            color = StepqColors.Muted,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(StepqColors.White.copy(alpha = 0.85f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}
