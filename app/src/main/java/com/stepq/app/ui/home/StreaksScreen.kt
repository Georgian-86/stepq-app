package com.stepq.app.ui.home

import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import com.stepq.app.ui.components.BackArrow
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stepq.app.R
import com.stepq.app.ui.components.StepqAvatar
import com.stepq.app.ui.components.StepqButton
import com.stepq.app.ui.friends.SmallPill
import com.stepq.app.ui.theme.StepqColors
import com.stepq.app.ui.theme.StepqDimens
import com.stepq.app.ui.theme.StepqType

/**
 * Streaks, Snapchat style. Every friend has their own streak with me: the days in a row I've
 * shared my steps with them. There is no overall streak. Streaks ending tonight (⏳) come first,
 * each with a Share button, then the ones already kept today, then friends with no streak yet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StreaksScreen(
    state: HomeUiState,
    onBack: () -> Unit,
    onShare: (Set<String>) -> Unit,
    onToastShown: () -> Unit = {},
    /** False inside the Friends tab, which has its own title and no back. */
    showHeader: Boolean = true,
    onAddFriend: () -> Unit = {},
    plan: com.stepq.app.data.MyPlan? = null,
    lost: List<com.stepq.app.data.LostStreak> = emptyList(),
    restoring: String? = null,
    onRestore: (friendId: String, name: String) -> Unit = { _, _ -> },
    onPinBff: (String?) -> Unit = {},
    /** Loads the streak chat with one friend; none without it. */
    loadChat: (suspend (friendId: String) -> Result<List<com.stepq.app.data.StepShare>>)? = null,
    onRefresh: () -> Unit = {},
    /** Snaps in a streak chat; none without them. */
    snaps: StreakSnapsAccess? = null,
) {
    val groups = streakGroups(state.shareTo, state.streaks, state.sharedTodayWith)
    // The friend whose streak chat is open, Snapchat style; null for the list.
    var chatWith by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val chatRow = chatWith?.let { id -> (groups.endingTonight + groups.going + groups.notStarted).firstOrNull { it.person.id == id } }
    if (chatRow != null && loadChat != null) {
        StreakChatScreen(
            chatRow,
            mySteps = state.steps,
            sharing = state.sharing,
            onShare = { onShare(setOf(chatRow.person.id)) },
            onBack = { chatWith = null },
            load = { loadChat(chatRow.person.id) },
            loadSnaps = { snaps?.load?.invoke(chatRow.person.id) ?: Result.success(emptyList()) },
            openSnap = { snaps?.open?.invoke(it.id) },
            snapBytes = snaps?.bytes,
            everyone = (groups.endingTonight + groups.going + groups.notStarted).map {
                com.stepq.app.ui.selfie.SnapFriend(it.person.id, it.person.displayName, it.person.avatar, it.streak, it.endsTonight)
            },
            onSnapSent = onRefresh,
        )
        return
    }
    if (showHeader) BackHandler(onBack = onBack)
    val openChat: (StreakRow) -> Unit = { if (loadChat != null) chatWith = it.person.id }
    // null: no sheet; otherwise who's picked when it opens.
    var sheetFor by remember { mutableStateOf<Set<String>?>(null) }
    var pickBff by remember { mutableStateOf(false) }
    val canPin = plan?.has(com.stepq.app.data.MyPlan.F.PIN_BFF) == true
    val top = topStreakFriend(groups, plan?.bffId, canPin)
    com.stepq.app.ui.components.StepqRefreshBox(onRefresh = onRefresh, busy = state.loading, modifier = Modifier.fillMaxSize().background(StepqColors.White)) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .then(if (showHeader) Modifier.statusBarsPadding() else Modifier)
                .padding(horizontal = 20.dp),
        ) {
            if (showHeader) {
                Spacer(Modifier.height(4.dp))
                BackArrow(onBack)
                Text("Streaks", style = StepqType.Title, color = StepqColors.Ink)
            }
            Spacer(Modifier.height(12.dp))
            if (state.loading && state.shareTo.isEmpty()) {
                com.stepq.app.ui.components.SkeletonBlock(Modifier.fillMaxWidth().height(56.dp), RoundedCornerShape(StepqDimens.RadiusM))
            } else Hero(groups, noFriends = state.shareTo.isEmpty() && !state.loading, onAddFriend = onAddFriend, onKeepAll = { sheetFor = groups.endingTonight.map { it.person.id }.toSet() })
            if (plan != null && state.shareTo.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                BffCard(
                    top,
                    canPin = canPin,
                    onShare = { id -> onShare(setOf(id)) },
                    busy = state.sharing,
                    onChange = {
                        if (canPin) pickBff = true
                        else com.stepq.app.ui.components.ProSheets.show(com.stepq.app.data.MyPlan.F.PIN_BFF)
                    },
                )
            }
            val lostRows = lost.mapNotNull { l -> state.shareTo.firstOrNull { it.id == l.friendId }?.let { it to l.streak } }
            if (plan != null && lostRows.isNotEmpty()) {
                val wallet by com.stepq.app.data.Payments.wallet.collectAsState()
                val restorePrice = (wallet ?: com.stepq.app.data.Wallet()).price(com.stepq.app.data.Products.STREAK_RESTORE).text
                val paidLeft = wallet?.credits?.streakRestore ?: 0
                val limit = plan.limit(com.stepq.app.data.MyPlan.F.STREAK_RESTORES)
                val used = plan.usage.streakRestores
                Section(
                    "Lost last night",
                    when {
                        plan.feature(com.stepq.app.data.MyPlan.F.STREAK_RESTORES) == null -> null
                        limit == null -> "Unlimited restores"
                        used >= limit && paidLeft > 0 -> "$paidLeft paid restore${if (paidLeft == 1) "" else "s"} left"
                        used >= limit && !com.stepq.app.ui.components.paymentsOpen -> "No free restores left this month."
                        used >= limit -> "No free restores left this month. $restorePrice each."
                        else -> "${limit - used} of $limit restores left this month"
                    },
                )
                lostRows.forEach { (person, streak) ->
                    LostLine(person, streak, busy = restoring == person.id) { onRestore(person.id, person.displayName) }
                }
                // Out of restores: Free members can upgrade for more.
                if (plan.restoresLeft == 0 && !plan.isPro) {
                    val proRestores = plan.feature(com.stepq.app.data.MyPlan.F.STREAK_RESTORES)?.pro
                    Spacer(Modifier.height(10.dp))
                    com.stepq.app.ui.components.GoldButton(
                        if (proRestores == null) "Upgrade to Pro for unlimited restores" else "Upgrade to Pro for $proRestores restores a month",
                        onClick = { com.stepq.app.ui.pro.UpgradePrompt.show() },
                    )
                }
            }
            if (state.loading && state.shareTo.isEmpty()) {
                Spacer(Modifier.height(16.dp))
                com.stepq.app.ui.components.SkeletonList(rows = 4, withCard = false)
            }
            if (groups.endingTonight.isNotEmpty()) {
                Section("Ends tonight")
                groups.endingTonight.forEach { Line(it, state.sharing, openChat) { onShare(setOf(it.person.id)) } }
            }
            if (groups.going.isNotEmpty()) {
                Section("Kept today")
                groups.going.forEach { Line(it, state.sharing, openChat) { onShare(setOf(it.person.id)) } }
            }
            if (groups.notStarted.isNotEmpty()) {
                Section("Start a streak")
                groups.notStarted.forEach { Line(it, state.sharing, openChat) { onShare(setOf(it.person.id)) } }
            }
            Spacer(Modifier.height(16.dp))
            HowItWorks()
            Spacer(Modifier.height(24.dp))
        }
        state.toast?.let { message ->
            LaunchedEffect(message) {
                kotlinx.coroutines.delay(3_000)
                onToastShown()
            }
            com.stepq.app.ui.friends.Toast(
                message,
                Modifier.align(Alignment.BottomCenter).padding(horizontal = 20.dp, vertical = 16.dp),
                icon = com.stepq.app.ui.components.StreakRunner,
            )
        }
    }
    if (pickBff) {
        ModalBottomSheet(
            onDismissRequest = { pickBff = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = StepqColors.White,
        ) {
            BffPicker(state.shareTo, current = plan?.bffId, streaks = state.streaks, onPick = { id ->
                onPinBff(id)
                pickBff = false
            })
        }
    }
    sheetFor?.let { picked ->
        ModalBottomSheet(
            onDismissRequest = { sheetFor = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = StepqColors.White,
        ) {
            ShareSheet(state, preselected = picked, onSend = { ids ->
                onShare(ids)
                sheetFor = null
            })
        }
    }
}

/**
 * One short line on what needs doing today, with its action: streaks ending tonight, or adding a
 * first friend. Nothing when there's nothing to do.
 */
@Composable
private fun Hero(groups: StreakGroups, noFriends: Boolean = false, onAddFriend: () -> Unit = {}, onKeepAll: () -> Unit) {
    val ending = groups.endingTonight.size
    if (ending == 0 && !noFriends) return
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(StepqDimens.RadiusM))
            .background(if (ending > 0) StepqColors.MangoSoft else StepqColors.Mint)
            .padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            when {
                ending == 1 -> "1 streak ends tonight"
                ending > 1 -> "$ending streaks end tonight"
                else -> "Add a friend to start a streak"
            },
            style = StepqType.BodyStrong,
            color = StepqColors.Ink,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        if (ending > 0) {
            SmallPill(if (ending == 1) "Share" else "Share all", filled = true, onClick = onKeepAll)
        } else {
            SmallPill("Add friend", filled = true, onClick = onAddFriend)
        }
    }
}

@Composable
private fun Section(title: String, hint: String? = null) {
    Spacer(Modifier.height(20.dp))
    Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = StepqType.Subheading, color = StepqColors.Ink, modifier = Modifier.weight(1f))
        hint?.let { Text(it, style = StepqType.Small, color = StepqColors.Muted, maxLines = 1) }
    }
}

/**
 * One friend: avatar, name, their streak (runner 12, 💯 at 100, ⏳ if it ends tonight) and Share.
 * Tapping the row opens our streak chat.
 */
@Composable
private fun Line(row: StreakRow, busy: Boolean, onOpen: (StreakRow) -> Unit, onShare: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(StepqDimens.RadiusS))
            .clickable(onClickLabel = "Open your streak chat", role = androidx.compose.ui.semantics.Role.Button) { onOpen(row) }
            .background(if (row.endsTonight) StepqColors.MangoSoft else StepqColors.Page)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = when {
                    row.streak == 0 && !row.sharedToday -> "${row.person.displayName}, no streak yet"
                    row.endsTonight -> "${row.person.displayName}, ${row.streak}-day streak, ends tonight"
                    else -> "${row.person.displayName}, ${row.streak}-day streak, shared today"
                }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        com.stepq.app.ui.components.PersonAvatar(row.person.avatar, 44.dp, row.person.id)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            // The gold ring on the avatar marks Pro here; a badge would squeeze the name next to long streaks.
            Text(row.person.displayName, style = StepqType.BodyStrong, color = StepqColors.Ink, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(
                when {
                    row.sharedToday -> "Shared today"
                    row.endsTonight && endsSoon(java.time.LocalTime.now()) -> "Ends in ${timeLeftToday(java.time.LocalDateTime.now())}"
                    row.endsTonight -> "Ends tonight"
                    else -> "@${row.person.username}"
                },
                style = StepqType.Small,
                color = if (row.endsTonight) StepqColors.TomatoText else StepqColors.Muted,
            )
        }
        if (row.streak > 0) {
            com.stepq.app.ui.components.StreakText(streakBadge(row), StepqType.BodyStrong.copy(fontSize = 18.sp), StepqColors.Ink, Modifier.padding(end = 10.dp), iconSize = 20.dp)
        }
        if (!row.sharedToday) SmallPill("Share", filled = true, enabled = !busy, onClick = onShare)
    }
}

/** How streaks work, folded away by default: useful once, not on every visit. */
@Composable
private fun HowItWorks() {
    var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(StepqDimens.RadiusM)).background(StepqColors.Page)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = if (open) "Hide" else "Show") { open = !open }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("How streaks work", style = StepqType.BodyStrong, color = StepqColors.Ink, modifier = Modifier.weight(1f))
            Icon(
                if (open) androidx.compose.material.icons.Icons.Outlined.KeyboardArrowUp else androidx.compose.material.icons.Icons.Outlined.KeyboardArrowDown,
                contentDescription = null,
                tint = StepqColors.Muted,
            )
        }
        androidx.compose.animation.AnimatedVisibility(open) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "Share your steps with a friend every day to grow your streak with them.",
                    "If you haven't shared with them by midnight, the streak ends.",
                    "Badges at 3, 7, 30, 100 and 365 days.",
                    "Tap a friend to see the steps you've both shared.",
                    "Each friend's streak is separate, so you can keep many going at once.",
                ).forEach { Text(it, style = StepqType.Small, color = StepqColors.Muted) }
            }
        }
    }
}

/** The Streaks section of the Friends tab: loads friends and streaks, and shares from here. */
@Composable
fun StreaksSection(repo: com.stepq.app.data.HomeRepository, onAddFriend: () -> Unit) {
    val vm: StreaksViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "streaks") { StreaksViewModel(repo) }
    val state by vm.state.collectAsState()
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }
    val plan by com.stepq.app.data.Pro.plan.collectAsState()
    val lost by vm.lost.collectAsState()
    val restoring by vm.restoring.collectAsState()
    StreaksScreen(
        state,
        onBack = {},
        onShare = vm::share,
        onToastShown = vm::toastShown,
        showHeader = false,
        onAddFriend = onAddFriend,
        plan = plan,
        lost = lost,
        restoring = restoring,
        onRestore = vm::restore,
        onPinBff = vm::pinBff,
        loadChat = { id -> repo.streakChat(id) },
        onRefresh = vm::refresh,
        snaps = remember(repo) {
            StreakSnapsAccess(
                load = { id -> repo.streakSnaps(id) },
                open = { id -> repo.openSnap(id) },
                bytes = { path -> repo.snapBytes(path) },
            )
        },
    )
}

/**
 * The top of Streaks. Pro: my pinned BFF on a night-and-gold card. Free: my longest streak, with a
 * Pro tag on "Pin a BFF".
 */
@Composable
private fun BffCard(top: Pair<StreakRow, Boolean>?, canPin: Boolean, busy: Boolean, onShare: (String) -> Unit, onChange: () -> Unit) {
    val pinned = top?.second == true
    val row = top?.first
    val content: @Composable () -> Unit = {
        val onNight = canPin
        val text = if (onNight) StepqColors.White else StepqColors.Ink
        val muted = if (onNight) com.stepq.app.ui.theme.ProColors.OnNightMuted else StepqColors.Muted
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (row != null) {
                com.stepq.app.ui.components.PersonAvatar(row.person.avatar, 52.dp, row.person.id)
            } else {
                Box(Modifier.size(52.dp).clip(androidx.compose.foundation.shape.CircleShape).background(StepqColors.Mint), contentAlignment = Alignment.Center) {
                    Text("💛", fontSize = 22.sp)
                }
            }
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(
                    when {
                        pinned -> "YOUR BFF"
                        row != null -> "TOP STREAK"
                        else -> "YOUR BFF"
                    },
                    style = StepqType.Label,
                    color = if (onNight) com.stepq.app.ui.theme.ProColors.GoldOnNight else com.stepq.app.ui.theme.ProColors.GoldText,
                )
                Text(row?.person?.displayName ?: "Pin your best friend", style = StepqType.BodyStrong, color = text)
                when {
                    row == null -> Text("Stays at the top of your streaks", style = StepqType.Small, color = muted)
                    row.sharedToday -> com.stepq.app.ui.components.StreakText("${row.streak}, shared today", StepqType.Small, muted, iconSize = 14.dp)
                    row.streak > 0 -> com.stepq.app.ui.components.StreakText("${row.streak}, ends tonight", StepqType.Small, muted, iconSize = 14.dp)
                    else -> Text("No streak yet", style = StepqType.Small, color = muted)
                }
            }
            if (row != null && !row.sharedToday) {
                SmallPill("Share", filled = true, enabled = !busy, onClick = { onShare(row.person.id) })
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier
                .clip(androidx.compose.foundation.shape.CircleShape)
                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onChange)
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (pinned) "Change BFF" else "Pin a BFF",
                style = StepqType.SmallStrong,
                color = if (onNight) com.stepq.app.ui.theme.ProColors.GoldOnNight else StepqColors.Deep,
            )
            if (!canPin) {
                Spacer(Modifier.width(6.dp))
                com.stepq.app.ui.components.ProTag()
            }
        }
    }
    if (canPin) {
        com.stepq.app.ui.components.NightCard { Column { content() } }
    } else {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(StepqDimens.RadiusM))
                .background(StepqColors.Page)
                .padding(16.dp),
        ) { content() }
    }
}

/** A streak that ended last night, with Restore. */
@Composable
private fun LostLine(person: com.stepq.app.data.PersonSummary, streak: Int, busy: Boolean, onRestore: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(StepqDimens.RadiusS))
            .background(com.stepq.app.ui.theme.ProColors.champagne)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) { contentDescription = "${person.displayName}, $streak-day streak ended last night" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        com.stepq.app.ui.components.PersonAvatar(person.avatar, 44.dp, person.id)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(person.displayName, style = StepqType.BodyStrong, color = StepqColors.Ink)
            Text("$streak-day streak", style = StepqType.Small, color = StepqColors.Muted)
        }
        SmallPill(if (busy) "Restoring…" else "Restore", filled = true, enabled = !busy, onClick = onRestore)
    }
}

@Composable
private fun BffPicker(friends: List<com.stepq.app.data.PersonSummary>, current: String?, streaks: Map<String, Int>, onPick: (String?) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
        Text("Pin your BFF", style = StepqType.Heading, color = StepqColors.Ink)
        Text("They stay at the top of your streaks.", style = StepqType.Small, color = StepqColors.Muted)
        Spacer(Modifier.height(8.dp))
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            friends.sortedByDescending { streaks[it.id] ?: 0 }.forEach { f ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(StepqDimens.RadiusS))
                        .clickable(role = androidx.compose.ui.semantics.Role.RadioButton) { onPick(f.id) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    com.stepq.app.ui.components.PersonAvatar(f.avatar, 40.dp, f.id)
                    Text(f.displayName, style = StepqType.BodyStrong, color = StepqColors.Ink, modifier = Modifier.padding(start = 12.dp).weight(1f))
                    streaks[f.id]?.let { com.stepq.app.ui.components.StreakText("$it", StepqType.SmallStrong, StepqColors.Ink, Modifier.padding(end = 8.dp), iconSize = 14.dp) }
                    if (f.id == current) Text("Pinned", style = StepqType.SmallStrong, color = com.stepq.app.ui.theme.ProColors.GoldText)
                }
            }
        }
        if (current != null) {
            androidx.compose.material3.TextButton(onClick = { onPick(null) }) {
                Text("Unpin", style = StepqType.SmallStrong, color = StepqColors.TomatoText)
            }
        }
    }
}

/** How a streak chat reads snaps: the chat's snaps, marking one opened, and a snap's picture. */
class StreakSnapsAccess(
    val load: suspend (friendId: String) -> Result<List<com.stepq.app.data.Snap>>,
    val open: suspend (snapId: String) -> Unit,
    val bytes: suspend (path: String) -> ByteArray,
)
