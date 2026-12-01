package com.anod.appwatcher.autoinstall

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import androidx.core.content.pm.PackageInfoCompat
import com.anod.appwatcher.database.AppsDatabase
import com.anod.appwatcher.sync.UpdatedApp
import info.anodsplace.applog.AppLog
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

    /**
     * Queues installs for every ticked app whose stored Play version is newer than the installed one.
     * Needed because sync only reports apps whose update was first seen in that very sync; apps that
     * already showed "update available" (restore-device-update / keep-device-update) never show up there.
     */
    suspend fun enqueuePending(context: Context, database: AppsDatabase) {
        val store = AutoInstallStore(context)
        val enabled = store.all()
        if (enabled.isEmpty()) return
        val workManager = WorkManager.getInstance(context)
        val table = database.apps()
        table.loadPackages(false)
            .filter { it.packageName in enabled }
            .forEach { pair ->
                val app = table.loadAppRow(pair.rowId) ?: return@forEach
                val installed = try {
                    PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(app.packageName, 0)).toInt()
                } catch (e: Exception) {
                    return@forEach
                }
                if (app.versionNumber <= installed) return@forEach
                AppLog.i("Queue auto-install ${app.packageName}: installed $installed -> ${app.versionNumber}", "AutoInstall")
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
                workManager.enqueueUniqueWork("auto-install-${app.packageName}", ExistingWorkPolicy.KEEP, request)
            }
    }
}
