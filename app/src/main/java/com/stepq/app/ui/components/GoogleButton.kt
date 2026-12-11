package com.stepq.app.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.stepq.app.data.AuthRepository
import com.stepq.app.data.GoogleSignIn
import com.stepq.app.data.GoogleSignInCancelled
import com.stepq.app.data.NotConfiguredException
import com.stepq.app.data.authErrorMessage
import kotlinx.coroutines.launch

/**
 * "Continue with Google" (A02 and A05). On success the auth state flips to signed in and
 * navigation moves on: to Home, or to onboarding for a new account.
 */
@Composable
fun GoogleSignInButton(auth: AuthRepository?, onError: (String?) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    StepqButton("Continue with Google", {
        busy = true
        onError(null)
        scope.launch {
            val result = runCatching {
                val token = GoogleSignIn.getIdToken(context)
                (auth ?: throw NotConfiguredException()).logInWithGoogle(token.idToken, token.rawNonce).getOrThrow()
            }
            busy = false
            result.onFailure {
                onError(
                    when (it) {
                        // A real "back" press stays silent. A set-up mismatch also arrives as a
                        // cancellation, but with Google's reason (e.g. "[16] Account reauth
                        // failed"), so show that reason in every build, including Play's.
                        is GoogleSignInCancelled -> it.detail
                            ?.takeUnless { d -> d.contains("cancel", ignoreCase = true) }
                            ?.let { d -> "Google didn't finish signing you in. Try again, or use your email.\n($d)" }
                        is IllegalStateException -> it.message
                        else -> authErrorMessage(it, "Couldn't sign in with Google. Try again, or use your email.")
                    },
                )
            }
        }
    }, style = StepqButtonStyle.Outline, loading = busy, modifier = modifier, leading = {
        androidx.compose.foundation.Image(
            androidx.compose.ui.res.painterResource(com.stepq.app.R.drawable.ic_google),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
        )
    })
}

/**
 * "Continue with Apple": opens Apple's sign-in page; the app picks the session up when it
 * returns. Shows only when Apple sign-in is switched on in Supabase, with [spaceAbove] above it.
 */
@Composable
fun AppleSignInButton(auth: AuthRepository?, onError: (String?) -> Unit, modifier: Modifier = Modifier, spaceAbove: androidx.compose.ui.unit.Dp = 0.dp) {
    val providers by com.stepq.app.data.SignInProviders.state.collectAsState()
    LaunchedEffect(Unit) { com.stepq.app.data.SignInProviders.load() }
    if (providers?.apple != true) return
    androidx.compose.foundation.layout.Spacer(Modifier.height(spaceAbove))
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    StepqButton("Continue with Apple", {
        busy = true
        onError(null)
        scope.launch {
            val result = (auth ?: return@launch run { busy = false; onError("Sign-in isn't set up in this build.") }).logInWithApple()
            busy = false
            result.onFailure { onError(authErrorMessage(it, "Couldn't open Apple sign-in. Try Google or your email.")) }
        }
    }, style = StepqButtonStyle.Dark, loading = busy, modifier = modifier)
}
