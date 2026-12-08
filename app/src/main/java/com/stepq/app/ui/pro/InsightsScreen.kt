package com.stepq.app.ui.pro

import com.stepq.app.ui.components.BackArrow
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.stepq.app.data.HistoryDay
import com.stepq.app.data.MyPlan
import com.stepq.app.data.Pro
import com.stepq.app.ui.components.NightCard
import com.stepq.app.ui.components.ProTag
import com.stepq.app.ui.onboarding.formatSteps
import com.stepq.app.ui.theme.ProColors
import com.stepq.app.ui.theme.StepqColors
import com.stepq.app.ui.theme.StepqType
import java.time.LocalDate

/** Summary numbers for a stretch of days. */
data class InsightStats(val average: Int, val goalDays: Int, val days: Int, val best: Int, val km: Int, val bestWeekday: String?)

fun insightStats(history: List<HistoryDay>, fallbackGoal: Int, span: Int): InsightStats {
    val avg = if (span > 0) history.sumOf { it.steps } / span else 0
    val best = history.maxByOrNull { it.steps }
    val weekday = history.filter { it.steps > 0 }
        .groupBy { runCatching { LocalDate.parse(it.day).dayOfWeek }.getOrNull() }
        .filterKeys { it != null }
        .maxByOrNull { (_, v) -> v.sumOf { it.steps } / v.size }?.key
    return InsightStats(
        average = avg,
        goalDays = history.count { it.steps >= (it.goal ?: fallbackGoal) },
        days = span,
        best = best?.steps ?: 0,
        km = history.sumOf { it.distanceM } / 1000,
        bestWeekday = weekday?.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault()),
    )
}

/**
 * Insights: my steps over 7, 30, 90 days or a year. How far back I can go is my plan's
 * analysis_days (the server caps it too); longer ranges show a Pro tag.
 */
@Composable
fun InsightsScreen(
    plan: MyPlan?,
    goal: Int,
    onBack: () -> Unit,
    onLocked: () -> Unit,
    load: suspend (Int) -> List<HistoryDay> = { Pro.history(it).getOrDefault(emptyList()) },
) {
    BackHandler(onBack = onBack)
    val allowed = plan?.limit(MyPlan.F.ANALYSIS_DAYS).let { if (plan?.feature(MyPlan.F.ANALYSIS_DAYS) == null) 7 else it }
    val ranges = listOf(7 to "7D", 30 to "30D", 90 to "90D", 365 to "1Y")
    var span by rememberSaveable { mutableStateOf(if ((allowed ?: 365) >= 30) 30 else 7) }
    var history by remember { mutableStateOf<List<HistoryDay>?>(null) }
    var reloads by remember { mutableStateOf(0) }
    var reloading by remember { mutableStateOf(false) }
    LaunchedEffect(span) {
        history = null
        // Twice the range, for "vs last week/month" (the server caps it at the plan's history).
        history = load(span * 2)
    }
    LaunchedEffect(reloads) {
        if (reloads == 0) return@LaunchedEffect
        reloading = true
        history = load(span * 2)
        reloading = false
    }
    com.stepq.app.ui.components.StepqRefreshBox(onRefresh = { reloads++ }, busy = reloading, modifier = Modifier.fillMaxSize().background(StepqColors.White)) {
    Column(
        Modifier.fillMaxSize().background(StepqColors.White).verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackArrow(onBack)
            Text("Insights", style = StepqType.Title, color = StepqColors.Ink)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ranges.forEach { (days, label) ->
                val locked = allowed != null && days > allowed
                val on = span == days
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(if (on) ProColors.goldFlat else Brush.horizontalGradient(listOf(StepqColors.Mint, StepqColors.Mint)))
                        .clickable(role = Role.RadioButton) { if (locked) onLocked() else span = days }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, style = StepqType.SmallStrong, color = StepqColors.Ink)
                    if (locked) {
                        Spacer(Modifier.width(6.dp))
                        ProTag()
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        val h = history.orEmpty()
        val today = LocalDate.now()
        val i = remember(h, span, goal) { insights(h, goal, span, today) }
        NightCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("DAILY AVERAGE · ${if (span == 365) "1 YEAR" else "$span DAYS"}", style = StepqType.Label, color = ProColors.GoldOnNight)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (history == null) "…" else "${formatSteps(i.average)} steps", style = StepqType.NumberL, color = StepqColors.White, modifier = Modifier.weight(1f))
                    i.trendPct?.let { TrendChip(it, i.span) }
                }
                Bars(h, span, goal)
                Text("Gold bars: goal reached · line: your goal", style = StepqType.Small, color = ProColors.OnNightMuted)
            }
        }
        if (history == null) {
            Spacer(Modifier.height(16.dp))
            com.stepq.app.ui.components.SkeletonList(rows = 4)
            Spacer(Modifier.height(24.dp))
            return@Column
        }
        Spacer(Modifier.height(12.dp))
        CoachCard(coachLine(i, goal))
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile("${i.goalStreak}", "goal streak", Modifier.weight(1f), sub = "best ${i.longestGoalStreak}")
            Tile("${i.goalDays}/${i.span}", "goal days", Modifier.weight(1f), sub = "${i.activeDays} active")
            Tile(formatSteps(i.best?.steps ?: 0), "best day", Modifier.weight(1f), sub = i.best?.let { shortDate(it.day) } ?: "—")
        }
        if (span >= 30) {
            Spacer(Modifier.height(12.dp))
            Card("Consistency") {
                Heatmap(h, span, goal)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Less", style = StepqType.Small, color = StepqColors.Muted)
                    listOf(StepqColors.Mint, StepqColors.LeafSoft, StepqColors.Leaf, StepqColors.Deep).forEach {
                        Spacer(Modifier.width(4.dp))
                        androidx.compose.foundation.layout.Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(it))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text("Goal", style = StepqType.Small, color = StepqColors.Muted)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Card("Your week rhythm") {
            WeekdayBars(i.byWeekday, i.strongestDay, goal)
            Spacer(Modifier.height(8.dp))
            Text(
                buildString {
                    i.strongestDay?.let { append("Strongest: ${dayName(it)}") }
                    i.weekendLift?.let { l ->
                        val pct = (l * 100).toInt()
                        if (pct != 0) append(" · weekends ${if (pct > 0) "+" else ""}$pct% vs weekdays")
                    }
                },
                style = StepqType.Small, color = StepqColors.Muted,
            )
        }
        i.landmark?.let { (place, times) ->
            Spacer(Modifier.height(12.dp))
            val next = LANDMARKS.firstOrNull { it.km > i.km }
            Card("Distance trophy") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(place.emoji, style = StepqType.Title)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("%.1f km walked".format(java.util.Locale.ENGLISH, i.km), style = StepqType.BodyStrong, color = StepqColors.Ink)
                        Text(
                            if (times >= 1.95) "That's ${"%.1f".format(java.util.Locale.ENGLISH, times)}× ${place.name}" else "That's ${place.name}",
                            style = StepqType.Small, color = StepqColors.Muted,
                        )
                    }
                }
                next?.let { n ->
                    Spacer(Modifier.height(10.dp))
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { (i.km / n.km).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                        color = StepqColors.Leaf, trackColor = StepqColors.Mint, drawStopIndicator = {},
                    )
                    Spacer(Modifier.height(4.dp))
                    Text("${"%.1f".format(java.util.Locale.ENGLISH, n.km - i.km)} km to ${n.name} ${n.emoji}", style = StepqType.Small, color = StepqColors.Muted)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile("${formatSteps(i.kcal)}", "kcal burned", Modifier.weight(1f), sub = "≈ ${i.kcal / 260} samosas 🥟")
            Tile(compact(i.yearPace), "a year at this pace", Modifier.weight(1f), sub = "${formatSteps(i.total)} so far")
            if (i.bestWeek > 0) Tile(compact(i.bestWeek.toLong()), "best 7 days", Modifier.weight(1f), sub = i.bestWeekEnd?.let { "to ${shortDate(it.toString())}" } ?: "")
        }
        if (allowed != null && allowed < 365) {
            Spacer(Modifier.height(12.dp))
            Text("Your plan shows the last ${historyLabel(allowed)}. Pro shows up to a year.", style = StepqType.Small, color = StepqColors.Muted)
        }
        Spacer(Modifier.height(24.dp))
    }
    }
}

private fun shortDate(day: String): String =
    runCatching { LocalDate.parse(day).format(java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.ENGLISH)) }.getOrDefault(day)

/** 2.9M, 84.2K, 950. */
private fun compact(n: Long): String = when {
    n >= 1_000_000 -> "%.1fM".format(java.util.Locale.ENGLISH, n / 1_000_000.0)
    n >= 10_000 -> "%.0fK".format(java.util.Locale.ENGLISH, n / 1_000.0)
    else -> formatSteps(n.toInt())
}

@Composable
private fun TrendChip(pct: Int, span: Int) {
    val up = pct >= 0
    Text(
        "${if (up) "▲" else "▼"} ${kotlin.math.abs(pct)}% vs last ${periodName(span)}",
        style = StepqType.SmallStrong,
        color = if (up) StepqColors.Ink else StepqColors.White,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (up) ProColors.GoldOnNight else StepqColors.White.copy(alpha = 0.18f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun CoachCard(text: String) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(StepqColors.LeafSoft).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.Image(
            androidx.compose.ui.res.painterResource(com.stepq.app.R.drawable.piko_happy),
            contentDescription = null,
            modifier = Modifier.size(48.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(text, style = StepqType.Small, color = StepqColors.Ink, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun Card(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(StepqColors.Page).padding(14.dp)) {
        Text(title, style = StepqType.Subheading, color = StepqColors.Ink)
        Spacer(Modifier.height(10.dp))
        content()
    }
}

/** Average steps for each weekday, the strongest one in deep green. */
@Composable
private fun WeekdayBars(values: List<Int>, strongest: java.time.DayOfWeek?, goal: Int) {
    val max = maxOf(values.maxOrNull() ?: 0, goal, 1).toFloat()
    Row(Modifier.fillMaxWidth().height(90.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        values.forEachIndexed { d, v ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.foundation.layout.Box(
                    Modifier
                        .fillMaxWidth()
                        .height((70 * (v / max)).coerceAtLeast(3f).dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (strongest?.ordinal == d) StepqColors.Deep else StepqColors.Leaf.copy(alpha = 0.45f)),
                )
                Spacer(Modifier.height(4.dp))
                Text("MTWTFSS"[d].toString(), style = StepqType.Small, color = StepqColors.Muted)
            }
        }
    }
}

/** A GitHub-style grid: one column per week, one square per day, darker the closer to goal. */
@Composable
private fun Heatmap(history: List<HistoryDay>, span: Int, goal: Int) {
    val today = LocalDate.now()
    val byDay = history.associateBy { it.day }
    val start = today.minusDays((span - 1).toLong()).with(java.time.DayOfWeek.MONDAY)
    val weeks = ((java.time.temporal.ChronoUnit.DAYS.between(start, today) / 7) + 1).toInt()
    // Up to six weeks reads as a calendar (a row per week); longer ranges as a GitHub-style strip.
    val calendar = weeks <= 6
    val cols = if (calendar) 7 else weeks
    val rows = if (calendar) weeks else 7
    Canvas(
        Modifier.then(if (calendar) Modifier.widthIn(max = 240.dp) else Modifier).fillMaxWidth().aspectRatio(cols.toFloat() / rows).semantics { contentDescription = "Days at goal over the last $span days" },
    ) {
        val gap = if (calendar) 8f else 3f
        val cell = minOf((size.width - gap * (cols - 1)) / cols, (size.height - gap * (rows - 1)) / rows)
        for (w in 0 until weeks) for (d in 0 until 7) {
            val day = start.plusDays((w * 7 + d).toLong())
            if (day.isAfter(today)) continue
            val r = byDay[day.toString()]
            val ratio = (r?.steps ?: 0).toFloat() / (r?.goal ?: goal).coerceAtLeast(1)
            val color = when {
                ratio >= 1f -> StepqColors.Deep
                ratio >= 0.6f -> StepqColors.Leaf
                ratio > 0f -> StepqColors.LeafSoft
                else -> StepqColors.Mint
            }
            val (cx, cy) = if (calendar) d to w else w to d
            drawRoundRect(color, Offset(cx * (cell + gap), cy * (cell + gap)), Size(cell, cell), CornerRadius(cell / 4, cell / 4))
        }
    }
}

@Composable
private fun Bars(history: List<HistoryDay>, span: Int, goal: Int) {
    val today = LocalDate.now()
    val byDay = history.associateBy { it.day }
    // A year is shown as weeks so the bars stay readable.
    val values: List<Pair<Int, Boolean>> = if (span > 90) {
        (0 until 52).map { w ->
            val days = (0 until 7).map { today.minusDays((51 - w) * 7L + (6 - it)) }
            val rows = days.mapNotNull { byDay[it.toString()] }
            val avg = if (rows.isEmpty()) 0 else rows.sumOf { it.steps } / 7
            avg to (avg >= goal)
        }
    } else {
        (0 until span).map { i ->
            val d = today.minusDays((span - 1 - i).toLong()).toString()
            val r = byDay[d]
            (r?.steps ?: 0) to ((r?.steps ?: 0) >= (r?.goal ?: goal))
        }
    }
    val max = (values.maxOfOrNull { it.first } ?: 0).coerceAtLeast(goal).toFloat()
    Canvas(
        Modifier.fillMaxWidth().height(120.dp).semantics { contentDescription = "Steps per day, ${values.count { it.second }} days at goal" },
    ) {
        val gap = if (values.size > 40) 1.5f else 3f
        val w = (size.width - gap * (values.size - 1)) / values.size
        values.forEachIndexed { i, (v, hit) ->
            val bh = if (v == 0) 3f else (v / max) * size.height
            val x = i * (w + gap)
            drawRoundRect(
                brush = if (hit) Brush.verticalGradient(listOf(ProColors.Gold1, ProColors.Gold3)) else Brush.verticalGradient(listOf(StepqColors.White.copy(alpha = 0.28f), StepqColors.White.copy(alpha = 0.18f))),
                topLeft = Offset(x, size.height - bh),
                size = Size(w, bh),
                cornerRadius = CornerRadius(w / 3, w / 3),
            )
        }
        val gy = size.height - (goal / max) * size.height
        drawLine(ProColors.Gold2.copy(alpha = 0.6f), Offset(0f, gy), Offset(size.width, gy), strokeWidth = 2f)
    }
}

@Composable
private fun Tile(value: String, label: String, modifier: Modifier, sub: String? = null) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(StepqColors.Page).padding(vertical = 12.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, style = StepqType.NumberM, color = StepqColors.Ink, maxLines = 1)
        Text(label, style = StepqType.Small, color = StepqColors.Muted, maxLines = 1)
        sub?.let { Text(it, style = StepqType.SmallStrong, color = StepqColors.Deep, maxLines = 1) }
    }
}
