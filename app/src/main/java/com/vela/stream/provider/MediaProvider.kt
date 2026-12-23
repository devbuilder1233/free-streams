package com.vela.stream.provider

import com.vela.stream.core.EpisodeItem
import com.vela.stream.core.HomeSection
import com.vela.stream.core.MediaDetails
import com.vela.stream.core.MediaItem
import com.vela.stream.core.StreamResult

interface MediaProvider {
    val id: String
    val name: String
    val isAdult: Boolean
    val isExtension: Boolean
    /** Human readable origin, e.g. "Built-in" or repository name. */
    val origin: String get() = "Built-in"

    suspend fun home(): List<HomeSection>
    suspend fun search(query: String): List<MediaItem>
    suspend fun details(item: MediaItem): MediaDetails
    suspend fun streams(item: MediaItem, episode: EpisodeItem?): StreamResult
}
