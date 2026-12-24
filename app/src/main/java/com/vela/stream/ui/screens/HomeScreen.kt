package com.vela.stream.ui.screens

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.vela.stream.core.HistoryEntry
import com.vela.stream.core.MediaItem
import com.vela.stream.ui.HomeState
import com.vela.stream.ui.Screen
import com.vela.stream.ui.VelaViewModel
import com.vela.stream.ui.components.EmptyState
import com.vela.stream.ui.components.ErrorState
import com.vela.stream.ui.components.HorizontalMediaRow
import com.vela.stream.ui.components.LoadingBox
import com.vela.stream.ui.components.MediaCard
import com.vela.stream.ui.components.SectionHeader

@Composable
fun HomeScreen(vm: VelaViewModel, isTv: Boolean) {
    val container = vm.container
    val providers by container.providers.collectAsStateWithLifecycle()
    val history by container.library.history.collectAsStateWithLifecycle()
    val watchlist by container.library.watchlist.collectAsStateWithLifecycle()
    val parental by container.parental.state.collectAsStateWithLifecycle()

    LaunchedEffect(providers, parental.config) { vm.ensureHome() }

    val continueList = remember(history, parental) {
        history.filter { !it.finished && it.positionMs > 3000 }
            .sortedByDescending { it.updatedAt }
            .filter { container.filterItems(listOf(it.item)).isNotEmpty() }
            .distinctBy { it.item.key }
            .take(20)
    }
    val filteredWatchlist = remember(watchlist, parental) { container.filterItems(watchlist) }
    var homeProviderFilter by remember { mutableStateOf<String?>(null) }
    val homeSections = (vm.homeState as? HomeState.Loaded)?.sections.orEmpty()
    val homeProviders = remember(homeSections) {
        homeSections.map { it.providerId to it.providerName }.distinctBy { it.first }
    }
    val cardWidth: Dp = if (isTv) 148.dp else 124.dp

    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Free Stream", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Movies & shows from your providers",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { vm.refreshHome() }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh home")
                }
            }
        }

        if (continueList.isNotEmpty()) {
            item { SectionHeader("Continue Watching") }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(continueList, key = { it.entryKey }) { entry ->
                        ContinueWatchingCard(entry, width = cardWidth) { vm.openDetail(entry.item) }
                    }
                }
            }
        }

        if (filteredWatchlist.isNotEmpty()) {
            item {
                SectionHeader("My List", onViewAll = {
                    vm.navigate(Screen.Collection("My List", filteredWatchlist))
                })
            }
            item {
                HorizontalMediaRow(
                    items = filteredWatchlist,
                    onItemClick = { vm.openDetail(it) },
                    cardWidth = cardWidth
                )
            }
        }

        when (val state = vm.homeState) {
            is HomeState.Loading -> item { LoadingBox(label = "Loading providers…") }
            is HomeState.Loaded -> {
                if (state.sections.isEmpty()) {
                    item {
                        EmptyState(
                            title = if (state.errors.isNotEmpty()) "Providers did not respond" else "No content yet",
                            message = if (state.errors.isNotEmpty()) state.errors.joinToString("\n")
                            else "Your enabled providers returned no home page sections. Try refreshing, or add a repository with extensions in Settings → Extensions & Repositories.",
                            actionLabel = "Refresh",
                            onAction = { vm.refreshHome() }
                        )
                    }
                    if (state.errors.isNotEmpty()) {
                        item { ErrorState(message = state.errors.joinToString("\n"), onRetry = { vm.refreshHome() }) }
                    }
                } else {
                    if (state.errors.isNotEmpty()) {
                        item {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                                state.errors.forEach { err ->
                                    Text("⚠ $err", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                    val activeProvider = homeProviderFilter?.takeIf { id -> homeProviders.any { it.first == id } }
                    if (homeProviders.size > 1) {
                        item(key = "home_provider_filter") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilterChip(
                                    selected = activeProvider == null,
                                    onClick = { homeProviderFilter = null },
                                    label = { Text("All providers") }
                                )
                                homeProviders.forEach { (id, name) ->
                                    FilterChip(
                                        selected = activeProvider == id,
                                        onClick = { homeProviderFilter = if (activeProvider == id) null else id },
                                        label = { Text(name) }
                                    )
                                }
                            }
                        }
                    }
                    state.sections.filter { activeProvider == null || it.providerId == activeProvider }.forEach { section ->
                        item(key = "header_${section.providerId}_${section.title}") {
                            SectionHeader(section.title, onViewAll = {
                                vm.navigate(Screen.Collection(section.title, section.items))
                            })
                        }
                        item(key = "row_${section.providerId}_${section.title}") {
                            HorizontalMediaRow(
                                items = section.items,
                                onItemClick = { vm.openDetail(it) },
                                cardWidth = cardWidth
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContinueWatchingCard(entry: HistoryEntry, width: Dp, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .width(width)
            .graphicsLayer {
                val scale = if (focused) 1.06f else 1f
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(12.dp))
            .border(if (focused) 2.dp else 0.dp, if (focused) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(12.dp))
            .clickable(interactionSource = interaction, indication = LocalIndication.current, onClick = onClick)
            .padding(3.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(9.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            if (!entry.item.poster.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context).data(entry.item.poster).crossfade(true).build(),
                    contentDescription = entry.item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    Icons.Filled.Movie,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center).size(40.dp)
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(28.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
            )
            Text(
                "${(entry.progressFraction * 100).toInt()}%",
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
            )
            LinearProgressIndicator(
                progress = { entry.progressFraction },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp),
                trackColor = Color(0x66000000)
            )
        }
        Spacer(Modifier.height(5.dp))
        Text(entry.item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (entry.episode != null) {
            Text(
                entry.episode.label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun CollectionScreen(vm: VelaViewModel, title: String, items: List<MediaItem>, isTv: Boolean) {
    val container = vm.container
    val parental by container.parental.state.collectAsStateWithLifecycle()
    val filtered = remember(items, parental) { container.filterItems(items) }
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            TextButton(onClick = { vm.back() }) { Text("← Back") }
        }
        if (filtered.isEmpty()) {
            EmptyState("Nothing here", "No titles are available in this collection.")
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = if (isTv) 148.dp else 108.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filtered, key = { it.key + it.providerId }) { item ->
                    MediaCard(
                        item = item,
                        onClick = { vm.openDetail(item) },
                        width = Dp.Unspecified,
                        showProvider = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
