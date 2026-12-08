package com.aiyifan.app.core.data.remote

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * 同一 key 的并发请求合并：先到的那个真正执行，其余等待它的结果。
 *
 * 用于「详情页预取」与「用户点集」同时发生的情况——否则会向同一地址
 * 发两次请求，既浪费一个 RTT，也可能让两次结果互相覆盖。
 *
 * 失败不在这里缓存：等待方拿到异常后可以自行重试。
 */
internal class InFlightRequests<K, V> {
    private data class Flight<V>(val deferred: CompletableDeferred<Result<V>>, var waiters: Int)

    private val flights = HashMap<K, Flight<V>>()

    suspend fun run(key: K, block: suspend () -> V): V {
        val flight: Flight<V>
        val isOwner: Boolean
        synchronized(flights) {
            val existing = flights[key]
            if (existing != null) {
                existing.waiters += 1
                flight = existing
                isOwner = false
            } else {
                flight = Flight(CompletableDeferred(), 1)
                flights[key] = flight
                isOwner = true
            }
        }
        if (isOwner) {
            val result = try {
                Result.success(block())
            } catch (error: Throwable) {
                if (error is kotlinx.coroutines.CancellationException) {
                    // 发起方被取消时，等待方不应跟着挂死：让它们各自重试。
                    synchronized(flights) { flights.remove(key) }
                    flight.deferred.complete(Result.failure(error))
                    throw error
                }
                Result.failure(error)
            }
            synchronized(flights) { flights.remove(key) }
            flight.deferred.complete(result)
            return result.getOrThrow()
        }
        // 等待方被取消时直接退出，不消费结果也不影响发起方。
        val shared = try {
            flight.deferred.await()
        } catch (error: kotlinx.coroutines.CancellationException) {
            currentCoroutineContext().ensureActive()
            throw error
        }
        return shared.getOrThrow()
    }
}
