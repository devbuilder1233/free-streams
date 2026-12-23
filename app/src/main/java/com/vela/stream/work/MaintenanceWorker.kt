package com.vela.stream.work

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.vela.stream.VelaApp
import com.vela.stream.download.DownloadNotifications
import com.vela.stream.update.UpdateUiState
import java.util.concurrent.TimeUnit

class MaintenanceWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as VelaApp).container
        runCatching { DownloadNotifications.ensureChannels(applicationContext) }
        val settings = container.prefs.settings.value

        if (settings.autoUpdateExtensions) {
            runCatching { container.repos.refreshAll() }
            val updated = runCatching { container.runtime.updateAll() }.getOrDefault(0)
            if (updated > 0) notify("Extensions updated", "$updated extension(s) were updated automatically.")
        }

        if (settings.autoCheckAppUpdates && container.updates.isConfigured) {
            when (val state = container.updates.check()) {
                is UpdateUiState.Available -> {
                    if (settings.autoInstallAppUpdates) {
                        val file = container.updates.download(state.manifest)
                        if (file != null) {
                            notify("Free Stream update ready", "Version ${state.manifest.versionName.ifBlank { state.manifest.versionCode.toString() }} was downloaded. Open Free Stream and tap Install to finish.")
                        }
                    } else {
                        notify("Free Stream update available", "Version ${state.manifest.versionName.ifBlank { state.manifest.versionCode.toString() }} is available. Open Free Stream, then Settings → Updates.")
                    }
                }
                is UpdateUiState.Ready -> notify("Free Stream update ready", "An update is downloaded and ready to install. Open Free Stream to install it.")
                else -> Unit
            }
        }
        container.updates.cleanupOld()
        return Result.success()
    }

    private fun notify(title: String, text: String) {
        runCatching {
            val nm = NotificationManagerCompat.from(applicationContext)
            nm.notify(NOTIFY_ID, DownloadNotifications.updateNotification(applicationContext, title, text))
        }
    }

    companion object {
        const val NAME = "vela_maintenance"
        private const val NOTIFY_ID = 9901

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<MaintenanceWorker>(12, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun runNow(context: Context) {
            val request = OneTimeWorkRequestBuilder<MaintenanceWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("${NAME}_now", ExistingWorkPolicy.KEEP, request)
        }
    }
}
