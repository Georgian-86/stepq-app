package com.stepq.app.data

import android.os.Bundle
import com.stepq.app.BuildConfig

/**
 * Thin wrapper around Firebase Analytics. Like Crashlytics and push, it only
 * sends data while a user is signed in and Firebase is enabled in this build.
 */
object Analytics {

    private val fb: com.google.firebase.analytics.FirebaseAnalytics? by lazy {
        if (!BuildConfig.FIREBASE_ENABLED) null
        else runCatching {
            com.google.firebase.analytics.FirebaseAnalytics.getInstance(
                com.google.firebase.FirebaseApp.getInstance().applicationContext,
            )
        }.getOrNull()
    }

    fun screenView(name: String) {
        fb?.logEvent(com.google.firebase.analytics.FirebaseAnalytics.Event.SCREEN_VIEW, Bundle().apply {
            putString(com.google.firebase.analytics.FirebaseAnalytics.Param.SCREEN_NAME, name)
        })
    }

    fun event(name: String, params: Map<String, String> = emptyMap()) {
        fb?.logEvent(name, if (params.isEmpty()) null else Bundle().apply {
            params.forEach { (k, v) -> putString(k, v) }
        })
    }

    fun tabSwitch(tab: String) = event("tab_switch", mapOf("tab" to tab))
    fun buttonTap(button: String, screen: String = "") = event("button_tap", mapOf("button" to button, "screen" to screen))

    // Pro upgrade funnel
    fun upgradeShown(source: String = "") = event("upgrade_shown", mapOf("source" to source))
    fun upgradePlanSelected(product: String) = event("upgrade_plan_selected", mapOf("product" to product))
    fun upgradeCheckoutStarted(product: String) = event("upgrade_checkout_started", mapOf("product" to product))
    fun upgradeCompleted(product: String) = event("upgrade_completed", mapOf("product" to product))
    fun upgradeDismissed() = event("upgrade_dismissed")

    // Checkout flow (one-time payments like QRun hosting, streak restores)
    fun checkoutShown(item: String, amount: String = "") = event("checkout_shown", mapOf("item" to item, "amount" to amount))
    fun checkoutStarted(item: String) = event("checkout_started", mapOf("item" to item))
    fun checkoutCompleted(item: String) = event("checkout_completed", mapOf("item" to item))
    fun checkoutFailed(item: String, reason: String = "") = event("checkout_failed", mapOf("item" to item, "reason" to reason))

    // Feature usage
    fun featureUsed(feature: String) = event("feature_used", mapOf("feature" to feature))
    fun onboardingStep(step: String) = event("onboarding_step", mapOf("step" to step))
    fun signUp(method: String) = event(com.google.firebase.analytics.FirebaseAnalytics.Event.SIGN_UP, mapOf("method" to method))
    fun login(method: String) = event(com.google.firebase.analytics.FirebaseAnalytics.Event.LOGIN, mapOf("method" to method))

    fun setEnabled(on: Boolean) {
        fb?.setAnalyticsCollectionEnabled(on)
    }
}
