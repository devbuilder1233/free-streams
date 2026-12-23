package com.vela.stream.parental

import android.util.Base64
import com.vela.stream.core.MediaItem
import com.vela.stream.core.Prefs
import com.vela.stream.core.VelaJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

@Serializable
data class ParentalConfig(
    val pinSalt: String = "",
    val pinHash: String = "",
    val pinIterations: Int = 120_000,
    val enabled: Boolean = false,
    val lockApp: Boolean = false,
    val kidsMode: Boolean = false,
    val hideAdult: Boolean = true,
    val blockedKeywords: List<String> = emptyList(),
    val blockedProviders: List<String> = emptyList()
)

data class ParentalState(
    val config: ParentalConfig = ParentalConfig(),
    val unlocked: Boolean = false
) {
    val pinSet: Boolean get() = config.pinHash.isNotEmpty()
}

class ParentalManager(private val prefs: Prefs) {
    private val _state = MutableStateFlow(loadState())
    val state: StateFlow<ParentalState> = _state

    private fun loadState(): ParentalState {
        val raw = prefs.getString(KEY) ?: return ParentalState()
        val cfg = runCatching { VelaJson.decodeFromString(ParentalConfig.serializer(), raw) }
            .getOrElse { ParentalConfig() }
        return ParentalState(cfg, unlocked = false)
    }

    private fun save(cfg: ParentalConfig, unlocked: Boolean = _state.value.unlocked) {
        prefs.putString(KEY, VelaJson.encodeToString(ParentalConfig.serializer(), cfg))
        _state.value = ParentalState(cfg, unlocked)
    }

    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iterations = 120_000
        val hash = hashPin(pin, salt, iterations)
        save(_state.value.config.copy(
            pinSalt = Base64.encodeToString(salt, Base64.NO_WRAP),
            pinHash = Base64.encodeToString(hash, Base64.NO_WRAP),
            pinIterations = iterations
        ), unlocked = true)
    }

    fun verifyPin(pin: String): Boolean {
        val cfg = _state.value.config
        if (cfg.pinHash.isEmpty()) return true
        val salt = runCatching { Base64.decode(cfg.pinSalt, Base64.NO_WRAP) }.getOrNull() ?: return false
        val expected = runCatching { Base64.decode(cfg.pinHash, Base64.NO_WRAP) }.getOrNull() ?: return false
        val actual = hashPin(pin, salt, cfg.pinIterations)
        return MessageDigest.isEqual(expected, actual)
    }

    fun clearPin() {
        save(_state.value.config.copy(pinSalt = "", pinHash = "", enabled = false, lockApp = false, kidsMode = false))
    }

    fun unlock() { _state.value = ParentalState(_state.value.config, unlocked = true) }
    fun lock() { _state.value = ParentalState(_state.value.config, unlocked = false) }

    fun update(transform: (ParentalConfig) -> ParentalConfig) {
        save(transform(_state.value.config))
    }

    fun setEnabled(enabled: Boolean) = update { it.copy(enabled = enabled) }
    fun setLockApp(lock: Boolean) = update { it.copy(lockApp = lock) }
    fun setKidsMode(kids: Boolean) = update { it.copy(kidsMode = kids, enabled = if (kids) true else it.enabled, lockApp = if (kids) true else it.lockApp) }
    fun setHideAdult(hide: Boolean) = update { it.copy(hideAdult = hide) }
    fun addKeyword(word: String) {
        val w = word.trim().lowercase()
        if (w.isEmpty()) return
        update { if (it.blockedKeywords.contains(w)) it else it.copy(blockedKeywords = it.blockedKeywords + w) }
    }
    fun removeKeyword(word: String) = update { it.copy(blockedKeywords = it.blockedKeywords - word) }
    fun toggleBlockedProvider(id: String) = update {
        if (it.blockedProviders.contains(id)) it.copy(blockedProviders = it.blockedProviders - id)
        else it.copy(blockedProviders = it.blockedProviders + id)
    }

    fun isProviderBlocked(providerId: String): Boolean {
        val s = _state.value
        if (!s.config.enabled) return false
        return s.config.blockedProviders.contains(providerId)
    }

    fun isItemAllowed(
        item: MediaItem,
        providerAdult: Boolean = false,
        genres: List<String> = emptyList(),
        contentRating: String? = null
    ): Boolean {
        val s = _state.value
        if (!s.config.enabled) return true
        if (s.config.blockedProviders.contains(item.providerId)) return false
        if (providerAdult && s.config.hideAdult) return false
        val haystack = (item.title + " " + item.providerName + " " + genres.joinToString(" ")).lowercase()
        if (s.config.blockedKeywords.any { it.isNotBlank() && haystack.contains(it.lowercase()) }) return false
        if (s.config.hideAdult) {
            val rating = contentRating?.lowercase().orEmpty()
            if (rating.contains("tv-ma") || rating.contains("nc-17") || rating.contains("r18")) return false
            val t = item.title.lowercase()
            if (ADULT_WORDS.any { t.contains(it) }) return false
        }
        return true
    }

    companion object {
        private const val KEY = "parental_config_v1"
        private val ADULT_WORDS = listOf("xxx", "porn", "hentai", "nsfw", "18+", "erotic")
        private const val PBKDF2 = "PBKDF2WithHmacSHA256"

        fun hashPin(pin: String, salt: ByteArray, iterations: Int): ByteArray {
            val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, 256)
            return SecretKeyFactory.getInstance(PBKDF2).generateSecret(spec).encoded
        }

        fun isAdultType(typeName: String): Boolean = typeName.equals("NSFW", ignoreCase = true)
    }
}
