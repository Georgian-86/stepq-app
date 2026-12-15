package com.stepq.app.ui.main

import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.stepq.app.R
import com.stepq.app.data.Analytics
import com.stepq.app.data.AuthRepository
import com.stepq.app.ui.components.StepqButton
import com.stepq.app.ui.components.StepqButtonStyle
import com.stepq.app.ui.theme.StepqColors
import com.stepq.app.ui.theme.StepqType
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.launch

enum class Tab(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Outlined.Home),
    Friends("Friends", Icons.Outlined.Group),
    Challenges("Challenges", Icons.Outlined.EmojiEvents),
    Profile("Profile", Icons.Outlined.Person),
}

/** The tab shell from A12/A13/A22/A26: four tabs with the camera raised in the middle (A12g). */
@Composable
fun MainShell(
    auth: AuthRepository?,
    home: com.stepq.app.data.HomeRepository?,
    friends: com.stepq.app.data.FriendsRepository? = null,
    groups: com.stepq.app.data.GroupsRepository? = null,
    challenges: com.stepq.app.data.ChallengesRepository? = null,
    profiles: com.stepq.app.data.ProfileRepository? = null,
    qruns: com.stepq.app.data.QRunsRepository? = null,
    community: com.stepq.app.data.CommunityRepository? = null,
) {
    var tab by rememberSaveable { mutableTabState() }
    androidx.compose.runtime.LaunchedEffect(tab) { Analytics.tabSwitch(tab.name) }
    // Set when Home's streak card is tapped: the Friends tab opens on its Streaks section.
    var friendsStart by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<com.stepq.app.ui.friends.FriendsSection?>(null) }
    val scope = rememberCoroutineScope()
    AskForNotificationsOnce()
    val pushRoute by com.stepq.app.push.PushRoute.pending.collectAsState()
    androidx.compose.runtime.LaunchedEffect(pushRoute) {
        com.stepq.app.push.PushRoute.tabFor(pushRoute)?.let {
            tab = it
            com.stepq.app.push.PushRoute.pending.value = null
        }
    }
    // A tapped profile link (stepq.in/u/<username>): the Friends tab shows that person.
    val profileLink by com.stepq.app.ui.friends.ProfileLink.pending.collectAsState()
    androidx.compose.runtime.LaunchedEffect(profileLink) {
        if (profileLink != null) tab = Tab.Friends
    }
    // Back from Recents after a long time: the sign-in token has expired. Show the tab's skeleton
    // until it's refreshed, so the screens don't load as "signed out" and show errors.
    val client = com.stepq.app.data.Supabase.client
    var sessionReady by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(client == null || com.stepq.app.data.SessionGate.isFresh(client)) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.LaunchedEffect(client) {
        if (client == null) return@LaunchedEffect
        lifecycle.currentStateFlow.collect { st ->
            if (st.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) && !com.stepq.app.data.SessionGate.isFresh(client)) {
                sessionReady = false
                com.stepq.app.data.SessionGate.freshToken(client)
            }
            sessionReady = true
        }
    }
    // The First 10K lock (A11a/A11b): until this account has walked 10,000 steps in total,
    // its screen takes the place of the tabs, with no tab bar.
    val userId = androidx.compose.runtime.remember(client) {
        runCatching { client?.auth?.currentUserOrNull()?.id }.getOrNull()
    }
    com.stepq.app.ui.first10k.First10kGate(home, userId) {
    Scaffold(
        containerColor = StepqColors.White,
        bottomBar = {
            // A full-screen page (a streak chat) hides the tab bar.
            if (!com.stepq.app.ui.components.FullScreen.active) StepqTabBar(tab, onSelect = { tab = it })
        },
    ) { padding ->
        // Pages inside a tab pad for the status bar themselves; consuming the shell's padding stops it being added twice.
        Column(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) {
            val motion = com.stepq.app.ui.components.LocalMotionEnabled.current
            androidx.compose.animation.AnimatedContent(
                tab,
                transitionSpec = { com.stepq.app.ui.components.tabTransition(targetState.ordinal > initialState.ordinal, motion) },
                label = "tabs",
            ) { current ->
            if (!sessionReady) {
                TabSkeleton(current)
                return@AnimatedContent
            }
            when (current) {
                Tab.Home -> if (home != null) {
                    com.stepq.app.ui.home.HomeRoute(
                        home,
                        onSeeAllFriends = { tab = Tab.Friends },
                        onOpenStreaks = {
                            friendsStart = com.stepq.app.ui.friends.FriendsSection.Streaks
                            tab = Tab.Friends
                        },
                        onOpenChallenges = { tab = Tab.Challenges },
                    )
                } else {
                    ComingSoon("Home", "Your steps, streak and friends today.")
                }
                Tab.Friends -> if (friends != null) {
                    com.stepq.app.ui.friends.FriendsRoute(
                        friends, community, qruns,
                        homeRepo = home,
                        startSection = friendsStart,
                        onStartSectionUsed = { friendsStart = null },
                    )
                } else {
                    ComingSoon("Friends", "Friends, the community and QRuns.")
                }
                Tab.Challenges -> if (challenges != null) {
                    com.stepq.app.ui.challenges.ChallengesRoute(challenges)
                } else {
                    ComingSoon("Challenges", "Weekly and monthly leaderboards.")
                }
                Tab.Profile -> if (profiles != null) {
                    com.stepq.app.ui.profile.ProfileRoute(profiles, auth)
                } else {
                    ComingSoon("Profile", "Your goal, connected apps and settings.") {
                        StepqButton("Log out", { scope.launch { auth?.logOut() } }, style = StepqButtonStyle.Outline)
                    }
                }
            }
            }
        }
    }
    }
    // "Upgrade to StepQ Pro" on a limit sheet opens the upgrade page.
    com.stepq.app.ui.components.ProSheetHost(onSeePro = { com.stepq.app.ui.pro.UpgradePrompt.show() })
    com.stepq.app.ui.pro.UpgradeHost(profiles)
    com.stepq.app.ui.components.PaySheetHost()
    // "See everything in Free vs Pro" sets openHub; the Profile tab opens its Pro page and clears it.
    androidx.compose.runtime.LaunchedEffect(com.stepq.app.ui.components.ProSheets.openHub) {
        if (com.stepq.app.ui.components.ProSheets.openHub) tab = Tab.Profile
    }
}

/**
 * The bottom menu: Home, Friends, the camera, Challenges and Profile (A12g). The camera isn't a
 * tab: it opens the step selfie camera over whatever tab is showing.
 */
@Composable
fun StepqTabBar(selected: Tab, onSelect: (Tab) -> Unit, onCamera: () -> Unit = { Analytics.buttonTap("camera", "main"); com.stepq.app.ui.selfie.StepSelfie.show() }) {
    androidx.compose.foundation.layout.Box {
        Column {
            HorizontalDivider(color = StepqColors.Line)
            NavigationBar(containerColor = StepqColors.White, tonalElevation = 0.dp) {
                Tab.entries.forEachIndexed { i, t ->
                    // The camera takes the middle slot, between Friends and Challenges.
                    if (i == Tab.entries.size / 2) Spacer(Modifier.weight(1f))
                    NavigationBarItem(
                        selected = selected == t,
                        onClick = { onSelect(t) },
                        icon = { Icon(t.icon, contentDescription = null) },
                        label = { Text(t.label, style = StepqType.Small) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = StepqColors.Deep,
                            selectedTextColor = StepqColors.Deep,
                            unselectedIconColor = StepqColors.Muted,
                            unselectedTextColor = StepqColors.Muted,
                            indicatorColor = StepqColors.Mint,
                        ),
                    )
                }
            }
        }
        // Raised so it sits 20dp above the bar's top edge, like the Figma frame.
        CameraTabButton(onCamera, Modifier.align(Alignment.TopCenter).offset(y = (-20).dp))
    }
}

/**
 * The raised green camera in the middle of the tab bar (A12g). It opens the step selfie camera,
 * which used to sit at the top of Home. It has no label: the icon says what it does.
 */
@Composable
private fun CameraTabButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Box(
        modifier
            .size(64.dp)
            .cameraShadow()
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(StepqColors.White)
            .padding(4.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(StepqColors.Deep)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = "Open the camera", onClick = onClick)
            .semantics { contentDescription = "Camera" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Outlined.PhotoCamera, contentDescription = null, tint = StepqColors.White, modifier = Modifier.size(26.dp))
    }
}

private fun Modifier.cameraShadow(): Modifier =
    this.shadow(10.dp, androidx.compose.foundation.shape.CircleShape, ambientColor = StepqColors.Deep, spotColor = StepqColors.Deep)

private fun mutableTabState() = androidx.compose.runtime.mutableStateOf(Tab.Home)

@Composable
private fun ComingSoon(title: String, body: String, extra: (@Composable () -> Unit)? = null) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(painterResource(R.drawable.piko_happy), contentDescription = null, Modifier.size(120.dp))
        Spacer(Modifier.height(16.dp))
        Text(title, style = StepqType.Title, color = StepqColors.Ink)
        Spacer(Modifier.height(8.dp))
        Text(body, style = StepqType.Body, color = StepqColors.Muted, textAlign = TextAlign.Center)
        if (extra != null) {
            Spacer(Modifier.height(32.dp))
            extra()
        }
    }
}

/** Asks once (Android 13+) so water reminders from friends and QRun reminders can be shown. */
@Composable
private fun AskForNotificationsOnce() {
    if (android.os.Build.VERSION.SDK_INT < 33) return
    val context = androidx.compose.ui.platform.LocalContext.current
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val prefs = context.getSharedPreferences("stepq", android.content.Context.MODE_PRIVATE)
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!granted && !prefs.getBoolean("asked_notifications", false)) {
            prefs.edit().putBoolean("asked_notifications", true).apply()
            launcher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

/** A tab's loading skeleton, shown while the sign-in is refreshed. */
@Composable
private fun TabSkeleton(tab: Tab) {
    Column(Modifier.fillMaxSize().background(StepqColors.White).statusBarsPadding().padding(horizontal = 20.dp)) {
        if (tab == Tab.Home) {
            com.stepq.app.ui.components.HomeSkeletonLayout(Modifier.padding(top = 12.dp))
            return@Column
        }
        Spacer(Modifier.height(12.dp))
        Text(tab.label, style = StepqType.Title, color = StepqColors.Ink)
        Spacer(Modifier.height(16.dp))
        when (tab) {
            Tab.Challenges -> com.stepq.app.ui.components.PodiumSkeleton()
            Tab.Profile -> com.stepq.app.ui.components.ProfileSkeleton()
            else -> com.stepq.app.ui.components.SkeletonList(rows = 6, withCard = false)
        }
    }
}
