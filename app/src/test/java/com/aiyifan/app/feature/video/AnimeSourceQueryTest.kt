package com.aiyifan.app.feature.video

import com.aiyifan.app.core.data.anime.AnimeLineKey
import com.aiyifan.app.core.data.anime.AnimePlaybackLine
import com.aiyifan.app.core.data.anime.AnimePlaybackSite
import com.aiyifan.app.core.data.anime.AnimePlaybackSources
import com.aiyifan.app.core.model.Episode
import com.aiyifan.app.core.model.VideoDetail
import kotlin.time.TimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimeSourceQueryTest {
    private val episode = Episode("bangumi:2", "Episode", 2, null)
    private val detail = VideoDetail("bangumi:1", "Title", "", 2, episodes = listOf(episode))
    private val slow = AnimePlaybackSite("slow", "Slow", tier = 0)
    private val other = AnimePlaybackSite("other", "Other", tier = 3)
    private val exact = AnimePlaybackLine(AnimeLineKey(other.id, "main"), "1")

    @Test
    fun exactMatchBecomesEligibleAtFiveSeconds() = verifyDeadline(exact, 5_000L)

    @Test
    fun fuzzyMatchBecomesEligibleAtFifteenSeconds() = verifyDeadline(exact.copy(exactMatch = false), 15_000L)

    private fun verifyDeadline(line: AnimePlaybackLine, expectedMs: Long) = runBlocking {
        val fixture = Sources(listOf(slow, other)) { if (it == slow.id) awaitCancellation() else listOf(line) }
        val query = AnimeSourceQuery(fixture, detail, episode, coroutineContext)
        try {
            val start = TimeSource.Monotonic.markNow()
            val selected = async(start = CoroutineStart.UNDISPATCHED) {
                query.fallbackLine(fixture.configured, null, null, false) { true }
            }
            assertFalse(selected.isCompleted)
            assertEquals(line, withTimeout(expectedMs + 3_000L) { selected.await() })
            assertTrue(start.elapsedNow().inWholeMilliseconds >= expectedMs - 5L)
        } finally {
            query.close()
        }
    }

    @Test
    fun completedQueriesImmediatelyRankExactMatchThenEffectiveTier() = runBlocking {
        val best = exact.copy(key = exact.key.copy(channel = "best"), entryId = "3")
        val fixture = Sources(listOf(slow, other.copy(channelTiers = mapOf("best" to 1L)))) {
            if (it == slow.id) listOf(exact.copy(key = AnimeLineKey(slow.id, null), exactMatch = false))
            else listOf(exact, best)
        }
        val query = AnimeSourceQuery(fixture, detail, episode, coroutineContext)
        try {
            assertEquals(best, withTimeout(1_000L) {
                query.fallbackLine(fixture.configured, null, null, false) { true }
            })
        } finally {
            query.close()
        }
    }

    @Test
    fun preferredSiteKeepsItsRememberedChannelWhileOtherQueriesRun() = runBlocking {
        val chosen = AnimePlaybackLine(AnimeLineKey(slow.id, "preferred"), "2")
        val preferredReady = CompletableDeferred<Unit>()
        val fixture = Sources(listOf(slow, other)) {
            if (it == other.id) listOf(exact) else {
                preferredReady.await()
                listOf(chosen.copy(key = chosen.key.copy(channel = "different")), chosen)
            }
        }
        val query = AnimeSourceQuery(fixture, detail, episode, coroutineContext)
        try {
            val selected = async(start = CoroutineStart.UNDISPATCHED) { query.preferredLine(slow, chosen.key) { true } }
            assertEquals(listOf(exact), query.siteResults.value?.get(other.id)?.getOrThrow())
            assertFalse(selected.isCompleted)
            preferredReady.complete(Unit)
            assertEquals(chosen, withTimeout(1_000L) { selected.await() })
        } finally {
            query.close()
        }
    }

    @Test
    fun subscriptionUpdateClosesQueryAndCancelsCurrentResolution() = runBlocking {
        val fixture = Sources(listOf(slow)) { awaitCancellation() }
        val query = AnimeSourceQuery(fixture, detail, episode, coroutineContext)
        val cancelled = CompletableDeferred<Unit>()
        try {
            val selected = async(start = CoroutineStart.UNDISPATCHED) {
                query.whileOpen<Unit> {
                    try {
                        awaitCancellation()
                    } finally {
                        cancelled.complete(Unit)
                    }
                }
            }
            fixture.revision.value++
            assertNull(withTimeout(1_000L) { selected.await() })
            assertFalse(query.isOpen)
            cancelled.await()
        } finally {
            query.close()
        }
    }

    private class Sources(
        val configured: List<AnimePlaybackSite>,
        val findLines: suspend (String) -> List<AnimePlaybackLine>,
    ) : AnimePlaybackSources {
        override val revision = MutableStateFlow(0L)
        override suspend fun sites() = configured
        override suspend fun lines(detail: VideoDetail, episode: Episode, siteId: String) = findLines(siteId)
        override suspend fun stream(line: AnimePlaybackLine) = null
        override fun rememberedLine(mediaKey: String) = null
        override fun rememberLine(mediaKey: String, key: AnimeLineKey) = Unit
    }
}
