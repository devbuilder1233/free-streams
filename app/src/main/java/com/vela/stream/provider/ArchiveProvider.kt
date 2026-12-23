package com.vela.stream.provider

import com.vela.stream.core.EpisodeItem
import com.vela.stream.core.HomeSection
import com.vela.stream.core.MediaDetails
import com.vela.stream.core.MediaItem
import com.vela.stream.core.MediaType
import com.vela.stream.core.StreamResult
import com.vela.stream.core.StreamSource
import com.vela.stream.core.StreamType
import com.vela.stream.core.SubtitleCandidate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

/** Built-in provider backed by the Internet Archive's public-domain movie collections. */
class ArchiveProvider(
    private val http: OkHttpClient,
    private val json: Json
) : MediaProvider {
    override val id: String = ID
    override val name: String = "Internet Archive"
    override val isAdult: Boolean = false
    override val isExtension: Boolean = false
    override val origin: String = "Built-in"

    private val homeMutex = Mutex()
    @Volatile private var cachedHome: List<HomeSection>? = null
    @Volatile private var cachedHomeAt: Long = 0L

    private val homeQueries = listOf(
        "Popular Feature Films" to "mediatype:movies AND collection:feature_films",
        "Sci-Fi Classics" to "mediatype:movies AND subject:\"science fiction\"",
        "Classic Cartoons" to "mediatype:movies AND collection:classic_cartoons",
        "Film Noir" to "mediatype:movies AND subject:\"film noir\"",
        "Silent Films" to "mediatype:movies AND collection:silent_films"
    )

    override suspend fun home(): List<HomeSection> {
        val now = System.currentTimeMillis()
        cachedHome?.takeIf { now - cachedHomeAt < HOME_TTL_MS }?.let { return it }
        return homeMutex.withLock {
            cachedHome?.takeIf { System.currentTimeMillis() - cachedHomeAt < HOME_TTL_MS }?.let { return@withLock it }
            val sections = coroutineScope {
                homeQueries.map { (title, query) ->
                    async(Dispatchers.IO) {
                        val items = runCatching { searchDocs(query, 20, "downloads desc") }.getOrDefault(emptyList())
                        HomeSection(title, items)
                    }
                }.awaitAll()
            }.filter { it.items.isNotEmpty() }
            if (sections.isNotEmpty()) {
                cachedHome = sections
                cachedHomeAt = System.currentTimeMillis()
            }
            sections
        }
    }

    override suspend fun search(query: String): List<MediaItem> {
        val q = query.replace(Regex("[\"\\\\:()\\[\\]{}^~]"), " ").trim()
        if (q.isEmpty()) return emptyList()
        return searchDocs("mediatype:movies AND ($q)", 36, "downloads desc")
    }

    override suspend fun details(item: MediaItem): MediaDetails = withContext(Dispatchers.IO) {
        val identifier = item.nativeId
        val root = getJson("https://archive.org/metadata/$identifier")
        val md = root["metadata"] as? JsonObject ?: JsonObject(emptyMap())
        val files = (root["files"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()

        val title = textOf(md["title"])?.takeIf { it.isNotBlank() } ?: item.title
        val description = textOf(md["description"])?.let { sanitize(it) }?.takeIf { it.isNotBlank() }
        val year = parseYear(textOf(md["year"]) ?: textOf(md["date"])) ?: item.year
        val subjects = listOfNotNull(textOf(md["subject"]), textOf(md["genre"]))
            .flatMap { it.split(';', ',', '\n') }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(8)
        val creator = textOf(md["creator"])
        val cast = if (creator.isNullOrBlank()) emptyList() else creator.split(';', ',', '\n')
            .map { it.trim() }.filter { it.isNotEmpty() }.take(5)
            .map { com.vela.stream.core.CastMember(it) }

        val videoFiles = files
            .filter { f ->
                val n = f.str("name").lowercase()
                val fmt = f.str("format").lowercase()
                (n.endsWith(".mp4") || n.endsWith(".m4v") || n.endsWith(".webm")) &&
                    !n.contains("sample") && (n.endsWith(".mp4") || n.endsWith(".m4v") || fmt.contains("webm"))
            }
            .sortedByDescending { f -> f.str("size").toLongOrNull() ?: 0L }

        val sources = videoFiles.take(4).map { f ->
            val fileName = f.str("name")
            val height = f.str("height").toIntOrNull()
            val sizeMb = (f.str("size").toLongOrNull() ?: 0L) / (1024 * 1024)
            val label = when {
                height != null && height > 0 -> "${height}p"
                f.str("format").contains("h.264", ignoreCase = true) -> "H.264" + if (sizeMb > 0) " (${sizeMb} MB)" else ""
                sizeMb > 0 -> "$sizeMb MB"
                else -> "Original"
            }
            StreamSource(
                url = fileUrl(identifier, fileName),
                quality = label,
                qualityValue = height ?: if (sizeMb > 300) 720 else 480,
                sourceName = "Internet Archive",
                type = if (fileName.endsWith(".webm", true)) StreamType.VIDEO else StreamType.VIDEO
            )
        }

        val subtitles = files
            .filter { f ->
                val n = f.str("name").lowercase()
                n.endsWith(".srt") || n.endsWith(".vtt")
            }
            .take(12)
            .map { f ->
                val fileName = f.str("name")
                val lang = Regex("[._-]([a-z]{2,3})\\.(srt|vtt)$", RegexOption.IGNORE_CASE)
                    .find(fileName)?.groupValues?.getOrNull(1) ?: "und"
                SubtitleCandidate(
                    url = fileUrl(identifier, fileName),
                    lang = lang,
                    label = fileName.substringAfterLast('/'),
                    source = "Internet Archive"
                )
            }

        MediaDetails(
            item = item.copy(
                title = title,
                poster = "https://archive.org/services/img/$identifier",
                year = year
            ),
            overview = description,
            genres = subjects,
            year = year,
            cast = cast,
            episodes = emptyList(),
            status = if (sources.isEmpty()) "No playable video file found" else null
        ).let { details ->
            // Stash discovered sources in a side map keyed by identifier so streams() stays cheap.
            streamCache[identifier] = sources
            subCache[identifier] = subtitles
            details
        }
    }

    override suspend fun streams(item: MediaItem, episode: EpisodeItem?): StreamResult {
        val identifier = item.nativeId
        var sources = streamCache[identifier]
        var subs = subCache[identifier].orEmpty()
        if (sources.isNullOrEmpty()) {
            val details = details(item)
            sources = streamCache[identifier]
            subs = subCache[identifier].orEmpty()
            if (details.item.title.isBlank() && sources.isNullOrEmpty()) {
                return StreamResult()
            }
        }
        return StreamResult(sources = sources.orEmpty(), subtitles = subs)
    }

    private val streamCache = java.util.concurrent.ConcurrentHashMap<String, List<StreamSource>>()
    private val subCache = java.util.concurrent.ConcurrentHashMap<String, List<SubtitleCandidate>>()

    private suspend fun searchDocs(query: String, rows: Int, sort: String): List<MediaItem> =
        withContext(Dispatchers.IO) {
            val url = "https://archive.org/advancedsearch.php".toHttpUrl().newBuilder()
                .addQueryParameter("q", query)
                .addQueryParameter("fl[]", "identifier")
                .addQueryParameter("fl[]", "title")
                .addQueryParameter("fl[]", "year")
                .addQueryParameter("fl[]", "date")
                .addQueryParameter("fl[]", "avg_rating")
                .addQueryParameter("rows", rows.toString())
                .addQueryParameter("page", "1")
                .addQueryParameter("sort[]", sort)
                .addQueryParameter("output", "json")
                .build()
            val root = getJson(url.toString())
            val docs = ((root["response"] as? JsonObject)?.get("docs") as? JsonArray) ?: return@withContext emptyList()
            docs.mapNotNull { el ->
                val doc = el as? JsonObject ?: return@mapNotNull null
                val identifier = textOf(doc["identifier"]) ?: return@mapNotNull null
                val title = textOf(doc["title"])?.takeIf { it.isNotBlank() } ?: identifier
                val year = parseYear(textOf(doc["year"]) ?: textOf(doc["date"]))
                val rating = (doc["avg_rating"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it > 0 }?.let { it * 2.0 }
                MediaItem(
                    key = "$ID|$identifier",
                    providerId = ID,
                    nativeId = identifier,
                    title = title,
                    poster = "https://archive.org/services/img/$identifier",
                    year = year,
                    type = MediaType.MOVIE,
                    providerName = name,
                    rating = rating
                )
            }
        }

    private fun getJson(url: String): JsonObject {
        val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw java.io.IOException("Internet Archive request failed (${resp.code})")
            val body = resp.body.string()
            return json.parseToJsonElement(body).jsonObject
        }
    }

    private fun JsonObject.str(key: String): String = textOf(this[key]) ?: ""

    private fun textOf(el: JsonElement?): String? = when (el) {
        null -> null
        is JsonPrimitive -> if (el.isString) el.content else el.content
        is JsonArray -> el.mapNotNull { textOf(it) }.joinToString("; ").takeIf { it.isNotBlank() }
        is JsonObject -> el.values.mapNotNull { textOf(it) }.joinToString(" ").takeIf { it.isNotBlank() }
    }

    private fun sanitize(input: String): String =
        input.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\\n\\s*\\n+"), "\n\n")
            .trim()

    private fun parseYear(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val m = Regex("(1[89]\\d{2}|20\\d{2})").find(raw) ?: return null
        return m.value.toIntOrNull()
    }

    private fun fileUrl(identifier: String, fileName: String): String {
        val encoded = fileName.split('/').joinToString("/") { seg ->
            URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
        }
        return "https://archive.org/download/$identifier/$encoded"
    }

    companion object {
        const val ID = "builtin:archive"
        const val USER_AGENT = "VelaStream/1.0 (Android)"
        private const val HOME_TTL_MS = 10 * 60 * 1000L
    }
}
