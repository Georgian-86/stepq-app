package com.stepq.app.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalUriHandler
import com.stepq.app.data.BannerLink
import com.stepq.app.data.HomeBanner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.stepq.app.data.HomeRepository
import com.stepq.app.health.StepsReader
import com.stepq.app.ui.onboarding.ConnectStepsScreen

/** Wires Home to its data: syncs Health Connect and reloads every time the app comes back. */
@Composable
fun HomeRoute(
    repo: HomeRepository,
    onSeeAllFriends: () -> Unit,
    onOpenStreaks: () -> Unit = {},
    onOpenChallenges: () -> Unit = {},
) {
    val context = LocalContext.current.applicationContext
    val vm: HomeViewModel = viewModel { HomeViewModel(repo, StepsReader(context), context) }
    val state by vm.state.collectAsState()
    var connecting by rememberSaveable { mutableStateOf(false) }
    // Banners from the admin panel: the last ones loaded straight away, then fresh ones. Until
    // the app has ever loaded them (or if the table isn't there yet), the built-in five.
    var banners by remember { mutableStateOf(BannerCache.read(context) ?: defaultHomeBanners) }
    LaunchedEffect(Unit) {
        repo.banners().onSuccess {
            banners = it
            BannerCache.write(context, it)
        }
    }
    val uri = LocalUriHandler.current
    val openBanner: (HomeBanner) -> Unit = { b ->
        when (BannerLink.screen(b.link)) {
            "challenges" -> onOpenChallenges()
            "friends" -> onSeeAllFriends()
            "streaks" -> onOpenStreaks()
            "selfie" -> com.stepq.app.ui.selfie.StepSelfie.show()
            else -> BannerLink.web(b.link)?.let { runCatching { uri.openUri(it) } }
        }
    }

    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { vm.stopLive() }
    }

    if (connecting) {
        ConnectStepsScreen(onBack = { connecting = false }) {
            connecting = false
            vm.refresh(force = true)
        }
    } else {
        HomeScreen(
            state,
            onRefresh = { vm.refresh(force = true) },
            onConnectSteps = { connecting = true },
            onSeeAllFriends = onSeeAllFriends,
            onShare = vm::share,
            onToastShown = vm::toastShown,
            onOpenStreaks = onOpenStreaks,
            banners = banners,
            onOpenBanner = openBanner,
        )
    }
}
