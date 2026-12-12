package com.aiyifan.app.core.data.anime

import com.aiyifan.app.core.data.SearchResultCache
import com.aiyifan.app.core.model.Episode
import com.aiyifan.app.core.model.VideoDetail
import com.aiyifan.app.core.model.VideoSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.math.BigDecimal
import java.text.Normalizer
import java.util.Locale

internal const val ANIME_KEY_PREFIX = "bangumi:"
internal fun String.isAnimeKey(): Boolean = startsWith(ANIME_KEY_PREFIX) || AnimeSourceKey.parse(this) != null

internal class AnimeSourceUnavailable : IOException("No matching anime stream")

internal data class AnimeSearchSource(val id: String, val name: String)

internal data class AnimeSearchResult(val source: AnimeSearchSource, val videos: List<VideoSummary>)

internal class AnimeCatalog(
    private val bangumi: BangumiClient,
    private val source: XifanSource,
    private val clock: () -> Long = System::currentTimeMillis,
    private val online: AnimeOnlineSources? = null,
) : AnimePlaybackSources {
    private val searchCache = SearchResultCache(clock)
    private data class CachedTitle(val title: BangumiTitle, val savedAt: Long)

    private val titles = object : LinkedHashMap<Int, CachedTitle>(MAX_TITLES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, CachedTitle>?): Boolean =
            size > MAX_TITLES
    }
    private val titleRequests = mutableMapOf<Int, CompletableDeferred<BangumiTitle>>()

    suspend fun search(keyword: String, sourceId: String = BANGUMI_SOURCE_ID): List<VideoSummary> {
        val query = keyword.trim()
        if (query.isEmpty()) return emptyList()
        if (sourceId != BANGUMI_SOURCE_ID) return (online ?: throw AnimeConfigMissing()).search(sourceId, query)
        return searchCache.get(query) { bangumi.search(query) }
    }

    suspend fun searchWithFallback(
        keyword: String,
        preferred: AnimeSearchSource,
        bangumiName: String,
        retrySourceInitialization: Boolean = false,
        onSourceAttempt: (AnimeSearchSource) -> Unit = {},
    ): AnimeSearchResult? {
        val query = keyword.trim()
        if (query.isEmpty()) return null
        val context = currentCoroutineContext()
        var failure: Exception? = null

        suspend fun searchSource(source: AnimeSearchSource): AnimeSearchResult? {
            context.ensureActive()
            onSourceAttempt(source)
            return try {
                search(query, source.id).takeIf { it.isNotEmpty() }?.let { AnimeSearchResult(source, it) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                failure = failure?.takeUnless { it is AnimeConfigMissing } ?: error
                null
            }
        }

        searchSource(preferred)?.let { return it }
        if (preferred.id != BANGUMI_SOURCE_ID) {
            searchSource(AnimeSearchSource(BANGUMI_SOURCE_ID, bangumiName))?.let { return it }
        }
        if (online != null) {
            val alternatives = online.availableWithInitialization(retryFailed = retrySourceInitialization)
            if (alternatives.isEmpty() && failure == null) failure = AnimeConfigMissing()
            for (source in alternatives) {
                if (source.id == preferred.id) continue
                searchSource(AnimeSearchSource(source.id, source.name))?.let { return it }
            }
        }
        context.ensureActive()
        failure?.let { throw it }
        return null
    }

    suspend fun detail(mediaKey: String, refresh: Boolean = false): VideoDetail {
        val key = AnimeSourceKey.parse(mediaKey) ?: return title(mediaKey, refresh).detail
        return (online ?: throw AnimeConfigMissing()).detail(key)
    }

    suspend fun resolvePlayback(detail: VideoDetail, episode: Episode, sourceId: String? = null): Episode {
        if (online != null) {
            val metadata = if (detail.mediaKey.startsWith(ANIME_KEY_PREFIX)) title(detail.mediaKey, requireFresh = false) else null
            return online.resolve(detail, episode, metadata, sourceId)
        }
        val title = title(detail.mediaKey, requireFresh = false)
        val number = title.episodeNumbers[episode.episodeKey] ?: throw AnimeSourceUnavailable()
        val url = source.play(title.names, number) ?: throw AnimeSourceUnavailable()
        return episode.copy(mediaUrl = url)
    }

    /** Download has no retry UI of its own, so the URL must be a direct file before enqueueing. */
    suspend fun resolveDownload(detail: VideoDetail, episode: Episode): Episode {
        val resolved = resolvePlayback(detail, episode)
        return resolved.copy(mediaUrl = requireDownloadableStream(resolved.mediaUrl))
    }

    override suspend fun sites(): List<AnimePlaybackSite> =
        (online ?: throw AnimeConfigMissing()).playbackSites()

    override val revision get() = online?.revision

    override suspend fun lines(detail: VideoDetail, episode: Episode, siteId: String): List<AnimePlaybackLine> {
        val metadata = if (detail.mediaKey.startsWith(ANIME_KEY_PREFIX)) title(detail.mediaKey, requireFresh = false) else null
        return (online ?: throw AnimeConfigMissing()).lines(detail, episode, metadata, siteId, allowFuzzy = true)
    }

    override suspend fun stream(line: AnimePlaybackLine): AnimeStream? =
        (online ?: throw AnimeConfigMissing()).stream(line)

    override fun rememberedLine(mediaKey: String): AnimeLineKey? = online?.rememberedLine(mediaKey)

    override fun rememberLine(mediaKey: String, key: AnimeLineKey) {
        online?.rememberLine(mediaKey, key)
    }

    override fun playedLine(mediaKey: String, episodeKey: String) = online?.playedLine(mediaKey, episodeKey)

    override fun savePlayedLine(mediaKey: String, episodeKey: String, line: AnimePlaybackLine) {
        online?.savePlayedLine(mediaKey, episodeKey, line)
    }

    override fun forgetPlayedLine(mediaKey: String, episodeKey: String, line: AnimePlaybackLine) {
        online?.forgetPlayedLine(mediaKey, episodeKey, line)
    }

    override fun invalidateSiteCache(mediaKey: String, siteId: String?) {
        online?.invalidateSiteCache(mediaKey, siteId)
    }

    override suspend fun episodeLines(
        detail: VideoDetail,
        siteId: String,
        channel: String?,
    ): Map<String, AnimePlaybackLine> {
        val metadata = if (detail.mediaKey.startsWith(ANIME_KEY_PREFIX)) title(detail.mediaKey, requireFresh = false) else null
        return (online ?: throw AnimeConfigMissing()).episodeLines(detail, metadata, siteId, channel)
    }

    override suspend fun searchSite(siteId: String, keyword: String, forceRefresh: Boolean): List<AnimeBrowseHit> =
        (online ?: throw AnimeConfigMissing()).searchSite(siteId, keyword, forceRefresh)

    override suspend fun browseSiteTitle(siteId: String, entryId: String, hint: AnimeBrowseHit?): AnimeBrowseDetail? =
        (online ?: throw AnimeConfigMissing()).browseSiteTitle(siteId, entryId, hint)

    override fun browseMemory(mediaKey: String): AnimeBrowseMemory? = online?.browseMemory(mediaKey)

    override fun saveBrowseMemory(mediaKey: String, memory: AnimeBrowseMemory) {
        online?.saveBrowseMemory(mediaKey, memory)
    }

    override fun clearBrowseMemory(mediaKey: String) {
        online?.clearBrowseMemory(mediaKey)
    }

    override fun rememberBrowseSelectionEnabled(): Boolean = online?.rememberBrowseSelectionEnabled() ?: true

    override fun setRememberBrowseSelectionEnabled(enabled: Boolean) {
        online?.setRememberBrowseSelectionEnabled(enabled)
    }

    override suspend fun replayBrowseMemory(detail: VideoDetail, episode: Episode): AnimePlaybackLine? =
        online?.replayBrowseMemory(detail, episode)

    private suspend fun title(key: String, refresh: Boolean = false, requireFresh: Boolean = true): BangumiTitle {
        val id = key.takeIf { it.startsWith(ANIME_KEY_PREFIX) }?.removePrefix(ANIME_KEY_PREFIX)
            ?.toIntOrNull()?.takeIf { it > 0 } ?: throw AnimeHttpException(404)
        val context = currentCoroutineContext()
        while (true) {
            context.ensureActive()
            var ownsRequest = false
            val request = synchronized(titles) {
                if (!refresh) {
                    val cached = titles[id]
                    if (cached != null && (!requireFresh || clock() - cached.savedAt in 0 until TITLE_TTL_MS)) {
                        return cached.title
                    }
                }
                titleRequests.getOrPut(id) {
                    ownsRequest = true
                    CompletableDeferred()
                }
            }
            if (!ownsRequest) {
                try {
                    return request.await()
                } catch (error: CancellationException) {
                    // A caller still on screen can take over when the request owner leaves.
                    context.ensureActive()
                    continue
                }
            }

            val result = runCatching {
                bangumi.title(id).also { context.ensureActive() }
            }
            synchronized(titles) {
                result.getOrNull()?.let { titles[id] = CachedTitle(it, clock()) }
                titleRequests.remove(id)
            }
            result.fold(request::complete, request::completeExceptionally)
            return result.getOrThrow()
        }
    }

    private companion object {
        const val MAX_TITLES = 32
        const val TITLE_TTL_MS = 5 * 60_000L
    }
}

internal data class AnimeSubjectNames(val chinese: String?, val original: String?, val year: String?) {
    val queries: List<String> get() = listOfNotNull(chinese, original).distinctBy(String::normalizedTitle)
}

internal data class SourceTitle(val id: Int, val title: String?, val original: String?, val year: String?)
internal data class SourceEpisode(val id: Int, val number: String?, val kind: String?)
internal data class BangumiTitle(
    val names: AnimeSubjectNames,
    val detail: VideoDetail,
    val episodeNumbers: Map<String, String>,
)

internal fun SourceTitle.hasMatchingName(subject: AnimeSubjectNames): Boolean {
    val names = subject.queries.map(String::normalizedTitle)
    return listOfNotNull(title, original).any { it.normalizedTitle() in names }
}

internal fun matchSourceTitle(subject: AnimeSubjectNames, candidates: List<SourceTitle>): SourceTitle? {
    val year = subject.year ?: return null
    return candidates.distinctBy(SourceTitle::id).singleOrNull { it.year == year && it.hasMatchingName(subject) }
}

private val wordSpace = Regex("[\\p{Z}\\s]+")
internal fun String.normalizedTitle(): String =
    Normalizer.normalize(this, Normalizer.Form.NFKC).replace(wordSpace, " ").trim().lowercase(Locale.ROOT)

private fun String?.episodeNumber(): BigDecimal? = this?.toBigDecimalOrNull()
    ?.takeIf { it > BigDecimal.ZERO }?.stripTrailingZeros()

internal fun matchSourceEpisode(number: String, candidates: List<SourceEpisode>): SourceEpisode? {
    val wanted = number.episodeNumber() ?: return null
    return candidates.singleOrNull { (it.kind == "main" || it.kind == "movie") && it.number.episodeNumber() == wanted }
}

internal class BangumiClient(private val transport: AnimeTransport) {
    private val headers = mapOf("User-Agent" to "Aiyifan/1.0 (Android; Bangumi catalog)")

    suspend fun browse(query: AnimeBrowseQuery, page: Int) = browseBangumi(query, page, ::request)

    suspend fun search(keyword: String): List<VideoSummary> {
        if (keyword.isBlank()) return emptyList()
        val payload = JSONObject().put("keyword", keyword)
            .put("filter", JSONObject().put("type", JSONArray().put(ANIMATION_TYPE)))
        return request("/search/subjects?limit=30&offset=0", payload).getJSONArray("data").objects()
            .filter { it.optInt("type") == ANIMATION_TYPE }
            .mapNotNull { item ->
                val id = item.optInt("id").takeIf { it > 0 } ?: return@mapNotNull null
                val name = item.text("name_cn") ?: item.text("name") ?: return@mapNotNull null
                val tags = item.optJSONArray("meta_tags")
                val infobox = item.optJSONArray("infobox")?.objects().orEmpty()
                VideoSummary(
                    mediaKey = key(id),
                    title = name,
                    coverUrl = cover(item),
                    videoType = ANIMATION_TYPE,
                    mediaType = "动漫",
                    contentType = tags?.let { array ->
                        (0 until array.length()).asSequence()
                            .mapNotNull { (array.opt(it) as? String)?.trim()?.takeIf(String::isNotEmpty) }
                            .distinct().take(3).joinToString(" / ").takeIf(String::isNotEmpty)
                    },
                    year = year(item.text("date")),
                    releaseDate = item.text("date"),
                    score = item.optJSONObject("rating")?.text("score"),
                    director = infobox.credit("导演") ?: infobox.credit("总导演"),
                    actor = infobox.credit("主演"),
                )
            }.distinctBy(VideoSummary::mediaKey)
    }

    suspend fun title(id: Int): BangumiTitle = try {
        animekoTitle(id)
    } catch (error: Exception) {
        if (error !is IOException && error !is JSONException) throw error
        currentCoroutineContext().ensureActive()
        bangumiTitle(id)
    }

    private suspend fun animekoTitle(id: Int): BangumiTitle {
        val subject = JSONObject(transport.request("https://api.animeko.org/v2/subjects/$id", null, headers))
        if (subject.text("id")?.toIntOrNull() != id || subject.text("type") != "ANIME") {
            throw JSONException("Unexpected Animeko subject")
        }
        val date = subject.text("airDate")
        val chinese = (subject.opt("nameCn") as? String)?.trim()?.takeIf(String::isNotEmpty)
        val original = (subject.opt("name") as? String)?.trim()?.takeIf(String::isNotEmpty)
        val names = AnimeSubjectNames(chinese, original, year(date))
        val rows = subject.getJSONArray("episodes")
        val episodes = (0 until rows.length()).mapNotNull { index ->
            val row = rows.getJSONObject(index)
            if (row.text("type") != "MAIN") return@mapNotNull null
            val episodeId = row.text("episodeId")?.toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            val number = (row.text("ep") ?: row.text("sort")).episodeNumber() ?: return@mapNotNull null
            episode(episodeId, number, row.text("nameCn") ?: row.text("name"))
        }
        return buildTitle(id, names, subject.text("imageLarge").orEmpty(), subject.text("summary"), date, episodes)
    }

    private suspend fun bangumiTitle(id: Int): BangumiTitle {
        val subject = request("/subjects/$id")
        if (subject.optInt("type") != ANIMATION_TYPE || subject.optInt("id") != id) throw AnimeHttpException(404)
        val date = subject.text("date")
        val names = AnimeSubjectNames(subject.text("name_cn"), subject.text("name"), year(date))
        val episodes = episodes(id).mapNotNull { row ->
            val episodeId = row.optInt("id").takeIf { it > 0 } ?: return@mapNotNull null
            val number = row.text("ep").episodeNumber() ?: return@mapNotNull null
            episode(episodeId, number, row.text("name_cn") ?: row.text("name"))
        }
        return buildTitle(id, names, cover(subject), subject.text("summary"), date, episodes)
    }

    private fun episode(id: Int, number: BigDecimal, name: String?): Pair<Episode, String> {
        val label = number.toPlainString()
        return Episode(key(id), listOfNotNull(label, name).joinToString(" · "), id, null) to label
    }

    private fun buildTitle(
        id: Int,
        names: AnimeSubjectNames,
        coverUrl: String,
        summary: String?,
        date: String?,
        rows: List<Pair<Episode, String>>,
    ): BangumiTitle {
        val episodes = rows.distinctBy { it.first.episodeKey }.sortedBy { it.second.toBigDecimal() }
        return BangumiTitle(
            names,
            VideoDetail(
                mediaKey = key(id),
                title = names.chinese ?: names.original ?: throw IOException("Missing Bangumi title"),
                coverUrl = coverUrl,
                videoType = ANIMATION_TYPE,
                introduce = summary,
                publishTime = date,
                commentEnabled = false,
                episodes = episodes.map { it.first },
            ),
            episodes.groupBy { it.second }.values.mapNotNull { it.singleOrNull() }
                .associate { (episode, number) -> episode.episodeKey to number },
        )
    }

    private suspend fun episodes(id: Int): List<JSONObject> {
        val rows = mutableListOf<JSONObject>()
        val seenIds = mutableSetOf<Int>()
        var offset = 0
        do {
            val page = request("/episodes?subject_id=$id&type=0&limit=100&offset=$offset")
            val items = page.getJSONArray("data")
            val unique = items.objects().filter { seenIds.add(it.optInt("id")) }
            if (items.length() == 0 || unique.isEmpty()) break
            rows += unique.filter { it.optInt("type", -1) == 0 }
            offset += items.length()
        } while (offset < page.optInt("total", offset))
        return rows
    }

    private suspend fun request(path: String, body: JSONObject? = null): JSONObject =
        JSONObject(transport.request("https://api.bgm.tv/v0$path", body, headers))

    private fun key(id: Int) = "$ANIME_KEY_PREFIX$id"
    private fun cover(item: JSONObject) = item.optJSONObject("images")?.let {
        it.text("large") ?: it.text("common") ?: it.text("medium")
    }.orEmpty()

    private fun List<JSONObject>.credit(label: String): String? =
        firstNotNullOfOrNull { entry ->
            if (entry.text("key") != label) return@firstNotNullOfOrNull null
            when (val value = entry.opt("value")) {
                is String -> value.trim().takeIf(String::isNotEmpty)
                is JSONArray -> value.objects().mapNotNull { it.text("v") }.distinct()
                    .joinToString("、").takeIf(String::isNotEmpty)
                else -> null
            }
        }

    private companion object {
        const val ANIMATION_TYPE = 2
    }
}

internal fun year(value: String?): String? =
    value?.take(4)?.takeIf { it.length == 4 && it.all { digit -> digit in '0'..'9' } && it != "0000" }
