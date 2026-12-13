package com.stepq.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * Pages that take the whole screen inside a tab, like a streak chat: while one is showing, the
 * tab bar and the tab's own header (Friends, Streaks, Community, QRun) are hidden.
 */
object FullScreen {
    var depth by mutableIntStateOf(0)
        private set

    val active: Boolean get() = depth > 0

    internal fun enter() { depth++ }
    internal fun leave() { if (depth > 0) depth-- }
}

/** Call from a page that should cover the tab bar and the tab's header while it's shown. */
@Composable
fun FullScreenPage() {
    DisposableEffect(Unit) {
        FullScreen.enter()
        onDispose { FullScreen.leave() }
    }
}
