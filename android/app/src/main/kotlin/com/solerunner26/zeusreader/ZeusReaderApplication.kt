package com.solerunner26.zeusreader

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class ZeusReaderApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    override fun onCreate() {
        super.onCreate()
        // ML Kit starts itself through a content provider, which Android only runs in the main process.
        // The reader lives in ":reader", so without this every translation from the reader failed.
        runCatching { com.google.mlkit.common.sdkinternal.MlKitContext.initializeIfNeeded(this) }
        // Actually schedule the 30-day passage cleanup (it was never enqueued).
        runCatching { com.solerunner26.zeusreader.data.PassageCleanupWorker.schedule(this) }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()
}
