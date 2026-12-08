package com.aiyifan.app.core.ui

import com.aiyifan.app.core.model.Episode
import com.aiyifan.app.core.model.VideoDetail
import com.aiyifan.app.core.model.VideoSummary
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchResultPresentationTest {

    @Test
    fun `success hides message while empty and failure show messages`() {
        assertTrue(SearchPageState.Success.showResults)
        assertFalse(SearchPageState.Success.showMessage)
        assertTrue(SearchPageState.Empty.showMessage)
        assertTrue(SearchPageState.Failure.showRetry)
    }

    @Test
    fun `presentation groups metadata and limits episode previews`() {
        val result = SearchResultPresentation.from(
            VideoSummary(
                mediaKey = "demo",
                title = "示例剧集",
                coverUrl = "",
                videoType = 1,
                year = "2026",
                mediaType = "电视剧",
                contentType = "剧情",
                area = "中国大陆",
                updateStatus = "更新至12集",
                actor = "主演甲",
                director = "导演乙",
                episodePreviews = (1..8).map { Episode("ep-$it", "$it", it, null) },
            ),
        )

        assertEquals("2026 / 电视剧", result.primaryMeta)
        assertEquals("剧情 / 中国大陆 / 更新至12集", result.secondaryMeta)
        assertEquals("导演：导演乙\n主演：主演甲", result.credits)
        assertEquals(listOf("1", "2", "3", "4", "5", "6"), result.episodeLabels)
        assertTrue(result.showEpisodePreviews)
    }

    @Test
    fun `presentation uses content type as the primary type fallback`() {
        val result = SearchResultPresentation.from(
            VideoSummary(
                mediaKey = "fallback",
                title = "示例",
                coverUrl = "",
                videoType = 1,
                year = "2026",
                contentType = "电视剧",
                area = "中国大陆",
                updateStatus = "更新至12集",
            ),
        )

        assertEquals("2026 / 电视剧", result.primaryMeta)
        assertEquals("中国大陆 / 更新至12集", result.secondaryMeta)
    }

    @Test
    fun `presentation shows episode previews only when an episode is available`() {
        val result = SearchResultPresentation.from(
            VideoSummary(mediaKey = "demo", title = "示例", coverUrl = "", videoType = 1),
        )

        assertEquals("", result.primaryMeta)
        assertEquals("", result.secondaryMeta)
        assertEquals("", result.credits)
        assertTrue(result.episodeLabels.isEmpty())
        assertFalse(result.showEpisodePreviews)

        val oneEpisodeResult = SearchResultPresentation.from(
            VideoSummary(
                mediaKey = "demo",
                title = "example",
                coverUrl = "",
                videoType = 1,
                episodePreviews = listOf(Episode("ep-1", "1", 1, null)),
            ),
        )

        assertEquals(listOf("1"), oneEpisodeResult.episodeLabels)
        assertTrue(oneEpisodeResult.showEpisodePreviews)
    }

    @Test
    fun `regular search counts specials and episodes beyond the previews`() {
        val episodes = (1..64).map { Episode("ep-$it", "$it", it, null) } +
            (1..4).map { Episode("sp-$it", "SP0$it", 64 + it, null) }
        val summary = VideoSummary("demo", title = "示例", coverUrl = "", videoType = 1,
            episodePreviews = episodes.take(6))
        val detail = VideoDetail("demo", "示例", "", 1, episodes = episodes)

        val result = SearchResultPresentation.from(summary, detail)

        assertEquals(68, result.episodeCount)
        assertEquals(listOf("1", "2", "3", "4", "5", "6"), result.episodeLabels)
        assertNull(SearchResultPresentation.from(summary).episodeCount)
    }

    @Test
    fun `online anime search numbers title-only previews by position`() {
        val summary = VideoSummary(
            "anime-source:xifan-dongman-next:14", title = "测试番剧", coverUrl = "", videoType = 2,
        )
        val names = listOf("钢之炼金术师", "开端之日", "邪教之街", "炼金术师的烦恼", "哀伤之雨", "希望之路", "隐藏的真相")
        val episodes = names.mapIndexed { index, name ->
            Episode("episode-$index", name, index + 1, null)
        }
        val detail = VideoDetail(summary.mediaKey, summary.title, "", 2, episodes = episodes)

        val result = SearchResultPresentation.from(summary, detail)

        assertEquals(names.size, result.episodeCount)
        assertEquals(listOf("1", "2", "3", "4", "5", "6"), result.episodeLabels)
        assertTrue(result.showEpisodePreviews)
    }

    @Test
    fun `anime search uses the shared metadata rows and previews the first six episode numbers`() {
        val summary = VideoSummary(
            "bangumi:14", title = "测试番剧", coverUrl = "", videoType = 2,
            year = "2026", mediaType = "动漫", contentType = "科幻 / 战斗", actor = "演员甲",
        )
        val episodes = (1..8).map {
            Episode("bangumi:${100 + it}", "${it + 12} · 第 $it 集标题", 100 + it, null)
        }
        val detail = VideoDetail(summary.mediaKey, summary.title, "", 2, introduce = " 番剧简介 ", episodes = episodes)

        val result = SearchResultPresentation.from(summary, detail)

        assertEquals("2026 / 动漫", result.primaryMeta)
        assertEquals("科幻 / 战斗", result.secondaryMeta)
        assertEquals("主演：演员甲", result.credits)
        assertEquals(8, result.episodeCount)
        assertEquals(listOf("1", "2", "3", "4", "5", "6"), result.episodeLabels)
        assertTrue(result.showEpisodePreviews)
    }

    @Test
    fun `anime search hides absent optional metadata and empty episode list`() {
        val summary = VideoSummary("bangumi:14", title = "测试番剧", coverUrl = "", videoType = 2, mediaType = "动漫")
        val detail = VideoDetail(summary.mediaKey, summary.title, "", 2)

        val result = SearchResultPresentation.from(summary, detail)

        assertEquals("动漫", result.primaryMeta)
        assertEquals("", result.secondaryMeta)
        assertEquals("", result.credits)
        assertNull(result.episodeCount)
        assertFalse(result.showEpisodePreviews)
    }

    @Test
    fun `the shared search card has no synopsis row`() {
        val layout = File("src/main/res/layout/item_search_result.xml").readText()

        assertFalse(layout.contains("@+id/search_synopsis"))
    }
}
