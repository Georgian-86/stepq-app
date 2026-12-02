package com.stepq.app.data

import android.app.Activity
import com.razorpay.Checkout
import com.razorpay.PaymentData
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Paying for StepQ on Android: Pro (monthly or yearly), an extra QRun hosting and an extra
 * streak restore, through Razorpay's checkout inside the app.
 *
 * Nothing is granted on the phone. The server makes the order at its own price, Razorpay's
 * checkout takes the payment, and the server checks Razorpay's signature and the payment with
 * Razorpay before it adds a credit or turns Pro on. If the app closes halfway, Razorpay's webhook
 * finishes the job, so a payment is never lost.
 */
object Payments {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val repo by lazy { PaymentsRepository(Supabase.client) }

    private val _wallet = MutableStateFlow<Wallet?>(null)
    /** Prices, unused credits and my Pro subscription. null until loaded or before the migration. */
    val wallet: StateFlow<Wallet?> = _wallet.asStateFlow()

    suspend fun refresh(): Wallet? = repo.wallet().also { _wallet.value = it }

    fun refreshAsync() = scope.launch { refresh() }

    /** Screenshot tests and previews. */
    @androidx.annotation.VisibleForTesting
    fun preview(wallet: Wallet?) {
        _wallet.value = wallet
    }

    fun clear() {
        _wallet.value = null
    }

    /**
     * Runs checkout for [product] and waits for the server to confirm it. Succeeds once the
     * purchase is granted; fails with [CheckoutCancelled] if the member backed out, or with a
     * [PaymentException] whose message can be shown as is.
     */
    suspend fun buy(activity: Activity, product: String): Result<Unit> = runCatching {
        val order = withContext(Dispatchers.IO) { repo.create(product) }
        val paid = RazorpayCheckout.open(activity, order)
        withContext(Dispatchers.IO) {
            try {
                repo.verify(paid)
            } finally {
                // Whatever the answer, show what the server has now.
                refresh()
                Pro.refresh()
            }
        }
        Unit
    }

    /** Stops Pro renewing at the end of the paid period. */
    suspend fun cancelRenewal(): Result<Unit> = runCatching {
        withContext(Dispatchers.IO) {
            repo.cancelRenewal(now = false)
            refresh()
            Pro.refresh()
        }
        Unit
    }

    /** Before the account is deleted: stop any Pro subscription charging again. Best effort. */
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
 * Razorpay's Android checkout. It reports back to [com.stepq.app.MainActivity], which hands the
 * result to [onSuccess] / [onError]; [open] waits for that.
 */
object RazorpayCheckout {
    private var pending: CompletableDeferred<CheckoutSuccess>? = null

    /** Loads Razorpay's checkout ahead of time, so it opens quickly. */
    fun preload(activity: Activity) {
        runCatching { Checkout.preload(activity.applicationContext) }
    }

    suspend fun open(activity: Activity, order: CheckoutOrder): CheckoutSuccess = withContext(Dispatchers.Main) {
        pending?.completeExceptionally(CheckoutCancelled())
        val done = CompletableDeferred<CheckoutSuccess>()
        pending = done
        val options = JSONObject().apply {
            put("name", order.name)
            put("description", order.description)
            put("currency", order.currency)
            if (order.subscriptionId != null) {
                put("subscription_id", order.subscriptionId)
            } else {
                put("order_id", order.orderId)
                put("amount", order.amountPaise)
            }
            order.email?.let { put("prefill", JSONObject().put("email", it)) }
            put("theme", JSONObject().put("color", "#0A7F3F"))
            put("retry", JSONObject().put("enabled", true).put("max_count", 3))
            put("send_sms_hash", true)
        }
        val checkout = Checkout()
        checkout.setKeyID(order.keyId)
        checkout.open(activity, options)
        try {
            done.await()
        } finally {
            if (pending === done) pending = null
        }
    }

    fun onSuccess(paymentId: String?, data: PaymentData?) {
        val d = pending ?: return
        val signature = data?.signature
        val id = paymentId ?: data?.paymentId
        if (id == null || signature == null) {
            d.completeExceptionally(PaymentException("Razorpay didn't confirm the payment. If money left your account, it will show up here shortly.", pending = true))
            return
        }
        val subscription = runCatching { data.data?.optString("razorpay_subscription_id") }.getOrNull()?.takeIf { it.isNotBlank() }
        d.complete(CheckoutSuccess(paymentId = id, signature = signature, orderId = data.orderId?.takeIf { subscription == null }, subscriptionId = subscription))
    }

    fun onError(code: Int, response: String?) {
        val d = pending ?: return
        if (code == Checkout.PAYMENT_CANCELED) {
            d.completeExceptionally(CheckoutCancelled())
            return
        }
        val description = runCatching { JSONObject(response ?: "").optJSONObject("error")?.optString("description") }.getOrNull()
        d.completeExceptionally(
            PaymentException(
                when (code) {
                    Checkout.NETWORK_ERROR -> "No connection. Check your internet and try again."
                    else -> description?.takeIf { it.isNotBlank() && it != "undefined" } ?: "The payment didn't go through. You haven't been charged."
                },
            ),
        )
    }
}
