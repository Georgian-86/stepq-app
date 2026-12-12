package com.stepq.app.ui.first10k

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.stepq.app.R
import com.stepq.app.ui.components.AnimatedSteps
import com.stepq.app.ui.components.LottieOnce
import com.stepq.app.ui.components.StepqButton
import com.stepq.app.ui.components.animatedProgress
import com.stepq.app.ui.components.appear
import com.stepq.app.ui.components.bob
import com.stepq.app.ui.components.popIn
import com.stepq.app.ui.home.ConnectCard
import com.stepq.app.ui.home.StatCard
import com.stepq.app.ui.home.distanceLabel
import com.stepq.app.ui.onboarding.formatSteps
import com.stepq.app.ui.theme.StepqColors
import com.stepq.app.ui.theme.StepqDimens
import com.stepq.app.ui.theme.StepqType

/** What A11a shows: the account's steps so far, with distance, calories and active minutes. */
data class First10kUiState(
    val total: Int,
    val km: Double = 0.0,
    val kcal: Int = 0,
    val activeMinutes: Int = 0,
    val healthConnected: Boolean = true,
    val error: String? = null,
    /** Set for a moment when a milestone dot was just passed: Piko cheers and confetti falls. */
    val cheerFor: Int? = null,
)

/**
 * A11a First 10K. No tab bar: until 10,000 steps this is the whole app. The ring, the dots
 * and Piko's card all count toward the same 10,000.
 */
@Composable
fun First10kScreen(state: First10kUiState, onConnectSteps: () -> Unit, onCheerShown: () -> Unit = {}) {
    val total = state.total.coerceAtLeast(0)
    val next = First10k.nextMilestone(total)
    Box(Modifier.fillMaxSize().background(StepqColors.White)) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(12.dp))
            Text("YOUR FIRST 10K", style = StepqType.Label, color = StepqColors.Deep, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text("Walk your first 10,000 steps", style = StepqType.Heading, color = StepqColors.Ink, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(
                "Everything else in StepQ opens when you get there. Piko will walk with you.",
                style = StepqType.Body, color = StepqColors.Muted, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            BigRing(total, cheering = state.cheerFor != null)
            Spacer(Modifier.height(12.dp))
            ToGoChip(First10k.toGo(total))
            if (!state.healthConnected) {
                Spacer(Modifier.height(16.dp))
                ConnectCard(onConnectSteps)
            }
            state.error?.let {
                Text(it, style = StepqType.Small, color = StepqColors.TomatoText, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.appear(1), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val (distance, unit) = distanceLabel(state.km)
                StatCard(Icons.Outlined.Route, distance, unit, Modifier.weight(1f))
                StatCard(Icons.Outlined.LocalFireDepartment, state.kcal.toString(), "kcal", Modifier.weight(1f))
                StatCard(Icons.Outlined.Schedule, state.activeMinutes.toString(), "active min", Modifier.weight(1f))
            }
            Spacer(Modifier.height(20.dp))
            Milestones(total, Modifier.appear(2))
            Spacer(Modifier.height(16.dp))
            PikoCard(total, next, state.cheerFor, Modifier.appear(3))
            Spacer(Modifier.height(24.dp))
            Row(
                Modifier.navigationBarsPadding().padding(bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = StepqColors.Muted, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text("Home, friends and challenges open at 10,000 steps", style = StepqType.Small, color = StepqColors.Muted)
            }
        }
        if (state.cheerFor != null) {
            androidx.compose.runtime.key(state.cheerFor) {
                LottieOnce(R.raw.lottie_confetti, Modifier.fillMaxWidth().height(420.dp).align(Alignment.TopCenter), onDone = onCheerShown)
            }
        }
    }
}

@Composable
private fun BigRing(total: Int, cheering: Boolean) {
    val progress = animatedProgress((total.toFloat() / First10k.TARGET).coerceIn(0f, 1f), durationMs = 1200)
    Box(
        Modifier.size(236.dp).semantics { contentDescription = "${formatSteps(total)} of 10,000 steps" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 24.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(StepqColors.Mint, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            drawArc(StepqColors.Leaf, -90f, 360f * progress, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            AnimatedSteps(total, StepqType.NumberXL, StepqColors.Ink)
            Text("of 10,000 steps", style = StepqType.Small, color = StepqColors.Muted)
        }
        Image(
            painterResource(if (cheering) R.drawable.piko_cheer else R.drawable.piko_nudge),
            contentDescription = "Piko",
            modifier = Modifier.size(80.dp).align(Alignment.BottomEnd).offset(x = 12.dp, y = 4.dp).bob(),
        )
    }
}

@Composable
private fun ToGoChip(toGo: Int) {
    Row(
        Modifier.clip(CircleShape).background(StepqColors.MangoSoft).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Flag, contentDescription = null, tint = StepqColors.Ink, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text("${formatSteps(toGo)} steps to go", style = StepqType.SmallStrong, color = StepqColors.Ink)
    }
}

/** 2,500 · 5,000 · 7,500 · 10K: ticked when passed, ringed for the next one, a lock on 10K. */
@Composable
private fun Milestones(total: Int, modifier: Modifier = Modifier) {
    val next = First10k.nextMilestone(total)
    Box(modifier.fillMaxWidth()) {
        // The track between the dots, filled up to the last one passed.
        Canvas(Modifier.fillMaxWidth().height(32.dp).padding(horizontal = 16.dp)) {
            val y = size.height / 2
            val stroke = 4.dp.toPx()
            drawLine(StepqColors.Line, Offset(0f, y), Offset(size.width, y), stroke)
            val passed = First10k.MILESTONES.indexOfLast { it <= total }
            if (passed > 0) {
                val x = size.width * passed / (First10k.MILESTONES.size - 1)
                drawLine(StepqColors.Leaf, Offset(0f, y), Offset(x, y), stroke)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            First10k.MILESTONES.forEach { m ->
                val done = total >= m
                val last = m == First10k.TARGET
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(48.dp)) {
                    val dot = Modifier.size(32.dp).clip(CircleShape)
                    when {
                        done -> Box(dot.background(StepqColors.Leaf), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Check, contentDescription = null, tint = StepqColors.Ink, modifier = Modifier.size(16.dp))
                        }
                        last -> Box(dot.background(StepqColors.MangoSoft).border(2.dp, StepqColors.Mango, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Lock, contentDescription = null, tint = StepqColors.Ink, modifier = Modifier.size(15.dp))
                        }
                        m == next -> Box(dot.background(StepqColors.White).border(3.dp, StepqColors.Leaf, CircleShape))
                        else -> Box(dot.background(StepqColors.White).border(2.dp, StepqColors.Line, CircleShape))
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        First10k.milestoneLabel(m),
                        style = if (last) StepqType.SmallStrong else StepqType.Small,
                        color = if (last) StepqColors.Ink else StepqColors.Muted,
                    )
                }
            }
        }
    }
}

@Composable
private fun PikoCard(total: Int, next: Int?, cheerFor: Int?, modifier: Modifier = Modifier) {
    val text = when {
        cheerFor != null && next != null ->
            "${formatSteps(cheerFor)} steps done! Piko is so proud. Next stop ${formatSteps(next)}, just ${formatSteps(next - total)} steps away."
        next == null -> "10,000 steps! Everything in StepQ is opening up."
        next == First10k.TARGET && total >= 7_500 -> "The last stretch! Just ${formatSteps(next - total)} steps to your first 10K."
        else -> "Piko cheers at every milestone. Next one at ${formatSteps(next)}, just ${formatSteps(next - total)} steps away."
    }
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(StepqDimens.RadiusM)).background(StepqColors.Mint).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painterResource(if (cheerFor != null) R.drawable.piko_cheer else R.drawable.piko_happy),
            contentDescription = null,
            modifier = Modifier.size(48.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(text, style = StepqType.Body, color = StepqColors.Ink)
    }
}

/** A11b 10K unlocked: Piko cheers, the four places that just opened, and on into the app. */
@Composable
fun TenKUnlockedScreen(firstName: String, onOpen: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(StepqColors.LeafSoft).safeDrawingPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(0.8f))
        Box(contentAlignment = Alignment.Center) {
            Image(painterResource(R.drawable.piko_cheer), contentDescription = "Piko cheering", Modifier.size(180.dp).popIn().bob(8.dp, 1100))
            LottieOnce(R.raw.lottie_confetti, Modifier.size(380.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text("10,000", style = StepqType.NumberXL, color = StepqColors.Deep, modifier = Modifier.appear(1))
        Spacer(Modifier.height(8.dp))
        Text(
            if (firstName.isBlank()) "You did it!" else "You did it, $firstName!",
            style = StepqType.Title, color = StepqColors.Ink, textAlign = TextAlign.Center, modifier = Modifier.appear(2),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Your first 10,000 steps are done. Everything in StepQ is open now.",
            style = StepqType.Body, color = StepqColors.Muted, textAlign = TextAlign.Center, modifier = Modifier.appear(3),
        )
        Spacer(Modifier.height(20.dp))
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        FlowRow(
            Modifier.appear(4),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("Home", "Friends", "Challenges", "QRun").forEach {
                Text(
                    it,
                    style = StepqType.SmallStrong,
                    color = StepqColors.White,
                    modifier = Modifier.clip(CircleShape).background(StepqColors.Ink).padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }
        Spacer(Modifier.weight(1.4f))
        StepqButton("Open StepQ", onOpen, Modifier.appear(5))
    }
}
