package com.vela.stream.download

import android.content.Context
import com.vela.stream.core.StreamType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

data class HlsVariant(
    val url: String,
    val bandwidth: Int,
    val width: Int?,
    val height: Int?,
    val audioGroup: String?
)

data class HlsAudioRendition(
    val groupId: String,
    val name: String,
    val language: String?,
    val uri: String?,
    val isDefault: Boolean
)

object HlsPlaylist {
    fun parseAttributes(attrText: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        var i = 0
        val s = attrText
        while (i < s.length) {
            while (i < s.length && (s[i] == ' ' || s[i] == ',')) i++
            if (i >= s.length) break
            val eq = s.indexOf('=', i)
            if (eq < 0) break
            val key = s.substring(i, eq).trim()
            i = eq + 1
            val value: String
            if (i < s.length && s[i] == '"') {
                val end = s.indexOf('"', i + 1)
                if (end < 0) { value = s.substring(i + 1); i = s.length }
                else { value = s.substring(i + 1, end); i = end + 1 }
            } else {
                val comma = s.indexOf(',', i)
                if (comma < 0) { value = s.substring(i).trim(); i = s.length }
                else { value = s.substring(i, comma).trim(); i = comma }
            }
            result[key] = value
        }
        return result
    }

    fun resolveUri(baseUrl: String, ref: String): String {
        if (ref.startsWith("http://", true) || ref.startsWith("https://", true)) return ref
        return runCatching {
            val base: HttpUrl = baseUrl.toHttpUrl()
            base.resolve(ref)?.toString() ?: ref
        }.getOrElse { ref }
    }

    fun parseMaster(text: String, baseUrl: String): List<HlsVariant> {
        val lines = text.split('\n').map { it.trim() }
        val variants = mutableListOf<HlsVariant>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val attrs = parseAttributes(line.substringAfter("#EXT-X-STREAM-INF:"))
                var j = i + 1
                while (j < lines.size && (lines[j].isEmpty() || lines[j].startsWith("#"))) j++
                if (j < lines.size) {
                    val bw = attrs["BANDWIDTH"]?.toIntOrNull() ?: 0
                    val res = attrs["RESOLUTION"]
                    val w = res?.substringBefore('x')?.toIntOrNull()
                    val h = res?.substringAfter('x', "")?.toIntOrNull()
                    variants += HlsVariant(resolveUri(baseUrl, lines[j]), bw, w, h, attrs["AUDIO"])
                }
                i = j
            } else i++
        }
        return variants
    }

    fun parseAudioRenditions(text: String, baseUrl: String): List<HlsAudioRendition> {
        val result = mutableListOf<HlsAudioRendition>()
        for (raw in text.split('\n')) {
            val line = raw.trim()
            if (!line.startsWith("#EXT-X-MEDIA:")) continue
            val attrs = parseAttributes(line.substringAfter("#EXT-X-MEDIA:"))
            if (!attrs["TYPE"].equals("AUDIO", ignoreCase = true)) continue
            val uri = attrs["URI"]?.let { resolveUri(baseUrl, it) }
            result += HlsAudioRendition(
                groupId = attrs["GROUP-ID"] ?: "",
                name = attrs["NAME"] ?: "Audio",
                language = attrs["LANGUAGE"],
                uri = uri,
                isDefault = attrs["DEFAULT"].equals("YES", ignoreCase = true)
            )
        }
        return result
    }

    /** Prefers the highest quality variant whose height does not exceed [maxHeight]. */
    fun pickVariant(variants: List<HlsVariant>, maxHeight: Int): HlsVariant? {
        if (variants.isEmpty()) return null
        val capped = variants.filter { it.height != null && it.height <= maxHeight && it.height > 0 }
        if (capped.isNotEmpty()) return capped.maxByOrNull { it.bandwidth.takeIf { b -> b > 0 } ?: (it.height ?: 0) }
        val withRes = variants.filter { it.height != null && it.height > 0 }
        if (withRes.isNotEmpty()) {
            val under = withRes.filter { it.height!! <= maxHeight }
            return (under.ifEmpty { withRes }).minByOrNull { it.height ?: 0 }
        }
        return variants.maxByOrNull { it.bandwidth }
    }

    fun pickAudio(renditions: List<HlsAudioRendition>, groupId: String?): HlsAudioRendition? {
        if (groupId == null) return null
        val candidates = renditions.filter { it.groupId == groupId && !it.uri.isNullOrBlank() }
        return candidates.firstOrNull { it.isDefault } ?: candidates.firstOrNull()
    }

    fun ivFromSequence(sequence: Long): ByteArray {
        val iv = ByteArray(16)
        var v = sequence
        for (i in 15 downTo 0) {
            iv[i] = (v and 0xFF).toByte()
            v = v ushr 8
        }
        return iv
    }

    fun parseIv(hex: String): ByteArray {
        val clean = hex.trim().removePrefix("0x").removePrefix("0X").padStart(32, '0').takeLast(32)
        return ByteArray(16) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }
}

class DownloadEngine(private val context: Context, private val http: OkHttpClient) {
    data class Result(val localPath: String, val bytesDone: Long, val bytesTotal: Long)

    suspend fun run(
        record: DownloadRecord,
        maxHeight: Int,
        onProgress: suspend (Long, Long) -> Unit
    ): Result = withContext(Dispatchers.IO) {
        val dir = DownloadStore.downloadDir(context, record.id).apply { mkdirs() }
        val url = record.source.url
        val hls = record.source.type == StreamType.HLS || url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)
        val dash = record.source.type == StreamType.DASH || url.substringBefore('?').endsWith(".mpd", ignoreCase = true)
        when {
            dash -> throw IOException("DASH downloads are not supported. Choose an HLS or MP4 source.")
            hls -> downloadHls(record, dir, maxHeight, onProgress)
            else -> downloadProgressive(record, dir, onProgress)
        }
    }

    private suspend fun downloadProgressive(
        record: DownloadRecord,
        dir: File,
        onProgress: suspend (Long, Long) -> Unit
    ): Result {
        val ext = guessExtension(record.source.url, "mp4")
        val target = File(dir, "video.$ext")
        val part = File(dir, "video.$ext.part")
        val existing = if (part.exists()) part.length() else 0L
        val builder = Request.Builder().url(record.source.url).header("User-Agent", USER_AGENT)
        record.source.headers.forEach { (k, v) -> builder.header(k, v) }
        if (existing > 0) builder.header("Range", "bytes=$existing-")

        http.newCall(builder.build()).execute().use { resp ->
            var append = false
            var total = 0L
            var startOffset = existing
            when {
                resp.code == 206 -> {
                    append = true
                    total = existing + resp.body.contentLength().coerceAtLeast(0)
                }
                resp.code == 200 -> {
                    append = false
                    startOffset = 0L
                    total = resp.body.contentLength().coerceAtLeast(0)
                }
                resp.code == 416 && existing > 0 -> {
                    finalizePart(part, target)
                    return Result(target.absolutePath, existing, existing)
                }
                !resp.isSuccessful -> throw IOException("Download failed: HTTP ${resp.code}")
            }
            var done = startOffset
            var lastReport = 0L
            FileOutputStream(part, append).use { out ->
                val input = resp.body.byteStream()
                val buf = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buf)
                    if (read == -1) break
                    out.write(buf, 0, read)
                    done += read
                    val now = System.currentTimeMillis()
                    if (now - lastReport >= 250L) {
                        lastReport = now
                        onProgress(done, maxOf(total, done))
                    }
                }
                out.flush()
            }
            onProgress(done, maxOf(total, done))
            finalizePart(part, target)
            return Result(target.absolutePath, done, maxOf(total, done))
        }
    }

    private fun finalizePart(part: File, target: File) {
        if (target.exists()) target.delete()
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
        }
    }

    private suspend fun downloadHls(
        record: DownloadRecord,
        dir: File,
        maxHeight: Int,
        onProgress: suspend (Long, Long) -> Unit
    ): Result {
        val headers = record.source.headers
        val rootUrl = record.source.url
        val text = fetchText(rootUrl, headers)
        if (text.contains("#EXT-X-STREAM-INF")) {
            val variants = HlsPlaylist.parseMaster(text, rootUrl)
            val chosen = HlsPlaylist.pickVariant(variants, maxHeight)
                ?: throw IOException("No playable variants found in HLS master playlist")
            val audio = HlsPlaylist.pickAudio(HlsPlaylist.parseAudioRenditions(text, rootUrl), chosen.audioGroup)

            val videoDir = if (audio != null) File(dir, "video").apply { mkdirs() } else dir
            val videoResult = downloadMediaPlaylist(chosen.url, headers, videoDir, maxHeight, onProgress)
            if (audio == null || audio.uri == null) {
                return Result(videoResult.indexFile, videoResult.segmentsDone, videoResult.segmentsDone)
            }
            val audioDir = File(dir, "audio").apply { mkdirs() }
            val audioResult = downloadMediaPlaylist(audio.uri, headers, audioDir, maxHeight, null)
            val master = buildString {
                append("#EXTM3U\n")
                append("#EXT-X-VERSION:3\n")
                append("#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"vela-audio\",NAME=\"")
                append(audio.name.replace("\"", ""))
                append("\"")
                if (!audio.language.isNullOrBlank()) append(",LANGUAGE=\"").append(audio.language).append("\"")
                append(",DEFAULT=YES,AUTOSELECT=YES,URI=\"audio/index.m3u8\"\n")
                append("#EXT-X-STREAM-INF:BANDWIDTH=").append(maxOf(chosen.bandwidth, 1))
                if (chosen.width != null && chosen.height != null) append(",RESOLUTION=${chosen.width}x${chosen.height}")
                append(",AUDIO=\"vela-audio\"\n")
                append("video/index.m3u8\n")
            }
            val masterFile = File(dir, "index.m3u8")
            masterFile.writeText(master)
            return Result(masterFile.absolutePath, videoResult.segmentsDone + audioResult.segmentsDone, videoResult.segmentsDone + audioResult.segmentsDone)
        }
        val media = downloadMediaPlaylist(rootUrl, headers, dir, maxHeight, onProgress)
        return Result(media.indexFile, media.segmentsDone, media.segmentsDone)
    }

    private data class MediaResult(val indexFile: String, val segmentsDone: Long)

    /**
     * Downloads a media playlist, its keys, init segment and media segments into [outDir],
     * decrypting AES-128 segments and rewriting the playlist to point at local files.
     */
    private suspend fun downloadMediaPlaylist(
        playlistUrl: String,
        headers: Map<String, String>,
        outDir: File,
        maxHeight: Int,
        onProgress: (suspend (Long, Long) -> Unit)?
    ): MediaResult {
        outDir.mkdirs()
        var text = fetchText(playlistUrl, headers)
        if (text.contains("#EXT-X-STREAM-INF")) {
            // Nested master playlist: follow the best variant.
            val variants = HlsPlaylist.parseMaster(text, playlistUrl)
            val chosen = HlsPlaylist.pickVariant(variants, maxHeight) ?: throw IOException("No variants in nested playlist")
            return downloadMediaPlaylist(chosen.url, headers, outDir, maxHeight, onProgress)
        }
        if (!text.contains("#EXT-X-ENDLIST")) throw IOException("Live HLS streams cannot be downloaded")
        if (text.contains("#EXT-X-BYTERANGE")) throw IOException("Byte-range HLS playlists are not supported for offline download")

        val rawLines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val segmentLines = rawLines.filter { it.isNotBlank() && !it.startsWith("#") }
        val totalSegments = segmentLines.size
        if (totalSegments == 0) throw IOException("HLS playlist contains no segments")

        var mediaSequence = 0L
        for (line in rawLines) {
            if (line.startsWith("#EXT-X-MEDIA-SEQUENCE:")) {
                mediaSequence = line.substringAfter(':').trim().toLongOrNull() ?: 0L
            }
        }

        data class Key(val uri: String, val iv: ByteArray?)
        var currentKey: Key? = null
        val keyCache = mutableMapOf<String, ByteArray>()
        val output = StringBuilder("#EXTM3U\n")
        var segmentIndex = 0
        var mapIndex = 0
        var pendingExtinf = false

        for (raw in rawLines) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("#EXT-X-KEY:") -> {
                    val attrs = HlsPlaylist.parseAttributes(line.substringAfter("#EXT-X-KEY:"))
                    val method = attrs["METHOD"]?.uppercase() ?: "NONE"
                    currentKey = when (method) {
                        "NONE" -> null
                        "AES-128" -> {
                            val uri = attrs["URI"] ?: throw IOException("Encrypted HLS playlist is missing key URI")
                            Key(HlsPlaylist.resolveUri(playlistUrl, uri), attrs["IV"]?.let { HlsPlaylist.parseIv(it) })
                        }
                        else -> throw IOException("Unsupported HLS encryption method: $method")
                    }
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val attrs = HlsPlaylist.parseAttributes(line.substringAfter("#EXT-X-MAP:"))
                    val uri = attrs["URI"] ?: continue
                    val resolved = HlsPlaylist.resolveUri(playlistUrl, uri)
                    var bytes = fetchBytes(resolved, headers)
                    val key = currentKey
                    if (key != null) {
                        val keyBytes = keyCache.getOrPut(key.uri) { fetchBytes(key.uri, headers) }
                        val iv = key.iv ?: throw IOException("Encrypted HLS init segment without explicit IV is not supported")
                        bytes = decryptAes128(bytes, keyBytes, iv)
                    }
                    val localName = "init_${mapIndex++}.mp4"
                    File(outDir, localName).writeBytes(bytes)
                    output.append("#EXT-X-MAP:URI=\"").append(localName).append("\"")
                    attrs["BYTERANGE"]?.let { output.append(",BYTERANGE=\"").append(it).append("\"") }
                    output.append('\n')
                }
                line.startsWith("#EXTINF") -> {
                    pendingExtinf = true
                    output.append(line).append('\n')
                }
                line.startsWith("#") -> {
                    // Keep non-key tags; EXT-X-STREAM-INF cannot appear in a media playlist.
                    if (!line.startsWith("#EXT-X-ENDLIST")) output.append(line).append('\n')
                }
                else -> {
                    // Segment URI
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    val resolved = HlsPlaylist.resolveUri(playlistUrl, line)
                    var bytes = fetchBytes(resolved, headers)
                    val key = currentKey
                    if (key != null) {
                        val keyBytes = keyCache.getOrPut(key.uri) { fetchBytes(key.uri, headers) }
                        val iv = key.iv ?: HlsPlaylist.ivFromSequence(mediaSequence + segmentIndex)
                        bytes = decryptAes128(bytes, keyBytes, iv)
                    }
                    val ext = guessSegmentExtension(line)
                    val localName = "seg_%05d.%s".format(segmentIndex, ext)
                    File(outDir, localName).writeBytes(bytes)
                    output.append(localName).append('\n')
                    segmentIndex++
                    pendingExtinf = false
                    onProgress?.invoke(segmentIndex.toLong(), totalSegments.toLong())
                }
            }
        }
        output.append("#EXT-X-ENDLIST\n")
        val indexFile = File(outDir, "index.m3u8")
        indexFile.writeText(output.toString())
        if (pendingExtinf) throw IOException("Malformed HLS playlist")
        return MediaResult(indexFile.absolutePath, segmentIndex.toLong())
    }

    private fun decryptAes128(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(data)
    }

    private fun fetchText(url: String, headers: Map<String, String>): String {
        val builder = Request.Builder().url(url).header("User-Agent", USER_AGENT)
        headers.forEach { (k, v) -> builder.header(k, v) }
        http.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} while fetching playlist")
            return resp.body.string()
        }
    }

    private fun fetchBytes(url: String, headers: Map<String, String>): ByteArray {
        val builder = Request.Builder().url(url).header("User-Agent", USER_AGENT)
        headers.forEach { (k, v) -> builder.header(k, v) }
        http.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} while downloading $url")
            return resp.body.bytes()
        }
    }

    companion object {
        const val USER_AGENT = "VelaStream/1.0 (Android)"

        fun guessExtension(url: String, fallback: String): String {
            val path = url.substringBefore('?').substringBefore('#')
            val name = path.substringAfterLast('/')
            val ext = name.substringAfterLast('.', "").lowercase()
            return if (ext in setOf("mp4", "mkv", "webm", "m4v", "mov", "ts", "3gp")) ext else fallback
        }

        fun guessSegmentExtension(uri: String): String {
            val path = uri.substringBefore('?').substringBefore('#')
            val ext = path.substringAfterLast('.', "").lowercase()
            return if (ext in setOf("ts", "m4s", "mp4", "aac", "m4a", "mp3")) ext else "ts"
        }
    }
}
