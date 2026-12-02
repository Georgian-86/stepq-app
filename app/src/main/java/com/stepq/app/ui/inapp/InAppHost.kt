package com.stepq.app.ui.inapp

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.stepq.app.data.AuthRepository
import com.stepq.app.data.ProfileRepository
import com.stepq.app.ui.components.LocalMotionEnabled

/** Draws the top in-app page ([InApp.stack]) over the rest of the app. */
@Composable
fun InAppHost(auth: AuthRepository?, profiles: ProfileRepository?) {
    val top = InApp.stack.lastOrNull()
    val motion = LocalMotionEnabled.current
    AnimatedContent(
        top,
        transitionSpec = {
            if (motion) {
                (slideInHorizontally { it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { it / 4 } + fadeOut())
            } else {
                fadeIn() togetherWith fadeOut()
            }
        },
        label = "inApp",
    ) { page ->
        if (page == null) return@AnimatedContent
        Box(Modifier.fillMaxSize()) {
            when (page) {
                is InApp.Page.Web -> InAppWebPage(page.url, onClose = InApp::back)
                is InApp.Page.Help -> HelpScreen(page.topic, auth, profiles, onBack = InApp::back)
                InApp.Page.Permissions -> PermissionsScreen(onBack = InApp::back)
            }
        }
    }
}
