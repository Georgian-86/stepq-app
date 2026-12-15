package com.stepq.app.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.stepq.app.data.Analytics
import com.stepq.app.data.CheckoutCancelled
import com.stepq.app.data.Payments
import com.stepq.app.data.PaymentException
import com.stepq.app.data.Products
import com.stepq.app.data.Wallet
import com.stepq.app.ui.theme.StepqColors
import com.stepq.app.ui.theme.StepqType
import kotlinx.coroutines.launch

/** A one-time purchase to offer: what it's for, and what to do once it's paid for. */
data class PayRequest(
    /** [Products.QRUN_HOSTING] or [Products.STREAK_RESTORE]. */
    val product: String,
    val title: String,
    val body: String,
    val onPaid: () -> Unit,
)

/**
 * Whether this build may take payment inside the app. Off in Play builds until Google Play
 * Billing is in: then Pro checkout falls back to "ask for Pro" and the one-time sheets say
 * payments open soon instead of offering a Pay button.
 */
val paymentsOpen: Boolean get() = com.stepq.app.BuildConfig.IN_APP_PAYMENTS

/** One place any screen can offer a one-time purchase. MainShell shows the sheet. */
object PaySheets {
    var showing by mutableStateOf<PayRequest?>(null)

    fun show(request: PayRequest) {
        showing = request
        Payments.refreshAsync()
    }
}

/** The activity behind a Compose context: Razorpay's checkout opens over it. */
fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** The message to show for a failed purchase, or null when the member just closed checkout. */
fun paymentErrorText(e: Throwable): String? = when (e) {
    is CheckoutCancelled -> null
    is PaymentException -> e.message
    else -> "The payment didn't go through. You haven't been charged."
}

/**
 * The "pay ₹10 / ₹99" sheet. Opens Razorpay's checkout inside the app; once the server has
 * confirmed the payment, closes and runs the request's [PayRequest.onPaid].
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun PaySheetHost() {
    val request = PaySheets.showing ?: return
    val wallet by Payments.wallet.collectAsState()
    val w = wallet ?: Wallet()
    val price = w.price(request.product)
    androidx.compose.runtime.LaunchedEffect(request) { Analytics.checkoutShown(request.product, price.text) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember(request) { mutableStateOf(false) }
    var error by remember(request) { mutableStateOf<String?>(null) }
    val close: () -> Unit = { if (!busy) PaySheets.showing = null }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = close, containerColor = StepqColors.White) {
        PaySheet(
            request = request,
            wallet = w,
            busy = busy,
            error = error,
            onPay = {
                val activity = context.findActivity() ?: return@PaySheet
                busy = true
                error = null
                Analytics.checkoutStarted(request.product)
                scope.launch {
                    Payments.buy(activity, request.product)
                        .onSuccess {
                            busy = false
                            Analytics.checkoutCompleted(request.product)
                            PaySheets.showing = null
                            request.onPaid()
                        }
                        .onFailure { e ->
                            busy = false
                            error = paymentErrorText(e)
                            Analytics.checkoutFailed(request.product, e.message ?: "unknown")
                        }
                }
            },
            onDismiss = close,
        )
    }
}

@Composable
fun PaySheet(
    request: PayRequest,
    wallet: Wallet,
    busy: Boolean,
    error: String?,
    onPay: () -> Unit,
    onDismiss: () -> Unit,
    open: Boolean = paymentsOpen,
) {
    if (!open) {
        ClosedPaySheet(request, onDismiss)
        return
    }
    val price = wallet.price(request.product)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(StepqColors.Mint), contentAlignment = Alignment.Center) {
            Text(price.text, style = StepqType.NumberM, color = StepqColors.Deep)
        }
        Spacer(Modifier.height(14.dp))
        Text(request.title, style = StepqType.Heading, color = StepqColors.Ink, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(request.body, style = StepqType.Body, color = StepqColors.Muted, textAlign = TextAlign.Center)
        Spacer(Modifier.height(18.dp))
        StepqButton(if (busy) "Confirming…" else "Pay ${price.text}", onPay, loading = busy)
        error?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, style = StepqType.Small, color = StepqColors.TomatoText, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Paid securely with Razorpay: UPI, cards, net banking or wallets.",
            style = StepqType.Small,
            color = StepqColors.Muted,
            textAlign = TextAlign.Center,
        )
        TextButton(onClick = onDismiss, enabled = !busy) { Text("Not now", style = StepqType.SmallStrong, color = StepqColors.Deep) }
    }
}

/** This build doesn't take payment: say so plainly, with no price and no Pay button. */
@Composable
private fun ClosedPaySheet(request: PayRequest, onDismiss: () -> Unit) {
    val what = if (request.product == Products.QRUN_HOSTING) "Another QRun this month" else "Another restore this month"
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(what, style = StepqType.Heading, color = StepqColors.Ink, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            if (request.product == Products.QRUN_HOSTING) {
                "You've used this month's free QRun. Buying more in the app opens soon; your next free one comes with the new month."
            } else {
                "You've used this month's free restores. Buying more in the app opens soon; new free restores come with the new month."
            },
            style = StepqType.Body,
            color = StepqColors.Muted,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))
        StepqButton("OK", onDismiss)
    }
}
