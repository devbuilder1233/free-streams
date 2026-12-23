package com.vela.stream.download

import android.content.Context
import com.vela.stream.core.EpisodeItem
import com.vela.stream.core.MediaItem
import com.vela.stream.core.Prefs
import com.vela.stream.core.StreamSource
import com.vela.stream.core.SubtitleCandidate
import com.vela.stream.core.VelaJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.security.MessageDigest

@Serializable
enum class DownloadStatus { QUEUED, DOWNLOADING, COMPLETED, FAILED, CANCELED }

@Serializable
data class DownloadRecord(
    val id: String,
    val mediaKey: String,
    val providerId: String,
    val title: String,
    val subtitle: String? = null,
    val poster: String? = null,
    val item: MediaItem,
    val episode: EpisodeItem? = null,
    val source: StreamSource,
    val subtitleCandidates: List<SubtitleCandidate> = emptyList(),
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val bytesDone: Long = 0L,
    val bytesTotal: Long = 0L,
    val isHls: Boolean = false,
    val localPath: String? = null,
    val subtitles: List<SubtitleCandidate> = emptyList(),
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null
) {
    val progressFraction: Float
        get() = if (bytesTotal > 0) (bytesDone.toFloat() / bytesTotal.toFloat()).coerceIn(0f, 1f) else 0f
    val playable: Boolean get() = status == DownloadStatus.COMPLETED && !localPath.isNullOrBlank()
}

class DownloadStore(private val context: Context, private val prefs: Prefs) {
    private val serializer = ListSerializer(DownloadRecord.serializer())

    private val _records = MutableStateFlow(load())
    val records: StateFlow<List<DownloadRecord>> = _records

    private fun load(): List<DownloadRecord> {
        val raw = prefs.getString(KEY) ?: return emptyList()
        return runCatching { VelaJson.decodeFromString(serializer, raw) }.getOrElse { emptyList() }
    }

    private fun persist(list: List<DownloadRecord>) {
        prefs.putString(KEY, VelaJson.encodeToString(serializer, list))
        _records.value = list
    }

    fun get(id: String): DownloadRecord? = _records.value.firstOrNull { it.id == id }

    fun upsert(record: DownloadRecord) {
        val list = _records.value.filterNot { it.id == record.id } + record
        persist(list.sortedByDescending { it.createdAt })
    }

    fun update(id: String, transform: (DownloadRecord) -> DownloadRecord) {
        val current = _records.value.firstOrNull { it.id == id } ?: return
        val updated = transform(current)
        persist(_records.value.map { if (it.id == id) updated else it })
    }

    fun remove(id: String) {
        persist(_records.value.filterNot { it.id == id })
        runCatching { downloadDir(context, id).deleteRecursively() }
    }

    fun clearFinished() {
        _records.value.filter { it.status == DownloadStatus.COMPLETED || it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELED }
            .forEach { remove(it.id) }
    }

    companion object {
        private const val KEY = "downloads_v1"

        fun downloadId(mediaKey: String, episodeData: String?, url: String): String {
            val digest = MessageDigest.getInstance("SHA-1")
                .digest("$mediaKey|${episodeData ?: ""}|$url".toByteArray())
            return digest.joinToString("") { "%02x".format(it) }.take(16)
        }

        fun downloadsRoot(context: Context): File {
            val base = context.getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES)?.let { File(it, "downloads") }
                ?: File(context.filesDir, "downloads")
            if (!base.exists()) base.mkdirs()
            return base
        }

        fun downloadDir(context: Context, id: String): File = File(downloadsRoot(context), id)
    }
}
