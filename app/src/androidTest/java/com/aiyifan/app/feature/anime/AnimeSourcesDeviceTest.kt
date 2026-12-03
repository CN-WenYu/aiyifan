package com.aiyifan.app.feature.anime

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.aiyifan.app.R
import com.aiyifan.app.core.data.AppGraph
import com.aiyifan.app.core.data.anime.XIFAN_SOURCE_ID
import com.aiyifan.app.core.data.anime.AnimeHttpException
import com.aiyifan.app.core.model.Episode
import com.aiyifan.app.core.startup.AppMode
import com.aiyifan.app.core.startup.StartupSession
import com.aiyifan.app.feature.search.SearchActivity
import com.aiyifan.app.feature.video.VideoPlayerActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jsoup.HttpStatusException

@RunWith(AndroidJUnit4::class)
class AnimeSourcesDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun searchAndPlayerShowSourceMenusAndManualUpdatePrompt() {
        StartupSession.mode = AppMode.ONLINE
        try {
            ActivityScenario.launch<SearchActivity>(SearchActivity.animeIntent(context)).use { scenario ->
                scenario.onActivity { activity ->
                    val source = activity.findViewById<TextView>(R.id.anime_search_source)
                    assertEquals(context.getString(R.string.anime_source_label, "Bangumi"), source.text.toString())
                    assertTrue(source.performClick())
                }
                val update = context.getString(R.string.anime_source_update)
                screenshot("anime-search-sources", update)
                click(update)
                screenshot("anime-source-update-confirm", context.getString(R.string.anime_source_update_message))
                if (InstrumentationRegistry.getArguments().getString("liveSubscription") == "true") {
                    click(context.getString(R.string.anime_source_update_confirm))
                    screenshot("anime-search-sources-live", "稀饭动漫 Next", timeout = 25_000)
                }
            }
            ActivityScenario.launch<VideoPlayerActivity>(VideoPlayerActivity.intent(context, "bangumi:537775")).use { scenario ->
                scenario.onActivity { activity ->
                    assertTrue(activity.findViewById<TextView>(R.id.anime_playback_source).performClick())
                }
                screenshot("anime-player-sources", context.getString(R.string.anime_source_update))
            }
        } finally {
            StartupSession.mode = null
        }
    }

    @Test
    fun liveApiSearchOpensItsOwnEpisodeInMedia3() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("livePlayback") == "true")
        StartupSession.mode = AppMode.ONLINE
        try {
            val key = runBlocking {
                check(AppGraph.animeSources.available().any { it.id == XIFAN_SOURCE_ID })
                val mediaKey = args.getString("liveMediaKey")
                    ?: AppGraph.animeCatalog.search("芙莉莲", XIFAN_SOURCE_ID).first().mediaKey
                val detail = AppGraph.animeCatalog.detail(mediaKey)
                check(detail.episodes.isNotEmpty())
                if (args.containsKey("liveMediaKey")) {
                    val episode = detail.episodes.first()
                    val playable = AppGraph.animeCatalog.resolvePlayback(detail, episode, XIFAN_SOURCE_ID)
                    check(playable.mediaUrl.isNullOrBlank().not())
                }
                mediaKey
            }
            ActivityScenario.launch<VideoPlayerActivity>(VideoPlayerActivity.intent(context, key, autoPlayAnime = true)).use { scenario ->
                val deadline = SystemClock.elapsedRealtime() + 45_000
                while (SystemClock.elapsedRealtime() < deadline) {
                    var playing = false
                    scenario.onActivity {
                        val player = AppGraph.videoPlaybackController
                        playing = player.isPlaying && player.activeSession?.episode?.playbackSourceId == XIFAN_SOURCE_ID
                    }
                    if (playing) return
                    SystemClock.sleep(300)
                }
                error("No playable API episode started in Media3")
            }
        } finally {
            StartupSession.mode = null
        }
    }

    @Test
    fun reportLiveSearchDetailAndPlaybackBySource() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveSourceAudit") == "true")
        val sources = AppGraph.animeSources.available()
        check(sources.isNotEmpty())
        val slots = Semaphore(6)
        val report = sources.map { source ->
            async {
                slots.withPermit {
                    var step = "search"
                    val status = try {
                        withTimeoutOrNull(40_000) {
                            val query = if (source.id.startsWith("hanime1-")) "sample" else "芙莉莲"
                            val provider = AppGraph.animeCatalog
                            val hit = provider.search(query, source.id).firstOrNull() ?: return@withTimeoutOrNull "empty search"
                            step = "detail"
                            val detail = provider.detail(hit.mediaKey)
                            val episode = detail.episodes.firstOrNull() ?: return@withTimeoutOrNull "empty episodes"
                            step = "resolve"
                            val stream = provider.resolvePlayback(detail, episode, source.id)
                            step = "play"
                            if (renders(stream)) "played" else "no first frame"
                        } ?: "timeout during $step"
                    } catch (error: kotlinx.coroutines.CancellationException) {
                        throw error
                    } catch (error: AnimeHttpException) {
                        "$step HTTP ${error.status}"
                    } catch (error: HttpStatusException) {
                        "$step HTTP ${error.statusCode}"
                    } catch (error: Exception) {
                        "$step ${error.javaClass.simpleName}"
                    }
                    Log.i("AnimeSourceAudit", "${source.id} $status")
                    "${source.id}: $status"
                }
            }
        }.awaitAll()
        File(context.cacheDir, "anime-source-audit.txt").writeText(report.joinToString("\n"))
    }

    @OptIn(UnstableApi::class)
    private suspend fun renders(episode: Episode): Boolean = withContext(Dispatchers.Main) {
        val upstream = DefaultHttpDataSource.Factory().setDefaultRequestProperties(episode.playbackHeaders)
        val player = ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(upstream)).build()
        try {
            player.volume = 0f
            player.setMediaItem(MediaItem.Builder().setUri(checkNotNull(episode.mediaUrl)).setMimeType(episode.playbackMimeType).build())
            player.prepare()
            player.play()
            repeat(30) {
                if (player.playerError != null) return@withContext false
                if (player.playbackState == Player.STATE_READY && player.currentPosition > 0) return@withContext true
                delay(250)
            }
            false
        } finally {
            player.release()
        }
    }

    private fun find(text: String): AccessibilityNodeInfo? = instrumentation.uiAutomation.rootInActiveWindow
        ?.findAccessibilityNodeInfosByText(text)?.firstOrNull()

    private fun awaitText(text: String, timeout: Long): AccessibilityNodeInfo {
        val deadline = SystemClock.elapsedRealtime() + timeout
        while (SystemClock.elapsedRealtime() < deadline) {
            instrumentation.waitForIdleSync()
            find(text)?.let { return it }
            SystemClock.sleep(150)
        }
        error("Text did not appear: $text")
    }

    private fun click(text: String) {
        val node = awaitText(text, 6_000)
        assertTrue(node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun screenshot(name: String, text: String, timeout: Long = 6_000) {
        awaitText(text, timeout)
        SystemClock.sleep(350)
        val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(context.cacheDir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}
