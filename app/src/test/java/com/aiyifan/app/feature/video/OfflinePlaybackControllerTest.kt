package com.aiyifan.app.feature.video

import com.aiyifan.app.core.data.CatalogRepository
import com.aiyifan.app.core.data.FakeCatalogRepository
import com.aiyifan.app.core.model.Episode
import com.aiyifan.app.core.model.VideoDetail
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class OfflinePlaybackControllerTest {
    private val first = Episode("first", "第一集", 1, mediaUrl = "https://invalid/first.m3u8")
    private val second = Episode("second", "第二集", 2, mediaUrl = "https://invalid/second.m3u8")
    private val third = Episode("third", "第三集", 3, mediaUrl = "https://invalid/third.m3u8")
    private val detail = VideoDetail("video", "离线视频", "", 1, episodes = listOf(first, second, third))
    private val entries get() = listOf(OfflinePlaybackEntry("three", detail, third, 2), OfflinePlaybackEntry("one", detail, first, 0))

    @Test fun `offline navigation uses completed episodes without resolving network and preserves history`() = runBlocking {
        val history = FakeCatalogRepository()
        val repository = object : CatalogRepository by history {
            override suspend fun resolvePlayback(detail: VideoDetail, episode: Episode, forceRefresh: Boolean): Episode = error("network must not be used")
        }
        val engine = Engine()
        val controller = controller(engine, repository)
        controller.openVideo("video", "one")
        assertTrue(controller.loadOfflineDownload("one") is EpisodeSwitchResult.Switched)
        assertEquals(listOf(first, third), controller.activeSession!!.detail.episodes)
        assertTrue(controller.switchEpisode(1) is EpisodeSwitchResult.Switched)
        assertEquals("three", controller.activeSession!!.offlineDownloadId)
        assertEquals(listOf("one", "three"), engine.offlineRequests)
        assertEquals(EpisodeSwitchResult.Unavailable, controller.switchEpisode(1))
        controller.saveHistory()
        assertEquals("third", history.getHistory().single().episodeKey)
    }

    @Test fun `same media switches between online and offline and between offline task ids`() {
        val engine = Engine()
        val controller = controller(engine)
        controller.openVideo("video")
        controller.prepare(detail, first)
        val onlineSelection = controller.selectionToken
        controller.openVideo("video", "one")
        assertTrue(controller.selectionToken != onlineSelection)
        assertNull(controller.activeSession)
        controller.loadOfflineDownload("one")
        assertTrue(controller.isOffline)
        controller.openVideo("video", "three")
        assertNull(controller.activeSession)
        controller.loadOfflineDownload("three")
        assertEquals("three", controller.activeSession!!.offlineDownloadId)
        controller.openVideo("video")
        assertFalse(controller.isOffline)
        assertNull(controller.activeSession)
        controller.prepare(detail, first)
        assertEquals(2, engine.onlineRequests)
    }

    @Test fun `missing task and cache failure retain offline identity and never fallback`() {
        val engine = Engine()
        val controller = controller(engine)
        controller.openVideo("video", "missing")
        assertEquals(EpisodeSwitchResult.Failed, controller.loadOfflineDownload("missing"))
        assertTrue(controller.isOffline)
        assertEquals("missing", controller.requestedOfflineDownloadId)
        assertEquals(0, engine.onlineRequests)
        controller.openVideo("video", "one")
        engine.rejectOffline = true
        assertEquals(EpisodeSwitchResult.Failed, controller.loadOfflineDownload("one"))
        assertTrue(controller.hasOfflinePlaybackError)
        assertNull(controller.activeSession)
    }

    @Test fun `offline auto advance uses the next completed episode and reports asynchronous cache errors`() = runBlocking {
        val engine = Engine()
        // The catalog decides what's next even if these downloads were queued under different orders.
        val controller = controller(engine, fullDetail = detail, downloads = entries +
            OfflinePlaybackEntry("two", detail, second, 2))
        controller.openVideo("video", "one")
        controller.loadOfflineDownload("one")
        engine.hasEnded = true
        assertTrue(controller.advanceToNextEpisodeIfEnded() is EpisodeSwitchResult.Switched)
        assertEquals("two", controller.activeSession!!.offlineDownloadId)
        engine.hasPlaybackError = true
        assertTrue(controller.hasOfflinePlaybackError)
        assertEquals(0, engine.onlineRequests)
        assertEquals("two", controller.requestedOfflineDownloadId)
    }

    @Test fun `offline session keeps full catalog and resolves missing episode online`() = runBlocking {
        val online = second.copy(mediaUrl = "https://valid/second.m3u8")
        val repository = object : CatalogRepository by FakeCatalogRepository() {
            override suspend fun resolvePlayback(detail: VideoDetail, episode: Episode, forceRefresh: Boolean): Episode = online
        }
        val engine = Engine()
        val controller = controller(engine, repository, fullDetail = detail)

        controller.openVideo("video", "one")
        assertTrue(controller.loadOfflineDownload("one") is EpisodeSwitchResult.Switched)
        assertEquals(listOf(first, second, third), controller.activeSession!!.detail.episodes)

        assertTrue(controller.switchEpisode(1) is EpisodeSwitchResult.Switched)
        assertEquals("second", controller.activeSession!!.episode.episodeKey)
        assertEquals(0, engine.offlineRequests.count { it == "second" })
        assertEquals(online.mediaUrl, engine.onlineUrls.last())
    }

    @Test fun `offline playback does not warn or advance when the following episode is missing`() = runBlocking {
        for (snapshot in listOf(detail, detail.copy(episodes = listOf(first)))) {
            val engine = Engine().apply { currentPosition = 98_000L }
            val controller = controller(engine, fullDetail = snapshot)
            controller.openVideo("video", "one")
            controller.loadOfflineDownload("one")
            assertTrue(engine.isPlaying)
            assertFalse(controller.showNextEpisodeHint)
            assertEquals(EpisodeSwitchResult.Unavailable, controller.advanceAutomatically(98_000L))
            engine.hasEnded = true
            assertEquals(EpisodeSwitchResult.Unavailable, controller.advanceToNextEpisodeIfEnded())
            assertEquals("first", controller.activeSession!!.episode.episodeKey)
            assertEquals(0, engine.onlineRequests)
        }
    }

    @Test fun `listening navigation skips missing downloads and never resolves a network source`() = runBlocking {
        val engine = Engine()
        val controller = controller(engine, fullDetail = detail)
        controller.openVideo("video", "one")
        controller.loadOfflineDownload("one")
        assertTrue(controller.beginListening("listen", controller.selectionToken))
        assertFalse(controller.canSwitchListeningEpisode(-1))
        assertTrue(controller.canSwitchListeningEpisode(1))
        assertEquals(EpisodeSwitchResult.Switched(third), controller.switchListeningEpisode(1))
        assertFalse(controller.canSwitchListeningEpisode(1))
        assertTrue(controller.canSwitchListeningEpisode(-1))
        assertEquals("three", controller.requestedOfflineDownloadId)
        assertEquals(0, engine.onlineRequests)
    }

    @Test fun `screen off keeps the listening session playing and stale handoffs cannot change its mode`() {
        var interactive = true
        val engine = Engine()
        val controller = controller(engine, canPlay = { interactive })
        controller.openVideo("video", "one")
        controller.loadOfflineDownload("one")
        val selection = controller.selectionToken

        assertFalse(controller.beginListening("stale", selection - 1))
        assertTrue(controller.beginListening("listen", selection))
        assertFalse(controller.beginListening("duplicate", selection))
        interactive = false
        controller.onScreenOff()
        assertTrue(engine.isPlaying)
        controller.togglePlayPause()
        controller.togglePlayPause()
        assertTrue(engine.isPlaying)
        assertFalse(controller.endListening("stale"))

        interactive = true
        assertTrue(controller.endListening("listen"))
        assertTrue(engine.isPlaying)
        assertEquals(listOf(true, false), engine.listeningChanges)
        interactive = false
        controller.onScreenOff()
        assertFalse(engine.isPlaying)
    }

    @Test fun `removal releases only matching active download without instantiating provider`() {
        var creates = 0
        val engine = Engine()
        val provider = VideoPlaybackControllerProvider { creates++; controller(engine) }
        provider.stopOfflineDownload("one")
        assertEquals(0, creates)
        val controller = provider.get()
        controller.openVideo("video", "one")
        controller.loadOfflineDownload("one")
        provider.stopOfflineDownload("three")
        assertFalse(controller.isReleased)
        provider.stopOfflineDownload("one")
        assertTrue(controller.isReleased)
        assertEquals(1, engine.releases)
    }

    private fun controller(
        engine: Engine,
        repository: CatalogRepository = FakeCatalogRepository(),
        fullDetail: VideoDetail = detail.copy(episodes = entries.map { it.episode }.sortedBy { it.uniqueId }),
        downloads: List<OfflinePlaybackEntry> = entries,
        canPlay: () -> Boolean = { true },
    ) = VideoPlaybackController(
        engine, repository, object : PlaybackSession { override fun release() = Unit },
        canPlay = canPlay,
        offlineCatalog = object : OfflinePlaybackCatalog {
            override fun get(id: String) = downloads.firstOrNull { it.id == id }
            override fun completed(mediaKey: String) = downloads.filter { it.detail.mediaKey == mediaKey }
            override fun snapshot(mediaKey: String) = fullDetail
        },
    )

    private class Engine : PlaybackEngine {
        override var isPlaying = false
        override var hasEnded = false
        override var hasPlaybackError = false
        override var currentPosition = 120L
        override val duration = 100_000L
        var onlineRequests = 0
        var releases = 0
        var rejectOffline = false
        val offlineRequests = mutableListOf<String>()
        val onlineUrls = mutableListOf<String>()
        val listeningChanges = mutableListOf<Boolean>()
        override fun setListening(enabled: Boolean) { listeningChanges += enabled }
        override fun setMediaUrl(mediaUrl: String) { onlineRequests++; onlineUrls += mediaUrl }
        override fun setOfflineMedia(downloadId: String) {
            if (rejectOffline) error("cache missing")
            hasEnded = false
            offlineRequests += downloadId
        }
        override fun prepare() = Unit
        override fun seekTo(positionMs: Long) = Unit
        override fun addPositionListener(listener: (Long) -> Unit): () -> Unit = {}
        override fun play() { isPlaying = true }
        override fun pause() { isPlaying = false }
        override fun attach(playerView: androidx.media3.ui.PlayerView) = Unit
        override fun detach() = Unit
        override fun release() { releases++ }
    }
}
