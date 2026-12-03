package com.aiyifan.app.core.data.anime

import android.content.SharedPreferences
import com.aiyifan.app.core.data.SearchResultCache
import com.aiyifan.app.core.model.Episode
import com.aiyifan.app.core.model.VideoDetail
import com.aiyifan.app.core.model.VideoSummary
import java.math.BigDecimal

internal class AnimeOnlineSources(
    private val subscription: AnimeSubscription,
    private val xifan: XifanSource,
    private val web: WebAnimeSource,
    private val preferences: SharedPreferences,
) {
    private var searchCache = SearchResultCache()
    private val recentHits = object : LinkedHashMap<String, ProviderHit>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ProviderHit>?) = size > 128
    }

    suspend fun available() = subscription.current().sources

    suspend fun update() {
        subscription.update()
        xifan.invalidateMatches()
        synchronized(recentHits) {
            searchCache = SearchResultCache()
            recentHits.clear()
        }
    }

    suspend fun search(sourceId: String, keyword: String): List<VideoSummary> {
        val cache = synchronized(recentHits) { searchCache }
        val source = source(sourceId)
        return cache.get("$sourceId:$keyword") {
            hits(source, keyword).map { hit ->
                val key = AnimeSourceKey(sourceId, hit.id).encode()
                synchronized(recentHits) { if (cache === searchCache) recentHits[key] = hit }
                VideoSummary(key, title = hit.name, coverUrl = hit.cover.orEmpty(), videoType = 2, year = hit.year)
            }.distinctBy(VideoSummary::mediaKey)
        }
    }

    suspend fun detail(key: AnimeSourceKey): VideoDetail {
        val data = title(source(key.sourceId), key.entryId)
        return VideoDetail(
            mediaKey = key.encode(),
            title = data.hit.name,
            coverUrl = data.hit.cover.orEmpty(),
            videoType = 2,
            introduce = data.description,
            publishTime = data.hit.year,
            sourceOriginalTitle = data.hit.original,
            commentEnabled = false,
            episodes = data.episodes.distinctBy { episode ->
                episode.number.positiveNumber()?.let { "number:$it" } ?: episode.id
            }.mapIndexed { index, episode ->
                Episode(episode.key(), episode.name, index + 1, null, sourceEpisodeNumber = episode.number)
            },
        )
    }

    suspend fun defaultSource(mediaKey: String): String {
        val last = preferences.getString(mediaKey, null)
        val installed = subscription.current()
        if (last != null && installed.source(last) != null) return last
        return AnimeSourceKey.parse(mediaKey)?.sourceId ?: XIFAN_SOURCE_ID
    }

    fun remember(mediaKey: String, sourceId: String) {
        preferences.edit().putString(mediaKey, sourceId).apply()
    }

    suspend fun resolve(
        detail: VideoDetail, episode: Episode, bangumi: BangumiTitle?, requestedSource: String?,
    ): Episode {
        val source = source(requestedSource ?: defaultSource(detail.mediaKey))
        val direct = AnimeSourceKey.parse(detail.mediaKey)
        val stream = when {
            direct?.sourceId == source.id -> {
                val entry = episode.episodeKey.substringBefore(EPISODE_SEPARATOR)
                val channel = episode.episodeKey.substringAfter(EPISODE_SEPARATOR, "").takeIf(String::isNotEmpty)
                stream(source, ProviderEpisode(entry, episode.episodeTitle, episode.sourceEpisodeNumber, channel))
            }
            bangumi != null && !source.isWeb -> {
                val number = bangumi.episodeNumbers[episode.episodeKey] ?: throw AnimeSourceUnavailable()
                xifan.play(bangumi.names, number)?.let { AnimeStream(it) }
            }
            else -> {
                val names = bangumi?.names ?: AnimeSubjectNames(detail.title, detail.sourceOriginalTitle, year(detail.publishTime))
                val number = bangumi?.episodeNumbers?.get(episode.episodeKey) ?: episode.sourceEpisodeNumber
                resolveMatching(source, names, number)
            }
        } ?: throw AnimeSourceUnavailable()
        return episode.copy(mediaUrl = stream.url, playbackHeaders = stream.headers,
            playbackMimeType = stream.mimeType, playbackSourceId = source.id)
    }

    private suspend fun resolveMatching(source: AnimeSourceConfig, names: AnimeSubjectNames, number: String?): AnimeStream? {
        val wanted = number.positiveNumber() ?: return null
        val queryLimit = if (source.isWeb) source.search.optInt("searchUseSubjectNamesCount", names.queries.size) else names.queries.size
        val candidates = names.queries.take(queryLimit.coerceAtLeast(1)).flatMap { hits(source, it) }
            .distinctBy(ProviderHit::id)
            .filter { exactName(names, it) && (names.year == null || it.year == null || names.year == it.year) }
        if (candidates.size > 8) return null
        val identified = candidates.map { title(source, it.id, it) }.filter { candidate ->
            exactName(names, candidate.hit) && sameSeason(names, candidate.hit)
        }.singleOrNull() ?: return null
        val options = identified.episodes.filter { it.number.positiveNumber() == wanted }.groupBy { it.channel }
        val matches = options.values.mapNotNull { it.singleOrNull() }
        return matches.firstNotNullOfOrNull { stream(source, it) }
    }

    private suspend fun source(id: String): AnimeSourceConfig = subscription.current().source(id) ?: throw AnimeConfigMissing()

    private suspend fun hits(source: AnimeSourceConfig, keyword: String) =
        if (source.isWeb) web.search(source, keyword) else xifan.titles(keyword)

    private suspend fun title(source: AnimeSourceConfig, id: String, hint: ProviderHit? = null): ProviderTitle =
        if (source.isWeb) web.title(source, id, hint ?: synchronized(recentHits) { recentHits[AnimeSourceKey(source.id, id).encode()] })
        else xifan.title(id.toIntOrNull() ?: throw AnimeSourceUnavailable())

    private suspend fun stream(source: AnimeSourceConfig, episode: ProviderEpisode): AnimeStream? =
        if (source.isWeb) web.stream(source, episode) else xifan.stream(episode)

    private fun ProviderEpisode.key() = id + EPISODE_SEPARATOR + channel.orEmpty()

    private fun String?.positiveNumber(): BigDecimal? =
        this?.trim()?.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }?.stripTrailingZeros()

    private fun exactName(names: AnimeSubjectNames, hit: ProviderHit): Boolean =
        SourceTitle(1, hit.name, hit.original, hit.year).hasMatchingName(names)

    private fun sameSeason(names: AnimeSubjectNames, hit: ProviderHit): Boolean {
        if (names.year != null && hit.year != null) return names.year == hit.year
        val seasons = listOfNotNull(hit.name, hit.original).mapNotNull { explicitSeason.find(it)?.value }
        return names.queries.any { query -> explicitSeason.find(query)?.value in seasons }
    }

    private companion object {
        const val EPISODE_SEPARATOR = '\u001f'
        val explicitSeason = Regex("第\\s*[\\d一二三四五六七八九十]+\\s*[季期]|\\bseason\\s*\\d+\\b", RegexOption.IGNORE_CASE)
    }
}
