package com.stepq.app.ui.pro

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoGraph
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.DirectionsRun
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.stepq.app.data.Analytics
import com.stepq.app.data.MyPlan
import com.stepq.app.data.Payments
import com.stepq.app.data.Price
import com.stepq.app.data.Products
import com.stepq.app.ui.components.findActivity
import com.stepq.app.ui.components.paymentErrorText
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import com.stepq.app.data.PlanFeature
import com.stepq.app.ui.components.Crown
import com.stepq.app.ui.components.GoldButton
import com.stepq.app.ui.theme.ProColors
import com.stepq.app.ui.theme.StepqColors
import com.stepq.app.ui.theme.StepqType

/** One reason to go Pro, built from the admin's Free and Pro values. */
data class Perk(val icon: ImageVector, val title: String, val free: String, val pro: String)

/**
 * The perks to show, only where Pro really differs from Free right now (the admin can change any
 * value, so nothing here is hard-coded beyond the wording).
 */
fun upgradePerks(plan: MyPlan): List<Perk> {
    fun f(key: String): PlanFeature? = plan.feature(key)
    fun differs(key: String) = f(key)?.let { it.free != it.pro } == true
    fun on(key: String) = f(key)?.pro?.let { it > 0 } ?: (f(key) != null)
    fun count(key: String, unit: String): String = when (val v = f(key)?.pro) {
        null -> "Unlimited"
        else -> "$v $unit"
    }
    fun freeCount(key: String, unit: String): String = when (val v = f(key)?.free) {
        null -> "Unlimited"
        0 -> "None"
        else -> "$v $unit"
    }
    val out = mutableListOf<Perk>()
    if (differs(MyPlan.F.STREAK_RESTORES)) {
        out += Perk(com.stepq.app.ui.components.StreakRunner, "Streak saves", freeCount(MyPlan.F.STREAK_RESTORES, "a month"), count(MyPlan.F.STREAK_RESTORES, "a month"))
    }
    if (differs(MyPlan.F.COMMUNITY_POSTS)) {
        out += Perk(Icons.Outlined.Forum, "Start posts", if (f(MyPlan.F.COMMUNITY_POSTS)?.free == 0) "Like and reply" else freeCount(MyPlan.F.COMMUNITY_POSTS, "a month"), count(MyPlan.F.COMMUNITY_POSTS, "a month"))
    }
    if ((differs(MyPlan.F.UPLOAD_PHOTO) && on(MyPlan.F.UPLOAD_PHOTO)) || (differs(MyPlan.F.CHANGE_THEME) && on(MyPlan.F.CHANGE_THEME))) {
        out += Perk(Icons.Outlined.Palette, "Photo and themes", "Avatar only", "Yours to pick")
    }
    if (differs(MyPlan.F.ALL_CHALLENGES) || differs(MyPlan.F.REWARD_MONTHLY)) {
        out += Perk(Icons.Outlined.EmojiEvents, "Every challenge", "Weekly only", "All + monthly")
    }
    if (differs(MyPlan.F.PIN_BFF) && on(MyPlan.F.PIN_BFF)) {
        out += Perk(Icons.Outlined.Favorite, "Pin a BFF", "Top streak", "Your pick")
    }
    // Insights shows a year at most, so history only counts as a perk when Free gets less.
    if (differs(MyPlan.F.ANALYSIS_DAYS) && (f(MyPlan.F.ANALYSIS_DAYS)?.free ?: 365) < 365) {
        out += Perk(Icons.Outlined.AutoGraph, "Step history", historyLabel(f(MyPlan.F.ANALYSIS_DAYS)?.free), historyLabel(f(MyPlan.F.ANALYSIS_DAYS)?.pro))
    }
    if (differs(MyPlan.F.WATER_REMINDERS)) {
        out += Perk(Icons.Outlined.WaterDrop, "Water reminders", freeCount(MyPlan.F.WATER_REMINDERS, "a day"), count(MyPlan.F.WATER_REMINDERS, "a day"))
    }
    if (differs(MyPlan.F.PLAN_QRUN) && on(MyPlan.F.PLAN_QRUN)) {
        out += Perk(Icons.Outlined.DirectionsRun, "Host QRuns", "Join only", "Yes")
    }
    return out
}

/**
 * The full-screen "Upgrade to StepQ Pro" page: a crown, one line, the monthly and yearly prices
 * and the button. The perks live on [ProBenefitsScreen] ("Explore Pro benefits"). It pops up for
 * Free members (see [UpgradeHost]) and opens from every limit sheet. With [checkout] the button
 * opens Razorpay's checkout; without it (payments not set up yet) it asks StepQ for Pro.
 */
@Composable
fun UpgradeScreen(
    plan: MyPlan,
    asked: Boolean,
    onAsk: () -> Unit,
    onExplore: () -> Unit,
    onClose: () -> Unit,
    checkout: ProCheckout? = null,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(ProColors.night),
    ) {
        Glow(Modifier.fillMaxSize())
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(40.dp).clip(CircleShape).background(StepqColors.White.copy(alpha = 0.12f)),
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = "Close", tint = StepqColors.White)
                }
            }
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .size(104.dp)
                    .clip(CircleShape)
                    .background(ProColors.gold)
                    .border(3.dp, ProColors.Gold1.copy(alpha = 0.6f), CircleShape),
                contentAlignment = Alignment.Center,
            ) { Crown(52.dp, StepqColors.Ink) }
            Spacer(Modifier.height(28.dp))
            Text(
                "STEPQ PRO",
                style = StepqType.Label,
                color = ProColors.GoldOnNight,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "Walk further,\nevery day",
                style = StepqType.Display,
                color = StepqColors.White,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(14.dp))
            Text(
                "More streak saves, your own posts and a crown by your name.",
                style = StepqType.Body,
                color = ProColors.OnNightMuted,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.weight(if (checkout != null) 0.6f else 1.2f))
            if (checkout != null) ProPlanPicker(checkout, onNight = true) else AskBlock(asked, onAsk)
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = onExplore) {
                Text("See everything in Pro", style = StepqType.BodyStrong, color = ProColors.GoldOnNight)
            }
            TextButton(onClick = onClose) {
                Text("Maybe later", style = StepqType.SmallStrong, color = ProColors.OnNightMuted)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** "Explore Pro benefits": every perk where Pro differs from Free, Free next to Pro. */
@Composable
fun ProBenefitsScreen(
    plan: MyPlan,
    asked: Boolean,
    onAsk: () -> Unit,
    onCompare: () -> Unit,
    onBack: () -> Unit,
    checkout: ProCheckout? = null,
) {
    androidx.activity.compose.BackHandler(onBack = onBack)
    Column(
        Modifier
            .fillMaxSize()
            .background(ProColors.night)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = StepqColors.White)
            }
            Text("Pro benefits", style = StepqType.Heading, color = StepqColors.White, modifier = Modifier.semantics { heading() })
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                Spacer(Modifier.weight(1f))
                Text("FREE", style = StepqType.Label, color = ProColors.OnNightMuted, textAlign = TextAlign.Center, modifier = Modifier.width(72.dp))
                Row(Modifier.width(92.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Crown(14.dp, ProColors.GoldOnNight)
                    Spacer(Modifier.width(4.dp))
                    Text("PRO", style = StepqType.Label, color = ProColors.GoldOnNight)
                }
            }
            upgradePerks(plan).forEach { PerkRow(it) }
            TextButton(onClick = onCompare, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text("See the full Free vs Pro table", style = StepqType.SmallStrong, color = ProColors.GoldOnNight)
            }
            Spacer(Modifier.height(8.dp))
        }
        // Below the list, not over it.
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 12.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { if (checkout != null) ProPlanPicker(checkout, onNight = true) else AskBlock(asked, onAsk) }
    }
}

/** The two Pro prices and what tapping buy does. */
data class ProCheckout(
    val monthly: Price,
    val yearly: Price,
    val busy: Boolean = false,
    val error: String? = null,
    val onBuy: (product: String) -> Unit = {},
)

/**
 * Pro checkout for the screens: the prices from the server and Razorpay's checkout on tap. Null
 * until the price list has loaded (or before payments are set up), so screens fall back to
 * "ask for Pro".
 */
@Composable
fun rememberProCheckout(onBought: () -> Unit): ProCheckout? {
    val wallet by Payments.wallet.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var busy by androidx.compose.runtime.remember { mutableStateOf(false) }
    var error by androidx.compose.runtime.remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(Unit) { if (Payments.wallet.value == null) Payments.refresh() }
    if (!com.stepq.app.ui.components.paymentsOpen) return null
    val w = wallet ?: return null
    return ProCheckout(w.price(Products.PRO_MONTHLY), w.price(Products.PRO_YEARLY), busy, error) { product ->
        val activity = context.findActivity() ?: return@ProCheckout
        if (busy) return@ProCheckout
        busy = true
        error = null
        Analytics.upgradeCheckoutStarted(product)
        scope.launch {
            Payments.buy(activity, product)
                .onSuccess {
                    busy = false
                    Analytics.upgradeCompleted(product)
                    onBought()
                }
                .onFailure { e ->
                    busy = false
                    error = paymentErrorText(e)
                    Analytics.checkoutFailed(product, e.message ?: "unknown")
                }
        }
    }
}

/**
 * Monthly or yearly, then "Get StepQ Pro". Yearly is picked first: ₹899 against ₹1,188, 24% off.
 * [onNight] for the dark gold pages, otherwise for a white page.
 */
@Composable
fun ProPlanPicker(checkout: ProCheckout, onNight: Boolean) {
    var picked by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Products.PRO_YEARLY) }
    androidx.compose.runtime.LaunchedEffect(picked) { Analytics.upgradePlanSelected(picked) }
    val chosen = if (picked == Products.PRO_MONTHLY) checkout.monthly else checkout.yearly
    val muted = if (onNight) ProColors.OnNightMuted else StepqColors.Muted
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PlanOption(
            title = "Yearly",
            price = "${checkout.yearly.text}/year",
            was = checkout.yearly.compareText,
            note = checkout.yearly.perMonthText?.let { "About $it a month" },
            badge = checkout.yearly.percentOff?.let { "SAVE $it%" },
            selected = picked == Products.PRO_YEARLY,
            onNight = onNight,
            onClick = { picked = Products.PRO_YEARLY },
        )
        PlanOption(
            title = "Monthly",
            price = "${checkout.monthly.text}/month",
            was = null,
            note = "Cancel any time",
            badge = null,
            selected = picked == Products.PRO_MONTHLY,
            onNight = onNight,
            onClick = { picked = Products.PRO_MONTHLY },
        )
        Spacer(Modifier.height(2.dp))
        GoldButton(
            if (checkout.busy) "Confirming…" else "Get StepQ Pro for ${chosen.text}/${if (chosen.periodMonths == 12) "year" else "month"}",
            { checkout.onBuy(chosen.product) },
            enabled = !checkout.busy,
        )
        checkout.error?.let {
            Text(it, style = StepqType.Small, color = if (onNight) ProColors.Gold1 else StepqColors.TomatoText, textAlign = TextAlign.Center)
        }
        Text(
            "Renews automatically. Stop it any time in Profile › StepQ Pro. Paid securely with Razorpay.",
            style = StepqType.Small,
            color = muted,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun PlanOption(
    title: String,
    price: String,
    was: String?,
    note: String?,
    badge: String?,
    selected: Boolean,
    onNight: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    val ink = if (onNight) StepqColors.White else StepqColors.Ink
    val muted = if (onNight) ProColors.OnNightMuted else StepqColors.Muted
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (onNight) Color.White.copy(alpha = if (selected) 0.12f else 0.05f) else if (selected) ProColors.Champagne else StepqColors.White)
            .border(if (selected) 2.dp else 1.dp, if (selected) ProColors.Gold2 else ProColors.Gold2.copy(alpha = 0.3f), shape)
            .clickable(role = androidx.compose.ui.semantics.Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) { this.selected = selected }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(20.dp).clip(CircleShape).border(2.dp, if (selected) ProColors.Gold2 else muted, CircleShape),
            contentAlignment = Alignment.Center,
        ) { if (selected) Box(Modifier.size(10.dp).clip(CircleShape).background(ProColors.Gold2)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = StepqType.BodyStrong, color = ink)
                badge?.let {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        it,
                        style = StepqType.Label,
                        color = StepqColors.Ink,
                        modifier = Modifier.clip(CircleShape).background(ProColors.gold).padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            note?.let { Text(it, style = StepqType.Small, color = muted) }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(price, style = StepqType.BodyStrong, color = if (onNight) ProColors.GoldOnNight else ProColors.GoldText)
            was?.let {
                Text(
                    it,
                    style = StepqType.Small.copy(textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough),
                    color = muted,
                    modifier = Modifier.semantics { contentDescription = "was $it" },
                )
            }
        }
    }
}

@Composable
private fun AskBlock(asked: Boolean, onAsk: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (asked) {
            Box(
                Modifier.fillMaxWidth().clip(CircleShape).border(1.dp, ProColors.Gold2, CircleShape).padding(vertical = 15.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("You're on the list for Pro", style = StepqType.Button, color = ProColors.GoldOnNight)
            }
            Spacer(Modifier.height(8.dp))
            Text("We'll let you know as soon as Pro is yours.", style = StepqType.Small, color = ProColors.OnNightMuted, textAlign = TextAlign.Center)
        } else {
            GoldButton("Get StepQ Pro", onAsk)
            Spacer(Modifier.height(8.dp))
            Text("Payments open soon. Tap to ask and we'll turn Pro on for you.", style = StepqType.Small, color = ProColors.OnNightMuted, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun PerkRow(p: Perk) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, ProColors.Gold2.copy(alpha = 0.25f), RoundedCornerShape(18.dp))
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(34.dp).clip(CircleShape).background(ProColors.Gold2.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) { Icon(p.icon, contentDescription = null, tint = ProColors.GoldOnNight, modifier = Modifier.size(20.dp)) }
        Spacer(Modifier.width(10.dp))
        Text(p.title, style = StepqType.BodyStrong, color = StepqColors.White, modifier = Modifier.weight(1f))
        Text(p.free, style = StepqType.Small, color = ProColors.OnNightMuted, textAlign = TextAlign.Center, modifier = Modifier.width(72.dp))
        Box(
            Modifier.width(92.dp).clip(CircleShape).background(ProColors.Gold2.copy(alpha = 0.18f)).padding(vertical = 6.dp, horizontal = 4.dp),
            contentAlignment = Alignment.Center,
        ) { Text(p.pro, style = StepqType.SmallStrong, color = ProColors.GoldOnNight, textAlign = TextAlign.Center) }
    }
}

@Composable
private fun Glow(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val c = Offset(size.width / 2f, size.height * 0.36f)
        drawCircle(
            Brush.radialGradient(listOf(ProColors.Gold2.copy(alpha = 0.28f), Color.Transparent), center = c, radius = size.width * 0.6f),
            radius = size.width * 0.6f,
            center = c,
        )
    }
}

/**
 * When the upgrade page shows. [show] opens it from anywhere (limit sheets, Streaks). MainShell
 * also opens it by itself for Free members, at most once every `upgrade_popup_days` days (an
 * admin setting; 0 or blank turns it off), never on the first day, and not once they've asked.
 */
object UpgradePrompt {
    var showing by mutableStateOf(false)
    fun show() { showing = true }

    /** Away from the app at least this long counts as opening it again. */
    const val REOPEN_AFTER_MS = 30L * 60 * 1000

    /**
     * Whether to pop it up as the app opens: every time, for everyone not on Pro. An admin can
     * still switch it off by setting the plan's pop-up value to 0.
     */
    fun dueOnOpen(plan: MyPlan): Boolean {
        if (plan.isPro) return false
        val days = plan.feature(MyPlan.F.UPGRADE_POPUP_DAYS)?.mine
        return days == null || days > 0
    }
}

/** Shows the upgrade page over everything, and pops it up on its own when [UpgradePrompt] says so. */
@Composable
fun UpgradeHost(profiles: com.stepq.app.data.ProfileRepository?) {
    val plan by com.stepq.app.data.Pro.plan.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var asked by androidx.compose.runtime.remember { mutableStateOf(false) }
    // Each time the app opens (a fresh start, or back after a while away), on whatever page.
    var opens by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(1) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        var leftAt = 0L
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> leftAt = System.currentTimeMillis()
                androidx.lifecycle.Lifecycle.Event.ON_START ->
                    if (leftAt > 0 && System.currentTimeMillis() - leftAt >= UpgradePrompt.REOPEN_AFTER_MS) opens++
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    androidx.compose.runtime.LaunchedEffect(plan != null, plan?.isPro, opens) {
        val p = plan ?: return@LaunchedEffect
        if (p.isPro) return@LaunchedEffect
        asked = profiles?.onProWaitlist()?.getOrNull() ?: false
        if (UpgradePrompt.dueOnOpen(p)) UpgradePrompt.show()
    }
    if (!UpgradePrompt.showing) return
    androidx.compose.runtime.LaunchedEffect(Unit) { Analytics.upgradeShown("auto") }
    var benefits by androidx.compose.runtime.remember { mutableStateOf(false) }
    val close = {
        Analytics.upgradeDismissed()
        UpgradePrompt.showing = false
        benefits = false
    }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = close,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val p = plan ?: MyPlan.FREE_DEFAULTS
        val checkout = rememberProCheckout(onBought = close)
        val ask: () -> Unit = {
            scope.launch { profiles?.joinProWaitlist()?.onSuccess { asked = true } }
        }
        if (benefits) {
            ProBenefitsScreen(
                plan = p,
                asked = asked,
                onAsk = ask,
                onCompare = {
                    close()
                    com.stepq.app.ui.components.ProSheets.openHub = true
                },
                onBack = { benefits = false },
                checkout = checkout,
            )
        } else {
            UpgradeScreen(p, asked, onAsk = ask, onExplore = { benefits = true }, onClose = close, checkout = checkout)
        }
    }
}
