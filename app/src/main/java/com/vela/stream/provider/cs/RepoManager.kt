package com.vela.stream.provider.cs

import com.vela.stream.core.Prefs
import com.vela.stream.core.VelaJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI

@Serializable
data class RepoManifest(
    val name: String = "",
    val description: String = "",
    val manifestVersion: Int = 1,
    val pluginLists: List<String> = emptyList()
)

@Serializable
data class ExtensionMeta(
    val name: String,
    val internalName: String = "",
    val version: Int = 1,
    val url: String = "",
    val fileHash: String? = null,
    val jarUrl: String? = null,
    val jarHash: String? = null,
    val iconUrl: String? = null,
    val description: String? = null,
    val authors: List<String> = emptyList(),
    val tvTypes: List<String> = emptyList(),
    val language: String? = null,
    val fileSize: Long? = null,
    val repoUrl: String = "",
    val repoName: String = ""
) {
    val installable: Boolean get() = url.endsWith(".cs3", ignoreCase = true) || url.contains(".cs3?")
    val id: String get() = "${internalName.ifBlank { name }}@$repoUrl"
}

@Serializable
data class InstalledExtension(
    val id: String,
    val name: String,
    val internalName: String = "",
    val version: Int = 1,
    val repoUrl: String = "",
    val repoName: String = "",
    val filePath: String = "",
    val url: String = "",
    val enabled: Boolean = true,
    val lastError: String? = null,
    val adult: Boolean = false,
    val installedAt: Long = 0L
)

class RepoManager(
    private val http: OkHttpClient,
    private val json: Json = VelaJson,
    private val prefs: Prefs
) {
    private val installedSerializer = ListSerializer(ExtensionMeta.serializer())

    private val _repos = MutableStateFlow(loadRepos())
    val repos: StateFlow<List<String>> = _repos

    private val _manifests = MutableStateFlow<Map<String, RepoManifest>>(emptyMap())
    val manifests: StateFlow<Map<String, RepoManifest>> = _manifests

    private val _catalog = MutableStateFlow(loadCachedCatalog())
    val catalog: StateFlow<List<ExtensionMeta>> = _catalog

    private val _errors = MutableStateFlow<Map<String, String>>(emptyMap())
    val errors: StateFlow<Map<String, String>> = _errors

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing

    private fun loadRepos(): List<String> {
        val raw = prefs.getString(KEY_REPOS) ?: return listOf(OFFICIAL_REPO)
        return runCatching { json.decodeFromString(ListSerializer(String.serializer()), raw) }
            .getOrElse { listOf(OFFICIAL_REPO) }
            .ifEmpty { listOf(OFFICIAL_REPO) }
    }

    private fun loadCachedCatalog(): List<ExtensionMeta> {
        val raw = prefs.getString(KEY_CATALOG) ?: return emptyList()
        return runCatching { json.decodeFromString(installedSerializer, raw) }.getOrElse { emptyList() }
    }

    private fun persistRepos(list: List<String>) {
        prefs.putString(KEY_REPOS, json.encodeToString(ListSerializer(String.serializer()), list))
        _repos.value = list
    }

    private fun persistCatalog(list: List<ExtensionMeta>) {
        prefs.putString(KEY_CATALOG, json.encodeToString(installedSerializer, list))
        _catalog.value = list
    }

    /** Returns null on success or an error message. */
    fun addRepo(input: String): String? {
        val normalized = normalizeRepoUrl(input) ?: return "Enter a valid repository URL"
        if (_repos.value.contains(normalized)) return "Repository already added"
        persistRepos(_repos.value + normalized)
        return null
    }

    fun removeRepo(url: String) {
        persistRepos(_repos.value.filterNot { it == url })
        _manifests.value = _manifests.value - url
        persistCatalog(_catalog.value.filterNot { it.repoUrl == url })
        _errors.value = _errors.value - url
    }

    suspend fun refreshAll() {
        if (_refreshing.value) return
        _refreshing.value = true
        try {
            val urls = _repos.value
            val results = coroutineScope {
                urls.map { url ->
                    async(Dispatchers.IO) { url to runCatching { fetchRepo(url) } }
                }.awaitAll()
            }
            val manifests = mutableMapOf<String, RepoManifest>()
            val errors = mutableMapOf<String, String>()
            val catalog = mutableListOf<ExtensionMeta>()
            for ((url, result) in results) {
                result.onSuccess { (manifest, entries) ->
                    manifests[url] = manifest
                    catalog += entries
                }.onFailure { e ->
                    errors[url] = e.message ?: e.javaClass.simpleName
                }
            }
            _manifests.value = manifests
            _errors.value = errors
            // Keep cached entries for repos that failed to refresh so the catalog doesn't empty out.
            val failedUrls = errors.keys
            val kept = _catalog.value.filter { it.repoUrl in failedUrls && manifests.keys.none { k -> k == it.repoUrl } }
            persistCatalog(catalog + kept)
        } finally {
            _refreshing.value = false
        }
    }

    private suspend fun fetchRepo(repoUrl: String): Pair<RepoManifest, List<ExtensionMeta>> = withContext(Dispatchers.IO) {
        val manifestJson = getText(repoUrl)
        val manifestObj = json.parseToJsonElement(manifestJson).jsonObject
        val manifest = RepoManifest(
            name = manifestObj.string("name").orEmpty().ifBlank { hostOf(repoUrl) },
            description = manifestObj.string("description").orEmpty(),
            manifestVersion = manifestObj["manifestVersion"]?.let { (it as? JsonPrimitive)?.intOrNull } ?: 1,
            pluginLists = (manifestObj["pluginLists"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
        )
        val entries = mutableListOf<ExtensionMeta>()
        for (list in manifest.pluginLists) {
            val listUrl = resolveUrl(repoUrl, list)
            runCatching {
                val text = getText(listUrl)
                entries += parsePluginsJson(text, repoUrl, manifest.name)
            }.onFailure { e ->
                if (manifest.pluginLists.size == 1) throw e
            }
        }
        manifest to entries.distinctBy { it.id + "|" + it.version }
    }

    private fun getText(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw java.io.IOException("HTTP ${resp.code} for $url")
            return resp.body.string()
        }
    }

    companion object {
        private const val KEY_REPOS = "cs_repos_v1"
        private const val KEY_CATALOG = "cs_catalog_cache_v1"
        const val OFFICIAL_REPO = "https://raw.githubusercontent.com/recloudstream/extensions/master/repo.json"
        const val USER_AGENT = "VelaStream/1.0 (Android)"

        fun normalizeRepoUrl(input: String): String? {
            var s = input.trim()
            if (s.isEmpty()) return null
            if (s.startsWith("cloudstreamrepo://", ignoreCase = true)) {
                s = "https://" + s.substringAfter("://")
            }
            if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) {
                s = "https://$s"
            }
            s = s.trimEnd('/')
            if (!s.endsWith(".json", ignoreCase = true)) s = "$s/repo.json"
            return runCatching {
                val uri = URI(s)
                if (uri.host.isNullOrBlank()) null else uri.toString()
            }.getOrNull()
        }

        private fun resolveUrl(base: String, ref: String): String {
            if (ref.startsWith("http://", true) || ref.startsWith("https://", true)) return ref
            return runCatching { URI(base).resolve(ref).toString() }.getOrElse { ref }
        }

        private fun hostOf(url: String): String = runCatching { URI(url).host }.getOrNull() ?: url

        fun parsePluginsJson(text: String, repoUrl: String, repoName: String): List<ExtensionMeta> {
            val root = VelaJson.parseToJsonElement(text)
            val arr = root as? JsonArray ?: return emptyList()
            return arr.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val url = o.string("url") ?: o.string("jarUrl") ?: ""
                val name = o.string("name") ?: o.string("internalName") ?: return@mapNotNull null
                ExtensionMeta(
                    name = name,
                    internalName = o.string("internalName") ?: name,
                    version = o.int("version") ?: 1,
                    url = url,
                    fileHash = o.string("fileHash") ?: o.string("jarHash"),
                    jarUrl = o.string("jarUrl"),
                    jarHash = o.string("jarHash"),
                    iconUrl = o.string("iconUrl"),
                    description = o.string("description"),
                    authors = o.stringList("authors"),
                    tvTypes = o.stringList("tvTypes"),
                    language = o.string("language"),
                    fileSize = o.long("fileSize") ?: o.long("jarFileSize"),
                    repoUrl = repoUrl,
                    repoName = repoName
                )
            }
        }

        private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
        private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
        private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
        private fun JsonObject.stringList(key: String): List<String> =
            (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
    }
}
