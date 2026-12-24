package com.vela.stream.ui

import android.app.Application
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vela.stream.VelaApp
import com.vela.stream.core.EpisodeItem
import com.vela.stream.core.MediaDetails
import com.vela.stream.core.MediaItem
import com.vela.stream.core.PlayRequest
import com.vela.stream.core.StreamSource
import com.vela.stream.core.SubtitleCandidate
import com.vela.stream.player.PlayerActivity
import com.vela.stream.provider.cs.ExtensionMeta
import com.vela.stream.update.UpdateUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface Screen {
    data object Home : Screen
    data object Search : Screen
    data object Library : Screen
    data object Downloads : Screen
    data object Settings : Screen
    data object Providers : Screen
    data object Parental : Screen
    data class Detail(val item: MediaItem) : Screen
    data class Collection(val title: String, val items: List<MediaItem>) : Screen
}

data class FeedSection(
    val title: String,
    val providerId: String,
    val providerName: String,
    val items: List<MediaItem>
)

sealed interface HomeState {
    data object Loading : HomeState
    data class Loaded(val sections: List<FeedSection>, val errors: List<String>) : HomeState
}

data class SearchGroup(val providerId: String, val providerName: String, val items: List<MediaItem>)

sealed interface SearchState {
    data object Idle : SearchState
    data object Loading : SearchState
    data class Results(val query: String, val groups: List<SearchGroup>, val errors: List<String>) : SearchState
}

data class StreamUi(
    val item: MediaItem,
    val episode: EpisodeItem?,
    val loading: Boolean = true,
    val sources: List<StreamSource> = emptyList(),
    val subtitles: List<SubtitleCandidate> = emptyList(),
    val error: String? = null
)

data class DetailUi(
    val item: MediaItem,
    val loading: Boolean = true,
    val details: MediaDetails? = null,
    val error: String? = null
)

class VelaViewModel(app: Application) : AndroidViewModel(app) {
    val container get() = (getApplication<Application>() as VelaApp).container

    // ---- Navigation ----
    val backStack = mutableStateListOf<Screen>(Screen.Home)
    val currentScreen: Screen get() = backStack.last()

    fun navigate(screen: Screen) {
        backStack.add(screen)
    }

    fun selectTab(screen: Screen) {
        if (screen == Screen.Settings && needsPin()) {
            requirePin("Settings", "Enter your parental PIN to open Settings") { selectTabNoGate(Screen.Settings) }
            return
        }
        selectTabNoGate(screen)
    }

    private fun selectTabNoGate(screen: Screen) {
        backStack.clear()
        backStack.add(screen)
    }

    fun back(): Boolean {
        if (backStack.size > 1) {
            val popped = backStack.removeAt(backStack.lastIndex)
            when (popped) {
                is Screen.Detail -> { detailState = null; closeStreamPicker() }
                else -> Unit
            }
            return true
        }
        if (currentScreen != Screen.Home) {
            selectTabNoGate(Screen.Home)
            return true
        }
        return false
    }

    fun goHome() = selectTabNoGate(Screen.Home)

    // ---- Messages ----
    var uiMessage by mutableStateOf<String?>(null)
    fun showMessage(msg: String) { uiMessage = msg }
    fun consumeMessage(msg: String?) { if (uiMessage == msg) uiMessage = null }

    // ---- PIN gating ----
    var pinPromptVisible by mutableStateOf(false)
    var pinPromptTitle by mutableStateOf("Parental PIN")
    var pinPromptSubtitle by mutableStateOf<String?>(null)
    private var pendingGate: (() -> Unit)? = null

    fun needsPin(): Boolean {
        val s = container.parental.state.value
        return s.pinSet && s.config.enabled
    }

    fun requirePin(title: String, subtitle: String?, onSuccess: () -> Unit) {
        val s = container.parental.state.value
        if (!s.pinSet || s.unlocked || !s.config.enabled) {
            onSuccess()
            return
        }
        pinPromptTitle = title
        pinPromptSubtitle = subtitle
        pendingGate = onSuccess
        pinPromptVisible = true
    }

    fun dismissPinPrompt() {
        pinPromptVisible = false
        pendingGate = null
    }

    fun submitPin(pin: String): Boolean {
        if (!container.parental.verifyPin(pin)) return false
        container.parental.unlock()
        pinPromptVisible = false
        val action = pendingGate
        pendingGate = null
        action?.invoke()
        return true
    }

    // ---- Home ----
    var homeState by mutableStateOf<HomeState>(HomeState.Loading)
    private var homeLoadedAt = 0L
    private var homeProviderSignature = ""
    private var homeJob: Job? = null

    fun ensureHome(force: Boolean = false) {
        val allowedNow = container.filterProviders(container.providers.value)
        val signature = allowedNow.joinToString("|") { it.id }
        val providersChanged = signature != homeProviderSignature
        if (!force && !providersChanged && homeState is HomeState.Loaded && System.currentTimeMillis() - homeLoadedAt < 5 * 60_000L) return
        if (homeJob?.isActive == true) {
            if (!force && !providersChanged) return
            homeJob?.cancel()
        }
        homeJob = viewModelScope.launch {
            if (force || providersChanged) homeState = HomeState.Loading
            val sections = mutableListOf<FeedSection>()
            val errors = mutableListOf<String>()
            coroutineScope {
                val jobs = allowedNow.map { p ->
                    async(Dispatchers.IO) {
                        val res = runCatching { p.home() }
                        Triple(p, res.getOrNull(), res.exceptionOrNull())
                    }
                }
                for (job in jobs) {
                    val (p, res, err) = job.await()
                    if (res != null) {
                        for (sec in res) {
                            val items = container.filterItems(sec.items)
                            if (items.isNotEmpty()) {
                                sections += FeedSection(sec.name.ifBlank { p.name }, p.id, p.name, items)
                            }
                        }
                    } else if (err != null) {
                        errors += "${p.name}: ${err.message ?: err.javaClass.simpleName}"
                    }
                }
            }
            homeLoadedAt = System.currentTimeMillis()
            homeProviderSignature = signature
            homeState = HomeState.Loaded(sections, errors)
        }
    }

    fun refreshHome() = ensureHome(force = true)

    // ---- Search ----
    var searchQuery by mutableStateOf("")
    val selectedSearchProviders = mutableStateListOf<String>()
    var searchState by mutableStateOf<SearchState>(SearchState.Idle)
    var recentSearches by mutableStateOf(loadRecentSearches())
    private var searchJob: Job? = null

    private fun loadRecentSearches(): List<String> =
        container.prefs.getString(KEY_RECENT_SEARCHES).orEmpty().split('\n').filter { it.isNotBlank() }.take(12)

    private fun saveRecentSearches(list: List<String>) {
        container.prefs.putString(KEY_RECENT_SEARCHES, list.joinToString("\n"))
        recentSearches = list
    }

    fun runSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        searchQuery = q
        val updated = listOf(q) + recentSearches.filterNot { it.equals(q, ignoreCase = true) }
        saveRecentSearches(updated.take(12))
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            searchState = SearchState.Loading
            val allowed = container.filterProviders(container.providers.value)
            val chosen = if (selectedSearchProviders.isEmpty()) allowed else allowed.filter { it.id in selectedSearchProviders }
            val groups = mutableListOf<SearchGroup>()
            val errors = mutableListOf<String>()
            coroutineScope {
                val jobs = chosen.map { p ->
                    async(Dispatchers.IO) {
                        val res = runCatching { p.search(q) }
                        Triple(p, res.getOrNull(), res.exceptionOrNull())
                    }
                }
                for (job in jobs) {
                    val (p, res, err) = job.await()
                    if (res != null) {
                        val items = container.filterItems(res)
                        if (items.isNotEmpty()) groups += SearchGroup(p.id, p.name, items)
                    } else if (err != null) {
                        errors += "${p.name}: ${err.message ?: err.javaClass.simpleName}"
                    }
                }
            }
            searchState = SearchState.Results(q, groups, errors)
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        searchState = SearchState.Idle
        searchQuery = ""
    }

    // ---- Detail ----
    var detailState by mutableStateOf<DetailUi?>(null)
    private var detailJob: Job? = null

    fun openDetail(item: MediaItem) {
        val current = currentScreen
        if (current is Screen.Detail) {
            if (current.item.key != item.key) backStack[backStack.lastIndex] = Screen.Detail(item)
        } else {
            navigate(Screen.Detail(item))
        }
        loadDetail(item)
    }

    private fun loadDetail(item: MediaItem) {
        detailJob?.cancel()
        detailState = DetailUi(item, loading = true)
        detailJob = viewModelScope.launch {
            val res = runCatching { withContext(Dispatchers.IO) { container.loadDetails(item) } }
            res.onSuccess { d -> detailState = detailState?.copy(loading = false, details = d, error = null) }
                .onFailure { e -> detailState = detailState?.copy(loading = false, error = e.message ?: "Failed to load details") }
        }
    }

    fun retryDetail() {
        detailState?.let { loadDetail(it.item) }
    }

    // ---- Streams ----
    var streamState by mutableStateOf<StreamUi?>(null)
    private var streamJob: Job? = null

    fun loadStreams(item: MediaItem, episode: EpisodeItem?) {
        streamJob?.cancel()
        streamState = StreamUi(item, episode, loading = true)
        streamJob = viewModelScope.launch {
            val res = runCatching { withContext(Dispatchers.IO) { container.loadStreams(item, episode) } }
            res.onSuccess { r ->
                streamState = streamState?.copy(
                    loading = false,
                    sources = r.sources,
                    subtitles = r.subtitles,
                    error = if (r.sources.isEmpty()) "No playable sources were found for this title" else null
                )
            }.onFailure { e ->
                streamState = streamState?.copy(loading = false, error = e.message ?: "Failed to load streams")
            }
        }
    }

    fun retryStreams() {
        streamState?.let { loadStreams(it.item, it.episode) }
    }

    fun closeStreamPicker() {
        streamJob?.cancel()
        streamState = null
    }

    // ---- Playback ----
    fun play(
        item: MediaItem,
        episode: EpisodeItem?,
        source: StreamSource,
        subtitles: List<SubtitleCandidate>,
        episodes: List<EpisodeItem> = emptyList(),
        episodeIndex: Int = -1,
        sources: List<StreamSource> = emptyList()
    ) {
        val ctx = getApplication<Application>()
        val start = container.library.progressFor(item, episode)
        val req = PlayRequest(
            item = item,
            episode = episode,
            episodes = episodes,
            episodeIndex = episodeIndex,
            source = source,
            sources = sources.ifEmpty { listOf(source) },
            subtitles = subtitles,
            title = item.title,
            subtitle = episode?.label ?: source.quality.takeIf { it.isNotBlank() && it != "Auto" },
            startPositionMs = start
        )
        runCatching {
            ctx.startActivity(PlayerActivity.createIntent(ctx, req).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { showMessage("No video player available") }
    }

    fun playDownloaded(record: com.vela.stream.download.DownloadRecord) {
        if (!record.playable) return
        val ctx = getApplication<Application>()
        val req = container.playRequestForDownload(record)
        runCatching {
            ctx.startActivity(PlayerActivity.createIntent(ctx, req).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { showMessage("No video player available") }
    }

    // ---- Downloads ----
    fun download(item: MediaItem, episode: EpisodeItem?, source: StreamSource, subtitles: List<SubtitleCandidate>) {
        if (source.type == com.vela.stream.core.StreamType.DASH) {
            showMessage("DASH sources cannot be downloaded offline. Pick an HLS or MP4 source.")
            return
        }
        container.startDownload(item, episode, source, subtitles)
        showMessage("Download started: ${item.title}${episode?.let { " · " + it.label } ?: ""}")
    }

    fun cancelDownload(id: String) {
        container.cancelDownload(id)
        showMessage("Download canceled")
    }

    fun retryDownload(id: String) {
        container.retryDownload(id)
        showMessage("Retrying download")
    }

    fun deleteDownload(id: String) {
        container.deleteDownload(id)
        showMessage("Download deleted")
    }

    // ---- Extensions / repositories ----
    fun refreshCatalog() {
        viewModelScope.launch { container.repos.refreshAll() }
    }

    fun installExtension(meta: ExtensionMeta) {
        viewModelScope.launch {
            showMessage("Installing ${meta.name}…")
            val res = container.runtime.install(meta)
            res.onSuccess { ext ->
                if (ext.lastError != null) showMessage("Installed ${meta.name}, but it failed to load: ${ext.lastError}")
                else showMessage("Installed ${meta.name}")
            }.onFailure { e ->
                showMessage("Install failed: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    fun installLocalExtension(bytes: ByteArray, fileName: String) {
        viewModelScope.launch {
            showMessage("Installing $fileName…")
            container.runtime.installLocal(bytes, fileName)
                .onSuccess { ext -> showMessage("Installed ${ext.name}") }
                .onFailure { e -> showMessage("Install failed: ${e.message ?: e.javaClass.simpleName}") }
        }
    }

    fun uninstallExtension(id: String) {
        viewModelScope.launch {
            container.runtime.uninstall(id)
            showMessage("Extension removed")
        }
    }

    fun setExtensionEnabled(id: String, enabled: Boolean) {
        viewModelScope.launch { container.runtime.setEnabled(id, enabled) }
    }

    fun updateAllExtensions() {
        viewModelScope.launch {
            showMessage("Checking for extension updates…")
            val n = container.runtime.updateAll()
            showMessage(if (n > 0) "Updated $n extension(s)" else "All installed extensions are up to date")
        }
    }

    fun addRepo(input: String) {
        val err = container.repos.addRepo(input)
        if (err != null) {
            showMessage(err)
        } else {
            showMessage("Repository added")
            refreshCatalog()
        }
    }

    fun removeRepo(url: String) {
        container.repos.removeRepo(url)
        showMessage("Repository removed")
        refreshCatalog()
    }

    // ---- Updates ----
    fun checkForUpdates() {
        viewModelScope.launch {
            if (!container.updates.isConfigured) {
                showMessage("No update manifest URL is configured. Add one under Settings → Updates.")
                return@launch
            }
            val state = container.updates.check()
            when (state) {
                is UpdateUiState.UpToDate -> showMessage("Vela is up to date")
                is UpdateUiState.Available -> showMessage("Update ${state.manifest.versionName} is available")
                is UpdateUiState.Ready -> showMessage("Update ${state.manifest.versionName} is ready to install")
                is UpdateUiState.Failed -> showMessage(state.message)
                else -> Unit
            }
        }
    }

    fun downloadUpdate(manifest: com.vela.stream.update.UpdateManifest, installAfter: Boolean = true) {
        viewModelScope.launch {
            val file = container.updates.download(manifest)
            if (file == null) {
                val st = container.updates.state.value
                if (st is UpdateUiState.Failed) showMessage(st.message)
            } else if (installAfter) {
                installUpdate()
            }
        }
    }

    fun installUpdate() {
        val st = container.updates.state.value
        if (st !is UpdateUiState.Ready) return
        val launched = container.updates.installApk(File(st.apkFile))
        if (!launched) showMessage("Allow Vela to install unknown apps, then tap Install again")
    }

    // ---- Parental ----
    fun onParentalChanged() {
        homeLoadedAt = 0L
        if (currentScreen == Screen.Home) ensureHome(force = true)
    }

    companion object {
        private const val KEY_RECENT_SEARCHES = "recent_searches_v1"
    }
}
