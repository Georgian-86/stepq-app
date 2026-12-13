package com.stepq.app

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.stepq.app.data.Supabase
import com.stepq.app.debug.CrashLog
import com.stepq.app.debug.CrashReportScreen
import com.stepq.app.ui.StepqNavHost
import com.stepq.app.ui.inapp.InAppHost
import com.stepq.app.ui.inapp.InAppUriHandler
import com.stepq.app.ui.inapp.InAppWebPage
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import com.stepq.app.ui.theme.StepqTheme
import io.github.jan.supabase.auth.handleDeeplinks

class MainActivity : ComponentActivity(), com.razorpay.PaymentResultWithDataListener {
    // Razorpay's checkout reports back to the activity that opened it.
    override fun onPaymentSuccess(razorpayPaymentId: String?, paymentData: com.razorpay.PaymentData?) {
        com.stepq.app.data.RazorpayCheckout.onSuccess(razorpayPaymentId, paymentData)
    }

    override fun onPaymentError(code: Int, response: String?, paymentData: com.razorpay.PaymentData?) {
        com.stepq.app.data.RazorpayCheckout.onError(code, response)
    }

    /**
     * Health Connect (and Android's permission manager) open the app with these actions to ask
     * why it wants health data. Google Play requires the answer to be the privacy policy, so
     * show its health-data section inside StepQ, and close when it's closed.
     */
    private fun showsPrivacyPolicyOnly(intent: Intent?): Boolean {
        val action = intent?.action ?: return false
        if (action != "androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE" && action != "android.intent.action.VIEW_PERMISSION_USAGE") return false
        enableEdgeToEdge()
        setContent {
            StepqTheme {
                InAppWebPage(com.stepq.app.ui.components.Legal.HEALTH_DATA_URL, onClose = { finish() })
            }
        }
        return true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        if (showsPrivacyPolicyOnly(intent)) return
        enableEdgeToEdge()
        handleAuthLink(intent)
        handlePushTap(intent)
        handleProfileLink(intent)
        com.stepq.app.data.RazorpayCheckout.preload(this)
        val app = application as StepqApplication
        val lastCrash = CrashLog.read(this)
        setContent {
            var crash by remember { mutableStateOf(lastCrash) }
            StepqTheme {
                // Links in text (Terms, Privacy) open inside the app, like every other link.
                val context = LocalContext.current
                val links = remember(context) { InAppUriHandler(context) }
                CompositionLocalProvider(LocalUriHandler provides links) {
                    Box(Modifier.fillMaxSize()) {
                        val report = crash
                        if (report != null) {
                            CrashReportScreen(report) {
                                CrashLog.clear(this@MainActivity)
                                crash = null
                            }
                        } else {
                            StepqNavHost(app.auth, app.profiles, app.home, app.friends, app.groups, app.challenges, app.qruns, app.community)
                        }
                        InAppHost(app.auth, app.profiles)
                        if (report == null) com.stepq.app.ui.selfie.StepSelfieHost()
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAuthLink(intent)
        handlePushTap(intent)
        handleProfileLink(intent)
    }

    /** stepq.in/u/<username>, a shared profile: the Friends tab opens on that person. */
    private fun handleProfileLink(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        com.stepq.app.ui.friends.ProfileLink.usernameFrom(intent.dataString)?.let {
            com.stepq.app.ui.friends.ProfileLink.pending.value = it
        }
    }

    /** stepq://auth-callback from a confirmation, email-change or password-reset email: Supabase signs the user in. */
    /** A tapped push notification says which tab to open (see StepqMessagingService). */
    private fun handlePushTap(intent: Intent?) {
        intent?.getStringExtra(com.stepq.app.push.PushRoute.EXTRA)?.let {
            com.stepq.app.push.PushRoute.pending.value = it
            intent.removeExtra(com.stepq.app.push.PushRoute.EXTRA)
        }
    }

    private fun handleAuthLink(intent: Intent?) {
        if (intent?.data?.scheme != Supabase.DEEPLINK_SCHEME || intent.data?.host != Supabase.DEEPLINK_HOST) return
        val url = intent.dataString
        Supabase.client?.handleDeeplinks(intent, { session ->
            com.stepq.app.data.PasswordRecovery.linkOpened(url, session.type)
        }, {
            Log.w("StepqAuth", "Email link failed", it)
        })
    }
}
