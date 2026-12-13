package com.stepq.app.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stepq.app.data.Snap
import com.stepq.app.data.StepShare
import com.stepq.app.ui.components.FullScreenPage
import com.stepq.app.ui.components.PersonAvatar
import com.stepq.app.ui.components.StepqButton
import com.stepq.app.ui.components.StepqButtonStyle
import com.stepq.app.ui.components.StreakRunner
import com.stepq.app.ui.onboarding.formatSteps
import com.stepq.app.ui.selfie.SelfieFriend
import com.stepq.app.ui.selfie.SnapFriend
import com.stepq.app.ui.selfie.StepSelfie
import com.stepq.app.ui.theme.StepqColors
import com.stepq.app.ui.theme.StepqDimens
import com.stepq.app.ui.theme.StepqType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime

/** What the streak chat loaded: the step shares, and the snaps (empty before their migration). */
private data class ChatLoad(val shares: Result<List<StepShare>>, val snaps: List<Snap>)

/**
 * A streak's chat (A12e), full screen and Snapchat clean: only the friend's name and a back
 * button on top, no tabs and no tab bar. Every day either of us shared steps or sent a snap
 * shows as bubbles (mine on the right, theirs on the left). The camera sends a snap to this
 * friend, and to any other friends picked on Send to; sharing today's steps is one tap.
 */
@Composable
fun StreakChatScreen(
    row: StreakRow,
    mySteps: Int,
    sharing: Boolean,
    onShare: () -> Unit,
    onBack: () -> Unit,
    load: suspend () -> Result<List<StepShare>>,
    loadSnaps: suspend () -> Result<List<Snap>> = { Result.success(emptyList()) },
    openSnap: suspend (Snap) -> Unit = {},
    snapBytes: (suspend (String) -> ByteArray)? = null,
    /** Everyone a snap can go to, for the camera's Send to list. */
    everyone: List<SnapFriend> = emptyList(),
    /** After a snap was sent: refresh the streaks (today's steps went to those friends). */
    onSnapSent: () -> Unit = {},
    /** Try once more by itself before showing that the chat couldn't load. */
    quietRetry: Boolean = true,
) {
    FullScreenPage()
    val scope = rememberCoroutineScope()
    var viewing by remember { mutableStateOf<Snap?>(null) }
    BackHandler { if (viewing != null) viewing = null else onBack() }
    val today = LocalDate.now()
    val first = row.person.displayName.substringBefore(' ')
    // Reload after each share, each snap sent and each snap opened, so the chat stays current.
    var reloads by remember { mutableIntStateOf(0) }
    LaunchedEffect(row.sharedToday, StepSelfie.snapSentAt) { reloads++ }
    val loaded by produceState<ChatLoad?>(null, reloads) {
        val first = loadBoth(load, loadSnaps)
        // One quiet retry: a chat opened just as the phone wakes often fails once.
        value = if (first.shares.isFailure && quietRetry) { delay(1_200); loadBoth(load, loadSnaps) } else first
    }
    val shares = loaded?.shares
    val days = remember(loaded) { loaded?.let { l -> l.shares.getOrNull()?.let { chatDays(it, row.person.id, l.snaps) } } }
    val openCamera = {
        StepSelfie.show(
            SelfieFriend(
                row.person.id, row.person.displayName, if (row.sharedToday) row.streak - 1 else row.streak, onShare,
                everyone = everyone.ifEmpty { listOf(SnapFriend(row.person.id, row.person.displayName, row.person.avatar, row.streak, row.endsTonight)) },
                onSnapSent = onSnapSent,
            ),
            steps = mySteps,
        )
    }

    Box(Modifier.fillMaxSize().background(StepqColors.White)) {
        Column(Modifier.fillMaxSize()) {
            TopBar(row, today, onBack)
            com.stepq.app.ui.components.StepqRefreshBox(onRefresh = { reloads++ }, modifier = Modifier.weight(1f).fillMaxWidth()) {
                // Scrollable even when short, so pulling down to refresh works on every state.
                if (days.isNullOrEmpty()) Spacer(Modifier.fillMaxSize().verticalScroll(rememberScrollState()))
                when {
                    shares == null -> com.stepq.app.ui.components.SkeletonList(rows = 5, modifier = Modifier.align(Alignment.TopCenter).padding(20.dp))
                    shares.isFailure -> CouldNotLoad(Modifier.align(Alignment.Center)) { reloads++ }
                    days.isNullOrEmpty() -> Column(
                        Modifier.align(Alignment.Center).padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        PersonAvatar(row.person.avatar, 72.dp, row.person.id)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Share your steps or send a snap to $first to start your streak chat.",
                            style = StepqType.Body, color = StepqColors.Muted, textAlign = TextAlign.Center,
                        )
                    }
                    else -> LazyColumn(
                        Modifier.fillMaxSize(),
                        reverseLayout = true,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        items(days, key = { it.day.toString() }) { d -> DayBlock(d, today, first) { viewing = it } }
                    }
                }
            }
            Composer(row, mySteps, sharing, first, onShare, openCamera)
        }
        // "Snap sent to Aman, Meera and Dev" after coming back from Send to.
        StepSelfie.snapSent?.let { message ->
            LaunchedEffect(message) {
                delay(3_000)
                StepSelfie.snapSent = null
            }
            Text(
                "✓  $message",
                style = StepqType.SmallStrong, color = StepqColors.White,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 64.dp, start = 24.dp, end = 24.dp)
                    .clip(CircleShape)
                    .background(StepqColors.Ink)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
        viewing?.let { snap ->
            SnapViewer(
                snap,
                mine = snap.toUser == row.person.id,
                row = row,
                bytes = snapBytes,
                onOpened = {
                    if (snap.openedAt == null && snap.toUser != row.person.id) scope.launch {
                        openSnap(snap)
                        reloads++
                    }
                },
                onClose = { viewing = null },
                onSnapBack = {
                    viewing = null
                    openCamera()
                },
            )
        }
    }
}

private suspend fun loadBoth(
    load: suspend () -> Result<List<StepShare>>,
    loadSnaps: suspend () -> Result<List<Snap>>,
): ChatLoad = coroutineScope {
    val snaps = async { loadSnaps().getOrDefault(emptyList()) }
    ChatLoad(load(), snaps.await())
}

/** Back, the friend's face and name, their streak, and a thin line to the next milestone. */
@Composable
private fun TopBar(row: StreakRow, today: LocalDate, onBack: () -> Unit) {
    val (tier, _) = streakTier(row.streak)
    Column(Modifier.fillMaxWidth().background(StepqColors.White).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = "Back", onClick = onBack)
                    .semantics { contentDescription = "Back" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null, tint = StepqColors.Ink)
            }
            PersonAvatar(row.person.avatar, 36.dp, row.person.id)
            Column(Modifier.padding(start = 10.dp).weight(1f)) {
                Text(row.person.displayName, style = StepqType.Subheading, color = StepqColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (row.streak > 0) {
                        Icon(StreakRunner, contentDescription = null, tint = StepqColors.Mango, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(3.dp))
                    }
                    Text(
                        if (row.streak > 0) "${row.streak} day streak · $tier" else "No streak yet",
                        style = StepqType.Small, color = StepqColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        val next = nextMilestone(row.streak)
        if (row.streak > 0 && next != null) {
            val prev = STREAK_MILESTONES.lastOrNull { it <= row.streak } ?: 0
            val start = streakStart(today, row.streak, row.sharedToday)
            val left = next - row.streak
            LinearProgressIndicator(
                progress = { (row.streak - prev).toFloat() / (next - prev) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .semantics {
                        contentDescription = buildString {
                            start?.let { append("Since ${chatDayLabel(it, today)}. ") }
                            append("$left more ${if (left == 1) "day" else "days"} to $next")
                        }
                    },
                color = StepqColors.Leaf,
                trackColor = StepqColors.Mint,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        } else {
            Box(Modifier.fillMaxWidth().height(1.dp).background(StepqColors.Line))
        }
    }
}

@Composable
private fun CouldNotLoad(modifier: Modifier, onRetry: () -> Unit) {
    Column(
        modifier
            .padding(24.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(StepqDimens.RadiusM))
            .background(StepqColors.TomatoSoft)
            .padding(horizontal = 20.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Couldn't load your chat", style = StepqType.BodyStrong, color = StepqColors.TomatoText)
        Spacer(Modifier.height(6.dp))
        Text(
            "Check your connection and try again. You can still share your steps or send a snap below.",
            style = StepqType.Small, color = StepqColors.Ink, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        StepqButton("Try again", onRetry, style = StepqButtonStyle.Outline)
    }
}

@Composable
private fun DayBlock(d: ChatDay, today: LocalDate, first: String, onSnap: (Snap) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            chatDayLabel(d.day, today).uppercase(),
            style = StepqType.Label, color = StepqColors.Muted,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 4.dp),
        )
        d.milestone?.let { m ->
            Text(
                "$m-day streak",
                style = StepqType.SmallStrong, color = StepqColors.Ink,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .clip(CircleShape)
                    .background(StepqColors.MangoSoft)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }
        d.theirSnaps.forEach { SnapTile(it, mine = false, who = first) { onSnap(it) } }
        d.theirs?.let { Bubble(it, mine = false, who = first) }
        d.mySnaps.forEach { SnapTile(it, mine = true, who = first) { onSnap(it) } }
        d.mine?.let { Bubble(it, mine = true, who = "You", streakDay = d.streakDay) }
        versusLine(d, first)?.let {
            Text(it, style = StepqType.Small, color = StepqColors.Muted, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun Bubble(steps: Int, mine: Boolean, who: String, streakDay: Int = 0) {
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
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

/**
 * A snap in the chat, Snapchat style: a filled mango square for a new one from them, an
 * outline once opened, a green arrow for one I sent. Tap to view it full screen.
 */
@Composable
private fun SnapTile(snap: Snap, mine: Boolean, who: String, onClick: () -> Unit) {
    val new = !mine && snap.openedAt == null
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Row(
            Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(if (new) StepqColors.MangoSoft else if (mine) StepqColors.LeafSoft else StepqColors.White)
                .border(1.dp, if (new) StepqColors.Mango else StepqColors.Line, RoundedCornerShape(16.dp))
                .clickable(role = Role.Button, onClickLabel = "View the snap", onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = if (mine) "Snap you sent. ${snapStatus(snap, true)}" else if (new) "New snap from $who. Tap to view" else "Snap from $who. ${snapStatus(snap, false)}"
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .then(
                        when {
                            mine -> Modifier.background(StepqColors.Deep)
                            new -> Modifier.background(StepqColors.Mango)
                            else -> Modifier.border(2.dp, StepqColors.Mango, RoundedCornerShape(8.dp))
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (mine) Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, tint = StepqColors.White, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(if (mine) "Snap sent" else if (new) "New snap" else "Snap", style = StepqType.BodyStrong, color = StepqColors.Ink)
                Text(snapStatus(snap, mine), style = StepqType.Small, color = if (new) StepqColors.TomatoText else StepqColors.Muted)
            }
        }
    }
}

@Composable
private fun Composer(row: StreakRow, mySteps: Int, sharing: Boolean, first: String, onShare: () -> Unit, onCamera: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(StepqColors.White)
            .navigationBarsPadding(),
    ) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(StepqColors.Line))
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            if (row.sharedToday) {
                Text(
                    "✓  Shared today. Come back tomorrow to keep it going.",
                    style = StepqType.SmallStrong, color = StepqColors.Deep,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(StepqDimens.RadiusM)).background(StepqColors.LeafSoft).padding(14.dp),
                )
            } else if (row.streak > 0) {
                val now = LocalDateTime.now()
                Text(
                    "⏳ Ends in ${timeLeftToday(now)}. Share to keep your ${row.streak}-day streak with $first.",
                    style = StepqType.SmallStrong,
                    color = if (endsSoon(now.toLocalTime())) StepqColors.TomatoText else StepqColors.Ink,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(StepqColors.Ink)
                        .clickable(role = Role.Button, onClickLabel = "Send a snap to ${row.person.displayName}", onClick = onCamera)
                        .semantics { contentDescription = "Send a snap" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.PhotoCamera, contentDescription = null, tint = StepqColors.White, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.width(10.dp))
                if (row.sharedToday) {
                    StepqButton("Update with ${formatSteps(mySteps)} steps", onShare, Modifier.weight(1f), loading = sharing, style = StepqButtonStyle.Outline)
                } else {
                    StepqButton("Share today's ${formatSteps(mySteps)} steps", onShare, Modifier.weight(1f), loading = sharing)
                }
            }
        }
    }
}

/**
 * A snap full screen (A12j): who sent it and when, the picture, and a timer line. It closes
 * by itself after a few seconds, on a tap, or with back. "Snap back" replies with the camera.
 */
@Composable
private fun SnapViewer(
    snap: Snap,
    mine: Boolean,
    row: StreakRow,
    bytes: (suspend (String) -> ByteArray)?,
    onOpened: () -> Unit,
    onClose: () -> Unit,
    onSnapBack: () -> Unit,
) {
    val image by produceState<Result<ImageBitmap>?>(null, snap.id) {
        value = runCatching {
            val b = bytes?.invoke(snap.imagePath) ?: error("No picture")
            withContext(Dispatchers.Default) {
                android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() ?: error("Not a picture")
            }
        }
    }
    val timer = remember(snap.id) { Animatable(0f) }
    LaunchedEffect(image) {
        if (image?.isSuccess == true) {
            onOpened()
            timer.animateTo(1f, tween(10_000, easing = LinearEasing))
            onClose()
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(role = Role.Button, onClickLabel = "Close the snap", onClick = onClose),
    ) {
        val shown = image
        when {
            shown == null -> CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
            shown.isFailure -> Text(
                "Couldn't open this snap. Check your connection.",
                style = StepqType.Body, color = Color.White, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
            )
            else -> Image(
                shown.getOrThrow(),
                contentDescription = if (mine) "Your snap" else "Snap from ${row.person.displayName}",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.35f))) {
                Box(Modifier.fillMaxWidth(timer.value).height(3.dp).background(Color.White))
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                PersonAvatar(row.person.avatar, 34.dp, row.person.id)
                Column(Modifier.padding(start = 10.dp).weight(1f)) {
                    Text(if (mine) "You" else row.person.displayName, style = StepqType.BodyStrong, color = Color.White, maxLines = 1)
                    Text(
                        listOfNotNull(chatDayLabel(LocalDate.parse(snap.day), LocalDate.now()), clockTime(snap.createdAt), "${formatSteps(snap.steps)} steps").joinToString(" · "),
                        style = StepqType.Small, color = Color.White.copy(alpha = 0.75f),
                    )
                }
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(Color(0x59000000))
                        .clickable(role = Role.Button, onClickLabel = "Close", onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Outlined.Close, contentDescription = "Close", tint = Color.White) }
            }
        }
        if (!mine) Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .height(52.dp)
                    .clip(CircleShape)
                    .background(Color(0x59000000))
                    .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape)
                    .clickable(role = Role.Button, onClickLabel = "Snap back to ${row.person.displayName}", onClick = onSnapBack)
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.PhotoCamera, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    if (row.endsTonight) "Snap back to keep your streak" else "Snap back",
                    style = StepqType.BodyStrong.copy(fontSize = 15.sp), color = Color.White,
                )
            }
        }
    }
}
