package com.stepq.app.ui.inapp

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.stepq.app.BuildConfig
import com.stepq.app.data.AuthRepository
import com.stepq.app.data.HELP_MAX_CHARS
import com.stepq.app.data.HelpTopic
import com.stepq.app.data.ProfileRepository
import com.stepq.app.data.databaseMessage
import com.stepq.app.data.helpMessageProblem
import com.stepq.app.ui.components.SectionLabel
import com.stepq.app.ui.components.StepqButton
import com.stepq.app.ui.components.StepqChip
import com.stepq.app.ui.components.StepqTextLink
import com.stepq.app.ui.profile.SettingsPage
import com.stepq.app.ui.theme.StepqColors
import com.stepq.app.ui.theme.StepqDimens
import com.stepq.app.ui.theme.StepqType
import kotlinx.coroutines.launch

/**
 * Help and feedback, inside the app: pick what it's about, write, send. It reaches the StepQ
 * team through Supabase (app.support_requests, listed in the admin dashboard), and the reply
 * comes by email. Also where privacy requests and grievances go, so nobody has to leave the
 * app to write to StepQ.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HelpScreen(
    start: HelpTopic,
    auth: AuthRepository?,
    profiles: ProfileRepository?,
    onBack: () -> Unit,
    email: String? = auth?.email(),
) {
    var topic by rememberSaveable { mutableStateOf(start) }
    var message by rememberSaveable { mutableStateOf("") }
    var busy by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var sent by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val signedIn = email != null

    fun send() {
        val problem = helpMessageProblem(message)
        if (problem != null) { error = problem; return }
        val repo = profiles ?: run { error = "Sign-in isn't set up in this build."; return }
        busy = true
        error = null
        scope.launch {
            repo.sendHelpMessage(topic.key, message.trim(), "android", BuildConfig.VERSION_NAME)
                .onSuccess { sent = true }
                .onFailure { error = databaseMessage(it, "Couldn't send it. Check your connection and try again.") }
            busy = false
        }
    }

    if (sent) {
        SettingsPage(
            "Thanks, we've got it",
            onBack,
            subtitle = "The StepQ team will reply to ${email ?: "your email"}, usually within 2 working days.",
            bottom = { StepqButton("Done", onBack) },
        ) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(StepqDimens.RadiusM)).background(StepqColors.Mint).padding(16.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(Icons.Outlined.MarkEmailRead, contentDescription = null, tint = StepqColors.Deep, modifier = Modifier.size(20.dp))
                Text(
                    if (topic == HelpTopic.Grievance) {
                        "We acknowledge complaints within 24 hours and resolve them within 15 days. Content that shows you nude or impersonates you is taken down within 24 hours."
                    } else {
                        "If it's urgent, for example someone is bothering you, also use Report on their post. Reports reach the same team."
                    },
                    style = StepqType.Small, color = StepqColors.Ink, modifier = Modifier.padding(start = 12.dp),
                )
            }
        }
        return
    }

    SettingsPage(
        "Help and feedback",
        onBack,
        subtitle = if (signedIn) {
            "Write to the StepQ team. We reply to $email, usually within 2 working days."
        } else {
            "Log in to write to the StepQ team from here."
        },
        bottom = if (signedIn) {
            {
                StepqButton("Send", ::send, loading = busy, enabled = message.isNotBlank())
            }
        } else {
            null
        },
    ) {
        if (!signedIn) {
            Text(
                "You can still email us at ${com.stepq.app.ui.components.Legal.SUPPORT_EMAIL} from any email app.",
                style = StepqType.Body, color = StepqColors.Muted,
            )
            return@SettingsPage
        }
        SectionLabel("What's it about?")
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HelpTopic.entries.forEach { t ->
                StepqChip(t.label, selected = topic == t, onClick = { topic = t })
            }
        }
        if (topic == HelpTopic.Grievance) {
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(StepqDimens.RadiusM)).background(StepqColors.MangoSoft).padding(16.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(Icons.Outlined.Gavel, contentDescription = null, tint = StepqColors.Ink, modifier = Modifier.size(20.dp))
                Column(Modifier.padding(start = 12.dp)) {
                    Text(
                        "This goes to StepQ's Grievance Officer. For a post, include the author's username, what it says and roughly when it was posted.",
                        style = StepqType.Small, color = StepqColors.Ink,
                    )
                    StepqTextLink("How complaints are handled", { InApp.open(LegalPages.grievance()) })
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        SectionLabel("Your message")
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 160.dp)
                .clip(RoundedCornerShape(StepqDimens.RadiusM))
                .border(1.dp, StepqColors.Line, RoundedCornerShape(StepqDimens.RadiusM))
                .padding(14.dp),
        ) {
            if (message.isEmpty()) {
                Text(
                    when (topic) {
                        HelpTopic.Bug -> "What happened, and what did you expect? Which screen were you on?"
                        HelpTopic.Privacy -> "For example: correct something about me, or what you keep about me."
                        HelpTopic.Grievance -> "What's the complaint, and what would you like us to do?"
                        else -> "Tell us how we can help."
                    },
                    style = StepqType.Body, color = StepqColors.Muted,
                )
            }
            BasicTextField(
                message,
                onValueChange = { if (it.length <= HELP_MAX_CHARS) message = it; error = null },
                textStyle = StepqType.Body.copy(color = StepqColors.Ink),
                cursorBrush = SolidColor(StepqColors.Deep),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text("${message.length} / $HELP_MAX_CHARS", style = StepqType.Small, color = StepqColors.Muted, modifier = Modifier.align(Alignment.End))
        Text(
            "We'll see your username, the topic, this message, and that you're on Android ${BuildConfig.VERSION_NAME}. Nothing else about your phone.",
            style = StepqType.Small, color = StepqColors.Muted, modifier = Modifier.padding(top = 8.dp),
        )
        error?.let { Text(it, style = StepqType.Small, color = StepqColors.TomatoText, modifier = Modifier.padding(top = 12.dp)) }
    }
}
