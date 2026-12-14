package com.stepq.app.ui.home

import com.stepq.app.data.kx
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stepq.app.data.HomeRepository
import com.stepq.app.health.StepsReader
import com.stepq.app.data.DailySteps
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class HomeUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val dateLabel: String = "",
    val greeting: String = "",
    val firstName: String = "",
    /** I've shared my steps with at least one friend today. */
    val sharedToday: Boolean = false,
    /**
     * My streak with each friend, by friend id (only those above 0). Streaks are per friend:
     * there is no overall streak, and several can be going at once.
     */
    val streaks: Map<String, Int> = emptyMap(),
    /** Friends I've already shared with today. */
    val sharedTodayWith: Set<String> = emptySet(),
    /** One point per day the goal was reached. */
    val score: Int = 0,
    val steps: Int = 0,
    val goal: Int = 8000,
    val km: Double = 0.0,
    val kcal: Int = 0,
    val activeMinutes: Int = 0,
    val week: List<Int?> = List(7) { null },
    val weekAverage: Int = 0,
    /** Every day I have steps for (up to 400 days back), for paging the week graph back. */
    val history: Map<LocalDate, Int> = emptyMap(),
    val today: LocalDate = LocalDate.now(),
    val friends: List<FriendRow> = emptyList(),
    val hasFriends: Boolean = false,
    val mood: PikoMood = PikoMood.Nudge,
    val healthConnected: Boolean = true,
    /** Friends I can share my steps with. */
    val shareTo: List<com.stepq.app.data.PersonSummary> = emptyList(),
    val sharing: Boolean = false,
    val toast: String? = null,
    /** Every step saved since the account started counting: the First 10K total (A11a). */
    val lifetimeSteps: Int = 0,
    val lifetimeKm: Double = 0.0,
    val lifetimeKcal: Int = 0,
    val lifetimeActiveMinutes: Int = 0,
)

class HomeViewModel(
    private val repo: HomeRepository,
    private val reader: StepsReader,
    private val appContext: Context,
) : ViewModel() {
    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    private val prefs = appContext.getSharedPreferences("home", Context.MODE_PRIVATE)

    private var data: com.stepq.app.data.HomeData? = null
    private var connected = false
    private var live: Job? = null
    private var unsaved: List<DailySteps> = emptyList()
    private var lastUpload = 0L

    private val uploads = StepUploads(appContext)
    private var refreshing: Job? = null
    private var serverLoadedAt = 0L
    private var historyLoadedOn: LocalDate? = null

    /**
     * Shows the last Home straight away (kept on the phone), then reads the step source, saves
     * the days that changed and loads what's new from the server. Called on resume; [force]
     * (pull to refresh) always goes to the server, while a resume within a couple of minutes
     * of the last load only reads the phone.
     */
    fun refresh(force: Boolean = false) {
        if (refreshing?.isActive == true && !force) return
        refreshing?.cancel()
        refreshing = viewModelScope.launch {
            val today = LocalDate.now()
            // Another account signed in since Home last loaded: start over for them.
            val signedIn = runCatching { com.stepq.app.data.Supabase.client?.auth?.currentUserOrNull()?.id }.getOrNull()
            if (signedIn != null && data != null && data?.me?.id != signedIn) {
                data = null
                historyLoadedOn = null
                serverLoadedAt = 0
            }
            if (data == null) HomeCache.read(appContext)?.takeIf { signedIn == null || it.me.id == signedIn }?.let { cached ->
                data = cached
                _state.value = build(cached, today, connected)
            }
            val source = reader.source()
            connected = source != StepsReader.Source.None

            var fetched = data
            val stale = System.currentTimeMillis() - serverLoadedAt > SERVER_EVERY_MS
            if (force || stale || fetched == null || historyLoadedOn != today) {
                val full = historyLoadedOn != today || fetched == null
                val days = if (full) HomeRepository.HISTORY_DAYS else RECENT_DAYS
                val result = repo.load(today.kx, days)
                result.onSuccess { f ->
                    if (f != null) {
                        val previous = fetched
                        fetched = if (full || previous == null) f
                        else f.copy(myDays = mergeHistory(previous.myDays, f.myDays, today.minusDays(RECENT_DAYS.toLong()).toString()))
                        serverLoadedAt = System.currentTimeMillis()
                        if (full) historyLoadedOn = today
                        data = fetched
                        _state.value = build(fetched!!, today, connected)
                    }
                }.onFailure {
                    if (fetched == null) {
                        _state.value = _state.value.copy(loading = false, error = "Couldn't load your steps. Pull to try again.")
                        return@launch
                    }
                }
            }
            val loaded = fetched ?: return@launch
            val me = loaded.me

            var local: List<DailySteps> = emptyList()
            var score = loaded.score
            if (connected) {
                // Once a day, read the last 5 weeks so earlier weeks fill in on the week graph
                // (Health Connect keeps them; the phone's own counter keeps 2 weeks).
                val backfillKey = "${KEY_BACKFILLED}_${me.id}"
                val backfill = prefs.getString(backfillKey, null) != today.toString()
                local = runCatching { reader.readDays(me.id, today, if (backfill) BACKFILL_DAYS else 7) }
                    .onSuccess { if (backfill) prefs.edit().putString(backfillKey, today.toString()).apply() }
                    .onFailure { android.util.Log.w("StepqHealth", "Couldn't read steps", it) }
                    .getOrDefault(emptyList())
                // Only the days that changed since the last save go to the server.
                val changed = uploads.changed(local)
                if (changed.isNotEmpty()) {
                    repo.saveDays(changed)
                        .onSuccess {
                            uploads.saved(changed)
                            score = repo.myScore(me.id) ?: score
                        }
                        .onFailure { android.util.Log.w("StepqHealth", "Couldn't save steps", it) }
                }
            }
            // Show what the phone counted even if the server copy is behind.
            val merged = loaded.copy(myDays = overlayDays(loaded.myDays, local), score = score)
            data = merged
            _state.value = build(merged, today, connected)
            HomeCache.write(appContext, merged)
            if (source == StepsReader.Source.Phone) startLive()
        }
    }

    /**
     * While Home is on screen, follows the phone's step counter so the ring moves as you walk.
     * Saves to the server at most once a minute, and when Home leaves the screen.
     */
    private fun startLive() {
        if (live?.isActive == true) return
        live = viewModelScope.launch {
            reader.phone.counterUpdates().collect { counter ->
                val current = data ?: return@collect
                val today = LocalDate.now()
                val rows = reader.phoneRows(current.me.id, reader.phone.record(current.me.id, counter, today))
                val merged = current.copy(myDays = overlayDays(current.myDays, rows))
                data = merged
                _state.value = build(merged, today, connected)
                unsaved = rows.filter { it.day == today.toString() }
                if (System.currentTimeMillis() - lastUpload > UPLOAD_EVERY_MS) upload()
            }
        }
    }

    /** Stops following the counter and saves what's pending. Called when Home is paused. */
    fun stopLive() {
        live?.cancel()
        live = null
        upload()
    }

    private fun upload() {
        val rows = unsaved
        if (rows.isEmpty()) return
        unsaved = emptyList()
        lastUpload = System.currentTimeMillis()
        val changed = uploads.changed(rows)
        if (changed.isEmpty()) return
        viewModelScope.launch {
            repo.saveDays(changed)
                .onSuccess { uploads.saved(changed) }
                .onFailure { android.util.Log.w("StepqHealth", "Couldn't save steps", it) }
        }
    }

    private fun build(data: com.stepq.app.data.HomeData, today: LocalDate, connected: Boolean): HomeUiState {
        val goal = data.me.dailyGoal
        val todayRow = data.myDays.firstOrNull { it.day == today.toString() }
        val steps = todayRow?.steps ?: 0
        val week = weekBars(data.myDays, today)
        val mood = when {
            steps < goal -> PikoMood.Nudge
            // Kept per account, so a second account on the phone still gets its own cheer.
            prefs.getString("${KEY_CELEBRATED}_${data.me.id}", null) != today.toString() -> {
                prefs.edit().putString("${KEY_CELEBRATED}_${data.me.id}", today.toString()).apply()
                PikoMood.Cheer
            }
            else -> PikoMood.Happy
        }
        com.stepq.app.ui.selfie.StepSelfie.update(
            com.stepq.app.ui.selfie.SelfieStats(
                name = data.me.displayName,
                steps = steps,
                goal = goal,
                km = com.stepq.app.data.stepsToKm(todayRow?.steps ?: 0),
                kcal = todayRow?.calories ?: 0,
                activeMinutes = todayRow?.activeMinutes ?: 0,
                week = week,
                bestStreak = streakCounts(data).values.maxOrNull() ?: 0,
                day = today,
                time = LocalTime.now(),
            ),
        )
        return HomeUiState(
            loading = false,
            dateLabel = today.format(DateTimeFormatter.ofPattern("EEEE, d MMM", Locale.ENGLISH)),
            greeting = greeting(LocalTime.now()),
            firstName = data.me.displayName.substringBefore(' '),
            sharedToday = data.streaks.orEmpty().values.any { it.sharedToday },
            streaks = streakCounts(data),
            sharedTodayWith = sharedWith(data),
            score = data.score ?: com.stepq.app.data.goalDays(data.myDays, goal),
            steps = steps,
            goal = goal,
            km = com.stepq.app.data.stepsToKm(todayRow?.steps ?: 0),
            kcal = todayRow?.calories ?: 0,
            activeMinutes = todayRow?.activeMinutes ?: 0,
            week = week,
            weekAverage = weekAverage(week),
            history = data.myDays.associate { LocalDate.parse(it.day) to it.steps },
            today = today,
            friends = friendRows(data, steps),
            hasFriends = data.friendsToday.isNotEmpty(),
            mood = mood,
            healthConnected = connected,
            shareTo = data.friendsToday.map { it.first }.sortedBy { it.displayName },
            lifetimeSteps = data.myDays.sumOf { it.steps },
            lifetimeKm = com.stepq.app.data.stepsToKm(data.myDays.sumOf { it.steps }),
            lifetimeKcal = data.myDays.sumOf { it.calories },
            lifetimeActiveMinutes = data.myDays.sumOf { it.activeMinutes },
        )
    }

    private fun friendRows(data: com.stepq.app.data.HomeData, mySteps: Int): List<FriendRow> = friendsToday(
        me = "You" to data.me.avatar,
        mySteps = mySteps,
        friends = data.friendsToday.map { (p, s) -> Triple(p.displayName.substringBefore(' '), p.avatar, s) },
        size = 5,
        streaks = data.friendsToday.map { (p, _) -> data.streaks?.get(p.id)?.streak ?: 0 },
    )

    private fun sharedWith(data: com.stepq.app.data.HomeData): Set<String> =
        data.streaks.orEmpty().values.filter { it.sharedToday }.map { it.friendId }.toSet()

    private fun streakCounts(data: com.stepq.app.data.HomeData): Map<String, Int> =
        data.streaks.orEmpty().mapValues { it.value.streak }.filterValues { it > 0 }

    /** Shares today's steps with [friendIds]; the first share of the day to a friend grows my streak with them. */
    fun share(friendIds: Set<String>) {
        val s = _state.value
        if (friendIds.isEmpty() || s.sharing) return
        _state.value = s.copy(sharing = true)
        viewModelScope.launch {
            val today = LocalDate.now()
            repo.shareSteps(friendIds, s.steps, today.kx)
                .onSuccess { (sent, streaks) ->
                    val names = s.shareTo.filter { it.id in friendIds }.map { it.displayName.substringBefore(' ') }
                    val before = data?.streaks
                    val updated = data?.let { it.copy(streaks = streaks ?: it.streaks) }
                    data = updated
                    // Only one friend picked: name my streak with them.
                    val only = friendIds.singleOrNull()
                    val withThem = only?.let { streaks?.get(it)?.streak } ?: 0
                    val firstToThemToday = only != null && sent > 0 && streaks != null && before?.get(only)?.sharedToday != true
                    _state.value = _state.value.copy(
                        sharing = false,
                        sharedToday = sent > 0 || s.sharedToday,
                        streaks = updated?.let { streakCounts(it) } ?: s.streaks,
                        // Without the migration there are no streak rows, so remember who got it.
                        sharedTodayWith = (updated?.let { sharedWith(it) } ?: emptySet()) + s.sharedTodayWith + (if (sent > 0) friendIds else emptySet()),
                        friends = updated?.let { friendRows(it, _state.value.steps) } ?: s.friends,
                        toast = shareToast(names, s.steps, withThem, firstToday = firstToThemToday),
                    )
                }
                .onFailure {
                    _state.value = _state.value.copy(sharing = false, toast = "Couldn't share your steps. Try again.")
                }
        }
    }

    fun toastShown() {
        _state.value = _state.value.copy(toast = null)
    }

    private companion object {
        const val KEY_CELEBRATED = "celebrated_day"
        const val KEY_BACKFILLED = "backfilled_day"
        const val BACKFILL_DAYS = 35
        const val UPLOAD_EVERY_MS = 60_000L

        /** A resume this soon after the last server load only reads the phone. */
        const val SERVER_EVERY_MS = 120_000L

        /** Days re-read from the server once the full history is loaded for the day. */
        const val RECENT_DAYS = 7
    }
}

