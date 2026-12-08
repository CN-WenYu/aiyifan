package com.aiyifan.app.core.data.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.net.URL
import java.util.logging.Logger

private const val DEFAULT_REGION = "cn"

data class HttpResponse(
    val code: Int,
    val body: String,
)

interface HttpFetcher {
    suspend fun get(url: String): HttpResponse

    suspend fun postForm(url: String, params: Map<String, String>): HttpResponse =
        throw UnsupportedOperationException("Form POST is not supported")

    suspend fun postJson(url: String, body: String): HttpResponse =
        throw UnsupportedOperationException("JSON POST is not supported")
}

fun interface HttpConnectionOpener {
    fun open(url: URL): HttpURLConnection
}

class UrlConnectionHttpFetcher(
    private val connectionOpener: HttpConnectionOpener = HttpConnectionOpener { url ->
        url.openConnection() as HttpURLConnection
    },
) : HttpFetcher {
    override suspend fun get(url: String): HttpResponse =
        executeGet(url)

    private suspend fun executeGet(url: String): HttpResponse =
        withContext(Dispatchers.IO) {
            val connection = connectionOpener.open(URL(url)).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Aiyifan/1.0")
                setRequestProperty("Accept", "application/json,text/plain,*/*")
                setRequestProperty("Accept-Language", "zh-CN")
                setRequestProperty("X-Region", DEFAULT_REGION)
            }
            try {
                val stream = if (connection.responseCode in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }
                val body = stream?.use { input ->
                    BufferedReader(InputStreamReader(input)).readText()
                }.orEmpty()
                HttpResponse(connection.responseCode, body)
            } finally {
                connection.disconnect()
            }
        }

    override suspend fun postForm(url: String, params: Map<String, String>): HttpResponse =
        withContext(Dispatchers.IO) {
            val connection = connectionOpener.open(URL(url)).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 10_000
                instanceFollowRedirects = true
                doOutput = true
                setRequestProperty("User-Agent", "Aiyifan/1.0")
                setRequestProperty("Accept", "application/json,text/plain,*/*")
                setRequestProperty("Accept-Language", "zh-CN")
                setRequestProperty("X-Region", DEFAULT_REGION)
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            }
            try {
                OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(
                        params.entries.joinToString("&") { (key, value) ->
                            "${encode(key)}=${encode(value)}"
                        },
                    )
                }
                val stream = if (connection.responseCode in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }
                val body = stream?.use { input ->
                    BufferedReader(InputStreamReader(input)).readText()
                }.orEmpty()
                HttpResponse(connection.responseCode, body)
            } finally {
                connection.disconnect()
            }
        }

    override suspend fun postJson(url: String, body: String): HttpResponse =
        withContext(Dispatchers.IO) {
            val connection = connectionOpener.open(URL(url)).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 10_000
                instanceFollowRedirects = true
                doOutput = true
                setRequestProperty("User-Agent", "Aiyifan/1.0")
                setRequestProperty("Accept", "application/json,text/plain,*/*")
                setRequestProperty("Accept-Language", "zh-CN")
                setRequestProperty("X-Region", DEFAULT_REGION)
                setRequestProperty("BundleId", "com.cqcsy.ifvod")
                setRequestProperty("Version", "V3")
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
            try {
                OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(body)
                }
                val stream = if (connection.responseCode in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }
                val responseBody = stream?.use { input ->
                    BufferedReader(InputStreamReader(input)).readText()
                }.orEmpty()
                HttpResponse(connection.responseCode, responseBody)
            } finally {
                connection.disconnect()
            }
        }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())
}

class RemoteConfigResolver(
    private val fetcher: HttpFetcher,
    private val clock: () -> Long = System::currentTimeMillis,
    /** 成功解析的地址在进程内复用，避免每个 API 调用前都重复取配置。 */
    private val successTtlMs: Long = 5 * 60_000L,
    /** 失败只短暂记住，避免一次抖动在长时间内锁死换源能力。 */
    private val failureTtlMs: Long = 30_000L,
) {
    private data class Cached(val baseUrl: String?, val savedAt: Long)
    private val lock = Mutex()
    @Volatile private var cached: Cached? = null

    suspend fun resolveBaseUrl(): String {
        cached?.let { entry ->
            if (clock() - entry.savedAt in 0 until (if (entry.baseUrl != null) successTtlMs else failureTtlMs)) {
                return entry.baseUrl ?: DEFAULT_BASE_URL
            }
        }
        return lock.withLock {
            cached?.let { entry ->
                if (clock() - entry.savedAt in 0 until (if (entry.baseUrl != null) successTtlMs else failureTtlMs)) {
                    return@withLock entry.baseUrl ?: DEFAULT_BASE_URL
                }
            }
            // V1 serves the mainland China catalog by default. The public config currently
            // has no region-specific cn file, so the default config is the cn source.
            val resolved = fetchConfigApi(configUrlFor(DEFAULT_REGION))
            currentCoroutineContext().ensureActive()
            cached = Cached(resolved, clock())
            resolved ?: DEFAULT_BASE_URL
        }
    }

    /** 强制丢弃缓存，供换源或故障恢复路径使用。 */
    fun invalidate() {
        cached = null
    }

    private fun configUrlFor(region: String): String =
        if (region.equals(DEFAULT_REGION, ignoreCase = true)) DEFAULT_CONFIG_URL
        else "https://dataexbbff.github.io/rawApp${region.uppercase()}.json"

    private suspend fun fetchConfigApi(url: String): String? {
        val response = try {
            fetcher.get(url)
        } catch (error: CancellationException) {
            throw error
        } catch (error: IOException) {
            Logger.getLogger(RemoteConfigResolver::class.java.name)
                .warning("Config request failed: ${error.javaClass.simpleName}")
            return null
        }
        if (response.code !in 200..299) return null
        return runCatching {
            JSONObject(response.body).optString("api").trim()
        }.getOrNull().takeUnless { it.isNullOrBlank() }?.let(::ensureTrailingSlash)
    }

    private fun ensureTrailingSlash(url: String): String =
        if (url.endsWith("/")) url else "$url/"

    companion object {
        private const val DEFAULT_CONFIG_URL = "https://dataexbbff.github.io/rawApp.json"
        private const val DEFAULT_BASE_URL = "https://api.tripdata.app/"
    }
}
