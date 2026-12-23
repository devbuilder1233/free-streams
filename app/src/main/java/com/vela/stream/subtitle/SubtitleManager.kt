package com.vela.stream.subtitle

import com.vela.stream.core.Prefs
import com.vela.stream.core.SubtitleCandidate
import com.vela.stream.core.VelaJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest

@Serializable
data class OnlineSubtitle(
    val fileId: Int,
    val language: String,
    val release: String = "",
    val fileName: String = "",
    val downloads: Int = 0
)

data class OnlineSubtitleResult(
    val subtitles: List<OnlineSubtitle> = emptyList(),
    val error: String? = null
)

class SubtitleManager(
    private val cacheDir: File,
    private val http: OkHttpClient,
    private val prefs: Prefs
) {
    private val dir: File get() = File(cacheDir, "subtitles").apply { mkdirs() }

    private val apiKey: String get() = prefs.settings.value.openSubtitlesApiKey.trim()

    val hasOnlineSearch: Boolean get() = apiKey.isNotEmpty()

    fun normalizeLang(input: String): String {
        val s = input.trim().lowercase()
        if (s.isEmpty()) return "en"
        NAME_TO_CODE[s]?.let { return it }
        val prefix = s.take(2)
        if (prefix in KNOWN_CODES) return prefix
        return prefix
    }

    fun langName(code: String): String {
        val c = normalizeLang(code)
        return CODE_TO_NAME[c] ?: c
    }

    fun langMatches(candidateLang: String, preferred: String): Boolean {
        val a = normalizeLang(candidateLang)
        val b = normalizeLang(preferred)
        if (a == b) return true
        val raw = candidateLang.lowercase()
        val prefName = (CODE_TO_NAME[b] ?: "").lowercase()
        return prefName.isNotEmpty() && raw.contains(prefName)
    }

    /** Selects the best extension-provided subtitle for the preferred language. */
    fun pickFromCandidates(candidates: List<SubtitleCandidate>, preferred: String): SubtitleCandidate? {
        if (candidates.isEmpty()) return null
        return candidates.firstOrNull { langMatches(it.lang, preferred) }
            ?: candidates.firstOrNull { langMatches(it.label, preferred) }
            ?: candidates.firstOrNull()
    }

    /**
     * Downloads (or converts) a subtitle to a local WebVTT file suitable for ExoPlayer.
     * Returns null if the subtitle could not be fetched or recognized.
     */
    suspend fun toLocalVtt(candidate: SubtitleCandidate): File? = withContext(Dispatchers.IO) {
        runCatching {
            val key = sha1(candidate.url + candidate.headers.entries.joinToString { it.key + it.value })
            val target = File(dir, key.take(20) + ".vtt")
            if (target.exists() && target.length() > 16) return@runCatching target

            val local = localFileOf(candidate.url)
            val rawBytes: ByteArray
            val sourceName: String
            if (local != null) {
                if (!local.exists() || local.length() == 0L) return@runCatching null
                sourceName = local.name
                rawBytes = local.readBytes()
            } else {
                val builder = Request.Builder().url(candidate.url).header("User-Agent", USER_AGENT)
                candidate.headers.forEach { (k, v) -> builder.header(k, v) }
                http.newCall(builder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    rawBytes = resp.body.bytes()
                }
                sourceName = candidate.url.substringBefore('?').substringAfterLast('/')
            }
            if (rawBytes.isEmpty()) return@runCatching null

            var text = decodeText(rawBytes)
            if (text.startsWith("WEBVTT")) {
                target.writeText(text)
                return@runCatching target
            }
            if (sourceName.endsWith(".zip", true) || text.startsWith("PK")) return@runCatching null
            if (text.contains("-->")) {
                // Some .vtt files omit the WEBVTT header; SRT timestamps use commas.
                text = if (Regex("\\d{2}:\\d{2}:\\d{2},\\d{3}").containsMatchIn(text)) convertSrtToVtt(text)
                else "WEBVTT\n\n" + text.trimStart('\uFEFF', '\n', '\r', ' ')
                target.writeText(text)
                return@runCatching target
            }
            null
        }.getOrNull()
    }

    private fun localFileOf(url: String): File? {
        if (!url.startsWith("file:", ignoreCase = true)) return null
        return runCatching {
            if (url.startsWith("file://")) File(URI(url)) else File(URLDecoder.decode(url.removePrefix("file:"), "UTF-8"))
        }.getOrNull()
    }

    private fun decodeText(bytes: ByteArray): String {
        val text = String(bytes, Charsets.UTF_8)
        val replacementRatio = text.count { it == '\uFFFD' }.toFloat() / text.length.coerceAtLeast(1)
        return if (replacementRatio > 0.02) String(bytes, charset("windows-1256")) else text.removePrefix("\uFEFF")
    }

    suspend fun searchOnline(query: String, language: String, season: Int? = null, episode: Int? = null): OnlineSubtitleResult =
        withContext(Dispatchers.IO) {
            val key = apiKey
            if (key.isEmpty()) return@withContext OnlineSubtitleResult(error = "Add an OpenSubtitles API key in Settings to search online subtitles")
            if (query.isBlank()) return@withContext OnlineSubtitleResult()
            runCatching {
                val urlBuilder = "https://api.opensubtitles.com/api/v1/subtitles".toHttpUrl().newBuilder()
                    .addQueryParameter("query", query.trim())
                    .addQueryParameter("languages", normalizeLang(language))
                    .addQueryParameter("page", "1")
                if (season != null) urlBuilder.addQueryParameter("season_number", season.toString())
                if (episode != null) urlBuilder.addQueryParameter("episode_number", episode.toString())
                val req = Request.Builder().url(urlBuilder.build())
                    .header("Api-Key", key)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/json")
                    .build()
                http.newCall(req).execute().use { resp ->
                    val bodyText = resp.body.string()
                    if (!resp.isSuccessful) {
                        return@withContext OnlineSubtitleResult(error = "OpenSubtitles error (HTTP ${resp.code})${describeError(bodyText)}")
                    }
                    OnlineSubtitleResult(subtitles = parseSearchResponse(bodyText))
                }
            }.getOrElse { e ->
                OnlineSubtitleResult(error = "Subtitle search failed: ${e.message ?: e.javaClass.simpleName}")
            }
        }

    suspend fun downloadOnline(sub: OnlineSubtitle): Result<SubtitleCandidate> = withContext(Dispatchers.IO) {
        runCatching {
            val key = apiKey
            if (key.isEmpty()) throw IllegalStateException("OpenSubtitles API key missing")
            val body = buildJsonObject { put("file_id", sub.fileId) }.toString()
                .toRequestBody("application/json".toMediaType())
            val req = Request.Builder().url("https://api.opensubtitles.com/api/v1/download")
                .header("Api-Key", key)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .post(body)
                .build()
            http.newCall(req).execute().use { resp ->
                val text = resp.body.string()
                if (!resp.isSuccessful) {
                    val msg = describeError(text)
                    throw IllegalStateException(
                        when (resp.code) {
                            406 -> "OpenSubtitles download limit reached$msg"
                            401 -> "OpenSubtitles rejected the API key"
                            else -> "OpenSubtitles download failed (HTTP ${resp.code})$msg"
                        }
                    )
                }
                val obj = VelaJson.parseToJsonElement(text).jsonObject
                val link = (obj["link"] as? JsonPrimitive)?.contentOrNull
                    ?: throw IllegalStateException("OpenSubtitles returned no download link")
                val fileName = (obj["file_name"] as? JsonPrimitive)?.contentOrNull
                    ?: sub.release.ifBlank { sub.fileName }
                SubtitleCandidate(
                    url = link,
                    lang = sub.language,
                    label = fileName.ifBlank { langName(sub.language) },
                    source = "OpenSubtitles"
                )
            }
        }
    }

    private fun parseSearchResponse(text: String): List<OnlineSubtitle> {
        val root = VelaJson.parseToJsonElement(text).jsonObject
        val data = root["data"] as? JsonArray ?: return emptyList()
        val result = mutableListOf<OnlineSubtitle>()
        for (el in data) {
            val item = el as? JsonObject ?: continue
            val attrs = item["attributes"] as? JsonObject ?: continue
            val lang = (attrs["language"] as? JsonPrimitive)?.contentOrNull ?: continue
            val release = (attrs["release"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val downloads = (attrs["download_count"] as? JsonPrimitive)?.intOrNull ?: 0
            val files = attrs["files"] as? JsonArray
            val fileObj = files?.firstOrNull() as? JsonObject
            val fileId = (fileObj?.get("file_id") as? JsonPrimitive)?.intOrNull ?: continue
            val fileName = (fileObj?.get("file_name") as? JsonPrimitive)?.contentOrNull.orEmpty()
            result += OnlineSubtitle(fileId, lang, release, fileName, downloads)
        }
        return result.sortedByDescending { it.downloads }.take(15)
    }

    private fun describeError(body: String): String {
        val msg = runCatching {
            val obj = VelaJson.parseToJsonElement(body).jsonObject
            (obj["message"] as? JsonPrimitive)?.contentOrNull
        }.getOrNull()
        return if (msg.isNullOrBlank()) "" else ": $msg"
    }

    companion object {
        const val USER_AGENT = "VelaStream v1.0"

        private fun sha1(s: String): String =
            MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

        fun convertSrtToVtt(srt: String): String {
            val sb = StringBuilder("WEBVTT\n\n")
            val lines = srt.replace("\r\n", "\n").replace('\r', '\n').split('\n')
            val timeRegex = Regex("(\\d{2}:\\d{2}:\\d{2}),(\\d{3})")
            val arrowLine = Regex("\\d{1,2}:\\d{2}:\\d{2}[,.]\\d{1,3}\\s*-->\\s*\\d{1,2}:\\d{2}:\\d{2}[,.]\\d{1,3}")
            var i = 0
            while (i < lines.size) {
                val line = lines[i]
                val trimmed = line.trim()
                if (trimmed.matches(Regex("^\\d+$")) && i + 1 < lines.size && arrowLine.containsMatchIn(lines[i + 1])) {
                    i++
                    continue
                }
                if (arrowLine.containsMatchIn(trimmed)) {
                    sb.append(timeRegex.replace(trimmed, "$1.$2"))
                    // Implicit end times are not allowed in WebVTT; OpenSubtitles SRT lines are full ranges.
                } else {
                    sb.append(line)
                }
                sb.append('\n')
                i++
            }
            return sb.toString()
        }

        private val KNOWN_CODES = setOf(
            "en", "ar", "fr", "es", "de", "tr", "hi", "ur", "zh", "ru", "pt", "it", "ja", "ko", "nl", "pl",
            "sv", "da", "no", "fi", "cs", "sk", "hu", "ro", "el", "he", "fa", "id", "ms", "th", "vi", "uk", "bg", "sr", "hr", "bn", "ta", "te", "ml", "kn", "mr", "gu", "pa"
        )

        private val NAME_TO_CODE = mapOf(
            "english" to "en", "arabic" to "ar", "french" to "fr", "spanish" to "es", "german" to "de",
            "turkish" to "tr", "hindi" to "hi", "urdu" to "ur", "chinese" to "zh", "russian" to "ru",
            "portuguese" to "pt", "italian" to "it", "japanese" to "ja", "korean" to "ko", "dutch" to "nl",
            "polish" to "pl", "swedish" to "sv", "danish" to "da", "norwegian" to "no", "finnish" to "fi",
            "czech" to "cs", "greek" to "el", "hebrew" to "he", "persian" to "fa", "farsi" to "fa",
            "indonesian" to "id", "malay" to "ms", "thai" to "th", "vietnamese" to "vi", "ukrainian" to "uk",
            "romanian" to "ro", "hungarian" to "hu", "bengali" to "bn", "tamil" to "ta", "telugu" to "te",
            "malayalam" to "ml", "kannada" to "kn", "marathi" to "mr", "gujarati" to "gu", "punjabi" to "pa",
            "bulgarian" to "bg", "serbian" to "sr", "croatian" to "hr", "slovak" to "sk", "slovenian" to "sl"
        )

        private val CODE_TO_NAME = mapOf(
            "en" to "English", "ar" to "Arabic", "fr" to "French", "es" to "Spanish", "de" to "German",
            "tr" to "Turkish", "hi" to "Hindi", "ur" to "Urdu", "zh" to "Chinese", "ru" to "Russian",
            "pt" to "Portuguese", "it" to "Italian", "ja" to "Japanese", "ko" to "Korean", "nl" to "Dutch",
            "pl" to "Polish", "sv" to "Swedish", "da" to "Danish", "no" to "Norwegian", "fi" to "Finnish",
            "cs" to "Czech", "el" to "Greek", "he" to "Hebrew", "fa" to "Persian", "id" to "Indonesian",
            "ms" to "Malay", "th" to "Thai", "vi" to "Vietnamese", "uk" to "Ukrainian", "ro" to "Romanian",
            "hu" to "Hungarian", "bn" to "Bengali", "ta" to "Tamil", "te" to "Telugu", "ml" to "Malayalam",
            "kn" to "Kannada", "mr" to "Marathi", "gu" to "Gujarati", "pa" to "Punjabi", "bg" to "Bulgarian",
            "sr" to "Serbian", "hr" to "Croatian", "sk" to "Slovak", "sl" to "Slovenian"
        )

        val COMMON_LANGUAGES = listOf(
            "en" to "English", "ar" to "Arabic", "fr" to "French", "es" to "Spanish", "de" to "German",
            "tr" to "Turkish", "hi" to "Hindi", "ur" to "Urdu", "zh" to "Chinese", "ru" to "Russian",
            "pt" to "Portuguese", "it" to "Italian", "ja" to "Japanese", "ko" to "Korean", "fa" to "Persian",
            "id" to "Indonesian", "bn" to "Bengali", "ta" to "Tamil", "te" to "Telugu", "vi" to "Vietnamese"
        )
    }
}
