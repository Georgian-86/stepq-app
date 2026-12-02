package com.stepq.app.ui.community

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.stepq.app.R
import com.stepq.app.data.ProfileRepository
import com.stepq.app.data.Supabase
import com.stepq.app.ui.components.StepqButton
import com.stepq.app.ui.components.StepqTextLink
import com.stepq.app.ui.inapp.InApp
import com.stepq.app.ui.inapp.LegalPages
import com.stepq.app.ui.theme.StepqColors
import com.stepq.app.ui.theme.StepqType
import kotlinx.coroutines.launch

/**
 * The community rules, agreed to once per account (and again when [VERSION] changes) before
 * the feed opens, as on iOS. Google Play's user-generated content policy asks for this: people
 * accept the rules before they can post, and know objectionable content and abusive people
 * aren't tolerated. The agreement is logged in app.consents as "community".
 */
object CommunityRules {
    /** Same as iOS's Legal.communityRulesVersion. Bump both when the rules change. */
    const val VERSION = "2026-11-26"
    private const val PREFS = "stepq"
    private fun key(userId: String?) = "community_rules:$VERSION:${userId.orEmpty()}"

    fun agreed(context: Context, userId: String?): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(key(userId), false)

    fun markAgreed(context: Context, userId: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(key(userId), true).apply()
    }
}

/** Shows [content] once the rules are agreed to, and the rules until then. */
@Composable
fun CommunityRulesGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val profiles = remember { ProfileRepository(Supabase.client) }
    val me = remember { profiles.currentUserId() }
    var agreed by remember(me) { mutableStateOf(CommunityRules.agreed(context, me)) }
    if (agreed) {
        content()
    } else {
        val scope = rememberCoroutineScope()
        var busy by remember { mutableStateOf(false) }
        CommunityRulesPage(busy) {
            busy = true
            scope.launch {
                // Logged when online; the agreement on this phone stands either way.
                profiles.recordConsent("community", CommunityRules.VERSION)
                CommunityRules.markAgreed(context, me)
                busy = false
                agreed = true
            }
        }
    }
}

@Composable
fun CommunityRulesPage(busy: Boolean, onAgree: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Image(painterResource(R.drawable.piko_cheer), contentDescription = null, modifier = Modifier.size(96.dp).align(Alignment.CenterHorizontally))
        Text("Community rules", style = StepqType.Title, color = StepqColors.Ink)
        Text("StepQ's community is for cheering each other on. To keep it friendly:", style = StepqType.Body, color = StepqColors.Muted)
        Rule(Icons.Outlined.ThumbUp, "Be kind. No bullying, harassment, hate or threats.")
        Rule(Icons.Outlined.VisibilityOff, "No sexual, violent or graphic content, and nothing illegal.")
        Rule(Icons.Outlined.Campaign, "No spam, scams or selling.")
        Rule(Icons.Outlined.Lock, "Don't share anyone's private details, including your own.")
        Rule(Icons.Outlined.Flag, "Report anything that breaks these rules. We review reports within 24 hours and remove content and accounts that break them.")
        Text(
            "There is zero tolerance for objectionable content or abusive people. Breaking these rules can get your posts removed and your account suspended.",
            style = StepqType.BodyStrong, color = StepqColors.Ink,
        )
        StepqTextLink("Read the full community rules", { InApp.open(LegalPages.communityRules()) })
        Spacer(Modifier.height(4.dp))
        StepqButton("I agree", onAgree, loading = busy)
    }
}

@Composable
private fun Rule(icon: ImageVector, text: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = StepqColors.Deep, modifier = Modifier.size(22.dp))
        Spacer(Modifier.size(12.dp))
        Text(text, style = StepqType.Body, color = StepqColors.Ink, modifier = Modifier.weight(1f))
    }
}
