@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.aiyifan.app.core.download

import android.content.Context
import android.os.Looper
import android.util.Log
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.hls.offline.HlsDownloader
import com.aiyifan.app.core.media.HlsAdPlaylistParserFactory
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import androidx.media3.exoplayer.offline.DefaultDownloaderFactory
import androidx.media3.exoplayer.offline.Downloader
import androidx.media3.exoplayer.offline.DownloaderFactory
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex

/** Exactly one cache and manager per application process, also if a second repository is requested. */
internal class DownloadRuntime private constructor(context: Context) {
    val policy = DownloadNetworkPolicy(context)
    val upstream = newHttpDataSourceFactory(emptyMap())
    fun upstreamFor(id: String, headers: Map<String, String>) =
        policy.upstream(id, if (headers.isEmpty()) upstream else newHttpDataSourceFactory(headers))
    private val database = StandaloneDatabaseProvider(context)
    val cache = SimpleCache(File(context.filesDir, "offline_downloads"), NoOpCacheEvictor(), database)
    val snapshots = DownloadSnapshotStore(File(context.filesDir, "offline_download_metadata"))
    val mutations = java.util.concurrent.ConcurrentHashMap<String, Mutex>()
    private val removalScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val pendingRemovals = MutableStateFlow<Set<String>>(emptySet())
    val pendingCompletedRemovals = pendingRemovals.asStateFlow()
    private val filmMutations = java.util.concurrent.ConcurrentHashMap<String, Mutex>()
    fun filmMutation(mediaKey: String) = filmMutations.getOrPut(mediaKey) { Mutex() }
    var defaultPreparer: (suspend (DownloadRequest) -> DownloadRequest)? = null
    val preparers = java.util.concurrent.ConcurrentHashMap<String, suspend (DownloadRequest) -> DownloadRequest>()
    private val executor = Executors.newFixedThreadPool(3)
    val manager = DownloadManager(context, DefaultDownloadIndex(database), DownloaderFactory { request ->
        val createDownloader: (DownloadRequest) -> Downloader = { prepared ->
            val decoded = DownloadMetadata.decode(prepared.data)
            val headers = decoded?.episode?.playbackHeaders.orEmpty()
            val cacheSource = CacheDataSource.Factory().setCache(cache)
                .setUpstreamDataSourceFactory(upstreamFor(request.id, headers))
                .setCacheKeyFactory(taskCacheKeys(request.id))
            val version = decoded?.hlsAdFilterVersion
            if (version != null) {
                HlsDownloader(
                    prepared.toMediaItem(), HlsAdPlaylistParserFactory(version).downloadParser(), cacheSource, executor,
                    androidx.media3.exoplayer.offline.SegmentDownloader.DEFAULT_MAX_MERGED_SEGMENT_START_TIME_DIFF_MS,
                )
            } else {
                DefaultDownloaderFactory(cacheSource, executor).createDownloader(prepared)
            }
        }
        if (isDeferred(request)) DeferredDownloader(request, snapshots,
            { queued -> requireNotNull(preparers[queued.id] ?: defaultPreparer).invoke(queued) },
            createDownloader,
            { cache.keys.filter { it.startsWith(taskCachePrefix(request.id)) }.forEach(cache::removeResource) })
        else createDownloader(request)
    }).apply {
        maxParallelDownloads = policy.prefs.getInt("parallel_downloads", 2).coerceIn(1, 3)
        minRetryCount = 2
        policy.attach(this)
    }

    fun removeCompleted(targets: List<DownloadTask>, remove: suspend (DownloadTask) -> Unit): Deferred<Boolean> {
        val remaining = targets.mapTo(mutableSetOf(), DownloadTask::id)
        pendingRemovals.value = pendingRemovals.value + remaining
        return removalScope.async {
            var succeeded = true
            try {
                for (task in targets) {
                    try {
                        remove(task)
                    } catch (error: Exception) {
                        // A timeout from one removal leaves this batch active.
                        ensureActive()
                        Log.w("OfflineDownloads", "Could not remove offline episode", error)
                        succeeded = false
                    } finally {
                        remaining.remove(task.id)
                        pendingRemovals.value = pendingRemovals.value - task.id
                    }
                }
            } finally {
                pendingRemovals.value = pendingRemovals.value - remaining
            }
            succeeded
        }
    }

    companion object {
        private var instance: DownloadRuntime? = null
        @Synchronized fun get(context: Context): DownloadRuntime {
            check(Looper.myLooper() == Looper.getMainLooper())
            return instance ?: DownloadRuntime(context).also { instance = it }
        }
    }
}

internal fun taskCacheKeys(id: String) = CacheKeyFactory { spec ->
    "${taskCachePrefix(id)}${CacheKeyFactory.DEFAULT.buildCacheKey(spec)}"
}

internal fun taskCachePrefix(id: String) = "${id.length}:$id:"

internal fun isDeferred(request: DownloadRequest) = request.uri.scheme == "offline-task"

internal fun newHttpDataSourceFactory(headers: Map<String, String>): DefaultHttpDataSource.Factory =
    DefaultHttpDataSource.Factory()
        .setConnectTimeoutMs(15_000)
        .setReadTimeoutMs(20_000)
        .apply {
            if (headers.isNotEmpty()) setDefaultRequestProperties(headers)
        }
