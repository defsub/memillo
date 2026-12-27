// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.android

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.memillo.shared.Session
import app.memillo.shared.api.MemilloException
import java.util.concurrent.TimeUnit

/** Syncing while the app isn't open. Android decides when: about every half hour, or much later if the phone sleeps. */
object Background {
    private val connected = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun setUp(context: Context) {
        val now = PeriodicWorkRequestBuilder<SyncWorker>(30, TimeUnit.MINUTES).setConstraints(connected).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("refresh", ExistingPeriodicWorkPolicy.KEEP, now)
    }

    /** Sends what's unsent as soon as there's a connection, also if the app is ended before. */
    fun send(context: Context) {
        val now = OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(connected).build()
        WorkManager.getInstance(context).enqueueUniqueWork("send", ExistingWorkPolicy.REPLACE, now)
    }
}

class SyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val app = applicationContext.memillo
        val core = app.core()
        // In front, the app does this itself.
        if (core.account.session.value != Session.Open || app.active) return Result.success()
        return try {
            core.sync.refresh()
            core.saved()
            app.tellOthers()
            Result.success()
        } catch (_: MemilloException) {
            if (core.sync.state.value.unsent > 0 && core.account.session.value == Session.Open) Result.retry() else Result.success()
        }
    }
}
