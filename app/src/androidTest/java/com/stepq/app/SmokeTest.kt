package com.stepq.app

import android.util.Log
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs on a real emulator in CI: the app opens without crashing, and with a test account
 * (instrumentation arguments `email` and `password`) it logs in and reaches Home or
 * onboarding. A crash anywhere on the way fails the test.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SmokeTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val args = InstrumentationRegistry.getArguments()

    // The app asks for notifications once Home opens; a system dialog on top would take focus
    // from the app and hide its UI from the test, so grant it up front.
    @Before fun grantNotifications() {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            instrumentation.uiAutomation.grantRuntimePermission(
                instrumentation.targetContext.packageName,
                android.Manifest.permission.POST_NOTIFICATIONS,
            )
        }
    }

    @Test fun opensAndLogsIn() {
        // Signed out shows the splash; a saved session goes straight to Home.
        waitFor("start screen", hasText("Log in") or hasText("This week"), 30_000)

        val email = args.getString("email").orEmpty()
        val password = args.getString("password").orEmpty()
        if (email.isEmpty() || password.isEmpty()) {
            Log.i(TAG, "No test account given: checked the start screen only")
            return
        }
        if (rule.onAllNodesWithText("This week").fetchSemanticsNodes().isNotEmpty()) {
            Log.i(TAG, "Already signed in: reached Home")
            return
        }

        rule.onAllNodesWithText("Log in").onFirst().performClick()
        waitFor("log-in form", hasSetTextAction(), 10_000)
        val fields = rule.onAllNodes(hasSetTextAction())
        fields[0].performTextInput(email)
        fields[1].performTextInput(password)
        rule.onAllNodesWithText("Log in").onFirst().performClick()

        // Home for a finished profile, the name step for a new one, or the updated-terms page for
        // an account that hasn't agreed to the current terms. The test doesn't agree for it: that
        // would write a consent record on the live account, so the terms page is as far as it goes.
        waitFor("Home, onboarding or updated terms after log-in", afterLogIn, 45_000)
        // Let Home load, sync and draw for a while: a crash here fails the run.
        Thread.sleep(10_000)
        waitFor("still on Home, onboarding or updated terms", afterLogIn, 5_000)
        fun shows(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        Log.i(
            TAG,
            when {
                shows("This week") -> "Logged in: reached Home"
                shows(TERMS_TITLE) -> "Logged in: reached the updated terms page (the test account hasn't agreed to the current terms)"
                else -> "Logged in: reached onboarding (name step)"
            },
        )
    }

    /** Waits for [matcher]; on a timeout, logs what the screen shows so CI says where it stuck. */
    private fun waitFor(step: String, matcher: androidx.compose.ui.test.SemanticsMatcher, timeoutMs: Long) {
        try {
            rule.waitUntilAtLeastOneExists(matcher, timeoutMs)
            Log.i(TAG, "Reached: $step")
        } catch (e: Throwable) {
            val texts = runCatching {
                rule.onAllNodes(androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.isRoot()).not(), useUnmergedTree = true)
                    .fetchSemanticsNodes()
                    .flatMap { n ->
                        val c = n.config
                        val t = if (androidx.compose.ui.semantics.SemanticsProperties.Text in c) c[androidx.compose.ui.semantics.SemanticsProperties.Text].map { it.text } else emptyList()
                        val d = if (androidx.compose.ui.semantics.SemanticsProperties.ContentDescription in c) c[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription] else emptyList()
                        t + d
                    }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .take(60)
            }.getOrElse { listOf("(couldn't read the screen: ${it.message})") }
            Log.e(TAG, "Stuck at: $step. On screen: ${texts.joinToString(" | ")}")
            throw e
        }
    }

    private val afterLogIn = hasText("This week") or hasText("What should Piko call you?") or hasText(TERMS_TITLE)

    private companion object {
        const val TAG = "StepqSmoke"
        const val TERMS_TITLE = "We've updated our terms"
    }
}
