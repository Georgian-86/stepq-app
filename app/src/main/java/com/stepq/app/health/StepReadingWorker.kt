package com.stepq.app.health

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Reads the phone's step counter about every 15 minutes while StepQ is closed, so steps land
 * on the day they were walked (see [StepLedger]). Only on this phone: no network, nothing sent
 * to the server, and a reading takes well under a second.
 *
 * Without it, the only readings were the ones Home took while open, and everything walked
 * after the last one of the evening was counted the next morning.
 */
class StepReadingWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runCatching { readNow(applicationContext) }
        // Brings the late-evening reading back after a reboot, which clears alarms.
        MidnightReading.schedule(applicationContext)
        return Result.success()
    }

    companion object {
        private const val WORK = "step-reading"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<StepReadingWorker>(15, TimeUnit.MINUTES).build()
            runCatching {
                WorkManager.getInstance(context)
                    .enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
            }
            MidnightReading.schedule(context)
        }

        /** One reading for the account counting on this phone, when the phone is the source. */
        suspend fun readNow(context: Context) {
            val phone = PhoneStepCounter(context)
            val user = phone.activeUser ?: return
            if (!phone.isReady) return
            // With Health Connect the phone's ledger isn't used, so there's nothing to keep.
            if (HealthConnect.hasAllPermissions(context)) return
            phone.sync(user)
        }
    }
}
