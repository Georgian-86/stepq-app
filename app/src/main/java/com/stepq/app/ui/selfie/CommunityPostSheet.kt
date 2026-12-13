package com.stepq.app.ui.selfie

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.stepq.app.data.CommunityRepository
import com.stepq.app.ui.community.CharacterRing
import com.stepq.app.ui.community.postsLeftLine
import com.stepq.app.ui.theme.ProColors
import com.stepq.app.ui.theme.StepqColors
import com.stepq.app.ui.theme.StepqType

/** Caption ideas for a camera post: what people actually snap on a walk. */
private val captionIdeas = listOf(
    "Goal done for today",
    "Morning walk",
    "Evening loop",
    "New personal best",
    "Who's walking tomorrow?",
)

/**
 * The last step before a StepQ camera picture goes to Community: the picture as it will be
 * posted, a caption, and a Post button. Nothing is posted until Post is tapped; Cancel (or
 * back) returns to the picture with the share options.
 */
@Composable
fun CommunityPostSheet(
    picture: ImageBitmap,
    posting: Boolean,
    error: String?,
    onPost: (caption: String) -> Unit,
    onCancel: () -> Unit,
) {
    BackHandler { if (!posting) onCancel() }
    var caption by rememberSaveable { mutableStateOf("") }
    val canPost = !posting && caption.length <= CommunityRepository.MAX_LENGTH

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0x99000000))
            // Tapping the dimmed picture above the sheet goes back, like Cancel.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = !posting, onClick = onCancel),
    ) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(StepqColors.White)
                // Swallow taps on the sheet itself so they don't reach the scrim.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .navigationBarsPadding()
                .imePadding(),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp).size(width = 36.dp, height = 4.dp).clip(CircleShape).background(StepqColors.Line))
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Cancel",
                    style = StepqType.Body,
                    color = if (posting) StepqColors.Muted else StepqColors.Ink,
                    modifier = Modifier.clip(CircleShape).clickable(enabled = !posting, role = Role.Button, onClick = onCancel).padding(horizontal = 12.dp, vertical = 8.dp),
                )
                Text("New post", style = StepqType.Subheading, color = StepqColors.Ink, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(if (canPost || posting) StepqColors.Deep else StepqColors.Line)
                        .clickable(enabled = canPost, role = Role.Button, onClickLabel = "Post to Community") { onPost(caption.trim()) }
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (posting) CircularProgressIndicator(Modifier.size(18.dp), color = StepqColors.White, strokeWidth = 2.dp)
                    else Text("Post", style = StepqType.SmallStrong, color = if (canPost) StepqColors.White else StepqColors.Muted)
                }
            }

            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                // The picture exactly as it will appear in the post.
                Image(
                    picture,
                    contentDescription = "The picture you're posting",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(96.dp)
                        .aspectRatio(picture.width.toFloat() / picture.height.coerceAtLeast(1))
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, StepqColors.Line, RoundedCornerShape(14.dp)),
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Box {
                        if (caption.isEmpty()) Text("Add a caption (optional)", style = StepqType.Body, color = StepqColors.Muted)
                        BasicTextField(
                            caption,
                            onValueChange = { if (it.length <= CommunityRepository.MAX_LENGTH) caption = it },
                            enabled = !posting,
                            textStyle = StepqType.Body.copy(color = StepqColors.Ink),
                            cursorBrush = SolidColor(StepqColors.Deep),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp),
                        )
                    }
                    if (caption.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                            Spacer(Modifier.weight(1f))
                            CharacterRing(caption.length)
                        }
                    }
                }
            }

            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                captionIdeas.forEach { idea ->
                    Text(
                        idea,
                        style = StepqType.Small,
                        color = StepqColors.Ink,
                        modifier = Modifier
                            .clip(CircleShape)
                            .border(BorderStroke(1.dp, StepqColors.Line), CircleShape)
                            .clickable(enabled = !posting) { caption = if (caption.isBlank()) idea else "${caption.trimEnd()} $idea".take(CommunityRepository.MAX_LENGTH) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp)) {
                error?.let {
                    Text(it, style = StepqType.Small, color = StepqColors.TomatoText)
                    Spacer(Modifier.height(6.dp))
                }
                postsLeftLine()?.let {
                    Text(it, style = StepqType.Small, color = ProColors.GoldText)
                    Spacer(Modifier.height(6.dp))
                }
                Text(
                    "Your post includes today's steps. Everyone on StepQ can see, like and reply to it.",
                    style = StepqType.Small,
                    color = StepqColors.Muted,
                )
            }
        }
    }
}
