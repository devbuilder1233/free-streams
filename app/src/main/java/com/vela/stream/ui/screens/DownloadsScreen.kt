package com.vela.stream.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.vela.stream.download.DownloadRecord
import com.vela.stream.download.DownloadStatus
import com.vela.stream.ui.VelaViewModel
import com.vela.stream.ui.components.EmptyState

@Composable
fun DownloadsScreen(vm: VelaViewModel, isTv: Boolean) {
    val container = vm.container
    val records by container.downloads.records.collectAsStateWithLifecycle()
    val sorted = remember(records) {
        records.sortedWith(
            compareBy<DownloadRecord> {
                when (it.status) {
                    DownloadStatus.DOWNLOADING -> 0
                    DownloadStatus.QUEUED -> 1
                    DownloadStatus.COMPLETED -> 2
                    DownloadStatus.FAILED -> 3
                    DownloadStatus.CANCELED -> 4
                }
            }.thenByDescending { it.createdAt }
        )
    }
    val active = sorted.count { it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED }
    val completed = sorted.count { it.status == DownloadStatus.COMPLETED }
    val removable = sorted.count {
        it.status == DownloadStatus.COMPLETED || it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELED
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Downloads", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    buildString {
                        append("$completed completed")
                        if (active > 0) append(" · $active in progress")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (removable > 0) {
                TextButton(onClick = { container.downloads.clearFinished() }) { Text("Clear finished") }
            }
        }

        if (sorted.isEmpty()) {
            EmptyState(
                title = "No downloads yet",
                message = "Open a movie or episode, pick a source and tap Download to save it for offline viewing. DASH and live streams cannot be downloaded."
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(sorted, key = { it.id }) { record ->
                    DownloadRow(
                        record = record,
                        onPlay = { vm.playDownloaded(record) },
                        onCancel = { vm.cancelDownload(record.id) },
                        onRetry = { vm.retryDownload(record.id) },
                        onDelete = { vm.deleteDownload(record.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadRow(
    record: DownloadRecord,
    onPlay: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                modifier = Modifier
                    .width(60.dp)
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                if (!record.poster.isNullOrBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(context).data(record.poster).crossfade(true).build(),
                        contentDescription = record.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    record.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!record.subtitle.isNullOrBlank()) {
                    Text(
                        record.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val (label, color) = when (record.status) {
                        DownloadStatus.QUEUED -> "Queued" to MaterialTheme.colorScheme.onSurfaceVariant
                        DownloadStatus.DOWNLOADING -> "Downloading" to MaterialTheme.colorScheme.primary
                        DownloadStatus.COMPLETED -> "Downloaded · ready offline" to MaterialTheme.colorScheme.secondary
                        DownloadStatus.FAILED -> "Failed" to MaterialTheme.colorScheme.error
                        DownloadStatus.CANCELED -> "Canceled" to MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Text(label, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Medium)
                    if (record.source.quality.isNotBlank() && record.source.quality != "Auto") {
                        Text(
                            "· ${record.source.quality}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (record.status == DownloadStatus.DOWNLOADING || record.status == DownloadStatus.QUEUED) {
                    Spacer(Modifier.height(6.dp))
                    val indeterminate = record.bytesTotal <= 0 || record.source.type == com.vela.stream.core.StreamType.HLS
                    if (indeterminate) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(4.dp))
                    } else {
                        LinearProgressIndicator(
                            progress = { record.progressFraction },
                            modifier = Modifier.fillMaxWidth().height(4.dp),
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        buildString {
                            if (record.bytesDone > 0) append(formatBytes(record.bytesDone))
                            if (record.bytesTotal > 0) {
                                append(" / ")
                                append(formatBytes(record.bytesTotal))
                                append(" · ${(record.progressFraction * 100).toInt()}%")
                            }
                        }.ifBlank { "Preparing…" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (record.status == DownloadStatus.COMPLETED && record.subtitles.isNotEmpty()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        "${record.subtitles.size} subtitle${if (record.subtitles.size == 1) "" else "s"} saved",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (record.status == DownloadStatus.FAILED && !record.error.isNullOrBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        record.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            when (record.status) {
                DownloadStatus.COMPLETED -> if (record.playable) {
                    Button(onClick = onPlay, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Play offline")
                    }
                }
                DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED -> {
                    OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text("Cancel") }
                }
                DownloadStatus.FAILED, DownloadStatus.CANCELED -> {
                    Button(onClick = onRetry, modifier = Modifier.weight(1f)) { Text("Retry") }
                }
            }
            if (record.status == DownloadStatus.COMPLETED ||
                record.status == DownloadStatus.FAILED ||
                record.status == DownloadStatus.CANCELED
            ) {
                TextButton(onClick = onDelete) {
                    Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Delete")
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "%.0f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024) return "%.1f MB".format(mb)
    return "%.2f GB".format(mb / 1024.0)
}
