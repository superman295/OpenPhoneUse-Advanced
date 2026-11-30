package com.phoneuse.background

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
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
        private const val UNIQUE_WORK = "openphoneuse_bg_recovery"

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
                .enqueueUniqueWork(UNIQUE_WORK, ExistingWorkPolicy.REPLACE, req)
        }

        /** Boot/update recovery may run without network; the service itself re-queues network-dependent work. */
        fun scheduleBootRecovery(context: Context) {
            val req = OneTimeWorkRequestBuilder<BackgroundTaskWorker>()
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(UNIQUE_WORK, ExistingWorkPolicy.REPLACE, req)
        }
    }
}
