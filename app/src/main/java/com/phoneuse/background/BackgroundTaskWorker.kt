package com.phoneuse.background

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import com.phoneuse.app.AppGraph

/**
 * WorkManager recovery worker that restarts [AutonomousTaskService] once network
 * connectivity is restored or after Android kills and restarts the app process.
 */
class BackgroundTaskWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val store = AppGraph.backgroundTasks
        store.recoverInterruptedTasks()
        val hasPending = store.load().any {
            it.status in setOf(
                BackgroundTaskStatus.QUEUED,
                BackgroundTaskStatus.WAITING_NETWORK,
                BackgroundTaskStatus.WAITING_SCREEN_UNLOCK,
            )
        }
        if (hasPending) {
            runCatching { AutonomousTaskService.start(applicationContext) }
        }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_NETWORK_WORK = "openphoneuse_bg_network_recovery"
        private const val UNIQUE_BOOT_WORK = "openphoneuse_bg_boot_recovery"
        private const val UNIQUE_TIMER_WORK = "openphoneuse_bg_timer_recovery"

        fun scheduleRecovery(context: Context) {
            val req = OneTimeWorkRequestBuilder<BackgroundTaskWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .setRequiresBatteryNotLow(true)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(UNIQUE_NETWORK_WORK, ExistingWorkPolicy.REPLACE, req)
        }

        /** Boot/update recovery may run without network; the service itself re-queues network-dependent work. */
        fun scheduleBootRecovery(context: Context) {
            val req = OneTimeWorkRequestBuilder<BackgroundTaskWorker>()
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(UNIQUE_BOOT_WORK, ExistingWorkPolicy.REPLACE, req)
        }


        /** Wakes the queue when a delayed/recurring task becomes due, even if no user action happens meanwhile. */
        fun scheduleDelayedRecovery(context: Context, delayMs: Long) {
            val req = OneTimeWorkRequestBuilder<BackgroundTaskWorker>()
                .setInitialDelay(delayMs.coerceAtLeast(1_000L), TimeUnit.MILLISECONDS)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(UNIQUE_TIMER_WORK, ExistingWorkPolicy.REPLACE, req)
        }
    }
}
