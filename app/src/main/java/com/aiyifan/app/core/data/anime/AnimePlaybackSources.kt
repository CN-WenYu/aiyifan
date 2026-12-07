package com.aiyifan.app.core.data.anime

import com.aiyifan.app.core.model.Episode
import com.aiyifan.app.core.model.VideoDetail
import kotlinx.coroutines.flow.StateFlow

internal data class AnimeLineKey(val siteId: String, val channel: String?)

internal data class AnimePlaybackLine(val key: AnimeLineKey, val entryId: String, val exactMatch: Boolean = true)

internal data class AnimePlaybackSite(
    val id: String,
    val name: String,
    val iconUrl: String? = null,
    val tier: Long = 2,
    val channelTiers: Map<String, Long> = emptyMap(),
) {
    fun tierOf(channel: String?): Long = channelTiers[channel] ?: tier
}

internal interface AnimePlaybackSources {
    val revision: StateFlow<Long>? get() = null

    suspend fun sites(): List<AnimePlaybackSite>
    suspend fun lines(detail: VideoDetail, episode: Episode, siteId: String): List<AnimePlaybackLine>
    suspend fun stream(line: AnimePlaybackLine): AnimeStream?
    fun rememberedLine(mediaKey: String): AnimeLineKey?
    fun rememberLine(mediaKey: String, key: AnimeLineKey)
    fun playedLine(mediaKey: String, episodeKey: String): AnimePlaybackLine? = null
    fun savePlayedLine(mediaKey: String, episodeKey: String, line: AnimePlaybackLine) = Unit
    fun forgetPlayedLine(mediaKey: String, episodeKey: String, line: AnimePlaybackLine) = Unit
}
