package com.aiyifan.app.core.data

import com.aiyifan.app.core.data.anime.ANIME_KEY_PREFIX
import com.aiyifan.app.core.data.anime.AnimeBrowseQuery
import com.aiyifan.app.core.data.anime.AnimeBrowseSort
import com.aiyifan.app.core.data.anime.AnimeExploreRepository
import com.aiyifan.app.core.data.anime.AnimeExploreSubject
import com.aiyifan.app.core.data.anime.AnimeSubjectRelationsClient
import com.aiyifan.app.core.data.anime.BangumiClient
import com.aiyifan.app.core.data.remote.ChannelNavigationRepository
import com.aiyifan.app.core.data.remote.InFlightRequests
import com.aiyifan.app.core.data.remote.NavigationTag
import com.aiyifan.app.core.data.remote.SHORT_DRAMA_CHANNEL_ID
import com.aiyifan.app.core.model.VideoDetail
import com.aiyifan.app.core.model.VideoSummary
import com.aiyifan.app.feature.video.PlayerMediaKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlin.math.abs

internal data class RelatedContentFeed(
    val seriesItems: List<VideoSummary> = emptyList(),
    val recommendations: List<VideoSummary> = emptyList(),
) {
    val isEmpty: Boolean get() = seriesItems.isEmpty() && recommendations.isEmpty()
}

/**
 * 播放详情页四类内容（番剧 / 电影 / 电视剧 / 短剧）统一的在线关联与推荐仓库：
 * - 拆分「系列作品」（前传/续集/番外/衍生/同系列）与「相关推荐」两个互不重复的区块；
 * - 按 `mediaKey` 提供内存 LRU + TTL 缓存与并发合并，空结果不落缓存以便网络恢复后自动重试。
 */
internal class RelatedVideosRepository(
    private val catalogRepository: CatalogRepository,
    private val channelNavigation: ChannelNavigationRepository,
    private val animeRelations: AnimeSubjectRelationsClient,
    private val animeExplore: AnimeExploreRepository,
    private val bangumiClient: BangumiClient,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private data class CachedFeed(val feed: RelatedContentFeed, val savedAt: Long)

    private val inFlight = InFlightRequests<String, RelatedContentFeed>()
    private val cache = object : LinkedHashMap<String, CachedFeed>(MAX_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedFeed>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }

    suspend fun load(
        detail: VideoDetail,
        kind: PlayerMediaKind,
        maxRecommendations: Int = DEFAULT_RECOMMENDATION_LIMIT,
    ): RelatedContentFeed {
        val cacheKey = "${detail.mediaKey}:${kind.name}:$maxRecommendations"
        synchronized(cache) {
            val hit = cache[cacheKey]
            if (hit != null && clock() - hit.savedAt in 0 until CACHE_TTL_MS) {
                return hit.feed
            }
        }
        return inFlight.run(cacheKey) {
            synchronized(cache) {
                val hit = cache[cacheKey]
                if (hit != null && clock() - hit.savedAt in 0 until CACHE_TTL_MS) {
                    return@run hit.feed
                }
            }
            val loaded = when (kind) {
                PlayerMediaKind.ANIME -> loadAnimeFeed(detail, maxRecommendations)
                PlayerMediaKind.MOVIE, PlayerMediaKind.TV, PlayerMediaKind.SHORT_DRAMA ->
                    loadCatalogFeed(detail, kind, maxRecommendations)
            }
            if (!loaded.isEmpty) {
                synchronized(cache) {
                    cache[cacheKey] = CachedFeed(loaded, clock())
                }
            }
            loaded
        }
    }

    private suspend fun loadAnimeFeed(detail: VideoDetail, maxRecommendations: Int): RelatedContentFeed = coroutineScope {
        val directSubjectId = parseBangumiSubjectId(detail.mediaKey)
        val stem = SeriesTitleExtractor.extractStem(detail.title) ?: SeriesTitleExtractor.cleanTitle(detail.title)
        val resolvedSubjectId = directSubjectId ?: resolveBangumiSubjectIdByTitle(detail.title, stem)

        val relatedDeferred = async {
            if (resolvedSubjectId != null) {
                safeList { animeRelations.relatedSubjects(resolvedSubjectId) }
            } else {
                emptyList()
            }
        }
        val recsDeferred = async {
            if (resolvedSubjectId != null) {
                safeList { animeRelations.subjectRecommendations(resolvedSubjectId, limit = maxOf(18, maxRecommendations + 6)) }
            } else {
                emptyList()
            }
        }
        val stemSearchDeferred = async {
            if (resolvedSubjectId == null && stem.isNotBlank()) {
                safeList { bangumiClient.search(stem) }
            } else {
                emptyList()
            }
        }

        val excluded = mutableSetOf(detail.mediaKey)
        resolvedSubjectId?.let { excluded += "$ANIME_KEY_PREFIX$it" }

        val currentYear = SeriesTitleExtractor.extractYearInt(detail.publishTime)
        val rawSeries = relatedDeferred.await().ifEmpty {
            extractSeriesFromCandidates(detail.title, currentYear, stemSearchDeferred.await(), excluded)
        }
        val seriesItems = rawSeries
            .filter { it.mediaKey.isNotBlank() && excluded.add(it.mediaKey) }
            .take(MAX_SERIES_ITEMS)

        val recommendationList = mutableListOf<VideoSummary>()
        fun appendUnique(items: Iterable<VideoSummary>) {
            for (item in items) {
                if (recommendationList.size >= maxRecommendations) break
                if (item.mediaKey.isNotBlank() && excluded.add(item.mediaKey)) {
                    recommendationList += item
                }
            }
        }

        appendUnique(recsDeferred.await())
        appendUnique(stemSearchDeferred.await())

        if (recommendationList.size < maxRecommendations) {
            for (genre in detail.genres.take(2)) {
                if (recommendationList.size >= maxRecommendations) break
                val browsed = safeList {
                    bangumiClient.browse(
                        AnimeBrowseQuery(genre = genre, sort = AnimeBrowseSort.HEAT),
                        page = 1,
                    ).videos
                }
                appendUnique(deterministicOrder(detail.mediaKey, browsed))
            }
        }

        if (recommendationList.size < maxRecommendations) {
            val exploreFallback = safeList { animeExplore.recommendations(0).items.map(::exploreToSummary) }
                .ifEmpty { safeList { animeExplore.ranking(0).items.map(::exploreToSummary) } }
            appendUnique(deterministicOrder(detail.mediaKey, exploreFallback))
        }

        RelatedContentFeed(seriesItems = seriesItems, recommendations = recommendationList)
    }

    private suspend fun loadCatalogFeed(
        detail: VideoDetail,
        kind: PlayerMediaKind,
        maxRecommendations: Int,
    ): RelatedContentFeed = coroutineScope {
        val excluded = mutableSetOf(detail.mediaKey)
        detail.languages.mapTo(excluded) { it.mediaKey }

        val currentYear = SeriesTitleExtractor.extractYearInt(detail.publishTime)
        val stem = SeriesTitleExtractor.extractStem(detail.title)
        val creators = SeriesTitleExtractor.extractPrimaryCreators(detail.director, detail.actor, maxTotal = 2)
        val channelId = resolveChannelId(detail, kind)

        val stemDeferred = async {
            if (stem != null) safeList { catalogRepository.searchVideos(stem) } else emptyList()
        }
        val creatorDeferred = async {
            if (creators.isNotEmpty()) safeList { catalogRepository.searchVideos(creators.first()) } else emptyList()
        }
        val channelTagsDeferred = async {
            recallByChannelTags(channelId, detail, kind)
        }

        val stemHits = stemDeferred.await()
        val creatorHits = creatorDeferred.await()
        val tagHits = channelTagsDeferred.await()

        val allInitialCandidates = (stemHits + creatorHits + tagHits).distinctBy(VideoSummary::mediaKey)
        val seriesItems = extractSeriesFromCandidates(detail.title, currentYear, allInitialCandidates, excluded)
            .take(MAX_SERIES_ITEMS)
        seriesItems.mapTo(excluded, VideoSummary::mediaKey)

        val creatorHitKeys = creatorHits.mapTo(hashSetOf(), VideoSummary::mediaKey)
        val stemHitKeys = stemHits.mapTo(hashSetOf(), VideoSummary::mediaKey)
        val pool = LinkedHashMap<String, VideoSummary>()
        for (item in allInitialCandidates) {
            if (item.mediaKey.isNotBlank() && item.mediaKey !in excluded) {
                pool.putIfAbsent(item.mediaKey, item)
            }
        }

        if (pool.size < maxRecommendations) {
            val fallbackPool = when (kind) {
                PlayerMediaKind.SHORT_DRAMA -> safeList { catalogRepository.getShortDramaPage(1, 24).videos }
                PlayerMediaKind.MOVIE, PlayerMediaKind.TV, PlayerMediaKind.ANIME ->
                    safeList { catalogRepository.getHotVideos(refresh = false) }
            }
            for (item in fallbackPool) {
                if (item.mediaKey.isNotBlank() && item.mediaKey !in excluded) {
                    pool.putIfAbsent(item.mediaKey, item)
                }
            }
        }

        val targetGenres = detail.genres.map(String::trim).filter(String::isNotEmpty).toSet()
        val creatorsSet = creators.toSet()
        val recommendations = pool.values
            .map { candidate ->
                val score = scoreCatalogCandidate(
                    detail = detail,
                    kind = kind,
                    currentYear = currentYear,
                    targetGenres = targetGenres,
                    creators = creatorsSet,
                    fromCreatorSearch = candidate.mediaKey in creatorHitKeys,
                    fromStemSearch = candidate.mediaKey in stemHitKeys,
                    candidate = candidate,
                )
                ScoredCandidate(
                    bucket = (score / SCORE_BUCKET_STEP).toInt(),
                    tieHash = mixHash(detail.mediaKey, candidate.mediaKey),
                    rawScore = score,
                    summary = candidate,
                )
            }
            .sortedWith(
                compareByDescending<ScoredCandidate> { it.bucket }
                    .thenBy { it.tieHash }
                    .thenByDescending { it.rawScore },
            )
            .take(maxRecommendations)
            .map(ScoredCandidate::summary)

        RelatedContentFeed(seriesItems = seriesItems, recommendations = recommendations)
    }

    private suspend fun recallByChannelTags(
        channelId: String,
        detail: VideoDetail,
        kind: PlayerMediaKind,
    ): List<VideoSummary> = coroutineScope {
        val channels = safeList { channelNavigation.loadChannels() }
        val channel = channels.firstOrNull { it.id == channelId }
        if (channel == null) {
            if (kind == PlayerMediaKind.SHORT_DRAMA) {
                val categories = safeList { catalogRepository.getShortDramaCategories() }
                val matched = categories.firstOrNull { cat -> detail.genres.any { it == cat.name } }
                if (matched != null) {
                    return@coroutineScope safeList { catalogRepository.getShortDramaPage(matched, 1, 24).videos }
                }
            }
            return@coroutineScope emptyList()
        }

        val usableTags = channel.tags.filter { it.classType == 1 && it.index in 0..5 }
        val matchedGenres = detail.genres.mapNotNull { genre ->
            usableTags.firstOrNull { it.name == genre || it.name.contains(genre) || genre.contains(it.name) }
        }.distinctBy(NavigationTag::id)
        val regionTag = detail.region?.trim()?.takeIf(String::isNotEmpty)?.let { region ->
            usableTags.firstOrNull { it.name == region }
        }

        val primaryGenre = matchedGenres.firstOrNull()
        val secondaryGenre = matchedGenres.getOrNull(1)
        val preciseTags = buildList {
            primaryGenre?.let(::add)
            if (regionTag != null && none { it.index == regionTag.index }) add(regionTag)
        }

        val primaryDeferred = async {
            if (preciseTags.isNotEmpty()) {
                safeList { channelNavigation.loadVideos(channelId, preciseTags, page = 1, size = 24).videos }
            } else if (regionTag != null) {
                safeList { channelNavigation.loadVideos(channelId, listOf(regionTag), page = 1, size = 24).videos }
            } else {
                emptyList()
            }
        }
        val secondaryDeferred = async {
            when {
                secondaryGenre != null ->
                    safeList { channelNavigation.loadVideos(channelId, listOf(secondaryGenre), page = 1, size = 18).videos }
                primaryGenre != null && preciseTags.size > 1 ->
                    safeList { channelNavigation.loadVideos(channelId, listOf(primaryGenre), page = 1, size = 18).videos }
                else -> emptyList()
            }
        }
        (primaryDeferred.await() + secondaryDeferred.await()).distinctBy(VideoSummary::mediaKey)
    }

    private fun extractSeriesFromCandidates(
        currentTitle: String,
        currentYear: Int?,
        candidates: List<VideoSummary>,
        excludedKeys: Set<String>,
    ): List<VideoSummary> {
        data class RankedSeries(val priority: Int, val year: Int, val summary: VideoSummary)
        return candidates
            .filter { it.mediaKey.isNotBlank() && it.mediaKey !in excludedKeys }
            .mapNotNull { candidate ->
                val candidateYear = SeriesTitleExtractor.extractYearInt(candidate.releaseDate ?: candidate.year)
                val relation = SeriesTitleExtractor.matchSeriesRelation(
                    currentTitle = currentTitle,
                    currentYear = currentYear,
                    candidateTitle = candidate.title,
                    candidateYear = candidateYear,
                ) ?: return@mapNotNull null
                RankedSeries(
                    priority = SeriesTitleExtractor.seriesRelationPriority(relation),
                    year = candidateYear ?: Int.MAX_VALUE,
                    summary = candidate.copy(updateStatus = relation),
                )
            }
            .sortedWith(compareByDescending<RankedSeries> { it.priority }.thenBy { it.year })
            .map(RankedSeries::summary)
            .distinctBy(VideoSummary::mediaKey)
    }

    private fun scoreCatalogCandidate(
        detail: VideoDetail,
        kind: PlayerMediaKind,
        currentYear: Int?,
        targetGenres: Set<String>,
        creators: Set<String>,
        fromCreatorSearch: Boolean,
        fromStemSearch: Boolean,
        candidate: VideoSummary,
    ): Double {
        var score = 0.0
        val candidateIsShort = candidate.videoType == 3 ||
            ShortDramaDiscovery.isShortDramaType(candidate.mediaType) ||
            ShortDramaDiscovery.isShortDramaType(candidate.contentType)
        val candidateIsMovie = candidate.mediaType?.contains("电影") == true ||
            candidate.contentType?.contains("电影") == true ||
            candidate.videoType == 0
        val sameKind = when (kind) {
            PlayerMediaKind.SHORT_DRAMA -> candidateIsShort
            PlayerMediaKind.MOVIE -> !candidateIsShort && candidateIsMovie
            PlayerMediaKind.TV -> !candidateIsShort && !candidateIsMovie
            PlayerMediaKind.ANIME -> candidate.videoType == 2
        }
        score += if (sameKind) 30.0 else -30.0

        val creatorMatched = fromCreatorSearch || creators.any { person ->
            candidate.director?.contains(person) == true || candidate.actor?.contains(person) == true
        }
        if (creatorMatched) score += 42.0
        if (fromStemSearch) score += 18.0

        val candidateTokens = buildSet {
            candidate.contentType?.split('·', '・', '/', '|', ',', ' ')
                ?.map(String::trim)?.filter(String::isNotEmpty)?.let(::addAll)
            candidate.mediaType?.trim()?.takeIf(String::isNotEmpty)?.let(::add)
        }
        val genreOverlap = targetGenres.count { genre ->
            candidateTokens.any { token -> token == genre || token.contains(genre) || genre.contains(token) }
        }
        score += genreOverlap * 24.0

        if (!detail.region.isNullOrBlank() && detail.region == candidate.area) {
            score += 14.0
        }
        val candidateYear = SeriesTitleExtractor.extractYearInt(candidate.releaseDate ?: candidate.year)
        if (currentYear != null && candidateYear != null) {
            val diff = abs(currentYear - candidateYear)
            if (diff <= 2) score += 8.0 else if (diff <= 5) score += 4.0
        }
        val rating = candidate.score?.toDoubleOrNull()?.takeIf { it in 0.1..10.0 } ?: 0.0
        score += rating * 1.2
        return score
    }

    private suspend fun resolveBangumiSubjectIdByTitle(title: String, stem: String): Int? {
        val hits = safeList { bangumiClient.search(SeriesTitleExtractor.cleanTitle(title)) }
            .ifEmpty { safeList { bangumiClient.search(stem) } }
        val cleanTarget = SeriesTitleExtractor.cleanTitle(title)
        val matched = hits.firstOrNull { SeriesTitleExtractor.cleanTitle(it.title).equals(cleanTarget, ignoreCase = true) }
            ?: hits.firstOrNull()
        return matched?.mediaKey?.let(::parseBangumiSubjectId)
    }

    private fun resolveChannelId(detail: VideoDetail, kind: PlayerMediaKind): String {
        val type = detail.typeName.orEmpty()
        return when {
            kind == PlayerMediaKind.SHORT_DRAMA -> SHORT_DRAMA_CHANNEL_ID
            type.contains("综艺") -> "5"
            type.contains("动漫") || type.contains("动画") -> "6"
            kind == PlayerMediaKind.MOVIE -> "3"
            else -> "4"
        }
    }

    private fun parseBangumiSubjectId(mediaKey: String): Int? =
        mediaKey.takeIf { it.startsWith(ANIME_KEY_PREFIX) }
            ?.removePrefix(ANIME_KEY_PREFIX)
            ?.toIntOrNull()
            ?.takeIf { it > 0 }

    private fun exploreToSummary(subject: AnimeExploreSubject): VideoSummary = VideoSummary(
        mediaKey = subject.mediaKey,
        title = subject.title,
        coverUrl = AnimeSubjectRelationsClient.upgradeCoverToPortrait(subject.coverUrl),
        videoType = 2,
        score = subject.score,
        contentType = subject.genre,
        mediaType = "番剧",
        releaseDate = subject.releaseDate,
        year = subject.releaseDate?.take(4),
        updateStatus = subject.episodeCount?.takeIf { it > 0 }?.let { "共 ${it} 集" },
    )

    private fun deterministicOrder(seedKey: String, items: List<VideoSummary>): List<VideoSummary> =
        items.sortedBy { mixHash(seedKey, it.mediaKey) }

    private fun mixHash(seedKey: String, candidateKey: String): Int {
        var h = seedKey.hashCode() * 31 + candidateKey.hashCode()
        h = h xor (h ushr 16)
        h *= -0x7a143595
        h = h xor (h ushr 13)
        return h
    }

    private suspend inline fun <T> safeList(block: () -> List<T>): List<T> = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        emptyList()
    }

    private data class ScoredCandidate(
        val bucket: Int,
        val tieHash: Int,
        val rawScore: Double,
        val summary: VideoSummary,
    )

    companion object {
        const val DEFAULT_RECOMMENDATION_LIMIT = 12
        const val MAX_SERIES_ITEMS = 16
        private const val MAX_CACHE_ENTRIES = 48
        private const val CACHE_TTL_MS = 15 * 60_000L
        private const val SCORE_BUCKET_STEP = 12.0
    }
}
