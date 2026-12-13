package com.stepq.app.ui.selfie

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.stepq.app.ui.components.BackArrow
import com.stepq.app.ui.components.PersonAvatar
import com.stepq.app.ui.theme.StepqColors
import com.stepq.app.ui.theme.StepqType

/**
 * Send to (A12h), Snapchat style: pick who gets the snap. This chat's friend is already picked;
 * tap anyone to add or remove them, or pick all friends at once. The dark bar at the bottom
 * says who it goes to, and its arrow sends.
 */
@Composable
fun SnapSendTo(
    friends: List<SnapFriend>,
    chatFriendId: String?,
    sending: Boolean,
    error: String?,
    onBack: () -> Unit,
    onSend: (Set<String>) -> Unit,
) {
    BackHandler(enabled = !sending, onBack = onBack)
    val ordered = remember(friends, chatFriendId) { sendToOrder(friends, chatFriendId) }
    var picked by remember(chatFriendId) { mutableStateOf(setOfNotNull(chatFriendId)) }
    var query by remember { mutableStateOf("") }
    val shown = ordered.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
    val inChat = shown.firstOrNull { it.id == chatFriendId }
    val others = shown.filter { it.id != chatFriendId }
    val allPicked = ordered.isNotEmpty() && ordered.all { it.id in picked }
    val toggle: (String) -> Unit = { id -> if (!sending) picked = if (id in picked) picked - id else picked + id }

    Box(Modifier.fillMaxSize().background(StepqColors.White)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                BackArrow(onBack)
                Text("Send to", style = StepqType.Heading, color = StepqColors.Ink)
            }
            Row(
                Modifier
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .background(StepqColors.Page)
                    .border(1.dp, StepqColors.Line, CircleShape)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = StepqColors.Muted, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Search friends", style = StepqType.Body, color = StepqColors.Muted)
                    BasicTextField(
                        query, { query = it },
                        singleLine = true,
                        textStyle = StepqType.Body.copy(color = StepqColors.Ink),
                        cursorBrush = SolidColor(StepqColors.Deep),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Search friends" },
                    )
                }
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = if (picked.isEmpty()) 24.dp else 120.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (inChat != null) {
                    item(key = "h-chat") { Header("In this chat") }
                    item(key = inChat.id) { FriendRow(inChat, inChat.id in picked) { toggle(inChat.id) } }
                }
                if (others.isNotEmpty()) {
                    item(key = "h-all") {
                        Header(
                            "All friends · ${ordered.size}",
                            action = if (query.isBlank()) (if (allPicked) "Clear" else "Select all") else null,
                        ) { if (!sending) picked = if (allPicked) setOfNotNull(chatFriendId) else ordered.map { it.id }.toSet() }
                    }
                    items(others, key = { it.id }) { f -> FriendRow(f, f.id in picked) { toggle(f.id) } }
                }
                if (shown.isEmpty()) item(key = "none") {
                    Text(
                        if (query.isBlank()) "Add friends to send them snaps." else "No friend called \"${query.trim()}\".",
                        style = StepqType.Body, color = StepqColors.Muted, modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
            }
        }
        if (picked.isNotEmpty()) {
            val names = ordered.filter { it.id in picked }
            val keeps = names.count { it.endsTonight }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                error?.let {
                    Text(
                        it, style = StepqType.SmallStrong, color = StepqColors.White,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp)).background(StepqColors.TomatoText).padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                        .background(StepqColors.Ink)
                        .navigationBarsPadding()
                        .padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(namesLine(names.map { it.name }), style = StepqType.BodyStrong, color = StepqColors.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            buildString {
                                append(if (names.size == 1) "1 friend" else "${names.size} friends")
                                append(if (keeps > 0) " · keeps $keeps ${if (keeps == 1) "streak" else "streaks"} going today" else " · shares today's steps too")
                            },
                            style = StepqType.Small, color = StepqColors.White.copy(alpha = 0.7f),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Box(
                        Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(StepqColors.Leaf)
                            .clickable(enabled = !sending, role = Role.Button, onClickLabel = "Send the snap") { onSend(picked) }
                            .semantics { contentDescription = "Send to ${namesLine(names.map { it.name })}" },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (sending) CircularProgressIndicator(color = StepqColors.White, strokeWidth = 3.dp, modifier = Modifier.size(24.dp))
                        else Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, tint = StepqColors.White, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 14.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text.uppercase(), style = StepqType.Label, color = StepqColors.Muted, modifier = Modifier.weight(1f))
        if (action != null) Text(
            action, style = StepqType.SmallStrong, color = StepqColors.Deep,
            modifier = Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onAction).padding(horizontal = 6.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun FriendRow(f: SnapFriend, picked: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (picked) StepqColors.LeafSoft else StepqColors.White)
            .clickable(role = Role.Checkbox, onClick = onClick)
            .semantics { selected = picked }
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PersonAvatar(f.avatar, 40.dp, f.id)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(f.name, style = StepqType.BodyStrong, color = StepqColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                when {
                    f.streak <= 0 -> "No streak yet. A snap starts one."
                    f.endsTonight -> "🔥 ${f.streak} · ends tonight ⏳"
                    else -> "🔥 ${f.streak} · kept today"
                },
                style = StepqType.Small, color = StepqColors.Muted,
            )
        }
        Box(
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .then(if (picked) Modifier.background(StepqColors.Leaf) else Modifier.border(2.dp, StepqColors.Line, CircleShape)),
            contentAlignment = Alignment.Center,
        ) {
            if (picked) Icon(Icons.Outlined.Check, contentDescription = null, tint = StepqColors.White, modifier = Modifier.size(16.dp))
        }
    }
}
