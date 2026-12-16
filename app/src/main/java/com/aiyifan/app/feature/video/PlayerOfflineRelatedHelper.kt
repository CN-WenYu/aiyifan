package com.aiyifan.app.feature.video

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import com.aiyifan.app.core.data.AppGraph
import com.aiyifan.app.core.data.ShortDramaDiscovery
import com.aiyifan.app.core.download.OfflineDownloadRepository
import com.aiyifan.app.core.model.VideoDetail
import com.aiyifan.app.core.model.VideoSummary
import kotlinx.coroutines.CancellationException
import java.io.File
import java.util.Locale

internal data class OfflineLibraryItem(
    val mediaKey: String,
    val firstDownloadId: String,
    val title: String,
    val coverUrl: String,
    val posterFile: File?,
    val episodeCount: Int,
    val totalBytes: Long,
)

internal object PlayerOfflineRelatedHelper {
    fun formatByteSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
            safe >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
            safe >= 1024L -> String.format(Locale.US, "%d KB", safe / 1024L)
            else -> "$safe B"
        }
    }

    fun isNetworkConnected(context: Context): Boolean {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val active = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(active) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    @OptIn(UnstableApi::class)
    fun otherDownloadedVideos(
        repository: OfflineDownloadRepository,
        excludeMediaKey: String,
    ): List<OfflineLibraryItem> {
        val completedByMedia = repository.tasks.value
            .filter { it.download.state == Download.STATE_COMPLETED && it.metadata != null }
            .groupBy { it.metadata!!.detail.mediaKey }
        return completedByMedia.entries
            .filter { (mediaKey, _) -> mediaKey != excludeMediaKey }
            .mapNotNull { (mediaKey, tasks) ->
                val sorted = tasks.sortedBy { it.metadata?.episodeOrder ?: Int.MAX_VALUE }
                val first = sorted.firstOrNull() ?: return@mapNotNull null
                val detail = repository.filmSnapshot(mediaKey) ?: first.metadata?.detail ?: return@mapNotNull null
                val bytes = sorted.sumOf { task ->
                    task.download.bytesDownloaded.takeIf { it > 0L }
                        ?: task.download.contentLength.takeIf { it > 0L }
                        ?: 0L
                }
                OfflineLibraryItem(
                    mediaKey = mediaKey,
                    firstDownloadId = first.id,
                    title = detail.title,
                    coverUrl = detail.coverUrl,
                    posterFile = repository.posterFile(mediaKey),
                    episodeCount = sorted.size,
                    totalBytes = bytes,
                )
            }
            .sortedByDescending { it.totalBytes }
    }

    suspend fun loadRelatedVideos(detail: VideoDetail, kind: PlayerMediaKind): List<VideoSummary> {
        return when (kind) {
            PlayerMediaKind.ANIME -> {
                val rankingItems = try {
                    AppGraph.animeExplore.ranking(0).items
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    emptyList()
                }
                val sourceItems = rankingItems.ifEmpty {
                    try {
                        AppGraph.animeExplore.recommendations(0).items
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
                sourceItems
                    .filter { it.mediaKey != detail.mediaKey }
                    .distinctBy { it.mediaKey }
                    .take(6)
                    .map { subject ->
                        VideoSummary(
                            mediaKey = subject.mediaKey,
                            title = subject.title,
                            coverUrl = subject.coverUrl.orEmpty(),
                            videoType = 2,
                            score = subject.score,
                            contentType = subject.genre,
                            mediaType = "番剧",
                            releaseDate = subject.releaseDate,
                            updateStatus = subject.episodeCount?.takeIf { it > 0 }?.let { "共 ${it} 集" },
                        )
                    }
            }
            PlayerMediaKind.SHORT_DRAMA -> {
                val page = try {
                    AppGraph.catalogRepository.getShortDramaPage(1, 12)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    null
                }
                val candidates = page?.videos.orEmpty()
                    .filter { it.mediaKey != detail.mediaKey && it.mediaKey.isNotBlank() }
                    .distinctBy { it.mediaKey }
                candidates.take(6)
            }
            else -> {
                val candidates = AppGraph.catalogRepository.getHotVideos(refresh = false)
                    .filter { it.mediaKey != detail.mediaKey && it.mediaKey.isNotBlank() }
                    .distinctBy { it.mediaKey }
                val preferred = when (kind) {
                    PlayerMediaKind.MOVIE -> candidates.filter {
                        it.mediaType?.contains("电影") == true || it.videoType == 1
                    }
                    else -> candidates.filter {
                        it.videoType != 3 && !ShortDramaDiscovery.isShortDramaType(it.mediaType)
                    }
                }
                (preferred + candidates).distinctBy { it.mediaKey }.take(6)
            }
        }
    }
}
