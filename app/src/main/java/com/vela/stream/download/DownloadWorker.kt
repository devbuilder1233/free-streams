package com.vela.stream.download

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.vela.stream.VelaApp
import com.vela.stream.core.AppContainer
import com.vela.stream.core.SubtitleCandidate
import kotlinx.coroutines.CancellationException
import java.io.File

class DownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_DOWNLOAD_ID) ?: return Result.failure()
        val container = (applicationContext as VelaApp).container
        val record = container.downloads.get(id) ?: return Result.failure()
        if (record.status == DownloadStatus.COMPLETED && record.localPath?.let { File(it).exists() } == true) {
            return Result.success()
        }

        runCatching { DownloadNotifications.ensureChannels(applicationContext) }
        val notificationId = id.hashCode() and 0x7FFFFFF
        val initial = DownloadNotifications.downloadNotification(
            applicationContext, record.title, "Preparing download…", null, ongoing = true
        )
        runCatching { setForeground(foregroundInfo(notificationId, initial)) }

        container.downloads.update(id) { it.copy(status = DownloadStatus.DOWNLOADING, error = null) }
        var lastNotify = 0L
        return try {
            val result = container.engine.run(record, container.prefs.settings.value.maxDownloadQuality) { done, total ->
                container.downloads.update(id) { it.copy(bytesDone = done, bytesTotal = maxOf(total, done), isHls = it.source.type == com.vela.stream.core.StreamType.HLS) }
                val now = System.currentTimeMillis()
                if (now - lastNotify > 500L) {
                    lastNotify = now
                    val current = container.downloads.get(id) ?: record
                    val pct = (current.progressFraction * 100).toInt()
                    runCatching { setForeground(foregroundInfo(notificationId, DownloadNotifications.downloadNotification(applicationContext, record.title, "Downloading… $pct%", pct, ongoing = true))) }
                }
            }
            val subs = runCatching { fetchSubtitles(container, record, id) }.getOrElse { emptyList() }
            val isHls = result.localPath.endsWith(".m3u8", ignoreCase = true)
            container.downloads.update(id) {
                it.copy(
                    status = DownloadStatus.COMPLETED,
                    localPath = result.localPath,
                    bytesDone = maxOf(result.bytesDone, 1L),
                    bytesTotal = maxOf(result.bytesTotal, result.bytesDone, 1L),
                    isHls = isHls,
                    subtitles = subs,
                    error = null,
                    completedAt = System.currentTimeMillis()
                )
            }
            val nm = androidx.core.app.NotificationManagerCompat.from(applicationContext)
            runCatching {
                nm.notify(notificationId, DownloadNotifications.downloadNotification(applicationContext, record.title, "Download complete", 100, ongoing = false))
            }
            Result.success()
        } catch (ce: CancellationException) {
            container.downloads.update(id) { it.copy(status = DownloadStatus.CANCELED) }
            throw ce
        } catch (t: Throwable) {
            val message = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
            container.downloads.update(id) { it.copy(status = DownloadStatus.FAILED, error = message) }
            runCatching {
                val nm = androidx.core.app.NotificationManagerCompat.from(applicationContext)
                nm.notify(notificationId, DownloadNotifications.downloadNotification(applicationContext, record.title, "Download failed: $message", 0, ongoing = false))
            }
            Result.failure(workDataOf(KEY_ERROR to message))
        }
    }

    private fun foregroundInfo(id: Int, notification: android.app.Notification): ForegroundInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(id, notification)
        }

    private suspend fun fetchSubtitles(container: AppContainer, record: DownloadRecord, id: String): List<SubtitleCandidate> {
        val settings = container.prefs.settings.value
        if (!settings.autoDownloadSubtitles) return emptyList()
        val manager = container.subtitles
        val preferred = settings.subtitleLang
        val dir = File(DownloadStore.downloadDir(applicationContext, id), "subs").apply { mkdirs() }

        val extPick = record.subtitleCandidates.firstOrNull { manager.langMatches(it.lang, preferred) }
            ?: record.subtitleCandidates.firstOrNull { manager.langMatches(it.label, preferred) }
        val candidate = when {
            extPick != null -> extPick
            manager.hasOnlineSearch -> {
                val season = record.episode?.season
                val episode = record.episode?.episode
                val search = manager.searchOnline(record.item.title, preferred, season, episode)
                val best = search.subtitles.firstOrNull { manager.langMatches(it.language, preferred) } ?: search.subtitles.firstOrNull()
                if (best != null) manager.downloadOnline(best).getOrNull() else null
            }
            else -> null
        } ?: return emptyList()

        val vtt = manager.toLocalVtt(candidate) ?: return emptyList()
        val safeLang = manager.normalizeLang(candidate.lang)
        val target = File(dir, "$safeLang.vtt")
        vtt.copyTo(target, overwrite = true)
        return listOf(
            SubtitleCandidate(
                url = android.net.Uri.fromFile(target).toString(),
                lang = candidate.lang,
                label = manager.langName(safeLang),
                source = candidate.source.ifBlank { "Offline" }
            )
        )
    }

    companion object {
        const val KEY_DOWNLOAD_ID = "download_id"
        const val KEY_ERROR = "error"
    }
}
