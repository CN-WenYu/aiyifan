package com.aiyifan.app.core.data.anime

import android.content.SharedPreferences
import com.aiyifan.app.core.data.SearchResultCache
import com.aiyifan.app.core.model.Episode
import com.aiyifan.app.core.model.VideoDetail
import com.aiyifan.app.core.model.VideoSummary
import java.math.BigDecimal
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

internal class AnimeOnlineSources(
    private val subscription: AnimeSubscription,
    private val xifan: XifanSource,
    private val web: WebAnimeSource,
    private val preferences: SharedPreferences,
) {
    private var searchCache = SearchResultCache()
    private val initialConfigLock = Mutex()
    private var triedInitialConfig = false
    private val matchingSlots = Semaphore(3)
    private val titles = object : LinkedHashMap<TitleLookup, ProviderTitle>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<TitleLookup, ProviderTitle>?) = size > 32
    }
    private data class TitleLookup(val siteId: String, val entryId: String)
    private val recentHits = object : LinkedHashMap<String, ProviderHit>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ProviderHit>?) = size > 128
    }

    suspend fun available() = subscription.current().sources

    suspend fun playbackSites(): List<AnimePlaybackSite> {
        val sources = initialConfigLock.withLock {
            val installed = available()
            if (installed.isNotEmpty() || triedInitialConfig) return@withLock installed
            try {
                subscription.update().sources.also { triedInitialConfig = true }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                triedInitialConfig = true
                emptyList()
            }
        }
        if (sources.isEmpty()) throw AnimeConfigMissing()
        return sources.map { AnimePlaybackSite(it.id, it.name, it.iconUrl) }
    }

    suspend fun update() {
        subscription.update()
        xifan.invalidateMatches()
        synchronized(recentHits) {
            searchCache = SearchResultCache()
            recentHits.clear()
            titles.clear()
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
        if (available().isEmpty()) playbackSites()
        val data = title(source(key.sourceId), key.entryId, refresh = true)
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

    fun rememberedLine(mediaKey: String): AnimeLineKey? =
        preferences.getString(mediaKey, null)?.let { siteId ->
            AnimeLineKey(siteId, preferences.getString("line:$mediaKey", null))
        }

    fun rememberLine(mediaKey: String, key: AnimeLineKey) {
        preferences.edit().putString(mediaKey, key.siteId).putString("line:$mediaKey", key.channel).apply()
    }

    suspend fun resolve(
        detail: VideoDetail, episode: Episode, bangumi: BangumiTitle?, requestedSource: String?,
    ): Episode {
        val siteId = requestedSource ?: defaultSource(detail.mediaKey)
        val candidates = lines(detail, episode, bangumi, siteId)
        for (line in candidates) {
            val stream = stream(line) ?: continue
            return episode.copy(mediaUrl = stream.url, playbackHeaders = stream.headers,
                playbackMimeType = stream.mimeType, playbackSourceId = siteId)
        }
        throw AnimeSourceUnavailable()
    }

    suspend fun lines(
        detail: VideoDetail, episode: Episode, bangumi: BangumiTitle?, siteId: String,
    ): List<AnimePlaybackLine> = matchingSlots.withPermit {
        val source = source(siteId)
        val direct = AnimeSourceKey.parse(detail.mediaKey)
        val number = bangumi?.episodeNumbers?.get(episode.episodeKey) ?: episode.sourceEpisodeNumber
        val candidates = when {
            direct?.sourceId == source.id -> {
                val entry = episode.episodeKey.substringBefore(EPISODE_SEPARATOR)
                val channel = episode.episodeKey.substringAfter(EPISODE_SEPARATOR, "").takeIf(String::isNotEmpty)
                val original = ProviderEpisode(entry, episode.episodeTitle, episode.sourceEpisodeNumber, channel)
                if (number.positiveNumber() == null) listOf(original) else {
                    val matches = title(source, direct.entryId).episodes.forNumber(number)
                    if (matches.any { it.id == entry && it.channel == channel }) matches
                    else listOf(original) + matches.filter { it.channel != channel }
                }
            }
            bangumi != null && !source.isWeb -> {
                if (number == null) emptyList() else xifan.matchEpisodes(bangumi.names, number)
            }
            else -> {
                val names = bangumi?.names ?: AnimeSubjectNames(detail.title, detail.sourceOriginalTitle, year(detail.publishTime))
                if (number.positiveNumber() == null) emptyList() else {
                    matchingTitle(source, names)?.episodes.orEmpty().forNumber(number)
                }
            }
        }
        candidates.map { AnimePlaybackLine(AnimeLineKey(siteId, it.channel), it.id) }
    }

    suspend fun stream(line: AnimePlaybackLine): AnimeStream? =
        stream(source(line.key.siteId), ProviderEpisode(line.entryId, "", null, line.key.channel))

    private fun List<ProviderEpisode>.forNumber(number: String?): List<ProviderEpisode> {
        val wanted = number.positiveNumber() ?: return emptyList()
        return filter { it.number.positiveNumber() == wanted }
            .groupBy { it.channel }.values.mapNotNull { it.distinctBy(ProviderEpisode::id).singleOrNull() }
    }

    private suspend fun matchingTitle(source: AnimeSourceConfig, names: AnimeSubjectNames): ProviderTitle? {
        val queryLimit = if (source.isWeb) source.search.optInt("searchUseSubjectNamesCount", names.queries.size) else names.queries.size
        val candidates = names.queries.take(queryLimit.coerceAtLeast(1)).flatMap { hits(source, it) }
            .distinctBy(ProviderHit::id)
            .filter { exactName(names, it) && (names.year == null || it.year == null || names.year == it.year) }
        if (candidates.size > 8) return null
        return candidates.map { title(source, it.id, it) }.filter { candidate ->
            exactName(names, candidate.hit) && sameSeason(names, candidate.hit)
        }.singleOrNull()
    }

    private suspend fun source(id: String): AnimeSourceConfig = subscription.current().source(id) ?: throw AnimeConfigMissing()

    private suspend fun hits(source: AnimeSourceConfig, keyword: String) =
        if (source.isWeb) web.search(source, keyword) else xifan.titles(keyword)

    private suspend fun title(
        source: AnimeSourceConfig, id: String, hint: ProviderHit? = null, refresh: Boolean = false,
    ): ProviderTitle {
        val key = TitleLookup(source.id, id)
        if (!refresh) synchronized(recentHits) { titles[key] }?.let { return it }
        val cache = synchronized(recentHits) { searchCache }
        val result = if (source.isWeb) {
            web.title(source, id, hint ?: synchronized(recentHits) { recentHits[AnimeSourceKey(source.id, id).encode()] })
        } else xifan.title(id.toIntOrNull() ?: throw AnimeSourceUnavailable())
        synchronized(recentHits) { if (cache === searchCache) titles[key] = result }
        return result
    }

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
