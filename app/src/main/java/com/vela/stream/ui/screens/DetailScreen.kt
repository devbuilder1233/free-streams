package com.vela.stream.ui.screens

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.vela.stream.core.CastMember
import com.vela.stream.core.EpisodeItem
import com.vela.stream.core.MediaDetails
import com.vela.stream.core.MediaItem
import com.vela.stream.core.StreamSource
import com.vela.stream.core.StreamType
import com.vela.stream.download.DownloadStatus
import com.vela.stream.ui.DetailUi
import com.vela.stream.ui.StreamUi
import com.vela.stream.ui.VelaViewModel
import com.vela.stream.ui.components.ErrorState
import com.vela.stream.ui.components.HorizontalMediaRow
import com.vela.stream.ui.components.LoadingBox
import com.vela.stream.ui.components.SectionHeader
import com.vela.stream.ui.components.VelaDialog

@Composable
fun DetailScreen(vm: VelaViewModel, item: MediaItem, isTv: Boolean) {
    val container = vm.container
    val detailUi = vm.detailState
    val details = detailUi?.details
    val watchlist by container.library.watchlist.collectAsStateWithLifecycle()
    val history by container.library.history.collectAsStateWithLifecycle()
    val downloads by container.downloads.records.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val inList = watchlist.any { it.key == item.key }

    val episodes = details?.episodes.orEmpty()
    val resumeEpisode = remember(history, details, item.key) {
        val last = history.filter { it.item.key == item.key && it.episode != null && !it.finished }
            .maxByOrNull { it.updatedAt }?.episode
        episodes.firstOrNull { it.data == last?.data } ?: episodes.firstOrNull()
    }
    val seasons = remember(details) { episodes.map { it.season ?: 1 }.distinct().sorted() }
    var selectedSeason by remember(item.key) { mutableStateOf<Int?>(null) }
    val activeSeason = selectedSeason ?: resumeEpisode?.season ?: seasons.firstOrNull()

    fun startPlayback(episode: EpisodeItem?) {
        vm.loadStreams(item, episode)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        item(key = "header") {
            DetailHeader(
                item = item,
                details = details,
                onBack = { vm.back() }
            )
        }

        if (detailUi == null || (detailUi.loading && details == null)) {
            item(key = "loading") { LoadingBox(label = "Loading details…") }
        } else if (detailUi.error != null && details == null) {
            item(key = "error") { ErrorState(message = detailUi.error, onRetry = { vm.retryDetail() }) }
        }

        if (details != null) {
            item(key = "actions") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { startPlayback(if (episodes.isNotEmpty()) resumeEpisode else null) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            val label = when {
                                episodes.isEmpty() -> "Play"
                                resumeEpisode != null && history.any {
                                    it.item.key == item.key && it.episode?.data == resumeEpisode.data && it.positionMs > 5000 && !it.finished
                                } -> "Resume ${resumeEpisode.label}"
                                else -> "Play ${resumeEpisode?.label ?: "first episode"}"
                            }
                            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { container.library.toggleWatchlist(item) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            if (inList) Icons.Filled.Check else Icons.Filled.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (inList) "In My List · tap to remove" else "Add to My List")
                    }
                }
            }

            if (details.genres.isNotEmpty()) {
                item(key = "genres") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        details.genres.forEach { g ->
                            Text(
                                g,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }

            if (!details.overview.isNullOrBlank()) {
                item(key = "overview") {
                    Text(
                        details.overview,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }

            if (details.cast.isNotEmpty()) {
                item(key = "cast_header") { SectionHeader("Cast") }
                item(key = "cast") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(details.cast, key = { it.name + "|" + it.role.orEmpty() }) { member ->
                            CastCard(member)
                        }
                    }
                }
            }

            if (episodes.isNotEmpty()) {
                item(key = "episodes_header") {
                    SectionHeader(if (seasons.size > 1) "Episodes" else "Episodes (${episodes.size})")
                }
                if (seasons.size > 1) {
                    item(key = "seasons") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            seasons.forEach { season ->
                                FilterChip(
                                    selected = activeSeason == season,
                                    onClick = { selectedSeason = season },
                                    label = { Text("Season $season") }
                                )
                            }
                        }
                    }
                }
                val seasonEpisodes = episodes.filter { (it.season ?: 1) == (activeSeason ?: 1) }
                items(seasonEpisodes, key = { "ep_" + it.data }) { ep ->
                    val downloaded = downloads.any {
                        it.status == DownloadStatus.COMPLETED && it.mediaKey == item.key && it.episode?.data == ep.data
                    }
                    EpisodeRow(
                        episode = ep,
                        downloaded = downloaded,
                        isResume = resumeEpisode?.data == ep.data,
                        onClick = { startPlayback(ep) }
                    )
                }
            }

            if (details.recommendations.isNotEmpty()) {
                item(key = "rec_header") { SectionHeader("More like this") }
                item(key = "rec") {
                    HorizontalMediaRow(
                        items = details.recommendations,
                        onItemClick = { vm.openDetail(it) },
                        cardWidth = if (isTv) 148.dp else 124.dp,
                        showProvider = true
                    )
                }
            }

            item(key = "provider") {
                Text(
                    "Provided by ${item.providerName.ifBlank { item.providerId }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp)
                )
            }
        }
    }

    val stream = vm.streamState
    if (stream != null) {
        StreamPickerDialog(
            vm = vm,
            stream = stream,
            details = details,
            onChangeEpisode = { ep -> vm.loadStreams(item, ep) }
        )
    }
}

@Composable
private fun DetailHeader(item: MediaItem, details: MediaDetails?, onBack: () -> Unit) {
    val context = LocalContext.current
    val backdrop = details?.backdrop?.takeIf { it.isNotBlank() } ?: item.poster
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(240.dp)
    ) {
        if (!backdrop.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(context).data(backdrop).crossfade(true).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant))
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0x66000000), Color(0x33000000), Color(0xEE090C14))
                    )
                )
        )
        IconButton(
            onClick = onBack,
            modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
        }
        Row(
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Box(
                modifier = Modifier
                    .width(92.dp)
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                if (!item.poster.isNullOrBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(context).data(item.poster).crossfade(true).build(),
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        Icons.Filled.Movie,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Center).size(36.dp)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                val metaParts = buildList {
                    (details?.year ?: item.year)?.let { add(it.toString()) }
                    add(
                        when (item.type) {
                            com.vela.stream.core.MediaType.SERIES -> "Series"
                            com.vela.stream.core.MediaType.ANIME -> "Anime"
                            com.vela.stream.core.MediaType.LIVE -> "Live"
                            else -> "Movie"
                        }
                    )
                    (details?.rating ?: item.rating)?.let { if (it > 0) add("★ %.1f".format(it)) }
                    details?.contentRating?.takeIf { it.isNotBlank() }?.let { add(it) }
                    details?.status?.takeIf { it.isNotBlank() }?.let { add(it) }
                }
                if (metaParts.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            metaParts.joinToString("  ·  "),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFD7DCEA),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CastCard(member: CastMember) {
    val context = LocalContext.current
    Column(
        modifier = Modifier.width(84.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            if (!member.image.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context).data(member.image).crossfade(true).build(),
                    contentDescription = member.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    member.name.firstOrNull()?.uppercase() ?: "?",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            member.name,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        if (!member.role.isNullOrBlank()) {
            Text(
                member.role,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EpisodeRow(episode: EpisodeItem, downloaded: Boolean, isResume: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
                when {
                    focused -> MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                    else -> MaterialTheme.colorScheme.surfaceContainer
                }
            )
            .border(
                if (focused) 2.dp else 0.dp,
                if (focused) MaterialTheme.colorScheme.primary else Color.Transparent,
                RoundedCornerShape(12.dp)
            )
            .clickable(interactionSource = interaction, indication = LocalIndication.current, onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(width = 44.dp, height = 60.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            val num = episode.episode
            if (num != null) {
                Text("$num", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            } else {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                episode.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!episode.aired.isNullOrBlank()) {
                Text(
                    episode.aired,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!episode.description.isNullOrBlank()) {
                Text(
                    episode.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (downloaded) {
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Filled.Download,
                contentDescription = "Downloaded",
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(20.dp)
            )
        } else if (isResume) {
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Filled.Star,
                contentDescription = "Continue",
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun StreamPickerDialog(
    vm: VelaViewModel,
    stream: StreamUi,
    details: MediaDetails?,
    onChangeEpisode: (EpisodeItem?) -> Unit
) {
    val episode = stream.episode
    VelaDialog(
        title = if (episode != null) "${stream.item.title} · ${episode.label}" else (stream.item.title.ifBlank { "Choose a source" }),
        onDismiss = { vm.closeStreamPicker() }
    ) {
        when {
            stream.loading -> LoadingBox(label = "Finding playable sources…")
            stream.error != null && stream.sources.isEmpty() -> {
                ErrorState(message = stream.error, onRetry = { vm.retryStreams() })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { vm.closeStreamPicker() }) { Text("Close") }
                }
            }
            stream.sources.isEmpty() -> {
                Text(
                    "No playable sources were found.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { vm.closeStreamPicker() }) { Text("Close") }
                }
            }
            else -> {
                Text(
                    "${stream.sources.size} source${if (stream.sources.size == 1) "" else "s"}" +
                        if (stream.subtitles.isNotEmpty()) " · ${stream.subtitles.size} subtitle${if (stream.subtitles.size == 1) "" else "s"}" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    stream.sources.forEach { source ->
                        StreamSourceRow(
                            vm = vm,
                            stream = stream,
                            source = source,
                            details = details,
                            onChangeEpisode = onChangeEpisode
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { vm.closeStreamPicker() }) { Text("Close") }
                }
            }
        }
    }
}

@Composable
private fun StreamSourceRow(
    vm: VelaViewModel,
    stream: StreamUi,
    source: StreamSource,
    details: MediaDetails?,
    onChangeEpisode: (EpisodeItem?) -> Unit
) {
    val container = vm.container
    val downloads by container.downloads.records.collectAsStateWithLifecycle()
    val episode = stream.episode
    val isDownloaded = downloads.any {
        it.status == DownloadStatus.COMPLETED &&
            it.mediaKey == stream.item.key &&
            it.episode?.data == episode?.data &&
            it.source.url == source.url
    }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val episodes = details?.episodes.orEmpty()
    val episodeIndex = if (episode != null) episodes.indexOfFirst { it.data == episode.data } else -1

    fun playNow() {
        vm.closeStreamPicker()
        vm.play(stream.item, episode, source, stream.subtitles, episodes, episodeIndex, stream.sources)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (focused) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                else MaterialTheme.colorScheme.surfaceContainerHigh
            )
            .border(
                if (focused) 2.dp else 0.dp,
                if (focused) MaterialTheme.colorScheme.primary else Color.Transparent,
                RoundedCornerShape(14.dp)
            )
            .clickable(interactionSource = interaction, indication = LocalIndication.current, onClick = { playNow() })
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                source.quality,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                source.sourceName.ifBlank { "Source" },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                when (source.type) {
                    StreamType.HLS -> "HLS"
                    StreamType.DASH -> "DASH"
                    StreamType.VIDEO -> "MP4"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { playNow() }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Play")
            }
            if (isDownloaded) {
                Text(
                    "Downloaded",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            } else if (source.type == StreamType.DASH) {
                Text(
                    "Download not supported for DASH",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
            } else {
                OutlinedButton(
                    onClick = {
                        vm.download(stream.item, episode, source, stream.subtitles)
                        vm.closeStreamPicker()
                    }
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Download")
                }
            }
        }
    }
}
