package com.aiyifan.app.core.data.anime

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 条目级站点匹配与全集列表缓存（对齐 Animeko 的 SelectorMediaSourceEpisodeCacheRepository）。
 *
 * 按 `(mediaKey, siteId, allowFuzzy)` 缓存已匹配的源站条目及该条目的完整剧集列表：
 * - 同一番剧切集、短暂退出到主页后重进、打开换源面板或批量下载选集时，未过期条目直接复用，不再重复全网查源；
 * - 源站明确无匹配结果时同样在 TTL 内缓存空结果，避免切集反复请求无资源站点；
 * - 网络异常或限流抛错时不写入缓存，确保单站重试或下次重进会自动补查。
 */
internal class AnimeSubjectMatchCache(
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    internal data class Key(
        val mediaKey: String,
        val siteId: String,
        val allowFuzzy: Boolean,
    )

    internal data class MatchedSubject(
        val matchedTitle: String?,
        val exactMatch: Boolean,
        val episodes: List<ProviderEpisode>,
    )

    private data class CachedEntry(
        val value: MatchedSubject?,
        val expiresAtMs: Long,
    )

    private val lock = Mutex()
    private val entries = object : LinkedHashMap<Key, CachedEntry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, CachedEntry>?): Boolean =
            size > maxEntries
    }
    private val inFlight = HashMap<Key, CompletableDeferred<MatchedSubject?>>()

    suspend fun getOrPut(
        mediaKey: String,
        siteId: String,
        allowFuzzy: Boolean,
        loader: suspend () -> MatchedSubject?,
    ): MatchedSubject? {
        val key = Key(mediaKey, siteId, allowFuzzy)
        var ownDeferred: CompletableDeferred<MatchedSubject?>? = null
        val existingOrNew = lock.withLock {
            val now = clock()
            purgeExpiredLocked(now)
            val cached = entries[key]
            if (cached != null && cached.expiresAtMs > now) {
                return cached.value
            }
            // 若高精度（allowFuzzy = true）缓存已存在精确匹配结果，allowFuzzy = false 也可直接复用。
            if (!allowFuzzy) {
                val fuzzyCached = entries[Key(mediaKey, siteId, allowFuzzy = true)]
                if (fuzzyCached != null && fuzzyCached.expiresAtMs > now && fuzzyCached.value?.exactMatch == true) {
                    return fuzzyCached.value
                }
            }
            inFlight[key] ?: CompletableDeferred<MatchedSubject?>().also {
                inFlight[key] = it
                ownDeferred = it
            }
        }

        val deferred = ownDeferred ?: return existingOrNew.await()
        return try {
            val loaded = loader()
            lock.withLock {
                val now = clock()
                purgeExpiredLocked(now)
                if (inFlight[key] === deferred) {
                    val expiresAt = now + ttlMs
                    entries[key] = CachedEntry(loaded, expiresAt)
                    if (!allowFuzzy && loaded != null && loaded.exactMatch) {
                        entries[Key(mediaKey, siteId, allowFuzzy = true)] = CachedEntry(loaded, expiresAt)
                    }
                    inFlight.remove(key)
                }
            }
            deferred.complete(loaded)
            loaded
        } catch (cancelled: CancellationException) {
            lock.withLock {
                if (inFlight[key] === deferred) {
                    inFlight.remove(key)
                }
            }
            deferred.cancel(cancelled)
            throw cancelled
        } catch (error: Throwable) {
            lock.withLock {
                if (inFlight[key] === deferred) {
                    inFlight.remove(key)
                }
            }
            deferred.completeExceptionally(error)
            throw error
        }
    }

    fun invalidate(mediaKey: String, siteId: String? = null) {
        invalidations.add(mediaKey to siteId)
    }

    fun clear() {
        clearRequested = true
    }

    private val invalidations = java.util.concurrent.ConcurrentLinkedQueue<Pair<String, String?>>()
    @Volatile private var clearRequested = false

    private fun purgeExpiredLocked(now: Long) {
        if (clearRequested) {
            clearRequested = false
            invalidations.clear()
            entries.clear()
            inFlight.clear()
            return
        }
        while (true) {
            val target = invalidations.poll() ?: break
            val (mediaKey, siteId) = target
            entries.keys.removeAll { it.mediaKey == mediaKey && (siteId == null || it.siteId == siteId) }
            inFlight.keys.removeAll { it.mediaKey == mediaKey && (siteId == null || it.siteId == siteId) }
        }
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            if (iterator.next().value.expiresAtMs <= now) {
                iterator.remove()
            }
        }
    }

    companion object {
        const val DEFAULT_TTL_MS = 30L * 60L * 1_000L
        private const val DEFAULT_MAX_ENTRIES = 256
    }
}
