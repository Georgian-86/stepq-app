package com.stepq.app.ui.inapp

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.stepq.app.health.HealthConnect
import com.stepq.app.push.NotificationPrefs
import com.stepq.app.ui.components.SectionLabel
import com.stepq.app.ui.profile.SettingsPage
import com.stepq.app.ui.theme.StepqColors
import com.stepq.app.ui.theme.StepqDimens
import com.stepq.app.ui.theme.StepqType
import kotlinx.coroutines.launch

/**
 * Every permission StepQ uses, in one place inside the app: what it's for, whether it's on,
 * and a switch. Turning one on shows Android's own prompt over this page. Turning one off is
 * done here too: Health Connect access is revoked straight away, and the others are handed
 * back to Android, which closes StepQ to apply it (the only way an app can give a permission
 * up). Only when Android has stopped asking (someone tapped "Don't allow" twice) does this
 * send people to Android's settings, after saying why.
 *
 * Below it, which kinds of notifications StepQ shows, switched in the app.
 */
@Composable
fun PermissionsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    // Bumped to re-read every status after a prompt or on coming back to the app.
    var tick by remember { mutableIntStateOf(0) }
    var blocked by remember { mutableStateOf<String?>(null) }
    var turnOff by remember { mutableStateOf<Perm?>(null) }

    LifecycleResumeEffect(Unit) {
        tick++
        onPauseOrDispose { }
    }

    fun afterPrompt(permission: String, granted: Boolean, name: String) {
        tick++
        // Refused, and Android won't show its prompt again: the only way left is its settings.
        if (!granted && activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)) {
            blocked = name
        }
    }

    val activityLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        afterPrompt(Manifest.permission.ACTIVITY_RECOGNITION, it, "Physical activity")
    }
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        afterPrompt(Manifest.permission.POST_NOTIFICATIONS, it, "Notifications")
    }
    val contactsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        afterPrompt(Manifest.permission.READ_CONTACTS, it, "Contacts")
    }
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        afterPrompt(Manifest.permission.ACCESS_COARSE_LOCATION, it, "Location")
    }
    val healthLauncher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { tick++ }

    val healthOn by produceState(false, tick) { value = HealthConnect.hasAllPermissions(context) }
    val healthAvailable = remember(tick) { HealthConnect.availability(context) == HealthConnect.Availability.Available }

    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

    val perms = remember(tick, healthOn) {
        buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(Perm(Manifest.permission.ACTIVITY_RECOGNITION, "Physical activity", "Counts your steps with your phone's own step counter", Icons.AutoMirrored.Outlined.DirectionsWalk, granted(Manifest.permission.ACTIVITY_RECOGNITION)))
            }
            if (Build.VERSION.SDK_INT >= 33) {
                add(Perm(Manifest.permission.POST_NOTIFICATIONS, "Notifications", "Water reminders from friends, QRun reminders and nudges", Icons.Outlined.Notifications, granted(Manifest.permission.POST_NOTIFICATIONS)))
            }
            add(Perm(Manifest.permission.READ_CONTACTS, "Contacts", "Only when you tap Find contacts, to see which friends are on StepQ. Never uploaded or kept", Icons.Outlined.Contacts, granted(Manifest.permission.READ_CONTACTS)))
            add(Perm(Manifest.permission.ACCESS_COARSE_LOCATION, "Approximate location", "Shows QRuns near you. Never stored", Icons.Outlined.LocationOn, granted(Manifest.permission.ACCESS_COARSE_LOCATION)))
        }
    }

    fun request(p: Perm) {
        when (p.permission) {
            Manifest.permission.ACTIVITY_RECOGNITION -> activityLauncher.launch(p.permission)
            Manifest.permission.POST_NOTIFICATIONS -> notificationLauncher.launch(p.permission)
            Manifest.permission.READ_CONTACTS -> contactsLauncher.launch(p.permission)
            Manifest.permission.ACCESS_COARSE_LOCATION -> locationLauncher.launch(p.permission)
        }
    }

    SettingsPage(
        "Permissions and notifications",
        onBack,
        subtitle = "StepQ only asks for what a feature needs, when you use it. Switch anything off here at any time.",
    ) {
        SectionLabel("Permissions")
        Spacer(Modifier.height(10.dp))
        Group {
            if (healthAvailable) {
                ToggleRow(Icons.Outlined.MonitorHeart, "Health Connect", "Reads steps, distance, exercise and calories from your watch and other apps. Read only", healthOn) { on ->
                    if (on) {
                        runCatching { healthLauncher.launch(HealthConnect.permissions) }
                    } else {
                        scope.launch {
                            runCatching { HealthConnectClient.getOrCreate(context).permissionController.revokeAllPermissions() }
                            tick++
                        }
                    }
                }
                Divider()
            }
            perms.forEachIndexed { i, p ->
                if (i > 0) Divider()
                ToggleRow(p.icon, p.title, p.detail, p.on) { on -> if (on) request(p) else turnOff = p }
            }
        }
        Spacer(Modifier.height(24.dp))
        SectionLabel("Notifications")
        Spacer(Modifier.height(10.dp))
        val prefs = remember { mutableStateMapOf<String, Boolean>() }
        val systemOn = remember(tick) { NotificationManagerCompat.from(context).areNotificationsEnabled() }
        if (!systemOn) {
            Text(
                "Notifications are off for StepQ, so none of these will show. Turn on Notifications above.",
                style = StepqType.Small, color = StepqColors.TomatoText, modifier = Modifier.padding(bottom = 10.dp),
            )
        }
        Group {
            NotificationPrefs.kinds(context).forEachIndexed { i, k ->
                if (i > 0) Divider()
                val on = prefs[k.channel] ?: NotificationPrefs.isOn(context, k.channel)
                ToggleRow(null, k.title, k.detail, on && systemOn, enabled = systemOn) { v ->
                    NotificationPrefs.set(context, k.channel, v)
                    prefs[k.channel] = v
                }
            }
        }
    }

    turnOff?.let { p ->
        val canRevoke = Build.VERSION.SDK_INT >= 33
        AlertDialog(
            onDismissRequest = { turnOff = null },
            title = { Text("Turn off ${p.title.lowercase()}?", style = StepqType.Heading) },
            text = {
                Text(
                    if (canRevoke) {
                        "Android closes StepQ to switch a permission off. Open StepQ again and it stays off until you turn it back on here."
                    } else {
                        "This version of Android only lets you switch permissions off in its own settings. We'll open StepQ's page there; tap Permissions, then ${p.title}."
                    },
                    style = StepqType.Body,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    turnOff = null
                    if (Build.VERSION.SDK_INT >= 33) context.revokeSelfPermissionOnKill(p.permission) else openAppSettings(context)
                }) { Text(if (canRevoke) "Turn off and close" else "Open settings", color = StepqColors.TomatoText) }
            },
            dismissButton = { TextButton(onClick = { turnOff = null }) { Text("Cancel", color = StepqColors.Ink) } },
            containerColor = StepqColors.White,
        )
    }
    blocked?.let { name ->
        AlertDialog(
            onDismissRequest = { blocked = null },
            title = { Text("Android won't ask again", style = StepqType.Heading) },
            text = {
                Text(
                    "$name was refused twice, so Android only lets you turn it on in its settings. We'll open StepQ's page there: tap Permissions, then $name, then Allow.",
                    style = StepqType.Body,
                )
            },
            confirmButton = {
                TextButton(onClick = { blocked = null; openAppSettings(context) }) { Text("Open settings", color = StepqColors.Deep) }
            },
            dismissButton = { TextButton(onClick = { blocked = null }) { Text("Not now", color = StepqColors.Ink) } },
            containerColor = StepqColors.White,
        )
    }
}

private data class Perm(val permission: String, val title: String, val detail: String, val icon: ImageVector, val on: Boolean)

private fun openAppSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

@Composable
private fun Group(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(StepqDimens.RadiusM)).background(StepqColors.Mint)) { content() }
}

@Composable
private fun Divider() = Spacer(Modifier.fillMaxWidth().height(1.dp).background(StepqColors.Line))

@Composable
private fun ToggleRow(icon: ImageVector?, title: String, detail: String, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = StepqColors.Deep, modifier = Modifier.size(22.dp))
            Spacer(Modifier.size(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = StepqType.BodyStrong, color = StepqColors.Ink)
            Text(detail, style = StepqType.Small, color = StepqColors.Muted)
        }
        Spacer(Modifier.size(12.dp))
        Switch(
            checked = on,
            onCheckedChange = onChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = StepqColors.Deep, checkedThumbColor = StepqColors.White),
        )
    }
}
