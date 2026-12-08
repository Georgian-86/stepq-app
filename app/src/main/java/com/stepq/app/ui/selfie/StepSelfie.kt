package com.stepq.app.ui.selfie

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate
import java.time.LocalTime

/** What a step selfie's sticker shows: today's numbers, the week and my best streak. */
data class SelfieStats(
    val name: String = "",
    val steps: Int = 0,
    val goal: Int = 8000,
    val km: Double = 0.0,
    val kcal: Int = 0,
    val activeMinutes: Int = 0,
    /** Monday to Sunday; null for days still to come. */
    val week: List<Int?> = List(7) { null },
    /** My longest streak going with a friend, 0 for none. */
    val bestStreak: Int = 0,
    val day: LocalDate = LocalDate.now(),
    val time: LocalTime = LocalTime.now(),
) {
    val progress: Float get() = if (goal <= 0) 0f else (steps.toFloat() / goal).coerceIn(0f, 1f)
    val goalReached: Boolean get() = goal in 1..steps
}

/**
 * The step selfie camera, opened from Home and the Community feed and drawn over the whole app.
 * Home keeps [stats] up to date, so the sticker always shows the steps on screen.
 */
object StepSelfie {
    var open by mutableStateOf(false)
        private set

    private val _stats = MutableStateFlow(SelfieStats())
    val stats: StateFlow<SelfieStats> = _stats.asStateFlow()

    fun show() {
        open = true
    }

    fun close() {
        open = false
    }

    fun update(stats: SelfieStats) {
        _stats.value = stats
    }
}

/** The sticker styles, swiped through on the camera like filters. */
enum class SelfieSticker(val label: String) {
    Classic("Classic"),
    Ring("Goal ring"),
    Pass("Step pass"),
    Piko("Piko"),
    Poster("Poster"),
}
