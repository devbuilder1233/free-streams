package com.vela.stream.core

import android.content.Context
import android.net.Uri
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.vela.stream.download.DownloadEngine
import com.vela.stream.download.DownloadRecord
import com.vela.stream.download.DownloadStatus
import com.vela.stream.download.DownloadStore
import com.vela.stream.download.DownloadWorker
import com.vela.stream.parental.ParentalManager
import com.vela.stream.provider.ArchiveProvider
import com.vela.stream.provider.MediaProvider
import com.vela.stream.provider.cs.CloudStreamRuntime
import com.vela.stream.provider.cs.ExtensionMeta
import com.vela.stream.provider.cs.RepoManager
import com.vela.stream.subtitle.SubtitleManager
import com.vela.stream.update.UpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

class AppContainer(private val context: Context) {
    val json = VelaJson
    val prefs = Prefs(context)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    val library = LibraryStore(prefs)
    val parental = ParentalManager(prefs)
    val archive = ArchiveProvider(http, json)
    val repos = RepoManager(http, json, prefs)
    val runtime = CloudStreamRuntime(context, prefs, http, json)
    val subtitles = SubtitleManager(context.cacheDir, http, prefs)
    val downloads = DownloadStore(context, prefs)
    val engine = DownloadEngine(context, http)
    val updates = UpdateManager(context, http, prefs)

    private val _providers = MutableStateFlow<List<MediaProvider>>(listOf(archive))
    val providers: StateFlow<List<MediaProvider>> = _providers

    init {
        runtime.attachCatalogProvider { repos.catalog.value }
        scope.launch {
            runtime.providers.collect { extProviders ->
                _providers.value = listOf(archive) + extProviders
            }
        }
        scope.launch { runtime.reload() }
    }

    fun provider(id: String): MediaProvider? = _providers.value.firstOrNull { it.id == id }

    fun filterItems(items: List<MediaItem>): List<MediaItem> {
        if (!parental.state.value.config.enabled) return items
        return items.filter { item ->
            val p = provider(item.providerId)
            !parental.isProviderBlocked(item.providerId) && parental.isItemAllowed(item, p?.isAdult == true)
        }
    }

    fun filterProviders(list: List<MediaProvider>): List<MediaProvider> =
        list.filter { !parental.isProviderBlocked(it.id) && !(parental.state.value.config.enabled && parental.state.value.config.hideAdult && it.isAdult) }

    suspend fun loadDetails(item: MediaItem): MediaDetails {
        val p = provider(item.providerId) ?: throw IllegalStateException("Provider is not available (extension disabled or removed)")
        val details = p.details(item)
        if (parental.state.value.config.enabled && !parental.isItemAllowed(details.item, p.isAdult, details.genres, details.contentRating)) {
            throw IllegalStateException("This title is hidden by parental controls")
        }
        return details.copy(
            recommendations = filterItems(details.recommendations),
            episodes = details.episodes
        )
    }

    suspend fun loadStreams(item: MediaItem, episode: EpisodeItem?): StreamResult {
        val p = provider(item.providerId) ?: throw IllegalStateException("Provider is not available (extension disabled or removed)")
        return p.streams(item, episode)
    }

    suspend fun resolveNext(item: MediaItem, episode: EpisodeItem): Pair<StreamSource, List<SubtitleCandidate>>? {
        val result = runCatching { loadStreams(item, episode) }.getOrNull() ?: return null
        val source = pickBestSource(result.sources) ?: return null
        return source to result.subtitles
    }

    fun pickBestSource(sources: List<StreamSource>): StreamSource? {
        if (sources.isEmpty()) return null
        val nonDash = sources.filter { it.type != StreamType.DASH }
        val pool = nonDash.ifEmpty { sources }
        return pool.maxByOrNull { it.qualityValue }
    }

    // ---- Downloads ----

    private fun workName(id: String) = "download_$id"

    fun startDownload(
        item: MediaItem,
        episode: EpisodeItem?,
        source: StreamSource,
        subtitles: List<SubtitleCandidate>,
        titleOverride: String? = null
    ): DownloadRecord {
        val episodeData = episode?.data
        val id = DownloadStore.downloadId(item.key, episodeData, source.url)
        val existing = downloads.get(id)
        if (existing != null && existing.status == DownloadStatus.COMPLETED && existing.localPath != null) {
            return existing
        }
        val record = DownloadRecord(
            id = id,
            mediaKey = item.key,
            providerId = item.providerId,
            title = titleOverride ?: item.title,
            subtitle = episode?.label ?: source.quality.takeIf { it.isNotBlank() && it != "Auto" },
            poster = item.poster,
            item = item,
            episode = episode,
            source = source,
            subtitleCandidates = subtitles,
            status = DownloadStatus.QUEUED,
            createdAt = existing?.createdAt ?: System.currentTimeMillis()
        )
        downloads.upsert(record)
        enqueueDownload(id)
        return record
    }

    private fun enqueueDownload(id: String) {
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_DOWNLOAD_ID to id))
            .addTag("vela_download")
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(workName(id), ExistingWorkPolicy.REPLACE, request)
    }

    fun cancelDownload(id: String) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(id))
        downloads.update(id) { if (it.status == DownloadStatus.COMPLETED) it else it.copy(status = DownloadStatus.CANCELED) }
    }

    fun retryDownload(id: String) {
        val rec = downloads.get(id) ?: return
        downloads.update(id) { it.copy(status = DownloadStatus.QUEUED, error = null, bytesDone = 0, bytesTotal = 0, completedAt = null) }
        if (rec.source.type == StreamType.HLS) {
            runCatching { DownloadStore.downloadDir(context, id).deleteRecursively() }
        }
        enqueueDownload(id)
    }

    fun deleteDownload(id: String) {
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(workName(id)) }
        downloads.remove(id)
    }

    fun playRequestForDownload(record: DownloadRecord): PlayRequest {
        val path = record.localPath ?: error("Download is not complete")
        val isHls = record.isHls || path.endsWith(".m3u8", ignoreCase = true)
        val source = StreamSource(
            url = Uri.fromFile(File(path)).toString(),
            headers = emptyMap(),
            quality = record.source.quality,
            qualityValue = record.source.qualityValue,
            sourceName = record.source.sourceName.ifBlank { "Downloaded" },
            type = if (isHls) StreamType.HLS else StreamType.VIDEO
        )
        return PlayRequest(
            item = record.item,
            episode = record.episode,
            episodes = emptyList(),
            episodeIndex = -1,
            source = source,
            subtitles = record.subtitles,
            title = record.title,
            subtitle = record.subtitle,
            startPositionMs = library.progressFor(record.item, record.episode)
        )
    }

    fun extensionMetaFor(id: String): ExtensionMeta? = repos.catalog.value.firstOrNull { it.id == id }

    fun context(): Context = context
}
