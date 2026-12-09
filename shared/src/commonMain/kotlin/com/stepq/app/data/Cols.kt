package com.stepq.app.data

import io.github.jan.supabase.postgrest.query.Columns

/**
 * The columns the app actually decodes, so reads don't download every column of a row
 * (`select()` means `*`). Supabase bills egress by bytes sent, and profiles carry many fields
 * the lists never show. Keep these in step with the @Serializable classes they feed.
 */
object Cols {
    /** [PersonSummary]. */
    val PERSON = Columns.list("id", "display_name", "username", "avatar", "daily_goal")

    /** [DailySteps]. */
    val DAY = Columns.list("user_id", "day", "steps", "distance_m", "active_minutes", "calories")

    /** [Friendship]. */
    val FRIENDSHIP = Columns.list("requester", "addressee", "status")
}
