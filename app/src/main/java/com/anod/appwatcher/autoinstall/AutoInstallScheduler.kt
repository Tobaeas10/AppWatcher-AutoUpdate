package com.anod.appwatcher.autoinstall

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.anod.appwatcher.sync.UpdatedApp
import java.util.concurrent.TimeUnit

object AutoInstallScheduler {
    fun enqueue(context: Context, updates: List<UpdatedApp>) {
        val store = AutoInstallStore(context)
        val workManager = WorkManager.getInstance(context)
        updates
            .filter { it.canUpdateOnDevice && it.versionNumber > it.installedVersionCode }
            .filter { store.isEnabled(it.packageName) }
            .forEach { app ->
                val request = OneTimeWorkRequestBuilder<AutoInstallWorker>()
                    .setInputData(
                        workDataOf(
                            AutoInstallWorker.KEY_PACKAGE to app.packageName,
                            AutoInstallWorker.KEY_VERSION to app.versionNumber
                        )
                    )
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.UNMETERED)
                            .setRequiresBatteryNotLow(true)
                            .build()
                    )
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                    .build()
                workManager.enqueueUniqueWork("auto-install-${app.packageName}", ExistingWorkPolicy.REPLACE, request)
            }
    }
}
