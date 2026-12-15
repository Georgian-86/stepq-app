package com.stepq.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.stepq.app.data.AuthRepository
import com.stepq.app.data.HomeRepository
import com.stepq.app.data.ProfileRepository
import com.stepq.app.data.Supabase
import com.stepq.app.push.PushChannels
import com.stepq.app.push.PushTokens
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class StepqApplication : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var auth: AuthRepository
        private set
    lateinit var profiles: ProfileRepository
        private set
    lateinit var home: HomeRepository
        private set
    lateinit var friends: com.stepq.app.data.FriendsRepository
        private set
    lateinit var groups: com.stepq.app.data.GroupsRepository
    lateinit var qruns: com.stepq.app.data.QRunsRepository
        private set
    lateinit var challenges: com.stepq.app.data.ChallengesRepository
        private set
    lateinit var community: com.stepq.app.data.CommunityRepository
        private set

    override fun onCreate() {
        super.onCreate()
        com.stepq.app.debug.CrashLog.install(this)
        Supabase.init(this)
        com.stepq.app.data.PlayBilling.init(this)
        com.stepq.app.data.Pro.photoCacheDir = java.io.File(cacheDir, "photos")
        com.stepq.app.data.PasswordRecovery.init(
            com.russhwolf.settings.SharedPreferencesSettings(getSharedPreferences("stepq_auth_flags", MODE_PRIVATE)),
        )
        com.stepq.app.data.Telemetry.watch(appScope)
        auth = AuthRepository(
            Supabase.client,
            beforeLogOut = {
                PushTokens.unregister()
                // Other people's photos shouldn't stay on the phone for whoever signs in next.
                com.stepq.app.data.Pro.clearPhotoCache()
                com.stepq.app.health.PhoneStepCounter(this).activeUser = null
                com.stepq.app.health.StepAccounts(this).deactivate()
                com.stepq.app.ui.home.HomeCache.clear(this)
            },
            beforeDelete = {
                com.stepq.app.health.PhoneStepCounter(this).activeUser = null
                com.stepq.app.health.StepAccounts(this).deactivate()
                com.stepq.app.ui.home.HomeCache.clear(this)
                // Stop any Pro subscription first, so a deleted account is never charged again.
                com.stepq.app.data.Payments.cancelForAccountDeletion()
                com.stepq.app.data.Pro.deleteAllMyPhotos()
                community.deleteAllMyPhotos()
                home.deleteAllMySnaps()
            },
        )
        profiles = ProfileRepository(Supabase.client)
        home = HomeRepository(Supabase.client, profiles)
        friends = com.stepq.app.data.FriendsRepository(Supabase.client, profiles) {
            com.stepq.app.data.Pro.plan.value ?: com.stepq.app.data.Pro.refresh()
        }
        groups = com.stepq.app.data.GroupsRepository(Supabase.client, profiles)
        qruns = com.stepq.app.data.QRunsRepository(Supabase.client)
        challenges = com.stepq.app.data.ChallengesRepository(Supabase.client, profiles)
        community = com.stepq.app.data.CommunityRepository(Supabase.client, profiles)
        com.stepq.app.ui.community.PostPhotos.loader = { path -> community.photoBytes(path) }
        // Snaps from a streak chat: sent with today's steps, which keeps each streak going.
        com.stepq.app.ui.selfie.StepSelfie.snapSender = { jpeg, ids ->
            home.sendSnap(ids, jpeg, com.stepq.app.ui.selfie.StepSelfie.stats.value.steps)
        }
        // The StepQ camera is the only way to put a photo in a Community post.
        com.stepq.app.ui.selfie.StepSelfie.poster = { jpeg, caption ->
            community.createPhotoPost(jpeg, caption).map { com.stepq.app.data.Pro.refreshAsync(); Unit }
        }
        createNotificationChannel()
        com.stepq.app.push.WaterInbox.schedule(this)
        com.stepq.app.health.StepReadingWorker.schedule(this)
        registerForPush()
        trackPlan()
    }

    /** Loads my StepQ Pro plan (limits, theme, badge) on sign-in and forgets it on sign-out. */
    private fun trackPlan() {
        val client = Supabase.client ?: return
        appScope.launch {
            client.auth.sessionStatus
                .map { it is SessionStatus.Authenticated }
                .distinctUntilChanged()
                .collect { signedIn ->
                    if (signedIn) {
                        com.stepq.app.data.Pro.refresh()
                        com.stepq.app.data.Payments.refresh()
                    } else {
                        kotlinx.coroutines.withContext(Dispatchers.Main) {
                            com.stepq.app.data.Pro.clear()
                            com.stepq.app.data.Payments.clear()
                        }
                    }
                }
        }
    }

    /**
     * The default channel (friends' water reminders, QRun reminders) plus one per kind of push,
     * so people can mute, say, water reminders in Android settings and keep the rest.
     */
    private fun createNotificationChannel() {
        fun channel(id: String, name: Int, desc: Int? = null) =
            NotificationChannel(id, getString(name), NotificationManager.IMPORTANCE_DEFAULT).apply {
                desc?.let { description = getString(it) }
            }
        getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(
                channel(getString(R.string.notification_channel_default), R.string.notification_channel_default_name),
                channel(PushChannels.NUDGES, R.string.notification_channel_nudges_name, R.string.notification_channel_nudges_desc),
                channel(PushChannels.WATER, R.string.notification_channel_water_name, R.string.notification_channel_water_desc),
                channel(PushChannels.NEWS, R.string.notification_channel_news_name, R.string.notification_channel_news_desc),
            ),
        )
    }

    /** Registers this phone for pushes whenever someone is signed in. */
    private fun registerForPush() {
        val client = Supabase.client ?: return
        appScope.launch {
            client.auth.sessionStatus
                .map { it is SessionStatus.Authenticated }
                .distinctUntilChanged()
                .filter { it }
                .collect { PushTokens.register() }
        }
    }
}
