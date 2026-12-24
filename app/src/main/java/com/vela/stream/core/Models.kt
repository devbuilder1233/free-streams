package com.vela.stream.core

import kotlinx.serialization.Serializable

@Serializable
enum class MediaType { MOVIE, SERIES, ANIME, LIVE, OTHER }

@Serializable
data class MediaItem(
    val key: String,
    val providerId: String,
    val nativeId: String,
    val title: String,
    val poster: String? = null,
    val posterHeaders: Map<String, String> = emptyMap(),
    val year: Int? = null,
    val type: MediaType = MediaType.MOVIE,
    val providerName: String = "",
    val rating: Double? = null
) {
    val isSeries: Boolean get() = type == MediaType.SERIES || type == MediaType.ANIME
}

@Serializable
data class CastMember(val name: String, val role: String? = null, val image: String? = null)

@Serializable
data class EpisodeItem(
    val data: String,
    val name: String,
    val season: Int? = null,
    val episode: Int? = null,
    val description: String? = null,
    val poster: String? = null,
    val aired: String? = null
) {
    val label: String
        get() = buildString {
            if (season != null) append("S").append(season.toString().padStart(2, '0'))
            if (episode != null) {
                if (isNotEmpty()) append(" ")
                append("E").append(episode.toString().padStart(2, '0'))
            }
            if (isNotEmpty()) append(" · ")
            append(name)
        }
}

@Serializable
enum class StreamType { VIDEO, HLS, DASH }

@Serializable
data class StreamSource(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val quality: String = "Auto",
    val qualityValue: Int = 0,
    val sourceName: String = "",
    val type: StreamType = StreamType.VIDEO
)

@Serializable
data class SubtitleCandidate(
    val url: String,
    val lang: String,
    val label: String = "",
    val headers: Map<String, String> = emptyMap(),
    val source: String = ""
)

@Serializable
data class MediaDetails(
    val item: MediaItem,
    val overview: String? = null,
    val genres: List<String> = emptyList(),
    val year: Int? = null,
    val rating: Double? = null,
    val duration: Int? = null,
    val contentRating: String? = null,
    val cast: List<CastMember> = emptyList(),
    val backdrop: String? = null,
    val logo: String? = null,
    val episodes: List<EpisodeItem> = emptyList(),
    val recommendations: List<MediaItem> = emptyList(),
    val trailerUrl: String? = null,
    val status: String? = null
)

data class HomeSection(val name: String, val items: List<MediaItem>)

data class StreamResult(
    val sources: List<StreamSource> = emptyList(),
    val subtitles: List<SubtitleCandidate> = emptyList()
)

@Serializable
data class HistoryEntry(
    val item: MediaItem,
    val episode: EpisodeItem? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAt: Long = 0L
) {
    val entryKey: String get() = item.key + "|" + (episode?.data ?: "")
    val progressFraction: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val finished: Boolean get() = durationMs > 0 && positionMs >= durationMs - 15000
}

@Serializable
data class PlayRequest(
    val item: MediaItem,
    val episode: EpisodeItem? = null,
    val episodes: List<EpisodeItem> = emptyList(),
    val episodeIndex: Int = -1,
    val source: StreamSource,
    val sources: List<StreamSource> = emptyList(),
    val subtitles: List<SubtitleCandidate> = emptyList(),
    val title: String,
    val subtitle: String? = null,
    val startPositionMs: Long = 0L
)
