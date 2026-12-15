package com.stepq.app.data

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** What StepQ sells, as in app.price_list. */
object Products {
    const val PRO_MONTHLY = "pro_monthly"
    const val PRO_YEARLY = "pro_yearly"
    const val QRUN_HOSTING = "qrun_hosting"
    const val STREAK_RESTORE = "streak_restore"

    /** What the app shows before the price list loads (the launch prices). */
    val DEFAULT_PRICES = listOf(
        Price(PRO_MONTHLY, "StepQ Pro, monthly", 9900, null, "subscription", 1),
        Price(PRO_YEARLY, "StepQ Pro, yearly", 89900, 118800, "subscription", 12),
        Price(QRUN_HOSTING, "Host one more QRun", 9900, null, "one_time"),
        Price(STREAK_RESTORE, "Restore one streak", 1000, null, "one_time"),
    )
}

/** Rupees the Indian way: ₹99, ₹1,188, ₹1,00,000. Paise only when there are any. */
fun rupees(paise: Int): String {
    val whole = paise / 100
    val digits = whole.toString()
    val grouped = if (digits.length <= 3) digits else {
        val head = digits.dropLast(3)
        head.reversed().chunked(2).joinToString(",").reversed() + "," + digits.takeLast(3)
    }
    val rest = paise % 100
    return "₹" + grouped + if (rest == 0) "" else "." + rest.toString().padStart(2, '0')
}

/** One row of app.price_list. */
@Serializable
data class Price(
    val product: String,
    val label: String,
    @SerialName("amount_paise") val amountPaise: Int,
    @SerialName("compare_at_paise") val compareAtPaise: Int? = null,
    val kind: String,
    @SerialName("period_months") val periodMonths: Int? = null,
) {
    val text get() = rupees(amountPaise)
    val compareText get() = compareAtPaise?.let { rupees(it) }

    /** Whole percent off the struck-through price: 24 for ₹899 against ₹1,188. */
    val percentOff: Int? get() = compareAtPaise?.let { ((it - amountPaise) * 100) / it }

    /** ₹899 a year works out at about ₹75 a month. */
    val perMonthText: String? get() = periodMonths?.takeIf { it > 1 }?.let { rupees(((amountPaise / it + 50) / 100) * 100) }
}

@Serializable
data class Credits(
    @SerialName("qrun_hosting") val qrunHosting: Int = 0,
    @SerialName("streak_restore") val streakRestore: Int = 0,
)

/** A Pro subscription paid through Razorpay. */
@Serializable
data class ProSubscription(
    val product: String,
    val status: String,
    @SerialName("current_end") val currentEnd: String? = null,
    @SerialName("cancel_at_period_end") val cancelAtPeriodEnd: Boolean = false,
) {
    /** Renews by itself at [currentEnd]. */
    val renews get() = !cancelAtPeriodEnd && status in setOf("active", "authenticated", "pending")
}

/** Pro bought on Google Play. It's managed in the Play Store, so the app only shows it. */
@Serializable
data class PlaySubscription(
    val product: String,
    val state: String,
    @SerialName("expires_at") val expiresAt: String? = null,
    @SerialName("auto_renew") val autoRenew: Boolean? = null,
) {
    /** Renews by itself at [expiresAt]. */
    val renews get() = autoRenew == true && state == "SUBSCRIPTION_STATE_ACTIVE"
}

/** app.my_wallet(): prices, what I've paid for and not used, and my Pro subscription. */
@Serializable
data class Wallet(
    val prices: List<Price> = Products.DEFAULT_PRICES,
    val credits: Credits = Credits(),
    /** QRuns an approved host posts free a month; null = unlimited. */
    @SerialName("free_qruns") val freeQruns: Int? = 1,
    @SerialName("qruns_hosted_free") val qrunsHostedFree: Int = 0,
    /** Pro and made a QRun host by an admin: may host at all. */
    @SerialName("can_host") val canHost: Boolean = false,
    @SerialName("pro_source") val proSource: String? = null,
    val subscription: ProSubscription? = null,
    @SerialName("play_subscription") val playSubscription: PlaySubscription? = null,
) {
    fun price(product: String): Price = prices.firstOrNull { it.product == product }
        ?: Products.DEFAULT_PRICES.first { it.product == product }

    /** Free QRuns left this month; null = unlimited. */
    val freeQrunsLeft: Int? get() = freeQruns?.let { (it - qrunsHostedFree).coerceAtLeast(0) }

    /** Can I post a QRun right now without paying? */
    val canHostFree get() = freeQrunsLeft != 0 || credits.qrunHosting > 0
}

/** What the razorpay-checkout function made: everything the checkout screen needs. */
@Serializable
data class CheckoutOrder(
    val keyId: String,
    val product: String,
    val amountPaise: Int,
    val currency: String = "INR",
    val name: String = "StepQ",
    val description: String,
    val email: String? = null,
    val orderId: String? = null,
    val subscriptionId: String? = null,
)

/** What Razorpay's checkout hands back after a successful payment. */
data class CheckoutSuccess(
    val paymentId: String,
    val signature: String,
    val orderId: String? = null,
    val subscriptionId: String? = null,
)

/** A payments error whose message can be shown as is. [pending]: Razorpay hasn't confirmed yet. */
class PaymentException(message: String, val pending: Boolean = false) : Exception(message)

/**
 * Paying for StepQ through Razorpay. Prices and grants live on the server: the app asks the
 * razorpay-checkout Edge Function for an order, runs Razorpay's checkout, and sends the signed
 * result back to the same function, which checks it with Razorpay before granting anything.
 * The Razorpay secret key never reaches the app.
 */
class PaymentsRepository(private val client: SupabaseClient?) {
    private val http by lazy { HttpClient { expectSuccess = false } }
    private val json = Json { ignoreUnknownKeys = true }

    /** My wallet, or null when signed out or before the Dec 3 migration is applied. */
    suspend fun wallet(): Wallet? {
        val c = client ?: return null
        if (c.auth.currentUserOrNull() == null) return null
        return runCatching { c.postgrest.rpc("my_wallet").decodeAs<Wallet?>() }
            .onFailure { logWarn("StepqPay", "Couldn't load the wallet", it) }
            .getOrNull()
    }

    /** Creates a Razorpay order (or, for Pro, a subscription) for [product]. */
    suspend fun create(product: String): CheckoutOrder =
        json.decodeFromJsonElement(
            CheckoutOrder.serializer(),
            call(buildJsonObject {
                put("action", "create")
                put("product", product)
            }),
        )

    /**
     * Sends a Google Play purchase to the play-verify function, which checks it with Google and
     * grants it (Pro, or a credit). Throws [PaymentException] with [PaymentException.pending] when
     * Google couldn't be asked yet: keep the purchase and send it again later.
     */
    suspend fun verifyPlay(product: String, purchaseToken: String) {
        call("play-verify", buildJsonObject {
            put("product", product)
            put("purchaseToken", purchaseToken)
        })
    }

    /** Sends checkout's signed result to the server, which checks it with Razorpay and grants it. */
    suspend fun verify(result: CheckoutSuccess) {
        call(buildJsonObject {
            put("action", "verify")
            put("paymentId", result.paymentId)
            put("signature", result.signature)
            result.orderId?.let { put("orderId", it) }
            result.subscriptionId?.let { put("subscriptionId", it) }
        })
    }

    /** Stops Pro renewing: at the end of the paid period, or [now] (before deleting the account). */
    suspend fun cancelRenewal(now: Boolean = false) {
        call(buildJsonObject {
            put("action", "cancel")
            put("now", now)
        })
    }

    /**
     * When Supabase itself answers instead of our function (it isn't deployed, or the log-in
     * token was refused), say which, with the code, so it can be fixed.
     */
    private fun gatewayMessage(status: Int, parsed: JsonObject?): String {
        val detail = (parsed?.get("message") ?: parsed?.get("msg"))?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }
        return when (status) {
            404 -> "Payments aren't switched on yet. Please try again later. (code 404)"
            401, 403 -> "Log out and back in, then try again. (code $status${detail?.let { ": $it" } ?: ""})"
            else -> "Payments aren't working right now. Try again in a minute. (code $status${detail?.let { ": $it" } ?: ""})"
        }
    }

    private suspend fun call(body: JsonObject): JsonObject = call("razorpay-checkout", body)

    private suspend fun call(function: String, body: JsonObject): JsonObject {
        val c = client ?: throw NotConfiguredException()
        val token = c.auth.currentSessionOrNull()?.accessToken ?: throw PaymentException("Log in again first.")
        val response = try {
            http.post("${c.supabaseHttpUrl}/functions/v1/$function") {
                header("Authorization", "Bearer $token")
                header("apikey", c.supabaseKey)
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
        } catch (e: Exception) {
            throw PaymentException("No connection. Check your internet and try again.")
        }
        val text = response.bodyAsText()
        val parsed = runCatching { json.parseToJsonElement(text) as JsonObject }.getOrNull()
        val status = response.status.value
        if (status == 202 || status !in 200..299) {
            val message = parsed?.get("error")?.jsonPrimitive?.content
                ?: gatewayMessage(status, parsed).also { logWarn("StepqPay", "$function answered $status: ${text.take(300)}") }
            throw PaymentException(message, pending = status == 202)
        }
        return parsed ?: throw PaymentException("Payments aren't working right now. Try again in a minute.")
    }
}
