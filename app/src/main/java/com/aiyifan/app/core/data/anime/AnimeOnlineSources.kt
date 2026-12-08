package com.aiyifan.app.core.data.anime

import android.content.SharedPreferences
import com.aiyifan.app.core.data.SearchResultCache
import com.aiyifan.app.core.model.Episode
import com.aiyifan.app.core.model.VideoDetail
import com.aiyifan.app.core.model.VideoSummary
import java.math.BigDecimal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class AnimeOnlineSources(
    private val subscription: AnimeSubscription,
    private val xifan: XifanSource,
    private val web: WebAnimeSource,
    private val preferences: SharedPreferences,
) {
    private var searchCache = SearchResultCache()
    private val initialConfigLock = Mutex()
    private var triedInitialConfig = false
    private val subscriptionRevision = MutableStateFlow(0L)
    val revision = subscriptionRevision.asStateFlow()
    private val titles = object : LinkedHashMap<TitleLookup, ProviderTitle>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<TitleLookup, ProviderTitle>?) = size > 32
    }
    private data class TitleLookup(val siteId: String, val entryId: String)
    private val recentHits = object : LinkedHashMap<String, ProviderHit>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ProviderHit>?) = size > 128
    }

    suspend fun available() = subscription.current().sources

    suspend fun availableWithInitialization(retryFailed: Boolean = false): List<AnimeSourceConfig> =
        initialConfigLock.withLock {
            val installed = available()
            if (installed.isNotEmpty() || (triedInitialConfig && !retryFailed)) return@withLock installed
            try {
                subscription.update().sources.also { triedInitialConfig = true }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                triedInitialConfig = true
                emptyList()
            }
        }
    suspend fun playbackSites(): List<AnimePlaybackSite> {
        val sources = availableWithInitialization()
        if (sources.isEmpty()) throw AnimeConfigMissing()
        return sources.map { AnimePlaybackSite(it.id, it.name, it.iconUrl, it.tier, it.channelTiers) }
    }

    suspend fun update() {
        subscription.update()
        xifan.invalidateMatches()
        synchronized(recentHits) {
            searchCache = SearchResultCache()
            recentHits.clear()
            titles.clear()
        }
        synchronized(preferences) {
            val editor = preferences.edit()
            preferences.all.keys.filter { it.startsWith(PLAYED_LINE_PREFIX) }.forEach(editor::remove)
            editor.apply()
            subscriptionRevision.update { it + 1 }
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

    fun playedLine(mediaKey: String, episodeKey: String): AnimePlaybackLine? = synchronized(preferences) {
        val value = preferences.getString(playedLineKey(mediaKey, episodeKey), null) ?: return null
        runCatching {
            val fields = org.json.JSONArray(value)
            val site = fields.getString(0)
            val entry = fields.getString(2)
            require(site.isNotBlank() && entry.isNotBlank())
            val channel = if (fields.isNull(1)) null else fields.getString(1)
            AnimePlaybackLine(AnimeLineKey(site, channel), entry, fields.optBoolean(3, true))
        }.getOrNull()
    }

    fun savePlayedLine(mediaKey: String, episodeKey: String, line: AnimePlaybackLine) {
        val fields = org.json.JSONArray().put(line.key.siteId).put(line.key.channel)
            .put(line.entryId).put(line.exactMatch)
        synchronized(preferences) {
            preferences.edit().putString(playedLineKey(mediaKey, episodeKey), fields.toString()).apply()
        }
    }

    fun forgetPlayedLine(mediaKey: String, episodeKey: String, line: AnimePlaybackLine) {
        synchronized(preferences) {
            if (playedLine(mediaKey, episodeKey) == line) {
                preferences.edit().remove(playedLineKey(mediaKey, episodeKey)).apply()
            }
        }
    }

    private fun playedLineKey(mediaKey: String, episodeKey: String) =
        "$PLAYED_LINE_PREFIX${mediaKey.length}:$mediaKey$episodeKey"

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
        allowFuzzy: Boolean = false,
    ): List<AnimePlaybackLine> {
        val source = source(siteId)
        val direct = AnimeSourceKey.parse(detail.mediaKey)
        val number = bangumi?.episodeNumbers?.get(episode.episodeKey) ?: episode.sourceEpisodeNumber
        var exactMatch = true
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
                    val match = matchingTitle(source, names, allowFuzzy && source.isWeb)
                    exactMatch = match?.second ?: true
                    match?.first?.episodes.orEmpty().forNumber(number)
                }
            }
        }
        return candidates.map { AnimePlaybackLine(AnimeLineKey(siteId, it.channel), it.id, exactMatch) }
    }

    suspend fun stream(line: AnimePlaybackLine): AnimeStream? =
        stream(source(line.key.siteId), ProviderEpisode(line.entryId, "", null, line.key.channel))

    private fun List<ProviderEpisode>.forNumber(number: String?): List<ProviderEpisode> {
        val wanted = number.positiveNumber() ?: return emptyList()
        return filter { it.number.positiveNumber() == wanted }
            .groupBy { it.channel }.values.mapNotNull { it.distinctBy(ProviderEpisode::id).singleOrNull() }
    }

    private suspend fun matchingTitle(
        source: AnimeSourceConfig,
        names: AnimeSubjectNames,
        allowFuzzy: Boolean,
    ): Pair<ProviderTitle, Boolean>? {
        val queryLimit = if (source.isWeb) source.search.optInt("searchUseSubjectNamesCount", names.queries.size) else names.queries.size
        val candidates = names.queries.take(queryLimit.coerceAtLeast(1)).flatMap { hits(source, it) }
            .distinctBy(ProviderHit::id)
            .filter { names.year == null || it.year == null || names.year == it.year }
        val exact = candidates.filter { exactName(names, it) }
        if (exact.size > 8) return null
        val exactMatches = exact.map { title(source, it.id, it) }.filter { candidate ->
            exactName(names, candidate.hit) && sameSeason(names, candidate.hit)
        }
        if (exactMatches.isNotEmpty()) return exactMatches.singleOrNull()?.let { it to true }
        if (!allowFuzzy) return null

        val similar = candidates.filter { !exactName(names, it) && similarName(names, it) }
        if (similar.size > 8) return null
        return similar.map { title(source, it.id, it) }.filter { candidate ->
            fuzzyAnimeTitleMatch(names, candidate.hit.name, candidate.hit.year)
        }.singleOrNull()?.let { it to exactName(names, it.hit) }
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

    private fun similarName(names: AnimeSubjectNames, hit: ProviderHit): Boolean =
        names.queries.any { name ->
            listOfNotNull(hit.name, hit.original).any { candidate -> similarAnimeNames(name, candidate) }
        }

    private fun sameSeason(names: AnimeSubjectNames, hit: ProviderHit): Boolean {
        if (names.year != null && hit.year != null) return names.year == hit.year
        val seasons = listOfNotNull(hit.name, hit.original).mapNotNull { explicitSeason.find(it)?.value }
        return names.queries.any { query -> explicitSeason.find(query)?.value in seasons }
    }

    private companion object {
        const val PLAYED_LINE_PREFIX = "played:"
        const val EPISODE_SEPARATOR = '\u001f'
    }
}

private val explicitSeason = Regex("第\\s*([\\d一二三四五六七八九十]+)\\s*[季期]|\\bseason\\s*(\\d+)\\b",
    RegexOption.IGNORE_CASE)

private fun seasonNumber(match: MatchResult): String {
    val raw = match.groupValues[1].ifEmpty { match.groupValues[2] }
    raw.toIntOrNull()?.let { return it.toString() }
    val digits = "零一二三四五六七八九"
    val chinese = raw.split('十', limit = 2)
    if (chinese.size == 2) {
        val tens = if (chinese[0].isEmpty()) 1 else digits.indexOf(chinese[0])
        val units = if (chinese[1].isEmpty()) 0 else digits.indexOf(chinese[1])
        if (tens > 0 && units >= 0) return (tens * 10 + units).toString()
    }
    val digit = digits.indexOf(raw)
    return if (raw.length == 1 && digit >= 0) digit.toString() else raw
}

private fun animeSeasonNumbers(title: String): Set<String> =
    explicitSeason.findAll(title.normalizedTitle()).map(::seasonNumber).toSet()

internal fun fuzzyAnimeTitleMatch(subject: AnimeSubjectNames, candidate: String, year: String?): Boolean {
    val expectedSeasons = subject.queries.flatMap(::animeSeasonNumbers).toSet()
    val seasons = animeSeasonNumbers(candidate)
    if (expectedSeasons != seasons) return false
    val datesAgree = if (subject.year != null && year != null) subject.year == year else seasons.isNotEmpty()
    return datesAgree && subject.queries.any { similarAnimeNames(it, candidate) }
}

private fun similarAnimeNames(subject: String, candidate: String): Boolean {
    fun normalized(title: String): String =
        explicitSeason.replace(title.normalizedTitle()) { "season" + seasonNumber(it) }
            .filter(Char::isLetterOrDigit)
    val expected = normalized(subject)
    val actual = normalized(candidate)
    if (expected.isEmpty() || actual.isEmpty()) return false
    if (actual.contains(expected)) return true
    val length = maxOf(expected.length, actual.length)
    val limit = length / 5
    if (length > 256 || kotlin.math.abs(expected.length - actual.length) > limit) return false

    val distance = IntArray(actual.length + 1) { it }
    expected.forEachIndexed { row, expectedChar ->
        var diagonal = distance[0]
        distance[0] = row + 1
        actual.forEachIndexed { column, actualChar ->
            val before = distance[column + 1]
            distance[column + 1] = minOf(before + 1, distance[column] + 1,
                diagonal + if (expectedChar == actualChar) 0 else 1)
            diagonal = before
        }
    }
    return distance.last() <= limit
}
