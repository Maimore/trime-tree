/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.osfans.trime.core.data.UserDataManager
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.sync.SyncBackendType
import com.osfans.trime.data.sync.SyncDeletionRequired
import com.osfans.trime.data.sync.SyncManager
import timber.log.Timber
import java.util.concurrent.TimeUnit

class BackgroundSyncWork(
    context: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(context, workerParams) {
    override suspend fun doWork(): Result {
        try {
            Timber.i("Starting background sync ...")
            return doBackgroundSync()
        } catch (e: Exception) {
            Timber.e(e, "Background sync job failed.")
            SyncManager.markBackgroundSynced(false)
            return Result.retry()
        }
    }

    private suspend fun doBackgroundSync(): Result {
        if (!enable) {
            return Result.failure()
        }
        if (prefs.syncBackend.getValue() == SyncBackendType.OFF) {
            Timber.i("Background sync skipped: cloud backend is off")
            return Result.success()
        }
        if (!UserDataManager.isStorageAvailable()) {
            Timber.w("Background sync skipped: storage not available")
            return Result.retry()
        }
        return runCatching { SyncManager.uploadNow() }
            .fold(
                onSuccess = { count ->
                    Timber.i("Background cloud sync uploaded %d files", count)
                    SyncManager.markBackgroundSynced(true)
                    Result.success()
                },
                onFailure = { e ->
                    SyncManager.markBackgroundSynced(false)
                    // 会删除远端文件的上传不自动执行，也不重试
                    if (e is SyncDeletionRequired) {
                        Timber.w(e, "Background cloud sync needs deletion confirmation")
                        Result.failure()
                    } else {
                        Timber.w(e, "Background cloud sync failed")
                        Result.retry()
                    }
                },
            )
    }

    companion object {
        private const val PERIODIC_BACKGROUND_SYNC_KEY = "periodic_background_sync"

        private val prefs = AppPrefs.defaultInstance().profile
        private val enable by prefs.periodicBackgroundSync
        private val interval by prefs.periodicBackgroundSyncInterval

        fun start(context: Context) {
            Timber.i("BackgroundSyncWork scheduled!")
            internalStart(context, ExistingPeriodicWorkPolicy.UPDATE)
        }

        fun forceStart(context: Context) {
            internalStart(context, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE)
        }

        private fun internalStart(
            context: Context,
            policy: ExistingPeriodicWorkPolicy,
        ) {
            // WorkManager is initialized on demand by TrimeApplication (a Configuration.Provider).
            // Calling WorkManager.initialize() here would throw if it is already initialized.
            val instance = WorkManager.getInstance(context)
            if (!enable || prefs.syncBackend.getValue() == SyncBackendType.OFF) {
                instance.cancelUniqueWork(PERIODIC_BACKGROUND_SYNC_KEY)
                Timber.i("BackgroundSyncWork canceled!")
                return
            }
            val constraints =
                Constraints
                    .Builder()
                    .setRequiresBatteryNotLow(true)
                    .setRequiresStorageNotLow(true)
                    .build()

            val workRequest =
                PeriodicWorkRequestBuilder<BackgroundSyncWork>(
                    interval.toLong(),
                    TimeUnit.MINUTES,
                    5,
                    TimeUnit.MINUTES,
                ).setConstraints(constraints)
                    .build()
            instance.enqueueUniquePeriodicWork(
                PERIODIC_BACKGROUND_SYNC_KEY,
                policy,
                workRequest,
            )
        }
    }
}
