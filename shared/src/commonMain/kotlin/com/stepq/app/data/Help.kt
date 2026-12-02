package com.stepq.app.data

/**
 * What a message to StepQ from Profile → Help is about. [key] is what app.support_requests
 * stores; [label] is what the person picks from.
 */
enum class HelpTopic(val key: String, val label: String) {
    Help("help", "I need help"),
    Bug("bug", "Something isn't working"),
    Idea("idea", "An idea for StepQ"),
    Account("account", "My account"),
    Privacy("privacy", "My data and privacy"),
    Grievance("grievance", "A complaint (grievance officer)"),
    Other("other", "Something else"),
    ;

    companion object {
        fun of(key: String?): HelpTopic = entries.firstOrNull { it.key == key } ?: Help
    }
}

/** At least this many characters, as app.submit_support_request checks. */
const val HELP_MIN_CHARS = 10
const val HELP_MAX_CHARS = 4000

/** Why a help message can't be sent yet, or null when it can. */
fun helpMessageProblem(message: String): String? {
    val m = message.trim()
    return when {
        m.length < HELP_MIN_CHARS -> "Tell us a little more (at least $HELP_MIN_CHARS characters)."
        m.length > HELP_MAX_CHARS -> "That's too long. Keep it under 4,000 characters."
        else -> null
    }
}

/**
 * A message for the person from a failed database call. StepQ's database functions raise
 * messages written for people (e.g. "Tell us a little more"), so those are shown as they are;
 * anything technical becomes [fallback].
 */
fun databaseMessage(e: Throwable, fallback: String): String {
    friendlyAuthError(e)?.let { return it }
    val pg = e as? io.github.jan.supabase.postgrest.exception.PostgrestRestException ?: return fallback
    return pg.error.takeIf { it.isNotBlank() && it.length < 200 && !it.contains("violates") && !it.contains("relation") } ?: fallback
}
