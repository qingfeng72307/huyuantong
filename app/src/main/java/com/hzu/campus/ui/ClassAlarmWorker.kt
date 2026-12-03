package com.hzu.campus.ui

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.Constraints
import androidx.work.NetworkType
import java.util.concurrent.TimeUnit

/** Native timetable sync only. Course reminders use ReminderScheduler without network. */
class ClassAlarmWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {

    override fun doWork(): Result {
        return if (com.hzu.campus.net.Bridge.autoSyncNow()) Result.success() else Result.retry()
    }

    companion object {
        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<ClassAlarmWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).cancelUniqueWork("class_alarm")
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                "timetable_sync", ExistingPeriodicWorkPolicy.KEEP, req
            )
        }
    }
}
