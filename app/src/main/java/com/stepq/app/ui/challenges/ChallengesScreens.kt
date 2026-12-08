package com.stepq.app.ui.challenges

import com.stepq.app.ui.components.pullStart
import com.stepq.app.ui.components.BackArrow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import com.stepq.app.ui.components.appear
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.stepq.app.R
import com.stepq.app.data.ChallengeCard
import com.stepq.app.data.ChallengesRepository
import com.stepq.app.data.Ranked
import com.stepq.app.ui.components.SectionLabel
import com.stepq.app.ui.components.StepqAvatar
import com.stepq.app.ui.components.StepqButton
import com.stepq.app.ui.onboarding.formatSteps
import com.stepq.app.ui.theme.StepqColors
import com.stepq.app.ui.theme.StepqDimens
import com.stepq.app.ui.theme.StepqType
import java.time.LocalDate

/** A22 weekly and A23 monthly rankings, plus challenges to join. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChallengesScreen(
    state: ChallengesUiState,
    monthly: Boolean,
    onPeriod: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onOpen: (String) -> Unit,
    today: LocalDate = LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")),
) {
    com.stepq.app.ui.components.StepqRefreshBox(onRefresh = onRefresh, busy = state.loading || state.refreshing, modifier = Modifier.fillMaxSize().background(StepqColors.White)) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(12.dp))
            Text("Challenges", style = StepqType.Title, color = StepqColors.Ink)
            com.stepq.app.ui.components.RefreshingBar(state.refreshing, Modifier.padding(top = 8.dp))
            Spacer(Modifier.height(16.dp))
            Switch(monthly, onPeriod)
            Spacer(Modifier.height(16.dp))
            val data = state.data
            PeriodCard(today, monthly, data?.let { rankingScope(it.country, if (monthly) it.monthlyCount else it.weeklyCount) })
            when {
                data == null && state.loading -> com.stepq.app.ui.components.PodiumSkeleton(Modifier.padding(top = 20.dp))
                data == null -> Text(state.error ?: "Couldn't load challenges.", style = StepqType.Body, color = StepqColors.TomatoText, modifier = Modifier.padding(top = 16.dp))
                else -> {
                    val board = if (monthly) data.monthly else data.weekly
                    Spacer(Modifier.height(20.dp))
                    Podium(board.take(3))
                    val myRank = board.indexOfFirst { it.isMe }
                    // Outside the top 3 (or not on the board yet): a "Your rank" card under the podium.
                    if (myRank >= 3 || myRank < 0) {
                        Spacer(Modifier.height(14.dp))
                        Box(Modifier.appear(0)) {
                            YourRankCard(
                                me = board.getOrNull(myRank),
                                rank = board.getOrNull(myRank)?.let { it.rank.takeIf { r -> r > 0 } ?: (myRank + 1) },
                                ahead = board.getOrNull(myRank - 1)?.takeIf { myRank > 0 },
                                total = if (monthly) data.monthlyCount else data.weeklyCount,
                                monthly = monthly,
                            )
                        }
                    }
                    board.drop(3).forEachIndexed { i, r -> if (!r.isMe) Box(Modifier.appear(i)) { RankRow(r.rank.takeIf { it > 0 } ?: (i + 4), r, highlight = false) } }
                    if (board.size <= 1) {
                        Text(
                            "No one else in ${countryName(data.country) ?: "your country"} has walked this ${if (monthly) "month" else "week"} yet. Invite friends to join you.",
                            style = StepqType.Small,
                            color = StepqColors.Muted,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Challenges to join", style = StepqType.Subheading, color = StepqColors.Ink, modifier = Modifier.weight(1f))
                        val open = data.challenges.count { it.myJoinedAt == null }
                        if (data.challenges.isNotEmpty()) Text("$open open", style = StepqType.Small, color = StepqColors.Muted)
                    }
                    if (data.challenges.isEmpty()) {
                        Text(
                            "No partner challenges right now. New ones show up here.",
                            style = StepqType.Small,
                            color = StepqColors.Muted,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    data.challenges.forEachIndexed { i, c ->
                        Spacer(Modifier.height(12.dp))
                        Box(Modifier.appear(i)) { ChallengeRow(c) { onOpen(c.challenge.id) } }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Switch(monthly: Boolean, onPeriod: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(StepqColors.Mint)
            .padding(4.dp),
    ) {
        listOf(false to "Weekly", true to "Monthly").forEach { (m, label) ->
            val selected = m == monthly
            Box(
                Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(19.dp))
                    .background(if (selected) StepqColors.White else StepqColors.Mint)
                    .clickable(role = Role.Tab) { onPeriod(m) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = if (selected) StepqType.SmallStrong else StepqType.Small, color = if (selected) StepqColors.Ink else StepqColors.Muted)
            }
        }
    }
}

@Composable
private fun PeriodCard(today: LocalDate, monthly: Boolean, scope: String?) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(StepqDimens.RadiusM))
            .background(StepqColors.MangoSoft)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (monthly) "This month" else "This week", style = StepqType.BodyStrong, color = StepqColors.Ink, modifier = Modifier.weight(1f))
            Text(
                endsIn(periodEnd(today, monthly)),
                style = StepqType.SmallStrong,
                color = StepqColors.Ink,
                modifier = Modifier.clip(CircleShape).background(StepqColors.Mango).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(periodLabel(today, monthly), style = StepqType.Small, color = StepqColors.Muted)
        if (scope != null) Text(scope, style = StepqType.SmallStrong, color = StepqColors.Ink, modifier = Modifier.padding(top = 2.dp))
        RewardLine(monthly)
    }
}

/** Whether my plan can win this period's reward (weekly for everyone; monthly with Pro, by default). */
@Composable
private fun RewardLine(monthly: Boolean) {
    val plan by com.stepq.app.data.Pro.plan.collectAsState()
    val p = plan ?: return
    val key = if (monthly) com.stepq.app.data.MyPlan.F.REWARD_MONTHLY else com.stepq.app.data.MyPlan.F.REWARD_WEEKLY
    if (p.feature(key) == null) return
    val eligible = p.has(key)
    Row(
        Modifier
            .padding(top = 8.dp)
            .clip(CircleShape)
            .background(if (eligible) StepqColors.White else com.stepq.app.ui.theme.ProColors.Champagne2)
            .clickable(enabled = !eligible, role = Role.Button) { com.stepq.app.ui.components.ProSheets.show(key) }
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (eligible) "🎁 You can win this ${if (monthly) "month" else "week"}'s reward" else "🎁 Monthly reward is for Pro members",
            style = StepqType.Small,
            color = StepqColors.Ink,
        )
        if (!eligible) {
            Spacer(Modifier.width(6.dp))
            com.stepq.app.ui.components.ProTag()
        }
    }
}

@Composable
private fun Podium(top: List<Ranked>) {
    // Order on the podium: 2nd, 1st, 3rd.
    val order = listOf(1, 0, 2)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
        order.forEach { i ->
            val r = top.getOrNull(i)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                if (r != null) {
                    com.stepq.app.ui.components.PersonAvatar(r.person.avatar, if (i == 0) 52.dp else 44.dp, r.person.id)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (r.isMe) "You" else r.person.displayName.substringBefore(' '),
                        style = StepqType.SmallStrong,
                        color = StepqColors.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(formatSteps(r.steps), style = StepqType.Small, color = StepqColors.Muted)
                    Spacer(Modifier.height(8.dp))
                }
                val h: Dp = when (i) { 0 -> 78.dp; 1 -> 56.dp; else -> 42.dp }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(h)
                        .clip(RoundedCornerShape(StepqDimens.RadiusS))
                        .background(if (i == 0) StepqColors.Mango else StepqColors.Mint),
                    contentAlignment = Alignment.Center,
                ) {
                    Text((i + 1).toString(), style = StepqType.NumberM, color = StepqColors.Ink)
                }
            }
        }
    }
}

/** "Your rank" when you're not on the podium: place, steps, and how far to the next place. */
@Composable
private fun YourRankCard(me: Ranked?, rank: Int?, ahead: Ranked?, total: Int, monthly: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(StepqDimens.RadiusM))
            .background(StepqColors.Deep)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Your rank", style = StepqType.SmallStrong, color = StepqColors.Mint)
            Text(
                if (rank != null) "#$rank" + (if (total > 0) " of $total" else "") else "Not ranked yet",
                style = StepqType.NumberM,
                color = StepqColors.White,
            )
            val gap = if (me != null && ahead != null) (ahead.steps - me.steps + 1).coerceAtLeast(1) else null
            Text(
                when {
                    me == null -> "Walk this ${if (monthly) "month" else "week"} to get on the board."
                    gap != null -> "${formatSteps(gap)} steps to move up to #${ahead!!.rank.takeIf { it > 0 } ?: rank!! - 1}"
                    else -> "${formatSteps(me.steps)} steps"
                },
                style = StepqType.Small,
                color = StepqColors.Mint,
            )
        }
        if (me != null) {
            Column(horizontalAlignment = Alignment.End) {
                com.stepq.app.ui.components.PersonAvatar(me.person.avatar, 40.dp, me.person.id)
                Text(formatSteps(me.steps), style = StepqType.SmallStrong, color = StepqColors.White, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun RankRow(rank: Int, r: Ranked, highlight: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .clip(RoundedCornerShape(StepqDimens.RadiusS))
            .background(if (highlight) StepqColors.Mint else StepqColors.White)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(rank.toString(), style = StepqType.BodyStrong, color = StepqColors.Muted, modifier = Modifier.width(26.dp))
        com.stepq.app.ui.components.PersonAvatar(r.person.avatar, 32.dp, r.person.id)
        Row(Modifier.padding(start = 12.dp).weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (r.isMe) "You" else r.person.displayName,
                style = StepqType.BodyStrong,
                color = StepqColors.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            com.stepq.app.ui.components.ProBadgeFor(r.person.id, Modifier.padding(start = 6.dp))
        }
        Text(formatSteps(r.steps), style = StepqType.NumberM, color = StepqColors.Ink)
    }
}

@Composable
private fun ChallengeRow(c: ChallengeCard, onOpen: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(StepqDimens.RadiusM))
            .border(BorderStroke(1.dp, StepqColors.Line), RoundedCornerShape(StepqDimens.RadiusM))
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(48.dp).clip(RoundedCornerShape(StepqDimens.RadiusS)).background(StepqColors.MangoSoft),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.TrackChanges, contentDescription = null, tint = StepqColors.Ink) }
        Column(Modifier.padding(horizontal = 12.dp).weight(1f)) {
            if (c.challenge.proOnly) com.stepq.app.ui.components.ProTag(Modifier.padding(bottom = 4.dp))
            Text(c.challenge.title, style = StepqType.BodyStrong, color = StepqColors.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(challengeSubtitle(c), style = StepqType.Small, color = StepqColors.Muted)
        }
        if (c.myJoinedAt == null) {
            Box(
                Modifier.clip(CircleShape).background(StepqColors.Deep).clickable(role = Role.Button, onClick = onOpen).padding(horizontal = 20.dp, vertical = 12.dp),
            ) { Text("Join", style = StepqType.SmallStrong, color = StepqColors.White) }
        } else {
            Text("Joined", style = StepqType.SmallStrong, color = StepqColors.Deep)
        }
    }
}

fun challengeSubtitle(c: ChallengeCard): String {
    val goal = c.challenge.targetSteps?.let { "Walk ${formatSteps(it)} steps by ${shortDate(com.stepq.app.data.parseJavaInstant(c.challenge.endsAt))}" }
        ?: "Ends ${shortDate(com.stepq.app.data.parseJavaInstant(c.challenge.endsAt))}"
    val who = if (c.joined > 0) " · ${formatSteps(c.joined.toInt())} joined" else ""
    return goal + who
}

/** A24: a challenge's details and the Join button. */
@Composable
fun ChallengeDetailScreen(card: ChallengeCard, joining: Boolean, onJoin: () -> Unit, onLeave: () -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val c = card.challenge
    val end = com.stepq.app.data.parseJavaInstant(c.endsAt)
    Column(Modifier.fillMaxSize().background(StepqColors.White).statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(4.dp))
            BackArrow(onBack)
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(StepqDimens.RadiusL)).background(StepqColors.MangoSoft).padding(20.dp),
            ) {
                c.partnerName?.let {
                    Text(it, style = StepqType.SmallStrong, color = StepqColors.Ink, modifier = Modifier.clip(CircleShape).background(StepqColors.White).padding(horizontal = 12.dp, vertical = 6.dp))
                    Spacer(Modifier.height(12.dp))
                }
                if (c.proOnly) {
                    com.stepq.app.ui.components.ProTag()
                    Spacer(Modifier.height(8.dp))
                }
                Text(c.title, style = StepqType.Title, color = StepqColors.Ink)
                c.targetSteps?.let {
                    Spacer(Modifier.height(8.dp))
                    Text("Walk ${formatSteps(it)} steps by ${shortDate(end)}", style = StepqType.BodyStrong, color = StepqColors.Ink)
                }
            }
            Spacer(Modifier.height(16.dp))
            Fact(Icons.Outlined.CalendarMonth, "Ends ${shortDate(end)} · ${daysLeft(end)}")
            Fact(Icons.Outlined.Group, joinedLabel(card.joined))
            c.reward?.let { Fact(Icons.Outlined.CardGiftcard, it) }
            c.description?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = StepqType.Body, color = StepqColors.Ink)
            }
            Spacer(Modifier.height(16.dp))
            SectionLabel("How it works")
            Check("Steps you walk from the day you join count automatically.")
            Check("One reward per person.")
            com.stepq.app.ui.components.StepqTextLink(
                "Official rules",
                { com.stepq.app.ui.inapp.InApp.open(com.stepq.app.ui.inapp.InApp.Page.Web(com.stepq.app.ui.components.Legal.CHALLENGE_RULES_URL)) },
                modifier = Modifier.pullStart(12.dp),
            )
            if (card.myJoinedAt != null) {
                Spacer(Modifier.height(16.dp))
                Progress(card)
                TextButton(onClick = onLeave) { Text("Leave challenge", style = StepqType.SmallStrong, color = StepqColors.TomatoText) }
            }
        }
        if (card.myJoinedAt == null) {
            val plan by com.stepq.app.data.Pro.plan.collectAsState()
            val locked = c.proOnly && plan != null && plan?.has(com.stepq.app.data.MyPlan.F.ALL_CHALLENGES) != true
            if (locked) {
                com.stepq.app.ui.components.GoldButton("Join with StepQ Pro", onJoin, Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
            } else {
                StepqButton("Join challenge", onJoin, Modifier.padding(horizontal = 20.dp, vertical = 16.dp), loading = joining)
            }
        }
    }
}

@Composable
private fun Fact(icon: ImageVector, text: String) {
    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(StepqColors.Mint), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = StepqColors.Deep, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(text, style = StepqType.Body, color = StepqColors.Ink)
    }
}

@Composable
private fun Check(text: String) {
    Row(Modifier.padding(top = 10.dp)) {
        Icon(Icons.Outlined.Check, contentDescription = null, tint = StepqColors.Deep, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = StepqType.Small, color = StepqColors.Ink)
    }
}

@Composable
private fun Progress(card: ChallengeCard) {
    val target = card.challenge.targetSteps ?: return
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(StepqDimens.RadiusM)).background(StepqColors.White).border(BorderStroke(1.dp, StepqColors.Line), RoundedCornerShape(StepqDimens.RadiusM)).padding(16.dp)) {
        Row {
            Text("${formatSteps(card.myProgress.coerceAtMost(target))} of ${formatSteps(target)} steps", style = StepqType.BodyStrong, color = StepqColors.Ink, modifier = Modifier.weight(1f))
            Text(daysLeft(com.stepq.app.data.parseJavaInstant(card.challenge.endsAt)), style = StepqType.Small, color = StepqColors.Muted)
        }
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { (card.myProgress.toFloat() / target).coerceIn(0.02f, 1f) },
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
            color = StepqColors.Leaf,
            trackColor = StepqColors.Mint,
            drawStopIndicator = {},
        )
    }
}

/** A25: joined. */
@Composable
fun ChallengeJoinedScreen(card: ChallengeCard, onDone: () -> Unit, onShare: () -> Unit) {
    BackHandler(onBack = onDone)
    val c = card.challenge
    Column(
        Modifier.fillMaxSize().background(StepqColors.LeafSoft).statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        Image(painterResource(R.drawable.piko_cheer), contentDescription = null, Modifier.size(160.dp))
        Spacer(Modifier.height(20.dp))
        Text("You're in!", style = StepqType.Title, color = StepqColors.Ink)
        Spacer(Modifier.height(10.dp))
        val end = shortDate(com.stepq.app.data.parseJavaInstant(c.endsAt))
        Text(
            listOfNotNull(
                c.targetSteps?.let { "Walk ${formatSteps(it)} steps by $end. Steps from today count." }
                    ?: "You've joined ${c.title}. It ends $end.",
                c.reward,
            ).joinToString("\n"),
            style = StepqType.Body,
            color = StepqColors.Muted,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Progress(card)
        Spacer(Modifier.weight(1f))
        StepqButton("Back to challenges", onDone)
        TextButton(onClick = onShare, modifier = Modifier.padding(bottom = 12.dp)) {
            Text("Share with friends", style = StepqType.SmallStrong, color = StepqColors.Deep)
        }
    }
}
