package com.stepq.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.stepq.app.data.AuthRepository
import com.stepq.app.data.AuthState
import com.stepq.app.data.ProfileRepository
import com.stepq.app.ui.auth.ForgotPasswordScreen
import com.stepq.app.ui.auth.LoginScreen
import com.stepq.app.ui.auth.SplashScreen
import com.stepq.app.ui.main.MainShell
import com.stepq.app.ui.onboarding.AboutYouScreen
import com.stepq.app.ui.onboarding.AllSetScreen
import com.stepq.app.ui.onboarding.AvatarScreen
import com.stepq.app.ui.onboarding.CheckEmailScreen
import com.stepq.app.ui.onboarding.ConnectStepsScreen
import com.stepq.app.ui.onboarding.GoalScreen
import com.stepq.app.ui.onboarding.NameScreen
import com.stepq.app.ui.onboarding.OnboardingViewModel
import com.stepq.app.ui.onboarding.SignUpAccountScreen
import com.stepq.app.data.Analytics
import com.stepq.app.ui.theme.StepqColors
import kotlinx.coroutines.launch

object Routes {
    const val SPLASH = "splash"
    const val LOG_IN = "log-in"
    const val FORGOT_PASSWORD = "forgot-password"
    const val SIGN_UP = "sign-up"
    const val CHECK_EMAIL = "check-email/{email}"
    const val NAME = "onboarding/name"
    const val ABOUT = "onboarding/about"
    const val AVATAR = "onboarding/avatar"
    const val GOAL = "onboarding/goal"
    const val CONNECT = "onboarding/connect"
    const val ALL_SET = "onboarding/all-set"
    const val MAIN = "main"
    /** 13 to 17 year olds wait here until a parent agrees on stepq.in. */
    const val PARENT = "onboarding/parent"
    const val RECONSENT = "onboarding/reconsent"

    fun checkEmail(email: String) = "check-email/${android.net.Uri.encode(email)}"
}

/** Where a session lands: signed out, signed in without a profile yet, or ready. */
private enum class Landing { Loading, SignedOut, Onboarding, ParentConsent, Reconsent, Main }

/** The shortest time the launch screen shows, so Piko and the wordmark are seen on every open. */
const val LAUNCH_MIN_MS = 1800L

/** The launch screen for someone already signed in: long enough not to flash, no longer. */
const val LAUNCH_RETURNING_MS = 450L

private const val KEY_LAST_MAIN = "last_landing_main"

/** Whether this process already played the launch intro. */
object LaunchIntro {
    @Volatile var played = false
}

/** Signed in with a profile but no record of agreeing to the current policy. Offline: let them in. */
private suspend fun needsReconsent(profiles: ProfileRepository): Boolean =
    profiles.hasConsent(com.stepq.app.ui.components.Legal.POLICY_VERSION).getOrNull() == false

/** Signed in with a profile, under 18 and no parent has agreed yet. Offline: let them in. */
private suspend fun needsParent(profiles: ProfileRepository): Boolean =
    profiles.parentalConsent().getOrNull()?.let { it != "granted" && it != "not_needed" } ?: false

@Composable
fun StepqNavHost(
    auth: AuthRepository,
    profiles: ProfileRepository,
    home: com.stepq.app.data.HomeRepository,
    friends: com.stepq.app.data.FriendsRepository? = null,
    groups: com.stepq.app.data.GroupsRepository? = null,
    challenges: com.stepq.app.data.ChallengesRepository? = null,
    qruns: com.stepq.app.data.QRunsRepository? = null,
    community: com.stepq.app.data.CommunityRepository? = null,
    nav: NavHostController = rememberNavController(),
) {
    val authState by auth.state.collectAsState(initial = AuthState.Loading)
    var landing by remember { mutableStateOf(Landing.Loading) }
    val onboarding: OnboardingViewModel = viewModel()
    val scope = rememberCoroutineScope()

    // Each time the auth state changes, work out where the user belongs. A signed-in user
    // with no app.profiles row (new account, or confirmed their email and logged in) goes to
    // onboarding; everyone else signed in goes to the tabs.
    val prefs = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("launch", android.content.Context.MODE_PRIVATE)
    LaunchedEffect(authState) {
        // Signed in and last seen on the tabs: open the tabs straight away, and check the
        // profile, parent and policy answers in the background (moving on if one changed).
        if (authState == AuthState.SignedIn && prefs.getBoolean(KEY_LAST_MAIN, false)) landing = Landing.Main
        if (authState == AuthState.SignedOut) prefs.edit().remove(KEY_LAST_MAIN).apply()
        landing = when (authState) {
            AuthState.Loading -> Landing.Loading
            AuthState.SignedOut -> Landing.SignedOut
            AuthState.SignedIn -> profiles.mine().fold(
                onSuccess = {
                    when {
                        it == null -> Landing.Onboarding
                        needsParent(profiles) -> Landing.ParentConsent
                        needsReconsent(profiles) -> Landing.Reconsent
                        else -> Landing.Main
                    }
                },
                // Offline or the schema isn't live yet: let them in; tabs show their own errors.
                onFailure = { Landing.Main },
            )
        }
    }

    LaunchedEffect(landing) {
        if (landing == Landing.Main) prefs.edit().putBoolean(KEY_LAST_MAIN, true).apply()
        if (landing == Landing.Onboarding || landing == Landing.ParentConsent || landing == Landing.Reconsent) {
            prefs.edit().putBoolean(KEY_LAST_MAIN, false).apply()
        }
        val current = nav.currentDestination?.route ?: return@LaunchedEffect
        val target = when (landing) {
            Landing.Main -> Routes.MAIN
            Landing.Onboarding -> Routes.NAME
            Landing.ParentConsent -> Routes.PARENT
            Landing.Reconsent -> Routes.RECONSENT
            Landing.SignedOut -> if (current == Routes.MAIN || current.startsWith("onboarding/")) Routes.SPLASH else null
            Landing.Loading -> null
        }
        if (target != null && target != current) nav.navigate(target) { popUpTo(0) { inclusive = true } }
    }

    // Every launch opens on the green screen with Piko walking, while the session and profile
    // load. It stays up at least long enough for the wordmark to rise in, so it never flashes.
    // Coming back from Recents while the app is still in memory skips the intro: it plays once
    // per cold start, not every time the screen is rebuilt.
    // A signed-in cold start shows it only briefly, so the app opens fast.
    var launchDone by remember { mutableStateOf(LaunchIntro.played) }
    LaunchedEffect(Unit) {
        if (!launchDone) kotlinx.coroutines.delay(if (prefs.getBoolean(KEY_LAST_MAIN, false)) LAUNCH_RETURNING_MS else LAUNCH_MIN_MS)
        launchDone = true
        LaunchIntro.played = true
    }
    if (landing == Landing.Loading || !launchDone) {
        SplashScreen(onLogIn = {}, onSignUp = {}, showButtons = false)
        return
    }

    val start = when (landing) {
        Landing.Main -> Routes.MAIN
        Landing.Onboarding -> Routes.NAME
        Landing.ParentConsent -> Routes.PARENT
        Landing.Reconsent -> Routes.RECONSENT
        else -> Routes.SPLASH
    }

    // A password reset link signed the user in: ask for the new password before anything else.
    val recovering by com.stepq.app.data.PasswordRecovery.active.collectAsState()
    if (recovering && authState == AuthState.SignedIn) {
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        com.stepq.app.ui.profile.NewPasswordScreen(
            "Set a new password",
            "Choose a new password for ${auth.email() ?: "your account"}.",
            busy,
            error,
            onSave = { pw ->
                busy = true
                error = null
                scope.launch {
                    auth.updatePassword(pw).onFailure { error = com.stepq.app.ui.profile.authErrorMessage(it) }
                    busy = false
                }
            },
            onBack = null,
        )
        return
    }

    // Track screen views as the user navigates.
    LaunchedEffect(nav) {
        nav.addOnDestinationChangedListener { _, destination, _ ->
            destination.route?.let { Analytics.screenView(it.substringBefore("/").substringBefore("{")) }
        }
    }

    val motion = com.stepq.app.ui.components.LocalMotionEnabled.current
    // Logging in or signing up: the green from the button grows to fill the screen, then
    // opens onto Home (or the first onboarding step), as in the reference reel.
    var reveal by remember { mutableStateOf(false) }
    var lastAuth by remember { mutableStateOf(authState) }
    LaunchedEffect(authState) {
        val route = nav.currentDestination?.route
        if (lastAuth == AuthState.SignedOut && authState == AuthState.SignedIn &&
            (route == Routes.LOG_IN || route == Routes.SIGN_UP) && motion
        ) {
            reveal = true
        }
        lastAuth = authState
    }
    Box(Modifier.fillMaxSize()) {
    NavHost(
        nav,
        startDestination = start,
        enterTransition = { com.stepq.app.ui.components.forwardTransition(motion).targetContentEnter },
        exitTransition = { com.stepq.app.ui.components.forwardTransition(motion).initialContentExit },
        popEnterTransition = { com.stepq.app.ui.components.backTransition(motion).targetContentEnter },
        popExitTransition = { com.stepq.app.ui.components.backTransition(motion).initialContentExit },
    ) {
        composable(Routes.SPLASH) {
            // After the launch screen the text is already in place; only the buttons slide up.
            // Signing out later lands here too, also without replaying the intro.
            SplashScreen(onLogIn = { nav.navigate(Routes.LOG_IN) }, onSignUp = { nav.navigate(Routes.SIGN_UP) }, intro = false)
        }
        composable(Routes.LOG_IN) {
            LoginScreen(
                auth = auth,
                onBack = { nav.popBackStack() },
                onForgotPassword = { nav.navigate(Routes.FORGOT_PASSWORD) },
                onSignUp = { nav.navigate(Routes.SIGN_UP) { popUpTo(Routes.SPLASH) } },
            )
        }
        composable(Routes.FORGOT_PASSWORD) {
            ForgotPasswordScreen(auth = auth, onBack = { nav.popBackStack() })
        }
        composable(Routes.SIGN_UP) {
            SignUpAccountScreen(
                auth = auth,
                onBack = { nav.popBackStack() },
                onLogIn = { nav.navigate(Routes.LOG_IN) { popUpTo(Routes.SPLASH) } },
                onNeedsConfirmation = { nav.navigate(Routes.checkEmail(it)) { popUpTo(Routes.SPLASH) } },
            )
        }
        composable(Routes.CHECK_EMAIL) { entry ->
            CheckEmailScreen(
                email = entry.arguments?.getString("email").orEmpty(),
                onLogIn = { nav.navigate(Routes.LOG_IN) { popUpTo(Routes.SPLASH) } },
                onBack = { nav.navigate(Routes.SIGN_UP) { popUpTo(Routes.SPLASH) } },
            )
        }
        // A06–A09 back out to the previous step; from A06, back signs out of the new account.
        composable(Routes.NAME) {
            NameScreen(onboarding, profiles, onBack = { scope.launch { auth.logOut() } }) {
                Analytics.onboardingStep("name")
                nav.navigate(Routes.ABOUT)
            }
        }
        composable(Routes.ABOUT) {
            AboutYouScreen(onboarding, onBack = { nav.popBackStack() }) {
                Analytics.onboardingStep("about")
                nav.navigate(Routes.AVATAR)
            }
        }
        composable(Routes.AVATAR) {
            AvatarScreen(onboarding, onBack = { nav.popBackStack() }) {
                Analytics.onboardingStep("avatar")
                nav.navigate(Routes.GOAL)
            }
        }
        composable(Routes.GOAL) {
            GoalScreen(onboarding, profiles, onBack = { nav.popBackStack() }) {
                Analytics.onboardingStep("goal")
                // The profile exists now, so there's no going back into A06–A09. Under-18s
                // first need a parent's consent.
                val next = if (com.stepq.app.data.isMinor(onboarding.birthdate?.let { kotlinx.datetime.LocalDate(it.year, it.monthValue, it.dayOfMonth) })) Routes.PARENT else Routes.CONNECT
                nav.navigate(next) { popUpTo(0) { inclusive = true } }
            }
        }
        composable(Routes.CONNECT) {
            ConnectStepsScreen(onBack = null) {
                Analytics.onboardingStep("connect")
                nav.navigate(Routes.ALL_SET) { popUpTo(0) { inclusive = true } }
            }
        }
        composable(Routes.ALL_SET) {
            AllSetScreen(onboarding.firstName, onboarding.dailyGoal) {
                Analytics.onboardingStep("all_set")
                nav.navigate(Routes.MAIN) { popUpTo(0) { inclusive = true } }
            }
        }
        composable(Routes.PARENT) {
            var status by remember { mutableStateOf("none") }
            var sentTo by remember { mutableStateOf<String?>(null) }
            var busy by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf<String?>(null) }
            fun refresh() {
                busy = true
                error = null
                scope.launch {
                    profiles.parentalConsent()
                        .onSuccess {
                            status = it
                            if (it == "granted" || it == "not_needed") {
                                nav.navigate(Routes.CONNECT) { popUpTo(0) { inclusive = true } }
                            } else if (it == "pending" && sentTo != null) {
                                error = "Not yet. Ask them to open the link in the email."
                            }
                        }
                        .onFailure { error = "Couldn't check. Check your connection and try again." }
                    busy = false
                }
            }
            LaunchedEffect(Unit) { refresh() }
            com.stepq.app.ui.onboarding.ParentConsentScreen(
                status = status,
                sentTo = sentTo,
                busy = busy,
                error = error,
                onSend = { name, email ->
                    busy = true
                    error = null
                    scope.launch {
                        profiles.requestParentalConsent(name, email)
                            .onSuccess {
                                sentTo = email.trim()
                                status = "pending"
                            }
                            .onFailure { error = it.message }
                        busy = false
                    }
                },
                onCheckAgain = ::refresh,
                onLogOut = { scope.launch { auth.logOut() } },
            )
        }
        composable(Routes.RECONSENT) {
            var busy by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf<String?>(null) }
            com.stepq.app.ui.onboarding.ReconsentScreen(
                busy = busy,
                error = error,
                onAgree = {
                    busy = true
                    error = null
                    scope.launch {
                        profiles.recordConsent("terms_privacy", com.stepq.app.ui.components.Legal.POLICY_VERSION)
                            .onSuccess { nav.navigate(Routes.MAIN) { popUpTo(0) { inclusive = true } } }
                            .onFailure { error = "Couldn't save that. Check your connection and try again." }
                        busy = false
                    }
                },
                onLogOut = { scope.launch { auth.logOut() } },
            )
        }
        composable(Routes.MAIN) { MainShell(auth, home, friends, groups, challenges, profiles, qruns, community) }
    }
    if (reveal) com.stepq.app.ui.components.SuccessReveal { reveal = false }
    }
}
