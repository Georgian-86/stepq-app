package com.stepq.app.ui.first10k

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.stepq.app.data.HomeRepository
import com.stepq.app.health.StepsReader
import com.stepq.app.ui.components.StepqRefreshBox
import com.stepq.app.ui.home.HomeViewModel
import com.stepq.app.ui.onboarding.ConnectStepsScreen
import com.stepq.app.ui.theme.StepqColors

/**
 * Wraps the tabs: until this account has walked 10,000 steps, it shows A11a in their place
 * (no tab bar), then A11b once, then [content]. An account seen past 10K on this phone goes
 * straight to [content] on every later open, with no loading in between.
 *
 * Steps come from Home's own view model (the same instance Home uses afterwards), so the
 * phone's counter, Health Connect and the server are read and saved exactly as on Home.
 */
@Composable
fun First10kGate(repo: HomeRepository?, userId: String?, content: @Composable () -> Unit) {
    if (repo == null || userId == null) {
        content()
        return
    }
    val context = LocalContext.current.applicationContext
    val store = remember { First10kStore(context) }
    var open by remember(userId) { mutableStateOf(store.unlocked(userId)) }
    var celebrating by rememberSaveable(userId) { mutableStateOf(false) }
    if (open && !celebrating) {
        content()
        return
    }
    val vm: HomeViewModel = viewModel { HomeViewModel(repo, StepsReader(context), context) }
    val state by vm.state.collectAsState()
    if (celebrating) {
        TenKUnlockedScreen(state.firstName) { celebrating = false }
        return
    }

    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { vm.stopLive() }
    }
    val failed = state.error != null && state.firstName.isEmpty()
    val decision = First10k.decide(
        loaded = !state.loading || failed,
        failed = failed,
        total = state.lifetimeSteps,
        lockSeen = store.lockSeen(userId),
    )
    var cheerFor by remember(userId) { mutableStateOf<Int?>(null) }
    LaunchedEffect(decision, state.lifetimeSteps) {
        when (decision) {
            First10k.Decision.Wait -> Unit
            First10k.Decision.Open -> {
                if (!failed) store.setUnlocked(userId)
                open = true
            }
            First10k.Decision.Celebrate -> {
                store.setUnlocked(userId)
                celebrating = true
                open = true
            }
            First10k.Decision.Lock -> {
                val passed = First10k.lastMilestone(state.lifetimeSteps)
                val cheered = store.cheered(userId)
                // The first time the lock shows, dots already passed are taken as cheered.
                if (cheered < 0 || !store.lockSeen(userId)) {
                    store.setLockSeen(userId)
                    store.setCheered(userId, passed)
                } else if (!failed && passed > cheered) {
                    store.setCheered(userId, passed)
                    cheerFor = passed
                }
            }
        }
    }

    var connecting by rememberSaveable { mutableStateOf(false) }
    when {
        decision == First10k.Decision.Wait || decision == First10k.Decision.Open ->
            com.stepq.app.ui.components.HomeSkeletonLayout(
                Modifier.fillMaxSize().background(StepqColors.White).statusBarsPadding().padding(horizontal = 20.dp).padding(top = 12.dp),
            )
        connecting -> ConnectStepsScreen(onBack = { connecting = false }) {
            connecting = false
            vm.refresh(force = true)
        }
        else -> {
            com.stepq.app.push.AskForNotificationsOnce(ready = true)
            StepqRefreshBox(onRefresh = { vm.refresh(force = true) }, busy = state.loading, modifier = Modifier.fillMaxSize()) {
                First10kScreen(
                    First10kUiState(
                        total = state.lifetimeSteps,
                        km = state.lifetimeKm,
                        kcal = state.lifetimeKcal,
                        activeMinutes = state.lifetimeActiveMinutes,
                        healthConnected = state.healthConnected,
                        error = if (failed) "Couldn't load your steps. Pull to try again." else null,
                        cheerFor = cheerFor,
                    ),
                    onConnectSteps = { connecting = true },
                    onCheerShown = { cheerFor = null },
                )
            }
        }
    }
}
