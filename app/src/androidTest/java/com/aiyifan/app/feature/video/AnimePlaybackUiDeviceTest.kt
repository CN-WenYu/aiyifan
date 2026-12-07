package com.aiyifan.app.feature.video

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.lifecycle.lifecycleScope
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aiyifan.app.R
import com.aiyifan.app.core.data.AppGraph
import com.aiyifan.app.core.data.FakeCatalogRepository
import com.aiyifan.app.core.data.anime.AnimeHttpException
import com.aiyifan.app.core.data.anime.AnimeLineKey
import com.aiyifan.app.core.data.anime.AnimePlaybackLine
import com.aiyifan.app.core.data.anime.AnimePlaybackSite
import com.aiyifan.app.core.data.anime.AnimePlaybackSources
import com.aiyifan.app.core.data.anime.AnimeStream
import com.aiyifan.app.core.model.Episode
import com.aiyifan.app.core.model.VideoDetail
import com.aiyifan.app.core.startup.AppMode
import com.aiyifan.app.core.startup.StartupSession
import com.aiyifan.app.core.ui.ThemeMode
import com.aiyifan.app.core.ui.ThemePreferenceStore
import java.io.File
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AnimePlaybackUiDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun rendersBothThemesAndSwitchesPausedMedia3Playback() {
        val theme = ThemePreferenceStore(context)
        val originalMode = theme.currentMode()
        val clip = File(context.cacheDir, "source-switch-test.mp4")
        instrumentation.context.assets.open("playback-test.mp4").use { input ->
            clip.outputStream().use(input::copyTo)
        }
        StartupSession.mode = AppMode.ONLINE
        try {
            for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                onMain { theme.select(mode) }
                verifySourceSheetAndSwitch(clip, mode)
            }
        } finally {
            onMain { theme.select(originalMode) }
            StartupSession.mode = null
            clip.delete()
        }
    }

    private fun verifySourceSheetAndSwitch(clip: File, mode: ThemeMode) {
        val episode = Episode("bangumi:900001", "第 1 集", 1, clip.toURI().toString())
        val detail = VideoDetail("bangumi:900001", "动漫片源切换验证", "", 2, episodes = listOf(episode))
        val fixture = PlaybackFixture(clip)
        lateinit var controller: VideoPlaybackController
        onMain {
            AppGraph.videoPlaybackController.release()
            AppGraph.videoPlaybackController.apply {
                openVideo(detail.mediaKey)
                prepare(detail, episode)
            }
            val engine = Media3PlaybackEngine(ExoPlayer.Builder(context).build(), null, context)
            controller = VideoPlaybackController(engine, FakeCatalogRepository(), object : PlaybackSession {
                override fun release() = Unit
            }, animeSources = fixture)
            controller.openVideo(detail.mediaKey)
        }
        try {
            ActivityScenario.launch<VideoPlayerActivity>(VideoPlayerActivity.intent(context, detail.mediaKey)).use { scenario ->
                lateinit var activity: VideoPlayerActivity
                scenario.onActivity {
                    activity = it
                    val expected = if (mode == ThemeMode.DARK) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
                    assertEquals(expected, it.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
                    assertTrue(it.findViewById<android.view.View>(R.id.anime_playback_source).isShown)
                    it.lifecycleScope.launch { controller.loadEpisode(detail, episode) }
                }
                await { onMain { controller.isPlaying && controller.activeAnimeLine == fixture.main.key } }
                screenshot("anime-player-${mode.storageValue}")
                scenario.onActivity {
                    controller.pause()
                    controller.seekTo(1_200L)
                    AnimePlaybackSourceSheet(
                        activity, fixture, onAutomatic = {}, onUpdated = {}, onDismissed = {},
                        onLine = { target, line -> activity.lifecycleScope.launch {
                            controller.switchAnimeLine(detail, target, line)
                        } },
                    ).apply {
                        highlight(controller.activeAnimeLine)
                        show()
                        load(detail, episode)
                    }
                }
                awaitNode(context.getString(R.string.anime_source_access_restricted))
                screenshot("anime-source-sheet-${mode.storageValue}")
                val main = awaitNode("测试片源 · 高清主线路一")
                val backup = awaitNode("测试片源 · 高清备用线路二")
                val third = awaitNode("测试片源 · 普通线路三")
                assertTrue(main.isChecked)
                assertFalse(backup.isChecked)
                val backupBounds = bounds(backup)
                val thirdBounds = bounds(third)
                assertTrue(thirdBounds.top >= backupBounds.bottom ||
                    thirdBounds.top == backupBounds.top && thirdBounds.left >= backupBounds.right)
                assertTrue(backup.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                await { onMain { controller.activeAnimeLine == fixture.backup.key } }
                onMain {
                    assertFalse(controller.playWhenReady)
                    assertEquals(1_200L, controller.currentPositionMs)
                }
            }
        } finally {
            onMain { controller.release() }
        }
    }

    private fun bounds(node: AccessibilityNodeInfo): Rect = Rect().also(node::getBoundsInScreen)

    private fun awaitNode(label: String): AccessibilityNodeInfo {
        var node: AccessibilityNodeInfo? = null
        await {
            node = instrumentation.uiAutomation.rootInActiveWindow
                ?.findAccessibilityNodeInfosByText(label)
                ?.firstOrNull { it.contentDescription?.toString() == label || it.text?.toString() == label }
            node != null
        }
        return checkNotNull(node)
    }

    private fun await(predicate: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 12_000L
        while (SystemClock.elapsedRealtime() < deadline) {
            if (predicate()) return
            SystemClock.sleep(100L)
        }
        error("Timed out waiting for the anime player or source sheet")
    }

    private fun screenshot(name: String) {
        instrumentation.waitForIdleSync()
        SystemClock.sleep(300L)
        val screenshot = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(context.cacheDir, "$name.png").outputStream().use { screenshot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        screenshot.recycle()
    }

    private fun <T> onMain(action: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(action) }
        return checkNotNull(result).getOrThrow()
    }

    private class PlaybackFixture(private val clip: File) : AnimePlaybackSources {
        val main = AnimePlaybackLine(AnimeLineKey("fixture", "高清主线路一"), "main")
        val backup = AnimePlaybackLine(AnimeLineKey("fixture", "高清备用线路二"), "backup")
        private val lines = listOf(main, backup,
            AnimePlaybackLine(AnimeLineKey("fixture", "普通线路三"), "third"))

        override suspend fun sites() = listOf(
            AnimePlaybackSite("fixture", "测试片源"),
            AnimePlaybackSite("empty", "暂无剧集的站点"),
            AnimePlaybackSite("restricted", "访问受限的站点"),
        )

        override suspend fun lines(detail: VideoDetail, episode: Episode, siteId: String) = when (siteId) {
            "fixture" -> lines
            "restricted" -> throw AnimeHttpException(403)
            else -> emptyList()
        }

        override suspend fun stream(line: AnimePlaybackLine) = AnimeStream(clip.toURI().toString())
        override fun rememberedLine(mediaKey: String): AnimeLineKey? = null
        override fun rememberLine(mediaKey: String, key: AnimeLineKey) = Unit
    }
}
