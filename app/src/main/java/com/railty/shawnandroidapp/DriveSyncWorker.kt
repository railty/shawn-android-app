package com.railty.shawnandroidapp

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters

class DriveSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : Worker(appContext, workerParams) {
    override fun doWork(): Result {
        return when (DriveSyncManager.syncNow(applicationContext)) {
            is SyncOutcome.Synced,
            SyncOutcome.NotConnected,
            SyncOutcome.AlreadySyncing,
            SyncOutcome.AuthRequired,
            -> Result.success()

            is SyncOutcome.RetryableError -> Result.retry()
            is SyncOutcome.FatalError -> Result.failure()
        }
    }
}
