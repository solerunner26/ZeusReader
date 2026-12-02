package com.solerunner26.zeusreader.data

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.solerunner26.zeusreader.data.local.PassageDao
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * Periodically hard-deletes soft-deleted passages and folders older than 30 days.
 *
 * Uses the Hilt-provided singleton [PassageDao] (the app's one database, with
 * all migrations). The previous implementation built its own Room instance,
 * omitted MIGRATION_8_9, and — because schedule() was never called — never ran.
 */
@HiltWorker
class PassageCleanupWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val passageDao: PassageDao
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val cutoff = System.currentTimeMillis() - RETENTION_MS
        passageDao.hardDeleteExpiredPassages(cutoff)
        passageDao.hardDeleteExpiredFolders(cutoff)
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "zeus_passage_cleanup_30d"
        private const val RETENTION_MS = 30L * 24L * 60L * 60L * 1000L

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<PassageCleanupWorker>(1, TimeUnit.DAYS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
