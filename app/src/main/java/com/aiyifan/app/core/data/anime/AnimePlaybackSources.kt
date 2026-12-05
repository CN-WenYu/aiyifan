package com.aiyifan.app.core.data.anime

import com.aiyifan.app.core.model.Episode
import com.aiyifan.app.core.model.VideoDetail

internal data class AnimeLineKey(val siteId: String, val channel: String?)

internal data class AnimePlaybackLine(val key: AnimeLineKey, val entryId: String)

internal data class AnimePlaybackSite(val id: String, val name: String, val iconUrl: String? = null)

internal interface AnimePlaybackSources {
    suspend fun sites(): List<AnimePlaybackSite>
    suspend fun lines(detail: VideoDetail, episode: Episode, siteId: String): List<AnimePlaybackLine>
    suspend fun stream(line: AnimePlaybackLine): AnimeStream?
    fun rememberedLine(mediaKey: String): AnimeLineKey?
    fun rememberLine(mediaKey: String, key: AnimeLineKey)
}
