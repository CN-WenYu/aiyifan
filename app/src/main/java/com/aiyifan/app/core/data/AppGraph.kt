package com.aiyifan.app.core.data

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import com.aiyifan.app.BuildConfig
import com.aiyifan.app.core.data.anime.AnimeCatalog
import com.aiyifan.app.core.data.anime.AnimeCatalogRepository
import com.aiyifan.app.core.data.anime.AnimeExploreRepository
import com.aiyifan.app.core.data.anime.AnimeOnlineSources
import com.aiyifan.app.core.data.anime.AnimeSubscription
import com.aiyifan.app.core.data.anime.BangumiClient
import com.aiyifan.app.core.data.anime.HttpsAnimeTransport
import com.aiyifan.app.core.data.anime.XifanSource
import com.aiyifan.app.core.data.anime.XIFAN_SOURCE_ID
import com.aiyifan.app.core.data.anime.WebAnimeSource
import com.aiyifan.app.core.data.anime.WebAnimeStreamExtractor
import com.aiyifan.app.core.data.anime.xifanApiKey
import com.aiyifan.app.core.data.remote.ChannelNavigationRepository
import com.aiyifan.app.core.data.remote.RemoteCatalogRepository
import com.aiyifan.app.core.data.remote.RemoteConfigResolver
import com.aiyifan.app.core.data.remote.UrlConnectionHttpFetcher
import com.aiyifan.app.feature.video.VideoPlaybackController
import com.aiyifan.app.feature.video.VideoPlaybackControllerProvider

object AppGraph {
    private lateinit var applicationContext: Context

    // 配置解析有进程内缓存，必须全 App 共用同一个实例；每个仓库各建一个会让
    // 缓存退化成「每仓库各取一次」，首页冷启动仍会重复请求。
    private val httpFetcher by lazy { UrlConnectionHttpFetcher() }
    private val configResolver by lazy { RemoteConfigResolver(httpFetcher) }

    val channelNavigationRepository: ChannelNavigationRepository by lazy {
        ChannelNavigationRepository(fetcher = httpFetcher, resolver = configResolver)
    }

    private val animeTransport by lazy { HttpsAnimeTransport() }
    private val animeSubscription by lazy {
        val file = AtomicFile(File(applicationContext.noBackupFilesDir, "anime-subscription.json"))
        AnimeSubscription(
            animeTransport,
            readCache = { file.readFully().toString(Charsets.UTF_8) },
            writeCache = { raw ->
                val output = file.startWrite()
                try {
                    output.write(raw.toByteArray(Charsets.UTF_8))
                    output.fd.sync()
                    file.finishWrite(output)
                    check(file.readFully().toString(Charsets.UTF_8) == raw)
                } catch (error: Exception) {
                    file.failWrite(output)
                    throw error
                }
            },
        )
    }
    private val xifanSource by lazy {
        XifanSource(animeTransport, apiKey = { animeSubscription.current().source(XIFAN_SOURCE_ID)?.search?.xifanApiKey() })
    }
    internal val animeSources by lazy {
        AnimeOnlineSources(
            animeSubscription, xifanSource, WebAnimeSource(WebAnimeStreamExtractor(applicationContext)),
            applicationContext.getSharedPreferences("anime_sources", Context.MODE_PRIVATE),
        )
    }
    internal val animeCatalog by lazy {
        AnimeCatalog(BangumiClient(animeTransport), xifanSource, online = animeSources)
    }

    internal val animeExplore by lazy { AnimeExploreRepository(HttpsAnimeTransport()) }

    val catalogRepository: CatalogRepository by lazy {
        val favorites = SharedPreferencesFavoriteStore(
            applicationContext.getSharedPreferences("favorites", Context.MODE_PRIVATE),
        )
        val remote = RemoteCatalogRepository(
            configResolver = configResolver,
            fetcher = httpFetcher,
            favoriteStore = favorites,
            historyStore = SqliteWatchHistoryStore(applicationContext),
            channelNavigationRepository = channelNavigationRepository,
            historyDispatcher = Executors.newSingleThreadExecutor { task ->
                Thread(task, "watch-history")
            }.asCoroutineDispatcher(),
            snapshotStore = HomeFeedSnapshotStore(File(applicationContext.filesDir, "home_feed_snapshot.json")),
        )
        AnimeCatalogRepository(remote, animeCatalog, favorites, BuildConfig.ANIME_ENABLED)
    }

    fun initialize(context: Context) {
        applicationContext = context.applicationContext
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    val downloadRepository: com.aiyifan.app.core.download.OfflineDownloadRepository by lazy {
        com.aiyifan.app.core.download.OfflineDownloadRepository(applicationContext, catalogRepository) { id ->
            videoPlaybackControllerProvider.stopOfflineDownload(id)
        }
    }

    private val videoPlaybackControllerProvider by lazy {
        VideoPlaybackControllerProvider {
            check(::applicationContext.isInitialized) {
                "AppGraph must be initialized from AiyifanApp before requesting the video controller."
            }
            VideoPlaybackController.create(
                applicationContext = applicationContext,
                repository = catalogRepository,
                downloads = downloadRepository,
                animeSources = animeCatalog,
            )
        }
    }

    val videoPlaybackController: VideoPlaybackController
        get() = videoPlaybackControllerProvider.get()
}
