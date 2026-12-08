package com.stepq.app.ui.selfie

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stepq.app.R
import com.stepq.app.ui.components.StreakRunner
import com.stepq.app.ui.onboarding.formatSteps
import com.stepq.app.ui.theme.Fredoka
import com.stepq.app.ui.theme.Nunito
import com.stepq.app.ui.theme.StepqColors
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * Step selfie stickers. Each one sits over a photo nobody has seen yet, so text on the photo
 * carries a soft shadow, and the denser stickers sit on their own card. Theme: "proud, playful
 * stride-stamp" — the numbers are the hero, the brand signs off in a corner.
 */

private val photoShadow = Shadow(Color(0x73000000), Offset(0f, 3f), 12f)
private fun onPhoto(size: Int, weight: Int = 600, family: androidx.compose.ui.text.font.FontFamily = Fredoka, tracking: Float = 0f) =
    TextStyle(
        fontFamily = family,
        fontWeight = FontWeight(weight),
        fontSize = size.sp,
        lineHeight = (size * 1.08f).sp,
        letterSpacing = tracking.sp,
        color = Color.White,
        shadow = photoShadow,
    )

private val dateFormat = DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.ENGLISH)
private val timeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
private val longDate = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH)

/** The sticker for [style], laid over a full-screen photo or the live camera. */
@Composable
fun SelfieStickerLayer(style: SelfieSticker, stats: SelfieStats, modifier: Modifier = Modifier, friend: SelfieFriend? = null) {
    Box(modifier.fillMaxSize()) {
        when (style) {
            SelfieSticker.Classic -> Classic(stats)
            SelfieSticker.Ring -> RingSticker(stats)
            SelfieSticker.Pass -> PassSticker(stats)
            SelfieSticker.Piko -> PikoSticker(stats)
            SelfieSticker.Poster -> PosterSticker(stats)
        }
        if (friend != null) StreakTag(friend, stats, Modifier.align(Alignment.TopCenter).padding(top = 64.dp))
    }
}

/** From a streak chat: our streak, with today's steps, at the top of every sticker. */
@Composable
private fun StreakTag(friend: SelfieFriend, stats: SelfieStats, modifier: Modifier) {
    val day = friend.streak + 1
    Row(
        modifier
            .clip(CircleShape)
            .background(StepqColors.Mango)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(StreakRunner, contentDescription = null, tint = StepqColors.Ink, modifier = Modifier.size(18.dp))
        Text(
            " Day $day with ${friend.name.substringBefore(' ')} · ${formatSteps(stats.steps)} steps",
            style = TextStyle(fontFamily = Nunito, fontWeight = FontWeight(800), fontSize = 14.sp, color = StepqColors.Ink),
        )
    }
}

@Composable
private fun Wordmark(size: Int = 34, color: Color = Color.White, shadow: Boolean = true, modifier: Modifier = Modifier) {
    Text(
        "StepQ",
        style = onPhoto(size).copy(color = color, shadow = if (shadow) photoShadow else null, letterSpacing = (-0.5).sp),
        modifier = modifier,
    )
}

// ---------------------------------------------------------------------------------------
// 1. Classic: wordmark, date and steps top right, the week as a line bottom left.
// ---------------------------------------------------------------------------------------
@Composable
private fun BoxScope.Classic(s: SelfieStats) {
    Column(Modifier.align(Alignment.TopEnd).padding(top = 110.dp, end = 22.dp), horizontalAlignment = Alignment.End) {
        Wordmark()
        Row(verticalAlignment = Alignment.Bottom) {
            Text(s.day.format(dateFormat) + "  ", style = onPhoto(15, 500, Nunito))
            Text(s.time.format(timeFormat), style = onPhoto(15, 800, Nunito))
        }
        Text(formatSteps(s.steps) + " steps", style = onPhoto(17, 800, Nunito))
        if (s.goalReached) Text("Goal reached ✓", style = onPhoto(13, 800, Nunito).copy(color = StepqColors.Mango))
    }
    Column(Modifier.align(Alignment.BottomStart).padding(start = 22.dp, bottom = 210.dp).fillMaxWidth(0.62f)) {
        Text("Steps this week", style = onPhoto(15, 700, Nunito).copy(color = Color.White.copy(alpha = 0.85f)))
        Spacer(Modifier.height(10.dp))
        WeekLine(s, Modifier.fillMaxWidth().height(70.dp))
    }
}

/** The week as a white line with a dot and the number on today, like a fitness tracker. */
@Composable
private fun WeekLine(s: SelfieStats, modifier: Modifier) {
    val known = s.week.mapIndexedNotNull { i, v -> v?.let { i to it } }
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val labelStyle = onPhoto(16, 800, Nunito)
    Canvas(modifier) {
        if (known.isEmpty()) return@Canvas
        val max = maxOf(known.maxOf { it.second }, s.goal, 1).toFloat()
        val chartW = size.width * 0.72f
        val stepX = chartW / 6f
        val y = { v: Int -> size.height - (v / max) * size.height * 0.85f }
        val pts = known.map { (i, v) -> Offset(i * stepX, y(v)) }
        // The goal as a dotted line.
        val gy = y(s.goal)
        var x = 0f
        while (x < chartW) {
            drawLine(Color.White.copy(alpha = 0.45f), Offset(x, gy), Offset(x + 6f, gy), strokeWidth = 3f)
            x += 14f
        }
        val path = Path().apply {
            moveTo(pts.first().x, pts.first().y)
            pts.drop(1).forEach { lineTo(it.x, it.y) }
        }
        drawPath(path, Color(0x40000000), style = Stroke(9f, cap = StrokeCap.Round))
        drawPath(path, Color.White, style = Stroke(5f, cap = StrokeCap.Round))
        val last = pts.last()
        drawCircle(Color.White, 9f, last)
        drawCircle(StepqColors.Leaf, 5f, last)
        val label = measurer.measure(formatSteps(known.last().second), labelStyle)
        drawText(label, topLeft = Offset(last.x + 14f, (last.y - label.size.height / 2f).coerceIn(0f, size.height - label.size.height)))
    }
}

// ---------------------------------------------------------------------------------------
// 2. Goal ring: a frosted card at the bottom with the ring, the number and today's stats.
// ---------------------------------------------------------------------------------------
@Composable
private fun BoxScope.RingSticker(s: SelfieStats) {
    Wordmark(26, modifier = Modifier.align(Alignment.TopStart).padding(top = 110.dp, start = 22.dp))
    Row(
        Modifier
            .align(Alignment.BottomCenter)
            .padding(bottom = 200.dp, start = 22.dp, end = 22.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(Color(0x99000000))
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val w = 12.dp.toPx()
                val arc = Size(size.width - w, size.height - w)
                val tl = Offset(w / 2, w / 2)
                drawArc(Color.White.copy(alpha = 0.2f), 0f, 360f, false, tl, arc, style = Stroke(w))
                drawArc(
                    Brush.sweepGradient(listOf(StepqColors.Leaf, StepqColors.Mango, StepqColors.Leaf)),
                    -90f, 360f * s.progress, false, tl, arc, style = Stroke(w, cap = StrokeCap.Round),
                )
            }
            Text("${(s.progress * 100).toInt()}%", style = onPhoto(22).copy(shadow = null))
        }
        Column(Modifier.padding(start = 16.dp)) {
            Text(formatSteps(s.steps), style = onPhoto(40).copy(shadow = null))
            Text("of ${formatSteps(s.goal)} steps", style = onPhoto(14, 700, Nunito).copy(shadow = null, color = Color.White.copy(alpha = 0.8f)))
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MiniStat("%.1f".format(Locale.ENGLISH, s.km), "km")
                MiniStat(s.kcal.toString(), "kcal")
                MiniStat(s.activeMinutes.toString(), "min")
            }
        }
    }
}

@Composable
private fun MiniStat(value: String, unit: String) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(value, style = onPhoto(16).copy(shadow = null))
        Text(" $unit", style = onPhoto(12, 700, Nunito).copy(shadow = null, color = Color.White.copy(alpha = 0.75f)))
    }
}

// ---------------------------------------------------------------------------------------
// 3. Step pass: a boarding-pass ticket, tilted, with the week as its barcode.
// ---------------------------------------------------------------------------------------
private val TicketShape = GenericShape { size, _ ->
    val r = 14f * (size.width / 300f)
    val notchY = size.height * 0.62f
    moveTo(0f, 0f)
    lineTo(size.width, 0f)
    lineTo(size.width, notchY - r)
    arcTo(androidx.compose.ui.geometry.Rect(size.width - r, notchY - r, size.width + r, notchY + r), 270f, -180f, false)
    lineTo(size.width, size.height)
    lineTo(0f, size.height)
    lineTo(0f, notchY + r)
    arcTo(androidx.compose.ui.geometry.Rect(-r, notchY - r, r, notchY + r), 90f, -180f, false)
    close()
}

@Composable
private fun BoxScope.PassSticker(s: SelfieStats) {
    Column(
        Modifier
            .align(Alignment.BottomCenter)
            .padding(bottom = 190.dp)
            .rotate(-4f)
            .widthIn(max = 320.dp)
            .fillMaxWidth(0.82f)
            .clip(TicketShape)
            .background(Color.White)
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("StepQ", style = TextStyle(fontFamily = Fredoka, fontWeight = FontWeight(600), fontSize = 20.sp, color = StepqColors.Deep))
            Spacer(Modifier.weight(1f))
            Text("STEP PASS", style = TextStyle(fontFamily = Nunito, fontWeight = FontWeight(800), fontSize = 11.sp, letterSpacing = 2.sp, color = StepqColors.Muted))
        }
        Spacer(Modifier.height(6.dp))
        Text(s.name.ifBlank { "Walker" }.uppercase(Locale.ENGLISH), style = TextStyle(fontFamily = Nunito, fontWeight = FontWeight(800), fontSize = 12.sp, letterSpacing = 1.5.sp, color = StepqColors.Ink))
        Text(s.day.format(longDate), style = TextStyle(fontFamily = Nunito, fontSize = 12.sp, color = StepqColors.Muted))
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(formatSteps(s.steps), style = TextStyle(fontFamily = Fredoka, fontWeight = FontWeight(600), fontSize = 46.sp, lineHeight = 48.sp, color = StepqColors.Ink))
            Text("  steps", style = TextStyle(fontFamily = Nunito, fontWeight = FontWeight(700), fontSize = 14.sp, color = StepqColors.Muted), modifier = Modifier.padding(bottom = 8.dp))
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            PassField("DISTANCE", "%.1f km".format(Locale.ENGLISH, s.km))
            PassField("BURNED", "${s.kcal} kcal")
            PassField(if (s.bestStreak > 0) "STREAK" else "GOAL", if (s.bestStreak > 0) "${s.bestStreak} days" else "${(s.progress * 100).toInt()}%")
        }
        Spacer(Modifier.height(12.dp))
        // The week as a barcode: one cluster of bars per day, taller for more steps.
        Canvas(Modifier.fillMaxWidth().height(34.dp)) {
            val days = s.week.map { it ?: 0 }
            val max = maxOf(days.maxOrNull() ?: 0, 1)
            val slot = size.width / 7f
            days.forEachIndexed { d, v ->
                val bars = 3 + (v * 5 / max)
                val gap = slot / (bars * 2f + 1)
                for (b in 0 until bars) {
                    val w = if ((d + b) % 3 == 0) gap * 1.6f else gap * 0.8f
                    val h = size.height * (0.55f + 0.45f * (v.toFloat() / max))
                    drawRect(StepqColors.Ink, Offset(d * slot + gap * (1 + b * 2), size.height - h), Size(w, h))
                }
            }
        }
        Text("M  T  W  T  F  S  S", style = TextStyle(fontFamily = Nunito, fontSize = 10.sp, letterSpacing = 3.sp, color = StepqColors.Muted), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
    }
}

@Composable
private fun PassField(label: String, value: String) {
    Column {
        Text(label, style = TextStyle(fontFamily = Nunito, fontWeight = FontWeight(800), fontSize = 9.sp, letterSpacing = 1.2.sp, color = StepqColors.Muted))
        Text(value, style = TextStyle(fontFamily = Fredoka, fontWeight = FontWeight(600), fontSize = 16.sp, color = StepqColors.Ink))
    }
}

// ---------------------------------------------------------------------------------------
// 4. Piko: the mascot cheering from the corner with a speech bubble.
// ---------------------------------------------------------------------------------------
@Composable
private fun BoxScope.PikoSticker(s: SelfieStats) {
    Wordmark(26, modifier = Modifier.align(Alignment.TopStart).padding(top = 110.dp, start = 22.dp))
    Row(
        Modifier.align(Alignment.BottomEnd).padding(bottom = 180.dp, end = 12.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Column(
            Modifier
                .padding(bottom = 70.dp)
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 22.dp, bottomEnd = 4.dp))
                .background(Color.White)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text(
                if (s.goalReached) "Goal smashed!" else "Look at us go!",
                style = TextStyle(fontFamily = Nunito, fontWeight = FontWeight(800), fontSize = 13.sp, color = StepqColors.Deep),
            )
            Text(formatSteps(s.steps), style = TextStyle(fontFamily = Fredoka, fontWeight = FontWeight(600), fontSize = 34.sp, lineHeight = 36.sp, color = StepqColors.Ink))
            Text("steps today", style = TextStyle(fontFamily = Nunito, fontWeight = FontWeight(700), fontSize = 13.sp, color = StepqColors.Muted))
            if (s.bestStreak > 0) {
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.clip(CircleShape).background(StepqColors.MangoSoft).padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(StreakRunner, contentDescription = null, tint = StepqColors.Ink, modifier = Modifier.size(14.dp))
                    Text(" ${s.bestStreak}-day streak", style = TextStyle(fontFamily = Nunito, fontWeight = FontWeight(800), fontSize = 12.sp, color = StepqColors.Ink))
                }
            }
        }
        Image(
            painterResource(if (s.goalReached) R.drawable.piko_cheer else R.drawable.piko_happy),
            contentDescription = null,
            modifier = Modifier.size(130.dp),
        )
    }
}

// ---------------------------------------------------------------------------------------
// 5. Poster: a green fade at the bottom and the number as big as it goes.
// ---------------------------------------------------------------------------------------
@Composable
private fun BoxScope.PosterSticker(s: SelfieStats) {
    Box(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .fillMaxHeight(0.55f)
            .background(Brush.verticalGradient(listOf(Color.Transparent, StepqColors.Deep.copy(alpha = 0.55f), StepqColors.Ink.copy(alpha = 0.92f)))),
    )
    Column(Modifier.align(Alignment.BottomStart).padding(start = 22.dp, end = 22.dp, bottom = 180.dp)) {
        Text(
            "STEPS TODAY",
            style = TextStyle(fontFamily = Nunito, fontWeight = FontWeight(800), fontSize = 12.sp, letterSpacing = 2.sp, color = StepqColors.Ink),
            modifier = Modifier.clip(CircleShape).background(StepqColors.Mango).padding(horizontal = 12.dp, vertical = 5.dp),
        )
        val big = formatSteps(s.steps)
        Text(
            big,
            style = onPhoto(if (big.length > 6) 92 else 108).copy(letterSpacing = (-3).sp, lineHeight = 110.sp),
            maxLines = 1,
            softWrap = false,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "%.1f km · %d kcal · %s".format(Locale.ENGLISH, s.km, s.kcal, s.day.format(longDate)),
                style = onPhoto(14, 700, Nunito).copy(color = Color.White.copy(alpha = 0.9f)),
                modifier = Modifier.weight(1f),
            )
            Wordmark(24, color = StepqColors.Leaf)
        }
    }
}

/** For screenshots and previews: a believable day. */
internal val SampleStats = SelfieStats(
    name = "Meera Rao", steps = 8432, goal = 10000, km = 6.4, kcal = 312, activeMinutes = 58,
    week = listOf(6210, 9120, 10450, 7340, 11020, 8432, null), bestStreak = 12,
)
