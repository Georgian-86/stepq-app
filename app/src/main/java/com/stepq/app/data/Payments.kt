package com.stepq.app.data

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Paying for StepQ on Android: Pro (monthly or yearly), an extra QRun hosting and an extra
 * streak restore, through Google Play Billing, as Google Play's payments policy requires.
 *
 * Nothing is granted on the phone. Google takes the payment, the app hands the purchase token to
 * the play-verify Edge Function, and the server asks Google about it before it adds a credit or
 * turns Pro on. A purchase the server couldn't confirm yet (no connection, the app closed) is
 * found again the next time the wallet loads and sent again, so a payment is never lost.
 */
object Payments {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val repo by lazy { PaymentsRepository(Supabase.client) }

    private val _wallet = MutableStateFlow<Wallet?>(null)
    /** Prices, unused credits and my Pro subscription. null until loaded or before the migration. */
    val wallet: StateFlow<Wallet?> = _wallet.asStateFlow()

    /** Reloads the wallet, and (unless [finishPurchases] is false) sends any purchase the server hasn't confirmed. */
    suspend fun refresh(finishPurchases: Boolean = true): Wallet? {
        val w = repo.wallet()
        _wallet.value = w?.let { PlayBilling.withPlayPrices(it) }
        if (finishPurchases) scope.launch { PlayBilling.reportUnfinished() }
        return _wallet.value
    }

    fun refreshAsync() = scope.launch { refresh() }

    /** Play's prices arrived after the wallet: show them. */
    internal fun reprice() {
        _wallet.value = _wallet.value?.let { PlayBilling.withPlayPrices(it) }
    }

    /** Screenshot tests and previews. */
    @androidx.annotation.VisibleForTesting
    fun preview(wallet: Wallet?) {
        _wallet.value = wallet
    }

    fun clear() {
        _wallet.value = null
    }

    /**
     * Buys [product] through Google Play and waits for the server to confirm it. Succeeds once
     * the purchase is granted; fails with [CheckoutCancelled] if the member backed out, or with a
     * [PaymentException] whose message can be shown as is.
     */
    suspend fun buy(activity: Activity, product: String): Result<Unit> = runCatching {
        val purchase = PlayBilling.purchase(activity, product)
        withContext(Dispatchers.IO) {
            try {
                PlayBilling.report(purchase)
            } finally {
                // Whatever the answer, show what the server has now.
                _wallet.value = repo.wallet()?.let { PlayBilling.withPlayPrices(it) }
                Pro.refresh()
            }
        }
        Unit
    }

    /** Sends a purchase to the server. Used by [PlayBilling]. */
    internal suspend fun verify(product: String, token: String) = repo.verifyPlay(product, token)

    /** Stops a Pro subscription bought on stepq.in (Razorpay) renewing at the end of the paid period. */
    suspend fun cancelRenewal(): Result<Unit> = runCatching {
        withContext(Dispatchers.IO) {
            repo.cancelRenewal(now = false)
            refresh()
            Pro.refresh()
        }
        Unit
    }

    /**
     * Before the account is deleted: stop a stepq.in (Razorpay) subscription charging again. Best
     * effort. A Google Play subscription can only be cancelled by the member in the Play Store;
     * the delete screen says so.
     */
    suspend fun cancelForAccountDeletion() {
        val sub = runCatching { refresh() }.getOrNull()?.subscription ?: return
        if (sub.status in setOf("cancelled", "completed", "expired", "halted")) return
        runCatching { repo.cancelRenewal(now = true) }
            .onFailure { logWarn("StepqPay", "Couldn't stop the Pro subscription", it) }
    }
}

/** The member closed checkout without paying. Nothing to show. */
class CheckoutCancelled : Exception("Payment cancelled")

/**
 * Google Play Billing: the products StepQ sells on Play, the purchase sheet, and sending each
 * purchase to the server. Play product ids are the same as [Products]: two subscriptions
 * (pro_monthly, pro_yearly) and two consumable one-time products (qrun_hosting, streak_restore).
 */
object PlayBilling {
    private val SUBS = listOf(Products.PRO_MONTHLY, Products.PRO_YEARLY)
    private val ONE_TIME = listOf(Products.QRUN_HOSTING, Products.STREAK_RESTORE)

    private lateinit var appContext: Context
    private var client: BillingClient? = null
    private val connectLock = Mutex()
    private val reportLock = Mutex()
    private var pending: CompletableDeferred<Purchase>? = null

    /** What Play offers, by product id. Empty until loaded, or when the products aren't set up in Play Console. */
    var products by mutableStateOf<Map<String, ProductDetails>>(emptyMap())
        private set

    /** Called once from StepqApplication. */
    fun init(context: Context) {
        appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { load() }
    }

    /** Can this product be bought here now? False when Play isn't set up for it (or isn't on this phone). */
    fun sells(product: String) = products.containsKey(product)

    private suspend fun connected(): BillingClient? = connectLock.withLock {
        if (!::appContext.isInitialized) return null
        val c = client ?: BillingClient.newBuilder(appContext)
            .setListener { result, purchases -> onPurchasesUpdated(result, purchases) }
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .enableAutoServiceReconnection()
            .build()
            .also { client = it }
        if (c.isReady) return c
        val ready = CompletableDeferred<Boolean>()
        c.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                ready.complete(result.responseCode == BillingClient.BillingResponseCode.OK)
            }

            override fun onBillingServiceDisconnected() {
                ready.complete(false)
            }
        })
        if (withTimeoutOrNull(10_000) { ready.await() } == true) c else null
    }

    /** Loads what Play sells. Products missing in Play Console are simply left out. */
    suspend fun load() {
        val c = connected() ?: return
        val found = mutableMapOf<String, ProductDetails>()
        for ((type, ids) in listOf(BillingClient.ProductType.SUBS to SUBS, BillingClient.ProductType.INAPP to ONE_TIME)) {
            val params = QueryProductDetailsParams.newBuilder().setProductList(
                ids.map { QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(type).build() },
            ).build()
            val result = runCatching { c.queryProductDetails(params) }.getOrNull() ?: continue
            if (result.billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
                logWarn("StepqPay", "Play products ($type): ${result.billingResult.debugMessage}")
                continue
            }
            result.productDetailsList?.forEach { found[it.productId] = it }
        }
        withContext(Dispatchers.Main) { products = found }
        Payments.reprice()
    }

    /** The price Play will charge, in paise, so the app never shows a different figure. */
    private fun playPaise(d: ProductDetails): Int? {
        val micros = d.oneTimePurchaseOfferDetails?.takeIf { it.priceCurrencyCode == "INR" }?.priceAmountMicros
            ?: d.subscriptionOfferDetails?.firstOrNull { it.offerId == null }
                ?.pricingPhases?.pricingPhaseList?.lastOrNull()
                ?.takeIf { it.priceCurrencyCode == "INR" }?.priceAmountMicros
        return micros?.let { (it / 10_000).toInt() }
    }

    /** [w] with Play's prices for whatever Play sells, so screens show what Google charges. */
    fun withPlayPrices(w: Wallet): Wallet {
        val map = products
        if (map.isEmpty()) return w
        return w.copy(
            prices = w.prices.map { p ->
                val paise = map[p.product]?.let { playPaise(it) } ?: return@map p
                p.copy(amountPaise = paise, compareAtPaise = p.compareAtPaise?.takeIf { it > paise })
            },
        )
    }

    /** Opens Play's purchase sheet for [product] and waits for the member to finish. */
    suspend fun purchase(activity: Activity, product: String): Purchase {
        val c = connected() ?: throw PaymentException("Google Play isn't available on this phone right now. Try again in a minute.")
        if (products.isEmpty()) load()
        val details = products[product] ?: throw PaymentException("This isn't on sale in the app yet. Try again later.")
        val userId = Supabase.client?.auth?.currentUserOrNull()?.id ?: throw PaymentException("Log in again first.")
        val params = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details).apply {
            // A subscription has to name its base plan offer; take the plain one (no trial or discount).
            details.subscriptionOfferDetails?.let { offers ->
                val offer = offers.firstOrNull { it.offerId == null } ?: offers.first()
                setOfferToken(offer.offerToken)
            }
        }.build()
        val flow = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(params))
            // Ties the purchase to this StepQ account; the server refuses it for any other.
            .setObfuscatedAccountId(userId)
            .build()

        return withContext(Dispatchers.Main) {
            pending?.completeExceptionally(CheckoutCancelled())
            val done = CompletableDeferred<Purchase>()
            pending = done
            val launch = c.launchBillingFlow(activity, flow)
            if (launch.responseCode != BillingClient.BillingResponseCode.OK) {
                pending = null
                throw billingError(launch)
            }
            try {
                done.await()
            } finally {
                if (pending === done) pending = null
            }
        }
    }

    private fun onPurchasesUpdated(result: BillingResult, purchases: List<Purchase>?) {
        val d = pending
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                val bought = purchases.orEmpty()
                val first = bought.firstOrNull()
                if (d != null && first != null) d.complete(first)
                // Anything else (a renewal recovered, a second purchase): send it to the server too.
                bought.drop(if (d != null) 1 else 0).forEach { p ->
                    CoroutineScope(Dispatchers.IO).launch { runCatching { report(p) } }
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> d?.completeExceptionally(CheckoutCancelled())
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                // Already bought but not yet granted (e.g. the app closed): send it now.
                CoroutineScope(Dispatchers.IO).launch { reportUnfinished() }
                d?.completeExceptionally(PaymentException("You've already bought this. It's being added to your account now.", pending = true))
            }
            else -> d?.completeExceptionally(billingError(result))
        }
    }

    private fun billingError(r: BillingResult): PaymentException = when (r.responseCode) {
        BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE, BillingClient.BillingResponseCode.NETWORK_ERROR ->
            PaymentException("No connection to Google Play. Check your internet and try again.")
        BillingClient.BillingResponseCode.BILLING_UNAVAILABLE ->
            PaymentException("Google Play can't take payments on this phone. Check you're signed in to the Play Store.")
        BillingClient.BillingResponseCode.ITEM_UNAVAILABLE ->
            PaymentException("This isn't on sale in the app yet. Try again later.")
        else -> PaymentException("The payment didn't go through. You haven't been charged.").also {
            logWarn("StepqPay", "Play billing ${r.responseCode}: ${r.debugMessage}")
        }
    }

    /**
     * Sends one purchase to the server. Pending payments (cash, some UPI) are sent once Google
     * says they're paid. Throws [PaymentException] if the server couldn't confirm it.
     */
    suspend fun report(p: Purchase) {
        if (p.purchaseState == Purchase.PurchaseState.PENDING) {
            throw PaymentException("Google Play is waiting for your payment to go through. It's added as soon as it does.", pending = true)
        }
        if (p.purchaseState != Purchase.PurchaseState.PURCHASED) return
        val product = p.products.firstOrNull() ?: return
        reportLock.withLock { Payments.verify(product, p.purchaseToken) }
    }

    /**
     * Sends any purchase Play has that the server hasn't finished: not yet acknowledged
     * (subscriptions) or not yet consumed (one-time products, which the server consumes).
     */
    suspend fun reportUnfinished() {
        val c = connected() ?: return
        var any = false
        for (type in listOf(BillingClient.ProductType.SUBS, BillingClient.ProductType.INAPP)) {
            val result = runCatching {
                c.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(type).build())
            }.getOrNull() ?: continue
            result.purchasesList
                .filter { it.purchaseState == Purchase.PurchaseState.PURCHASED && (type == BillingClient.ProductType.INAPP || !it.isAcknowledged) }
                .forEach { p ->
                    runCatching { report(p) }
                        .onSuccess { any = true }
                        .onFailure { logWarn("StepqPay", "Couldn't report a Play purchase yet", it) }
                }
        }
        if (any) {
            Pro.refresh()
            Payments.refresh(finishPurchases = false)
        }
    }
}
