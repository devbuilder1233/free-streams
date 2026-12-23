package com.vela.stream.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.builtins.ListSerializer

class LibraryStore(private val prefs: Prefs) {
    private val historySerializer = ListSerializer(HistoryEntry.serializer())
    private val itemSerializer = ListSerializer(MediaItem.serializer())

    private val _history = MutableStateFlow(loadHistory())
    val history: StateFlow<List<HistoryEntry>> = _history

    private val _watchlist = MutableStateFlow(loadWatchlist())
    val watchlist: StateFlow<List<MediaItem>> = _watchlist

    private fun loadHistory(): List<HistoryEntry> {
        val raw = prefs.getString(KEY_HISTORY) ?: return emptyList()
        return runCatching { VelaJson.decodeFromString(historySerializer, raw) }.getOrElse { emptyList() }
    }

    private fun loadWatchlist(): List<MediaItem> {
        val raw = prefs.getString(KEY_WATCHLIST) ?: return emptyList()
        return runCatching { VelaJson.decodeFromString(itemSerializer, raw) }.getOrElse { emptyList() }
    }

    private fun persistHistory(list: List<HistoryEntry>) {
        prefs.putString(KEY_HISTORY, VelaJson.encodeToString(historySerializer, list))
        _history.value = list
    }

    private fun persistWatchlist(list: List<MediaItem>) {
        prefs.putString(KEY_WATCHLIST, VelaJson.encodeToString(itemSerializer, list))
        _watchlist.value = list
    }

    fun inWatchlist(item: MediaItem): Boolean = _watchlist.value.any { it.key == item.key }

    fun toggleWatchlist(item: MediaItem) {
        val current = _watchlist.value
        persistWatchlist(if (current.any { it.key == item.key }) current.filterNot { it.key == item.key } else listOf(item) + current)
    }

    fun removeFromWatchlist(key: String) = persistWatchlist(_watchlist.value.filterNot { it.key == key })

    fun recordProgress(item: MediaItem, episode: EpisodeItem?, positionMs: Long, durationMs: Long) {
        if (positionMs < 0) return
        val entry = HistoryEntry(item, episode, positionMs, durationMs, System.currentTimeMillis())
        val list = listOf(entry) + _history.value.filterNot { it.entryKey == entry.entryKey }
        persistHistory(list.take(120))
    }

    fun removeHistory(entryKey: String) = persistHistory(_history.value.filterNot { it.entryKey == entryKey })
    fun clearHistory() = persistHistory(emptyList())

    fun progressFor(item: MediaItem, episode: EpisodeItem?): Long {
        val key = item.key + "|" + (episode?.data ?: "")
        return _history.value.firstOrNull { it.entryKey == key }?.positionMs ?: 0L
    }

    fun continueWatching(): List<HistoryEntry> =
        _history.value.filter { !it.finished && it.positionMs > 3000 }.sortedByDescending { it.updatedAt }.take(20)

    companion object {
        private const val KEY_HISTORY = "watch_history_v1"
        private const val KEY_WATCHLIST = "watchlist_v1"
    }
}
