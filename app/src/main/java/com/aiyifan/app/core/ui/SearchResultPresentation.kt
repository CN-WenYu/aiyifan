package com.aiyifan.app.core.ui

import com.aiyifan.app.core.data.anime.isAnimeKey
import com.aiyifan.app.core.model.Episode
import com.aiyifan.app.core.model.VideoDetail
import com.aiyifan.app.core.model.VideoSummary

enum class SearchPageState(
    val showResults: Boolean,
    val showMessage: Boolean,
    val showRetry: Boolean,
) {
    Loading(showResults = true, showMessage = true, showRetry = false),
    Success(showResults = true, showMessage = false, showRetry = false),
    Empty(showResults = true, showMessage = true, showRetry = false),
    Failure(showResults = true, showMessage = true, showRetry = true),
}

data class SearchResultPresentation(
    val primaryMeta: String,
    val secondaryMeta: String,
    val credits: String,
    val episodeLabels: List<String>,
    val showEpisodePreviews: Boolean,
    val synopsis: String,
    val episodeCount: Int?,
) {
    companion object {
        fun from(video: VideoSummary, detail: VideoDetail? = null): SearchResultPresentation {
            val primaryType = video.mediaType?.takeIf(String::isNotBlank)
                ?: video.contentType?.takeIf(String::isNotBlank)
            val anime = video.mediaKey.isAnimeKey()
            val episodeLabels = if (anime && detail != null) {
                detail.episodes.take(6).map { it.episodeTitle.substringBefore(" · ") }
            } else {
                video.episodePreviews.take(6).map(Episode::episodeTitle)
            }
            return SearchResultPresentation(
                primaryMeta = listOfNotNull(video.year, primaryType).joinToString(" / "),
                secondaryMeta = listOfNotNull(
                    video.contentType?.takeIf { it.isNotBlank() && it != primaryType },
                    video.area,
                    video.updateStatus,
                ).joinToString(" / "),
                credits = listOfNotNull(
                    video.director?.takeIf(String::isNotBlank)?.let { "导演：$it" },
                    video.actor?.takeIf(String::isNotBlank)?.let { "主演：$it" },
                ).joinToString("\n"),
                episodeLabels = episodeLabels,
                showEpisodePreviews = episodeLabels.isNotEmpty(),
                synopsis = if (anime) detail?.introduce.orEmpty().trim() else "",
                episodeCount = detail?.episodes?.size?.takeIf { it > 0 },
            )
        }
    }
}
