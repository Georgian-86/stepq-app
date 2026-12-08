package com.stepq.app.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stepq.app.data.StepShare
import com.stepq.app.ui.components.BackArrow
import com.stepq.app.ui.components.StepqButton
import com.stepq.app.ui.components.StreakRunner
import com.stepq.app.ui.onboarding.formatSteps
import com.stepq.app.ui.theme.StepqColors
import com.stepq.app.ui.theme.StepqDimens
import com.stepq.app.ui.theme.StepqType
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * A streak's chat, Snapchat style: every day either of us shared steps with the other, as
 * bubbles (mine on the right, theirs on the left), with who walked more on days we both
 * shared, and the milestones the streak passed. Sharing today's steps is one tap at the bottom.
 */
@Composable
fun StreakChatScreen(
    row: StreakRow,
    mySteps: Int,
    sharing: Boolean,
    onShare: () -> Unit,
    onBack: () -> Unit,
    load: suspend () -> Result<List<StepShare>>,
) {
    BackHandler(onBack = onBack)
    val today = LocalDate.now()
    val first = row.person.displayName.substringBefore(' ')
    // Reload after each share so today's bubble appears.
    var reloads by remember { mutableStateOf(0) }
    LaunchedEffect(row.sharedToday) { reloads++ }
    val shares by produceState<Result<List<StepShare>>?>(null, reloads) { value = load() }
    val days = remember(shares) { shares?.getOrNull()?.let { chatDays(it, row.person.id) } }

    Column(Modifier.fillMaxSize().background(StepqColors.White)) {
        Header(row, today, onBack)
        com.stepq.app.ui.components.StepqRefreshBox(onRefresh = { reloads++ }, modifier = Modifier.weight(1f).fillMaxWidth()) {
            // Scrollable even when short, so pulling down to refresh works on every state.
            if (days.isNullOrEmpty()) androidx.compose.foundation.layout.Spacer(
                Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()),
            )
            when {
                shares == null -> com.stepq.app.ui.components.SkeletonList(rows = 5, modifier = Modifier.align(Alignment.TopCenter).padding(20.dp))
                days.isNullOrEmpty() -> Column(
                    Modifier.align(Alignment.Center).padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("👟", fontSize = 40.sp)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (shares?.isFailure == true) "Couldn't load your chat. Check your connection." else "Share your steps with $first to start your streak chat.",
                        style = StepqType.Body, color = StepqColors.Muted, textAlign = TextAlign.Center,
                    )
                }
                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    reverseLayout = true,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    items(days, key = { it.day.toString() }) { d -> DayBlock(d, today, first) }
                }
            }
        }
        Footer(row, mySteps, sharing, first, onShare)
    }
}

@Composable
private fun Header(row: StreakRow, today: LocalDate, onBack: () -> Unit) {
    val (tier, badge) = streakTier(row.streak)
    Column(Modifier.fillMaxWidth().background(StepqColors.Page).statusBarsPadding().padding(horizontal = 20.dp).padding(bottom = 14.dp)) {
        Spacer(Modifier.height(4.dp))
        BackArrow(onBack)
        Row(verticalAlignment = Alignment.CenterVertically) {
            com.stepq.app.ui.components.PersonAvatar(row.person.avatar, 48.dp, row.person.id)
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(row.person.displayName, style = StepqType.Heading, color = StepqColors.Ink, maxLines = 1)
                Text("$badge  $tier", style = StepqType.SmallStrong, color = StepqColors.Deep)
            }
            if (row.streak > 0) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(StreakRunner, contentDescription = null, tint = StepqColors.Ink, modifier = Modifier.size(24.dp))
                        Text(row.streak.toString(), style = StepqType.NumberL, color = StepqColors.Ink)
                    }
                    Text("day streak", style = StepqType.Small, color = StepqColors.Muted)
                }
            }
        }
        if (row.streak > 0) {
            Spacer(Modifier.height(12.dp))
            val start = streakStart(today, row.streak, row.sharedToday)
            val next = nextMilestone(row.streak)
            if (next != null) {
                val prev = STREAK_MILESTONES.lastOrNull { it <= row.streak } ?: 0
                LinearProgressIndicator(
                    progress = { (row.streak - prev).toFloat() / (next - prev) },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    color = StepqColors.Leaf,
                    trackColor = StepqColors.Mint,
                    drawStopIndicator = {},
                )
                Spacer(Modifier.height(6.dp))
            }
            Text(
                buildString {
                    start?.let { append("Since ${chatDayLabel(it, today)}") }
                    if (next != null) append(" · ${next - row.streak} more ${if (next - row.streak == 1) "day" else "days"} to $next")
                },
                style = StepqType.Small, color = StepqColors.Muted,
            )
        }
    }
}

@Composable
private fun DayBlock(d: ChatDay, today: LocalDate, first: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(
            chatDayLabel(d.day, today),
            style = StepqType.Label, color = StepqColors.Muted,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 6.dp),
        )
        d.milestone?.let { m ->
            Text(
                "🎉 $m-day streak!",
                style = StepqType.SmallStrong, color = StepqColors.Ink,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 6.dp)
                    .clip(CircleShape)
                    .background(StepqColors.MangoSoft)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }
        d.theirs?.let { Bubble(it, mine = false, who = first) }
        d.mine?.let { Bubble(it, mine = true, who = "You", streakDay = d.streakDay) }
        versusLine(d, first)?.let {
            Text(it, style = StepqType.Small, color = StepqColors.Muted, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp))
        }
    }
}

@Composable
private fun Bubble(steps: Int, mine: Boolean, who: String, streakDay: Int = 0) {
    Box(Modifier.fillMaxWidth().padding(vertical = 3.dp), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(
            Modifier
                .widthIn(max = 260.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 18.dp, topEnd = 18.dp,
                        bottomStart = if (mine) 18.dp else 4.dp,
                        bottomEnd = if (mine) 4.dp else 18.dp,
                    ),
                )
                .background(if (mine) StepqColors.Deep else StepqColors.Mint)
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .semantics(mergeDescendants = true) { contentDescription = "$who shared ${formatSteps(steps)} steps" },
        ) {
            val text = if (mine) StepqColors.White else StepqColors.Ink
            Text(if (mine) "You shared" else "$who shared", style = StepqType.Small, color = text.copy(alpha = 0.8f))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(formatSteps(steps), style = StepqType.NumberL, color = text)
                Text(" steps", style = StepqType.SmallStrong, color = text.copy(alpha = 0.8f), modifier = Modifier.padding(bottom = 4.dp))
            }
            if (mine && streakDay > 1) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(StreakRunner, contentDescription = null, tint = StepqColors.Mango, modifier = Modifier.size(13.dp))
                    Text(" day $streakDay", style = StepqType.SmallStrong, color = StepqColors.Mango)
                }
            }
        }
    }
}

@Composable
private fun Footer(row: StreakRow, mySteps: Int, sharing: Boolean, first: String, onShare: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(StepqColors.White)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        if (row.sharedToday) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(StepqDimens.RadiusM)).background(StepqColors.LeafSoft).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("✓", style = StepqType.Heading, color = StepqColors.Deep)
                Spacer(Modifier.width(10.dp))
                Text("Shared today. Come back tomorrow to keep it going.", style = StepqType.SmallStrong, color = StepqColors.Deep)
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SnapButton(row, mySteps, onShare)
                Spacer(Modifier.width(10.dp))
                StepqButton("Update with ${formatSteps(mySteps)} steps", onShare, Modifier.weight(1f), loading = sharing, style = com.stepq.app.ui.components.StepqButtonStyle.Outline)
            }
        } else {
            if (row.streak > 0) {
                Text(
                    "⏳ Ends in ${timeLeftToday(LocalDateTime.now())}. Share to keep your ${row.streak}-day streak with $first.",
                    style = StepqType.SmallStrong,
                    color = if (endsSoon(LocalDateTime.now().toLocalTime())) StepqColors.TomatoText else StepqColors.Ink,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                SnapButton(row, mySteps, onShare)
                Spacer(Modifier.width(10.dp))
                StepqButton("Share today's ${formatSteps(mySteps)} steps", onShare, Modifier.weight(1f), loading = sharing)
            }
        }
    }
}

/**
 * Snap your steps: the step selfie camera with our streak and today's steps on the sticker.
 * Sharing or saving the photo also shares today's steps with this friend.
 */
@Composable
private fun SnapButton(row: StreakRow, mySteps: Int, onShare: () -> Unit) {
    Box(
        Modifier
            .size(52.dp)
            .clip(CircleShape)
            .background(StepqColors.Ink)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = "Snap your steps for ${row.person.displayName}") {
                com.stepq.app.ui.selfie.StepSelfie.show(
                    com.stepq.app.ui.selfie.SelfieFriend(row.person.id, row.person.displayName, if (row.sharedToday) row.streak - 1 else row.streak, onShare),
                    steps = mySteps,
                )
            }
            .semantics { contentDescription = "Snap your steps" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(androidx.compose.material.icons.Icons.Outlined.PhotoCamera, contentDescription = null, tint = StepqColors.White, modifier = Modifier.size(24.dp))
    }
}
