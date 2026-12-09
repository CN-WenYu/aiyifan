package com.aiyifan.app.core.data.anime

import com.aiyifan.app.core.data.HomeVideoPage
import com.aiyifan.app.core.model.VideoSummary
import org.json.JSONArray
import org.json.JSONObject

internal enum class AnimeBrowseSort(val key: String) {
    DATE("date"), RANK("rank"), SCORE("score"), HEAT("heat"),
}

internal data class AnimeBrowseQuery(
    val year: Int? = null,
    val season: Int? = null,
    val minimumScore: Int? = null,
    val sort: AnimeBrowseSort = AnimeBrowseSort.DATE,
    val genre: String? = null,
) {
    val searchRequired get() = season != null || minimumScore != null || genre != null
    val activeFilterCount get() = listOfNotNull(year, season, minimumScore, genre).size
}

internal suspend fun browseBangumi(
    query: AnimeBrowseQuery,
    page: Int,
    request: suspend (String, JSONObject?) -> JSONObject,
): HomeVideoPage {
    val offset = (page - 1) * PAGE_SIZE
    val pagination = "limit=$PAGE_SIZE&offset=$offset"
    val response = if (!query.searchRequired && query.sort in listOf(AnimeBrowseSort.DATE, AnimeBrowseSort.RANK)) {
        val year = query.year?.let { "&year=$it" }.orEmpty()
        request("/subjects?type=2&sort=${query.sort.key}&$pagination$year", null)
    } else {
        val filter = JSONObject().put("type", JSONArray().put(2)).put("nsfw", false)
        query.year?.let { year ->
            val startMonth = query.season?.let { (it - 1) * 3 + 1 } ?: 1
            val endMonth = if (query.season == null) 13 else startMonth + 3
            val endYear = if (endMonth > 12) year + 1 else year
            val start = "${year}-${startMonth.toString().padStart(2, '0')}-01"
            val end = "${endYear}-${(if (endMonth > 12) 1 else endMonth).toString().padStart(2, '0')}-01"
            filter.put("air_date", JSONArray().put(">=$start").put("<$end"))
        }
        query.minimumScore?.let { filter.put("rating", JSONArray().put(">=$it")) }
        query.genre?.let { filter.put("meta_tags", JSONArray().put(it)) }
        val payload = JSONObject().put("keyword", "").put("filter", filter)
            .put("sort", if (query.sort == AnimeBrowseSort.DATE) AnimeBrowseSort.RANK.key else query.sort.key)
        request("/search/subjects?$pagination", payload)
    }
    val data = response.getJSONArray("data")
    val videos = data.objects().mapNotNull { item ->
        val id = item.optInt("id").takeIf { it > 0 } ?: return@mapNotNull null
        val title = item.text("name_cn") ?: item.text("name") ?: return@mapNotNull null
        val date = item.text("date")
        val images = item.optJSONObject("images")
        VideoSummary(
            mediaKey = "$ANIME_KEY_PREFIX$id",
            title = title,
            coverUrl = (images?.text("large") ?: images?.text("common")).orEmpty(),
            videoType = 2,
            releaseDate = date,
            year = date?.take(4),
            mediaType = item.text("platform"),
            contentType = (item.optJSONArray("meta_tags")?.opt(0) as? String),
            score = item.optJSONObject("rating")?.text("score"),
        )
    }.distinctBy(VideoSummary::mediaKey)
    val consumed = offset + data.length()
    return HomeVideoPage(videos, data.length() > 0 && consumed < response.optInt("total", consumed))
}

private const val PAGE_SIZE = 24
