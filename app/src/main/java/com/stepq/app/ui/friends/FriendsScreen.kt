package com.stepq.app.ui.friends

import com.stepq.app.ui.components.appear
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.PersonRemove
import androidx.compose.material.icons.outlined.PersonAddAlt
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.stepq.app.R
import com.stepq.app.data.FriendToday
import com.stepq.app.data.PersonSummary
import com.stepq.app.ui.components.SectionLabel
import com.stepq.app.ui.components.StepqAvatar
import com.stepq.app.ui.components.StepqButton
import com.stepq.app.ui.home.distanceLabel
import com.stepq.app.ui.onboarding.formatSteps
import com.stepq.app.ui.theme.StepqColors
import com.stepq.app.ui.theme.StepqDimens
import com.stepq.app.ui.theme.StepqType

/** The sections under the Friends tab (A13, Streaks, Community, A18). Community took Groups' place. */
enum class FriendsSection(val label: String) { Friends("Friends"), Streaks("Streaks"), Community("Community"), QRun("QRun") }

/** Title, add-friend button and the Friends / Streaks / Community / QRun switch shared by all sections. */
@Composable
fun FriendsHeader(section: FriendsSection, onSection: (FriendsSection) -> Unit, onAddFriend: () -> Unit) {
    Column(Modifier.statusBarsPadding().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Friends", style = StepqType.Title, color = StepqColors.Ink, modifier = Modifier.weight(1f))
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(StepqColors.Mint)
                    .clickable(onClickLabel = "Add a friend", role = Role.Button, onClick = onAddFriend),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.PersonAddAlt, contentDescription = "Add a friend", tint = StepqColors.Ink)
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(StepqColors.Mint)
                .padding(4.dp),
        ) {
            FriendsSection.entries.forEach { s ->
                val selected = s == section
                Box(
                    Modifier
                        // Longer names get more room, so "Community" fits on one line.
                        .weight(s.label.length + 4f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(19.dp))
                        .background(if (selected) StepqColors.White else StepqColors.Mint)
                        .clickable(role = Role.Tab) { onSection(s) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        s.label,
                        style = if (selected) StepqType.SmallStrong else StepqType.Small,
                        color = if (selected) StepqColors.Ink else StepqColors.Muted,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/** A13 Friends leaderboard and A14 water reminders. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FriendsList(
    state: FriendsUiState,
    onRefresh: () -> Unit,
    onRemind: (PersonSummary) -> Unit,
    onAccept: (PersonSummary) -> Unit,
    onDecline: (PersonSummary) -> Unit,
    onAddFriend: () -> Unit,
    onUnfriend: (PersonSummary) -> Unit = {},
    onBlock: (PersonSummary) -> Unit = {},
) {
    // Tapping a friend (or someone asking to be one) opens Remove friend and Block.
    var options by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf<String?>(null) }
    val optionsFor = options?.let { id ->
        state.data?.board?.firstOrNull { it.person.id == id && !it.isMe }?.person?.let { it to true }
            ?: state.data?.requests?.firstOrNull { it.id == id }?.let { it to false }
    }
    optionsFor?.let { (person, isFriend) ->
        FriendOptionsSheet(person, isFriend, onUnfriend = { onUnfriend(person) }, onBlock = { onBlock(person) }, onDismiss = { options = null })
    }
    com.stepq.app.ui.components.StepqRefreshBox(onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            val data = state.data
            Spacer(Modifier.height(16.dp))
            when {
                data == null && state.loading -> com.stepq.app.ui.components.SkeletonList(rows = 6, modifier = Modifier.padding(top = 16.dp))
                data == null -> Text(
                    state.error ?: "Couldn't load your friends.",
                    style = StepqType.Body,
                    color = StepqColors.TomatoText,
                )
                else -> {
                    WaterBanner(remindersBanner(data.remindersLeft, data.reminderLimit, data.me.plan == "pro"))
                    state.error?.let {
                        Text(it, style = StepqType.Small, color = StepqColors.TomatoText, modifier = Modifier.padding(top = 8.dp))
                    }
                    if (data.requests.isNotEmpty()) {
                        Spacer(Modifier.height(20.dp))
                        SectionLabel("Friend requests")
                        data.requests.forEachIndexed { i, r -> Box(Modifier.appear(i)) { RequestRow(r, onAccept, onDecline, onOptions = { options = r.id }) } }
                    }
                    Spacer(Modifier.height(20.dp))
                    SectionLabel("Today's steps")
                    Spacer(Modifier.height(4.dp))
                    data.board.forEachIndexed { i, row ->
                        BoardRow(
                            modifier = Modifier.appear(i),
                            rank = i + 1,
                            row = row,
                            reminded = row.person.id in data.remindedToday,
                            sending = row.person.id in state.sending,
                            onRemind = { onRemind(row.person) },
                            onOptions = { options = row.person.id },
                        )
                    }
                    if (data.board.size <= 1) {
                        NoFriendsYet(data.me.username, onAddFriend)
                    }
                    Spacer(Modifier.height(96.dp))
                }
            }
        }
    }
}

@Composable
private fun WaterBanner(text: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(StepqDimens.RadiusS))
            .background(StepqColors.MangoSoft)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.WaterDrop, contentDescription = null, tint = StepqColors.Ink, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = StepqType.Small, color = StepqColors.Ink)
    }
}

@Composable
private fun BoardRow(
    rank: Int,
    row: FriendToday,
    reminded: Boolean,
    sending: Boolean,
    modifier: Modifier = Modifier,
    onOptions: () -> Unit = {},
    onRemind: () -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .clip(RoundedCornerShape(StepqDimens.RadiusS))
            .then(
                if (row.isMe) Modifier else Modifier.clickable(
                    role = Role.Button,
                    onClickLabel = "Options for ${row.person.displayName}",
                    onClick = onOptions,
                ),
            )
            .background(if (row.isMe) StepqColors.Mint else StepqColors.White)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(rank.toString(), style = StepqType.BodyStrong, color = StepqColors.Muted, modifier = Modifier.width(22.dp))
        com.stepq.app.ui.components.PersonAvatar(row.person.avatar, 40.dp, row.person.id)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (row.isMe) "You" else row.person.displayName,
                    style = StepqType.BodyStrong,
                    color = StepqColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                com.stepq.app.ui.components.ProBadgeFor(row.person.id, Modifier.padding(start = 6.dp))
            }
            val (d, unit) = distanceLabel(row.distanceM / 1000.0)
            Text(
                "@${row.person.username} · $d $unit",
                style = StepqType.Small,
                color = StepqColors.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(formatSteps(row.steps), style = StepqType.NumberM, color = StepqColors.Ink)
        if (!row.isMe) {
            Spacer(Modifier.width(12.dp))
            WaterButton(row.person.displayName, reminded, sending, onRemind)
        } else {
            Spacer(Modifier.width(4.dp))
        }
    }
}

@Composable
private fun WaterButton(name: String, reminded: Boolean, sending: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(if (reminded) StepqColors.LeafSoft else StepqColors.Mint)
            .clickable(
                enabled = !reminded && !sending,
                onClickLabel = "Send ${name.firstName()} a water reminder",
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        when {
            sending -> com.stepq.app.ui.components.PikoSpinner(28.dp)
            reminded -> Icon(Icons.Outlined.Check, contentDescription = "Reminder sent", tint = StepqColors.Deep, modifier = Modifier.size(20.dp))
            else -> Icon(Icons.Outlined.WaterDrop, contentDescription = "Send a water reminder", tint = StepqColors.Deep, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun RequestRow(
    person: PersonSummary,
    onAccept: (PersonSummary) -> Unit,
    onDecline: (PersonSummary) -> Unit,
    onOptions: () -> Unit = {},
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(StepqDimens.RadiusS))
            .clickable(role = Role.Button, onClickLabel = "Options for ${person.displayName}", onClick = onOptions)
            .background(StepqColors.Page)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        com.stepq.app.ui.components.PersonAvatar(person.avatar, 40.dp, person.id)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(person.displayName, style = StepqType.BodyStrong, color = StepqColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (person.username.isEmpty()) "Wants to be your friend" else "@${person.username}", style = StepqType.Small, color = StepqColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        SmallPill("Decline", filled = false) { onDecline(person) }
        Spacer(Modifier.width(8.dp))
        SmallPill("Accept", filled = true) { onAccept(person) }
    }
}

@Composable
internal fun SmallPill(text: String, filled: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier
            .height(36.dp)
            .clip(CircleShape)
            .background(if (filled) StepqColors.Deep else StepqColors.White)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = StepqType.SmallStrong, color = if (filled) StepqColors.White else StepqColors.Ink)
    }
}

@Composable
private fun NoFriendsYet(username: String, onAddFriend: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(painterResource(R.drawable.piko_happy), contentDescription = null, Modifier.size(96.dp))
        Spacer(Modifier.height(12.dp))
        Text("Walk with friends", style = StepqType.Heading, color = StepqColors.Ink)
        Spacer(Modifier.height(6.dp))
        Text(
            "Add friends by their username to see each other's steps and send water reminders. Yours is @$username.",
            style = StepqType.Body,
            color = StepqColors.Muted,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        StepqButton("Add a friend", onAddFriend)
    }
}

/** Placeholder for sections still being built. */
@Composable
fun SectionComingSoon(title: String, body: String) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(painterResource(R.drawable.piko_happy), contentDescription = null, Modifier.size(96.dp))
        Spacer(Modifier.height(12.dp))
        Text(title, style = StepqType.Heading, color = StepqColors.Ink)
        Spacer(Modifier.height(6.dp))
        Text(body, style = StepqType.Body, color = StepqColors.Muted, textAlign = TextAlign.Center)
    }
}

/** A friend's options: remove them, or block them. Each asks for a second tap to confirm. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FriendOptionsSheet(
    person: PersonSummary,
    isFriend: Boolean,
    onUnfriend: () -> Unit,
    onBlock: () -> Unit,
    onDismiss: () -> Unit,
) {
    var confirmRemove by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var confirmBlock by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss, containerColor = StepqColors.White) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 16.dp)) {
                com.stepq.app.ui.components.PersonAvatar(person.avatar, 44.dp, person.id)
                Column(Modifier.padding(start = 12.dp)) {
                    Text(person.displayName, style = StepqType.Heading, color = StepqColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (person.username.isNotEmpty()) Text("@${person.username}", style = StepqType.Small, color = StepqColors.Muted)
                }
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(StepqDimens.RadiusM)).background(StepqColors.Mint)) {
                if (isFriend) {
                    OptionRow(
                        Icons.Outlined.PersonRemove,
                        if (confirmRemove) "Tap again to remove ${person.displayName.firstName()}" else "Remove friend",
                    ) { if (confirmRemove) { onUnfriend(); onDismiss() } else confirmRemove = true }
                }
                OptionRow(
                    Icons.Outlined.Block,
                    if (confirmBlock) "Tap again to block @${person.username}" else "Block @${person.username}",
                ) { if (confirmBlock) { onBlock(); onDismiss() } else confirmBlock = true }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                if (isFriend) {
                    "Removing ends your friendship. Blocking also stops their requests, reminders and replies, and hides you from each other. They aren't told either way."
                } else {
                    "Blocking stops their requests, reminders and replies, and hides you from each other. They aren't told."
                },
                style = StepqType.Small,
                color = StepqColors.Muted,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun OptionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = StepqType.BodyStrong, color = StepqColors.TomatoText, modifier = Modifier.weight(1f))
        Icon(icon, contentDescription = null, tint = StepqColors.TomatoText, modifier = Modifier.size(20.dp))
    }
}
