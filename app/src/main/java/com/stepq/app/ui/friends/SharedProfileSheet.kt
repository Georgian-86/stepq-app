package com.stepq.app.ui.friends

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.stepq.app.data.PersonSummary
import com.stepq.app.ui.components.StepqButton
import com.stepq.app.ui.components.StepqButtonStyle
import com.stepq.app.ui.theme.StepqColors
import com.stepq.app.ui.theme.StepqType

/** What the button on a shared profile says, for each relation. */
fun sharedProfileAction(relation: Relation, firstName: String): String = when (relation) {
    Relation.None -> "Add friend"
    Relation.AsksYou -> "Accept $firstName's request"
    Relation.Requested -> "Request sent"
    Relation.Friend -> "You're friends"
    Relation.Me -> "This is your profile"
}

/**
 * The person from a tapped profile link (stepq.in/u/<username>): their avatar, name and
 * username, with one button to add them (or accept their request).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharedProfileSheet(
    username: String,
    result: SearchResult,
    onRequest: (PersonSummary) -> Unit,
    onAccept: (PersonSummary) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = StepqColors.White) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (result) {
                is SearchResult.Found -> {
                    val person = result.person
                    com.stepq.app.ui.components.PersonAvatar(person.avatar, 96.dp, person.id)
                    Spacer(Modifier.height(12.dp))
                    Text(person.displayName, style = StepqType.Title, color = StepqColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("@${person.username}", style = StepqType.Body, color = StepqColors.Muted)
                    Spacer(Modifier.height(24.dp))
                    val label = sharedProfileAction(result.relation, person.displayName.firstName())
                    when (result.relation) {
                        Relation.None -> StepqButton(label, { onRequest(person) })
                        Relation.AsksYou -> StepqButton(label, { onAccept(person) })
                        else -> StepqButton(label, onDismiss, style = StepqButtonStyle.Outline, enabled = false)
                    }
                }
                SearchResult.NotFound -> Message(
                    "No one is @$username",
                    "They may have changed their username. Ask them to share their profile again.",
                    "Close", onDismiss,
                )
                is SearchResult.Failed -> Message("Couldn't open @$username", result.message, "Try again", onRetry)
                SearchResult.Idle, SearchResult.Searching -> {
                    Spacer(Modifier.height(24.dp))
                    CircularProgressIndicator(color = StepqColors.Deep, modifier = Modifier.size(32.dp))
                    Spacer(Modifier.height(12.dp))
                    Text("Opening @$username…", style = StepqType.Body, color = StepqColors.Muted)
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun Message(title: String, body: String, button: String, onClick: () -> Unit) {
    Text(title, style = StepqType.Heading, color = StepqColors.Ink, textAlign = TextAlign.Center)
    Spacer(Modifier.height(6.dp))
    Text(body, style = StepqType.Body, color = StepqColors.Muted, textAlign = TextAlign.Center)
    Spacer(Modifier.height(20.dp))
    StepqButton(button, onClick)
}
