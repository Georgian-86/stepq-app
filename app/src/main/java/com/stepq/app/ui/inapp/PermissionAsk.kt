package com.stepq.app.ui.inapp

import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * Asks Android for [permission] and reports the answer. When Android answers "no" without
 * showing its prompt at all (it was refused twice before, so Android stopped asking), tapping
 * would otherwise do nothing: the in-app Permissions page opens instead and explains how to
 * turn it on.
 */
@Composable
fun rememberPermissionAsk(permission: String, onResult: (Boolean) -> Unit): () -> Unit {
    val started = remember { longArrayOf(0L) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // A prompt someone actually answered takes longer than this.
        if (!granted && SystemClock.elapsedRealtime() - started[0] < NO_PROMPT_MS) {
            InApp.open(InApp.Page.Permissions)
        }
        onResult(granted)
    }
    return remember(launcher) {
        {
            started[0] = SystemClock.elapsedRealtime()
            launcher.launch(permission)
        }
    }
}

private const val NO_PROMPT_MS = 350L
