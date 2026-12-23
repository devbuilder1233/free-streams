package com.vela.stream.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.vela.stream.BuildConfig
import com.vela.stream.core.Prefs
import com.vela.stream.core.VelaJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

@Serializable
data class UpdateManifest(
    val versionCode: Int,
    val versionName: String = "",
    val apkUrl: String,
    val sha256: String = "",
    val changelog: String = "",
    val minSdk: Int = 23,
    val mandatory: Boolean = false
)

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data object UpToDate : UpdateUiState
    data class Available(val manifest: UpdateManifest) : UpdateUiState
    data class Downloading(val manifest: UpdateManifest, val progress: Float) : UpdateUiState
    data class Ready(val manifest: UpdateManifest, val apkFile: String) : UpdateUiState
    data class Failed(val message: String) : UpdateUiState
}

class UpdateManager(
    private val context: Context,
    private val http: OkHttpClient,
    private val prefs: Prefs
) {
    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = _state

    val manifestUrl: String
        get() = prefs.settings.value.updateManifestOverride.trim().ifEmpty { BuildConfig.UPDATE_MANIFEST_URL.trim() }

    val isConfigured: Boolean get() = manifestUrl.isNotEmpty()

    fun currentVersionLabel(): String = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

    private val updatesDir: File get() = File(context.cacheDir, "updates").apply { mkdirs() }

    suspend fun check(): UpdateUiState = withContext(Dispatchers.IO) {
        if (!isConfigured) {
            _state.value = UpdateUiState.Failed("No update manifest URL is configured for this build")
            return@withContext _state.value
        }
        _state.value = UpdateUiState.Checking
        val result = runCatching {
            val req = Request.Builder().url(manifestUrl).header("User-Agent", USER_AGENT).build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Update server returned HTTP ${resp.code}")
                val text = resp.body.string()
                val manifest = VelaJson.decodeFromString(UpdateManifest.serializer(), text)
                if (manifest.versionCode > BuildConfig.VERSION_CODE) {
                    val existing = File(updatesDir, "vela-${manifest.versionName.ifBlank { manifest.versionCode.toString() }}.apk")
                    val expected = normalizeSha(manifest.sha256)
                    if (existing.exists() && (expected == null || expected.equals(sha256Of(existing), true))) {
                        UpdateUiState.Ready(manifest, existing.absolutePath)
                    } else {
                        UpdateUiState.Available(manifest)
                    }
                } else {
                    UpdateUiState.UpToDate
                }
            }
        }
        _state.value = result.getOrElse { UpdateUiState.Failed(it.message ?: "Update check failed") }
        _state.value
    }

    suspend fun download(manifest: UpdateManifest): File? = withContext(Dispatchers.IO) {
        _state.value = UpdateUiState.Downloading(manifest, 0f)
        runCatching {
            val expected = normalizeSha(manifest.sha256)
            val target = File(updatesDir, "vela-${manifest.versionName.ifBlank { manifest.versionCode.toString() }}.apk")
            if (target.exists() && expected != null && expected.equals(sha256Of(target), true)) {
                _state.value = UpdateUiState.Ready(manifest, target.absolutePath)
                return@runCatching target
            }
            val part = File(updatesDir, target.name + ".part")
            val req = Request.Builder().url(manifest.apkUrl).header("User-Agent", USER_AGENT).build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("APK download failed: HTTP ${resp.code}")
                val total = resp.body.contentLength()
                var done = 0L
                var lastReport = 0L
                FileOutputStream(part, false).use { out ->
                    val input = resp.body.byteStream()
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read == -1) break
                        out.write(buf, 0, read)
                        done += read
                        val now = System.currentTimeMillis()
                        if (now - lastReport > 200L) {
                            lastReport = now
                            _state.value = UpdateUiState.Downloading(manifest, if (total > 0) (done.toFloat() / total) else 0f)
                        }
                    }
                }
            }
            val actual = sha256Of(part)
            if (expected != null && !expected.equals(actual, true)) {
                part.delete()
                throw IOException("Update file failed integrity verification (SHA-256 mismatch)")
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            _state.value = UpdateUiState.Ready(manifest, target.absolutePath)
            target
        }.onFailure { e ->
            _state.value = UpdateUiState.Failed(e.message ?: "Update download failed")
        }.getOrNull()
    }

    suspend fun downloadAndInstall(manifest: UpdateManifest): Boolean {
        val file = download(manifest) ?: return false
        return installApk(file)
    }

    /** Returns true if the system installer was launched, false if the user must grant install permission first. */
    fun installApk(file: File): Boolean {
        if (!file.exists()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            runCatching {
                val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }
            return false
        }
        return runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.isSuccess
    }

    fun cleanupOld() {
        runCatching {
            val dir = updatesDir
            dir.listFiles()?.forEach { f ->
                if (f.name.endsWith(".part") && System.currentTimeMillis() - f.lastModified() > 60 * 60 * 1000L) f.delete()
            }
            // Keep only the newest apk.
            val apks = dir.listFiles { f -> f.name.endsWith(".apk") }?.sortedByDescending { it.lastModified() }.orEmpty()
            apks.drop(1).forEach { it.delete() }
        }
    }

    fun updateState(value: UpdateUiState) { _state.value = value }

    companion object {
        private const val USER_AGENT = "VelaStream/1.0 (Android)"

        fun normalizeSha(raw: String): String? {
            val hex = raw.trim().substringAfter("sha256-", raw.trim()).lowercase()
            return hex.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
        }

        fun sha256Of(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val r = input.read(buf)
                    if (r == -1) break
                    md.update(buf, 0, r)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
