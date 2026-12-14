package com.stepq.app.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stepq.app.data.DailySteps
import com.stepq.app.data.Profile
import com.stepq.app.data.ProfileRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProfileStats(val bestDay: Int, val kmSoFar: Int, val score: Int = 0)

data class ProfileUiState(
    val loading: Boolean = true,
    /** Reloading while the last profile stays on screen. */
    val refreshing: Boolean = false,
    val error: String? = null,
    val profile: Profile? = null,
    val stats: ProfileStats = ProfileStats(0, 0),
    val onWaitlist: Boolean = false,
    val saving: Boolean = false,
    val toast: String? = null,
    /** Error shown on the Edit profile / Account pages. */
    val formError: String? = null,
    /** Address a change-email link was sent to. */
    val emailSentTo: String? = null,
    /** Privacy and data: building the "Download my data" file. */
    val exporting: Boolean = false,
    /** Privacy and data: people I've blocked; null until loaded. */
    val blocks: List<com.stepq.app.data.BlockedUser>? = null,
    /** A goal change just saved: shows the "Step goal updated" popup. */
    val goalSaved: com.stepq.app.data.GoalChange? = null,
)

/** [score] comes from Postgres; before the Nov 20 migration it falls back to goal days. */
fun profileStats(days: List<DailySteps>, goal: Int, score: Int? = null): ProfileStats = ProfileStats(
    bestDay = days.maxOfOrNull { it.steps } ?: 0,
    kmSoFar = com.stepq.app.data.stepsToMeters(days.sumOf { it.steps }) / 1000,
    score = score ?: com.stepq.app.data.goalDays(days, goal),
)

class ProfileViewModel(private val repo: ProfileRepository) : ViewModel() {
    private val _state = MutableStateFlow(ProfileUiState())
    val state: StateFlow<ProfileUiState> = _state.asStateFlow()

    fun refresh() {
        _state.update { it.copy(refreshing = it.profile != null, loading = it.profile == null, error = null) }
        viewModelScope.launch {
            // A slow network right after reopening: try once more before showing an error.
            var profile = repo.mine()
            if (profile.getOrNull() == null) {
                kotlinx.coroutines.delay(1_500)
                profile = repo.mine()
            }
            val days = repo.myDays().getOrDefault(emptyList())
            val waitlist = repo.onProWaitlist().getOrDefault(false)
            val score = repo.score()
            profile
                .onSuccess { p ->
                    if (p == null) {
                        _state.update { it.copy(loading = false, refreshing = false, error = if (it.profile == null) "Couldn't load your profile. Check your connection and try again." else null) }
                        return@onSuccess
                    }
                    _state.update {
                        it.copy(
                            loading = false,
                            refreshing = false,
                            error = null,
                            profile = p,
                            stats = profileStats(days, p?.dailyGoal ?: 8000, score),
                            onWaitlist = waitlist,
                        )
                    }
                }
                .onFailure { _state.update { it.copy(loading = false, refreshing = false, error = "Couldn't load your profile. Try again.") } }
        }
    }

    fun saveGoal(goal: Int, onSaved: () -> Unit) {
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            val current = _state.value.profile?.dailyGoal ?: goal
            repo.updateGoal(goal, current)
                .onSuccess { change ->
                    _state.update { s ->
                        s.copy(
                            saving = false,
                            profile = s.profile?.copy(
                                dailyGoal = change.dailyGoal,
                                nextDailyGoal = change.nextDailyGoal,
                                nextGoalFrom = change.nextGoalFrom,
                            ),
                            goalSaved = change,
                        )
                    }
                    onSaved()
                }
                .onFailure { _state.update { it.copy(saving = false, toast = "Couldn't save your goal. Try again.") } }
        }
    }

    fun goalSavedSeen() = _state.update { it.copy(goalSaved = null) }

    fun joinWaitlist(onDone: () -> Unit) {
        viewModelScope.launch {
            repo.joinProWaitlist()
                .onSuccess {
                    _state.update { it.copy(onWaitlist = true, toast = "Asked. We'll let you know when Pro is yours.") }
                    onDone()
                }
                .onFailure { _state.update { it.copy(toast = "Couldn't add you to the list. Try again.") } }
        }
    }

    fun saveProfile(name: String, username: String, avatar: com.stepq.app.data.AvatarConfig, gender: String?, onSaved: () -> Unit) {
        _state.update { it.copy(saving = true, formError = null) }
        viewModelScope.launch {
            repo.updateProfile(name.trim(), username, avatar, gender)
                .onSuccess {
                    _state.update { s ->
                        s.copy(
                            saving = false,
                            profile = s.profile?.copy(displayName = name.trim(), username = username, avatar = avatar, gender = gender),
                            toast = "Profile saved.",
                        )
                    }
                    onSaved()
                }
                .onFailure { e ->
                    val taken = e.message.orEmpty().let { "duplicate" in it || "23505" in it }
                    _state.update { it.copy(saving = false, formError = if (taken) "That username was just taken. Try another." else "Couldn't save. Check your connection and try again.") }
                }
        }
    }

    suspend fun usernameAvailable(name: String): Boolean? = repo.usernameAvailable(name).getOrNull()

    fun changePassword(auth: com.stepq.app.data.AuthRepository, password: String, onDone: () -> Unit) {
        _state.update { it.copy(saving = true, formError = null) }
        viewModelScope.launch {
            auth.updatePassword(password)
                .onSuccess {
                    _state.update { it.copy(saving = false, toast = "Password changed.") }
                    onDone()
                }
                .onFailure { e -> _state.update { it.copy(saving = false, formError = authErrorMessage(e)) } }
        }
    }

    fun changeEmail(auth: com.stepq.app.data.AuthRepository, email: String) {
        _state.update { it.copy(saving = true, formError = null) }
        viewModelScope.launch {
            auth.updateEmail(email.trim())
                .onSuccess { _state.update { it.copy(saving = false, emailSentTo = email.trim()) } }
                .onFailure { e -> _state.update { it.copy(saving = false, formError = authErrorMessage(e)) } }
        }
    }

    fun deleteAccount(auth: com.stepq.app.data.AuthRepository) {
        _state.update { it.copy(saving = true, formError = null) }
        viewModelScope.launch {
            auth.deleteAccount()
                .onSuccess { _state.update { it.copy(saving = false) } }
                .onFailure { _state.update { it.copy(saving = false, formError = "Couldn't delete your account. Check your connection and try again.") } }
        }
    }

    /** Fetches everything StepQ holds about me and hands the JSON to [onReady] to save. */
    fun exportData(onReady: (String) -> Unit) {
        _state.update { it.copy(exporting = true) }
        viewModelScope.launch {
            repo.exportMyData()
                .onSuccess { json ->
                    _state.update { it.copy(exporting = false) }
                    onReady(json)
                }
                .onFailure { _state.update { it.copy(exporting = false, toast = "Couldn't get your data. Check your connection and try again.") } }
        }
    }

    fun loadBlocks() {
        viewModelScope.launch {
            repo.myBlocks().onSuccess { list -> _state.update { it.copy(blocks = list) } }
                .onFailure { _state.update { it.copy(blocks = emptyList()) } }
        }
    }

    fun unblock(user: com.stepq.app.data.BlockedUser) {
        viewModelScope.launch {
            repo.unblock(user.userId)
                .onSuccess { _state.update { s -> s.copy(blocks = s.blocks?.filterNot { it.userId == user.userId }, toast = "Unblocked @${user.username}") } }
                .onFailure { _state.update { it.copy(toast = "Couldn't unblock. Try again.") } }
        }
    }

    fun showToast(message: String) = _state.update { it.copy(toast = message) }

    fun clearForm() = _state.update { it.copy(formError = null, emailSentTo = null) }

    fun toastShown() = _state.update { it.copy(toast = null) }
}

/** A friendly message for a Supabase Auth error. */
fun authErrorMessage(e: Throwable): String {
    val m = e.message.orEmpty().lowercase()
    return when {
        "same_password" in m || "different from the old" in m -> "Pick a password you haven't used here before."
        "weak_password" in m || "password should" in m -> "That password is too weak. Use at least 8 characters with a number."
        "email_exists" in m || "already been registered" in m || "already registered" in m -> "That email already has a StepQ account."
        "reauthentication" in m -> "For safety, log out and log in again, then change your password."
        "rate" in m && "limit" in m -> "Too many tries. Wait a few minutes and try again."
        "invalid" in m && "email" in m -> "That email doesn't look right."
        else -> "Something went wrong. Check your connection and try again."
    }
}
