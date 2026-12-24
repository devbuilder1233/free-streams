package com.vela.stream.provider.cs

import android.content.Context
import android.util.Log
import com.lagradost.api.setContext
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.AnimeSearchResponse
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.MovieSearchResponse
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.lagradost.cloudstream3.TvSeriesSearchResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.plugins.BasePlugin
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.vela.stream.core.CastMember
import com.vela.stream.core.EpisodeItem
import com.vela.stream.core.HomeSection
import com.vela.stream.core.MediaDetails
import com.vela.stream.core.MediaItem
import com.vela.stream.core.MediaType
import com.vela.stream.core.Prefs
import com.vela.stream.core.StreamResult
import com.vela.stream.core.StreamSource
import com.vela.stream.core.StreamType
import com.vela.stream.core.SubtitleCandidate
import com.vela.stream.core.VelaJson
import com.vela.stream.provider.MediaProvider
import dalvik.system.PathClassLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream

class CloudStreamRuntime(
    private val context: Context,
    private val prefs: Prefs,
    private val http: OkHttpClient,
    private val json: Json = VelaJson
) {
    private val installedSerializer = ListSerializer(InstalledExtension.serializer())

    private val _installed = MutableStateFlow(loadInstalled())
    val installed: StateFlow<List<InstalledExtension>> = _installed

    private val _providers = MutableStateFlow<List<MediaProvider>>(emptyList())
    val providers: StateFlow<List<MediaProvider>> = _providers

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading

    private val mutex = Mutex()
    private val loaded = mutableMapOf<String, LoadedExtension>()

    private data class LoadedExtension(val plugin: BasePlugin?, val apis: List<MainAPI>)

    init {
        runCatching { setContext(context) }
    }

    private fun loadInstalled(): List<InstalledExtension> {
        val raw = prefs.getString(KEY_INSTALLED) ?: return emptyList()
        return runCatching { json.decodeFromString(installedSerializer, raw) }.getOrElse { emptyList() }
    }

    private fun persist(list: List<InstalledExtension>) {
        prefs.putString(KEY_INSTALLED, json.encodeToString(installedSerializer, list))
        _installed.value = list
    }

    suspend fun reload() = mutex.withLock { reloadLocked() }

    private suspend fun reloadLocked() {
        _loading.value = true
        try {
            withContext(Dispatchers.IO) {
                unloadAll()
                val updated = _installed.value.map { ext ->
                    if (!ext.enabled) { ext.copy(lastError = null) }
                    else {
                        val err = loadExtension(ext)
                        if (err == null) ext.copy(lastError = null) else ext.copy(lastError = err)
                    }
                }
                persist(updated)
                _providers.value = buildProviders(updated)
            }
        } finally {
            _loading.value = false
        }
    }

    private suspend fun unloadAll() {
        for ((_, holder) in loaded.toMap()) {
            unloadHolder(holder)
        }
        loaded.clear()
        // Drop any stale mapping left behind by a previous process instance.
        runCatching {
            val ids = _installed.value.map { it.id }.toSet()
            val stalePaths = APIHolder.allProviders
                .mapNotNull { it.sourcePlugin }
                .filter { path -> path.contains("/extensions/") && ids.none { id -> _installed.value.any { it.id == id && it.filePath == path } } }
            if (stalePaths.isNotEmpty()) {
                APIHolder.allProviders.filter { it.sourcePlugin in stalePaths }.forEach { api ->
                    runCatching { APIHolder.allProviders.remove(api); APIHolder.removePluginMapping(api) }
                }
            }
        }
    }

    private fun unloadHolder(holder: LoadedExtension) {
        runCatching { holder.plugin?.beforeUnload() }
        for (api in holder.apis) {
            runCatching {
                APIHolder.allProviders.remove(api)
                APIHolder.removePluginMapping(api)
            }
        }
    }

    /** Returns null on success, otherwise a short error description. */
    private fun loadExtension(ext: InstalledExtension): String? {
        val file = File(ext.filePath)
        if (!file.exists() || file.length() == 0L) return "Extension file is missing"
        return try {
            runCatching { if (!file.setReadOnly()) Log.w(TAG, "Could not mark ${file.name} read-only") }
            val loader = PathClassLoader(file.absolutePath, context.classLoader)
            val manifestText = loader.getResourceAsStream("manifest.json")?.bufferedReader()?.use { it.readText() }
                ?: return "Invalid .cs3 package: manifest.json not found"
            val manifest = json.parseToJsonElement(manifestText)
            val className = (manifest as? kotlinx.serialization.json.JsonObject)
                ?.get("pluginClassName")
                ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                ?: return "Invalid manifest: missing pluginClassName"
            val pluginClass = loader.loadClass(className)
            val instance = pluginClass.getDeclaredConstructor().newInstance()
            val plugin = instance as? BasePlugin ?: return "Plugin class does not extend BasePlugin"
            plugin.filename = file.absolutePath
            if (plugin is Plugin) plugin.load(context) else plugin.load()
            val apis = APIHolder.allProviders.filter { it.sourcePlugin == file.absolutePath }
            if (apis.isEmpty()) return "Extension loaded but registered no providers"
            loaded[ext.id] = LoadedExtension(plugin, apis)
            null
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to load ${ext.name}: ${t.stackTraceToString().take(1200)}")
            val msg = t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
            "Failed to load: $msg"
        }
    }

    private fun buildProviders(list: List<InstalledExtension>): List<MediaProvider> {
        val result = mutableListOf<MediaProvider>()
        for (ext in list) {
            val holder = loaded[ext.id] ?: continue
            for (api in holder.apis) {
                runCatching { result += CloudStreamProvider(ext, api) }
            }
        }
        return result
    }

    suspend fun install(meta: ExtensionMeta): Result<InstalledExtension> = mutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching {
                if (!meta.installable) throw IOException("This entry has no .cs3 package (legacy .jar packages are not supported)")
                val bytes = download(meta.url)
                val computed = sha256Hex(bytes)
                val expected = (meta.fileHash ?: meta.jarHash)?.let { parseHash(it) }
                if (expected != null && !expected.equals(computed, true)) {
                    throw IOException("Checksum mismatch for ${meta.name}; the download may be corrupted or tampered with")
                }
                val dir = File(context.filesDir, "extensions").apply { mkdirs() }
                val safeName = meta.internalName.ifBlank { meta.name }.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val file = File(dir, "$safeName-${meta.version}-${computed.take(8)}.cs3")
                if (!file.exists()) {
                    val tmp = File(dir, file.name + ".tmp")
                    tmp.writeBytes(bytes)
                    if (!tmp.renameTo(file)) {
                        file.writeBytes(bytes)
                        tmp.delete()
                    }
                }
                runCatching { file.setReadOnly() }
                val previous = _installed.value.firstOrNull { it.id == meta.id }
                val ext = InstalledExtension(
                    id = meta.id,
                    name = meta.name,
                    internalName = meta.internalName,
                    version = meta.version,
                    repoUrl = meta.repoUrl,
                    repoName = meta.repoName,
                    filePath = file.absolutePath,
                    url = meta.url,
                    enabled = previous?.enabled ?: true,
                    lastError = null,
                    adult = isLikelyAdult(meta),
                    installedAt = System.currentTimeMillis()
                )
                persist(_installed.value.filterNot { it.id == meta.id } + ext)
                if (previous != null && previous.filePath != file.absolutePath) {
                    runCatching { File(previous.filePath).delete() }
                }
                reloadLocked()
                _installed.value.firstOrNull { it.id == meta.id } ?: ext
            }
        }
    }

    suspend fun installLocal(bytes: ByteArray, fileName: String): Result<InstalledExtension> = mutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching {
                if (bytes.isEmpty()) throw IOException("The selected file is empty")
                val manifestText = readManifestFromCs3(bytes) ?: throw IOException("Not a valid .cs3 package: manifest.json not found")
                val manifest = json.parseToJsonElement(manifestText) as? kotlinx.serialization.json.JsonObject
                    ?: throw IOException("Invalid manifest.json in package")
                val pluginClass = (manifest["pluginClassName"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                    ?.takeIf { it.isNotBlank() } ?: throw IOException("Invalid manifest: missing pluginClassName")
                val name = (manifest["name"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
                    ?: fileName.substringBeforeLast('.').ifBlank { "Local extension" }
                val version = (manifest["version"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: 1
                val computed = sha256Hex(bytes)
                val dir = File(context.filesDir, "extensions").apply { mkdirs() }
                val safeName = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val file = File(dir, "local-$safeName-$version-${computed.take(8)}.cs3")
                if (!file.exists()) {
                    val tmp = File(dir, file.name + ".tmp")
                    tmp.writeBytes(bytes)
                    if (!tmp.renameTo(file)) {
                        file.writeBytes(bytes)
                        tmp.delete()
                    }
                }
                runCatching { file.setReadOnly() }
                val id = "local:${fileName.lowercase()}@$safeName"
                val previous = _installed.value.firstOrNull { it.id == id }
                val ext = InstalledExtension(
                    id = id,
                    name = name,
                    internalName = safeName,
                    version = version,
                    repoUrl = "local",
                    repoName = "Local file",
                    filePath = file.absolutePath,
                    url = "",
                    enabled = true,
                    lastError = null,
                    adult = false,
                    installedAt = System.currentTimeMillis()
                )
                persist(_installed.value.filterNot { it.id == id } + ext)
                if (previous != null && previous.filePath != file.absolutePath) {
                    runCatching { File(previous.filePath).delete() }
                }
                reloadLocked()
                val loadedExt = _installed.value.firstOrNull { it.id == id } ?: ext
                if (loadedExt.lastError != null) throw IOException(loadedExt.lastError)
                loadedExt
            }
        }
    }

    private fun readManifestFromCs3(bytes: ByteArray): String? {
        return runCatching {
            ZipInputStream(java.io.ByteArrayInputStream(bytes)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val entryName = entry.name.trimStart('/')
                    if (entryName == "manifest.json" || entryName.endsWith("/manifest.json")) {
                        return@use zip.readBytes().toString(Charsets.UTF_8)
                    }
                    entry = zip.nextEntry
                }
                null
            }
        }.getOrNull()
    }

    fun hasExtensionSettings(id: String): Boolean = runCatching {
        (loaded[id]?.plugin as? Plugin)?.openSettings != null
    }.getOrDefault(false)

    /** Runs the extension's own settings hook. Must be called from the main thread. */
    fun openExtensionSettings(context: Context, id: String): Boolean = runCatching {
        val plugin = loaded[id]?.plugin as? Plugin
        val action = plugin?.openSettings ?: return false
        action(context)
        true
    }.getOrDefault(false)

    suspend fun uninstall(id: String) = mutex.withLock {
        withContext(Dispatchers.IO) {
            val ext = _installed.value.firstOrNull { it.id == id } ?: return@withContext
            loaded.remove(id)?.let { unloadHolder(it) }
            runCatching { File(ext.filePath).delete() }
            persist(_installed.value.filterNot { it.id == id })
            _providers.value = buildProviders(_installed.value)
        }
    }

    suspend fun setEnabled(id: String, enabled: Boolean) = mutex.withLock {
        val list = _installed.value.map { if (it.id == id) it.copy(enabled = enabled) else it }
        persist(list)
        reloadLocked()
    }

    suspend fun updateAll(): Int {
        var count = 0
        val metas = runCatching { getCatalogProvider() }.getOrNull()
        val catalog = if (metas != null) metas() else emptyList()
        val installedNow = _installed.value
        for (ext in installedNow) {
            val meta = catalog.firstOrNull { it.id == ext.id } ?: continue
            if (meta.version > ext.version && meta.installable) {
                if (install(meta).isSuccess) count++
            }
        }
        return count
    }

    private var catalogProvider: (() -> List<ExtensionMeta>)? = null
    fun attachCatalogProvider(provider: () -> List<ExtensionMeta>) { catalogProvider = provider }
    private fun getCatalogProvider(): (() -> List<ExtensionMeta>) = catalogProvider ?: { emptyList() }

    private fun download(url: String): ByteArray {
        val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Download failed (HTTP ${resp.code})")
            return resp.body.bytes()
        }
    }

    companion object {
        private const val TAG = "VelaCS"
        private const val KEY_INSTALLED = "cs_installed_v1"
        const val USER_AGENT = "VelaStream/1.0 (Android)"

        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun parseHash(raw: String): String? {
            val s = raw.trim()
            if (s.isEmpty()) return null
            val hex = s.substringAfter("sha256-", s).lowercase()
            return hex.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
        }

        fun isLikelyAdult(meta: ExtensionMeta): Boolean {
            val types = meta.tvTypes.map { it.lowercase() }
            if (types.any { it.contains("nsfw") || it.contains("xxx") }) return true
            val hay = (meta.name + " " + meta.internalName + " " + (meta.description ?: "")).lowercase()
            return listOf("nsfw", "porn", "hentai", "xxx", "18+", "erotic").any { hay.contains(it) }
        }
    }
}

/** Bridges a CloudStream [MainAPI] registered by an installed `.cs3` extension into Vela's provider model. */
class CloudStreamProvider(
    private val ext: InstalledExtension,
    private val api: MainAPI
) : MediaProvider {
    override val id: String = "cs:${ext.id}:${api.name}"
    override val name: String = api.name.ifBlank { ext.name }
    override val isExtension: Boolean = true
    override val origin: String get() = ext.repoName.ifBlank { "CloudStream" }

    override val isAdult: Boolean by lazy {
        val nsfwType = runCatching { api.supportedTypes?.contains(TvType.NSFW) == true }.getOrElse { false }
        nsfwType || ext.adult
    }

    private val movieData = ConcurrentHashMap<String, String>()

    private fun toType(type: TvType?): MediaType = when (type) {
        TvType.TvSeries, TvType.Cartoon, TvType.AsianDrama, TvType.OVA -> MediaType.SERIES
        TvType.Anime -> MediaType.ANIME
        TvType.Live -> MediaType.LIVE
        else -> MediaType.MOVIE
    }

    private fun toItem(sr: SearchResponse): MediaItem {
        val year = runCatching {
            when (sr) {
                is MovieSearchResponse -> sr.year
                is TvSeriesSearchResponse -> sr.year
                is AnimeSearchResponse -> sr.year
                else -> null
            }
        }.getOrNull()
        val rating = runCatching { sr.score?.toDouble(10)?.takeIf { it > 0.0 } }.getOrNull()
        return MediaItem(
            key = "$id|${sr.url}",
            providerId = id,
            nativeId = sr.url,
            title = sr.name,
            poster = sr.posterUrl,
            posterHeaders = sr.posterHeaders.orEmpty(),
            year = year,
            type = toType(sr.type),
            providerName = name,
            rating = rating
        )
    }

    override suspend fun home(): List<HomeSection> = coroutineScope {
        val allPages = runCatching { api.mainPage }.getOrNull().orEmpty()
        val hasMain = runCatching { api.hasMainPage }.getOrDefault(false)
        val selected = allPages.filter { it.name.isNotBlank() || it.data.isNotBlank() }
        val requests = when {
            selected.isNotEmpty() -> selected.map { MainPageRequest(it.name, it.data, it.horizontalImages) }
            hasMain -> listOf(MainPageRequest("", "", false))
            else -> emptyList()
        }
        if (requests.isEmpty()) return@coroutineScope emptyList()
        requests.map { req ->
            async(Dispatchers.IO) {
                runCatching {
                    val resp = withTimeout(HOME_TIMEOUT_MS) { api.getMainPage(1, req) }
                    resp?.items.orEmpty().mapNotNull { list ->
                        val items = list.list.mapNotNull { sr -> runCatching { toItem(sr) }.getOrNull() }
                        if (items.isEmpty()) null else HomeSection(list.name, items)
                    }
                }.getOrElse { emptyList() }
            }
        }.awaitAll().flatten()
    }

    override suspend fun search(query: String): List<MediaItem> {
        val list = runCatching { withTimeout(SEARCH_TIMEOUT_MS) { api.search(query) } }.getOrNull()
        return list.orEmpty().map { toItem(it) }
    }

    override suspend fun details(item: MediaItem): MediaDetails {
        val lr: LoadResponse = try {
            withTimeout(DETAILS_TIMEOUT_MS) { api.load(item.nativeId) }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw IOException("$name timed out while loading details")
        } ?: throw IOException("$name returned no details")

        (lr as? MovieLoadResponse)?.dataUrl?.let { movieData[item.key] = it }
        (lr as? com.lagradost.cloudstream3.LiveStreamLoadResponse)?.dataUrl?.let { movieData[item.key] = it }

        val rawEpisodes: List<Episode> = when (lr) {
            is TvSeriesLoadResponse -> lr.episodes.orEmpty()
            is AnimeLoadResponse -> lr.episodes?.values?.flatten()?.distinctBy { it.data }.orEmpty()
            else -> emptyList()
        }
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val episodes = rawEpisodes.map { ep ->
            EpisodeItem(
                data = ep.data.orEmpty(),
                name = ep.name?.takeIf { it.isNotBlank() } ?: "Episode",
                season = ep.season,
                episode = ep.episode,
                description = ep.description,
                poster = ep.posterUrl,
                aired = ep.date?.let { runCatching { fmt.format(Date(it)) }.getOrNull() }
            )
        }
        val cast = lr.actors.orEmpty().mapNotNull { a ->
            val actorName = runCatching { a.actor?.name }.getOrNull() ?: return@mapNotNull null
            CastMember(actorName, runCatching { a.roleString }.getOrNull(), runCatching { a.actor?.image }.getOrNull())
        }.take(20)
        val status = when (lr) {
            is TvSeriesLoadResponse -> lr.showStatus?.name
            is AnimeLoadResponse -> lr.showStatus?.name
            else -> null
        }
        return MediaDetails(
            item = item.copy(
                title = lr.name.ifBlank { item.title },
                poster = lr.posterUrl ?: item.poster,
                posterHeaders = lr.posterHeaders.orEmpty().ifEmpty { item.posterHeaders },
                year = lr.year ?: item.year,
                rating = runCatching { lr.score?.toDouble(10)?.takeIf { it > 0.0 } }.getOrNull() ?: item.rating
            ),
            overview = lr.plot?.takeIf { it.isNotBlank() },
            genres = lr.tags.orEmpty(),
            year = lr.year ?: item.year,
            rating = runCatching { lr.score?.toDouble(10)?.takeIf { it > 0.0 } }.getOrNull() ?: item.rating,
            duration = lr.duration,
            contentRating = lr.contentRating,
            cast = cast,
            backdrop = lr.backgroundPosterUrl,
            logo = lr.logoUrl,
            episodes = episodes,
            recommendations = lr.recommendations.orEmpty().map { toItem(it) },
            status = status
        )
    }

    override suspend fun streams(item: MediaItem, episode: EpisodeItem?): StreamResult {
        val data = episode?.data ?: movieData[item.key] ?: run {
            details(item)
            movieData[item.key] ?: item.nativeId
        }
        val sources = java.util.Collections.synchronizedList(mutableListOf<StreamSource>())
        val subtitles = java.util.Collections.synchronizedList(mutableListOf<SubtitleCandidate>())

        val result = runCatching {
            withTimeout(LINKS_TIMEOUT_MS) {
                api.loadLinks(
                    data,
                    false,
                    { sub: SubtitleFile -> runCatching { subtitles.add(toCandidate(sub)) } },
                    { link: ExtractorLink -> runCatching { toSource(link)?.let { sources.add(it) } } }
                )
            }
        }
        result.exceptionOrNull()?.let { e ->
            if (sources.isEmpty() && subtitles.isEmpty()) {
                throw IOException("$name failed to load links: ${e.message ?: e.javaClass.simpleName}")
            }
        }
        val deduped = sources.distinctBy { it.url }.sortedByDescending { it.qualityValue }
        return StreamResult(deduped, subtitles.distinctBy { it.url })
    }

    private fun toSource(link: ExtractorLink): StreamSource? {
        if (link.type == ExtractorLinkType.TORRENT || link.type == ExtractorLinkType.MAGNET) return null
        val url = link.url
        if (url.isBlank()) return null
        val type = when (link.type) {
            ExtractorLinkType.M3U8 -> StreamType.HLS
            ExtractorLinkType.DASH -> StreamType.DASH
            else -> when {
                url.contains(".m3u8", ignoreCase = true) -> StreamType.HLS
                url.contains(".mpd", ignoreCase = true) -> StreamType.DASH
                else -> StreamType.VIDEO
            }
        }
        val label = listOf(link.source, link.name).filter { !it.isNullOrBlank() }.distinct().joinToString(" · ").ifBlank { name }
        val headers = runCatching { link.headers?.toMutableMap() ?: mutableMapOf() }.getOrDefault(mutableMapOf())
        val referer = runCatching { link.referer }.getOrNull()
        if (!referer.isNullOrBlank() && !headers.containsKey("Referer")) headers["Referer"] = referer
        return StreamSource(
            url = url,
            headers = headers,
            quality = qualityLabel(link.quality),
            qualityValue = link.quality,
            sourceName = label,
            type = type
        )
    }

    private fun toCandidate(sub: SubtitleFile): SubtitleCandidate {
        val lang = sub.lang?.takeIf { it.isNotBlank() } ?: "und"
        return SubtitleCandidate(
            url = sub.url,
            lang = lang,
            label = lang,
            headers = runCatching { sub.headers }.getOrNull().orEmpty(),
            source = name
        )
    }

    companion object {
        private const val HOME_TIMEOUT_MS = 25_000L
        private const val SEARCH_TIMEOUT_MS = 30_000L
        private const val DETAILS_TIMEOUT_MS = 30_000L
        private const val LINKS_TIMEOUT_MS = 75_000L

        fun qualityLabel(q: Int): String = when {
            q >= 2160 -> "4K"
            q >= 1440 -> "1440p"
            q >= 1080 -> "1080p"
            q >= 720 -> "720p"
            q >= 480 -> "480p"
            q >= 360 -> "360p"
            q >= 240 -> "240p"
            q > 0 -> "${q}p"
            else -> "Auto"
        }
    }
}
