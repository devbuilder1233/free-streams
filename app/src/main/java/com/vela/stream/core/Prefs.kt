package com.vela.stream.core

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class AppSettings(
    val themeMode: Int = 1, // 0 system, 1 dark, 2 light (default dark)
    val dynamicColor: Boolean = false,
    val autoPlayNext: Boolean = true,
    val subtitleLang: String = "en",
    val subtitleScale: Float = 1f,
    val subtitleStyle: Int = 0, // 0 outline, 1 box, 2 plain
    val autoDownloadSubtitles: Boolean = true,
    val openSubtitlesApiKey: String = "",
    val maxDownloadQuality: Int = 1080,
    val autoUpdateExtensions: Boolean = false,
    val autoCheckAppUpdates: Boolean = false,
    val autoInstallAppUpdates: Boolean = false,
    val updateManifestOverride: String = ""
)

val VelaJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    isLenient = true
}

class Prefs(context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("vela_prefs", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings

    private fun loadSettings(): AppSettings {
        val raw = sp.getString(KEY_SETTINGS, null)
        if (!sp.getBoolean(KEY_UPDATE_DEFAULTS_APPLIED, false)) {
            sp.edit().putBoolean(KEY_UPDATE_DEFAULTS_APPLIED, true).apply()
            if (raw != null) {
                val loaded = runCatching { VelaJson.decodeFromString(AppSettings.serializer(), raw) }
                    .getOrElse { AppSettings() }
                val migrated = loaded.copy(autoUpdateExtensions = false, autoCheckAppUpdates = false)
                sp.edit().putString(KEY_SETTINGS, VelaJson.encodeToString(AppSettings.serializer(), migrated)).apply()
                return migrated
            }
            return AppSettings()
        }
        if (raw == null) return AppSettings()
        return runCatching { VelaJson.decodeFromString(AppSettings.serializer(), raw) }.getOrElse { AppSettings() }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val updated = transform(_settings.value)
        sp.edit().putString(KEY_SETTINGS, VelaJson.encodeToString(AppSettings.serializer(), updated)).apply()
        _settings.value = updated
    }

    fun getString(key: String, def: String? = null): String? = sp.getString(key, def)
    fun putString(key: String, value: String?) { sp.edit().putString(key, value).apply() }
    fun getBoolean(key: String, def: Boolean = false): Boolean = sp.getBoolean(key, def)
    fun putBoolean(key: String, value: Boolean) { sp.edit().putBoolean(key, value).apply() }

    companion object {
        private const val KEY_SETTINGS = "app_settings_v1"
        private const val KEY_UPDATE_DEFAULTS_APPLIED = "update_defaults_off_v1"
    }
}
