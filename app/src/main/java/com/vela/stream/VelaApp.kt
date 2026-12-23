package com.vela.stream

import android.app.Application
import com.vela.stream.core.AppContainer
import com.vela.stream.download.DownloadNotifications
import com.vela.stream.work.MaintenanceWorker

class VelaApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        runCatching { DownloadNotifications.ensureChannels(this) }
        runCatching { MaintenanceWorker.schedule(this) }
    }
}
