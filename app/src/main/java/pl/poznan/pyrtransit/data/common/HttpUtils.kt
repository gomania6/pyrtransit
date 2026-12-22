package pl.poznan.pyrtransit.data.common

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import pl.poznan.pyrtransit.config.AppConfig
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

suspend fun Call.awaitResponse(): Response =
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) {
                    continuation.resumeWithException(e)
                }
            }

            override fun onResponse(call: Call, response: Response) {
                if (continuation.isActive) {
                    continuation.resume(response)
                } else {
                    response.close()
                }
            }
        })
    }

class ConditionalHttpCache {
    private val etagByUrl = ConcurrentHashMap<String, String>()
    private val lastModifiedByUrl = ConcurrentHashMap<String, String>()

    fun applyHeaders(url: String, builder: Request.Builder) {
        etagByUrl[url]?.let { builder.header("If-None-Match", it) }
        lastModifiedByUrl[url]?.let { builder.header("If-Modified-Since", it) }
    }

    fun recordHeaders(url: String, response: Response) {
        response.header("ETag")?.takeIf { it.isNotBlank() }?.let { etagByUrl[url] = it }
        response.header("Last-Modified")?.takeIf { it.isNotBlank() }?.let { lastModifiedByUrl[url] = it }
    }

    fun clear() {
        etagByUrl.clear()
        lastModifiedByUrl.clear()
    }
}

sealed interface ConditionalTextResult {
    data object NotModified : ConditionalTextResult
    data class Content(val text: String) : ConditionalTextResult
    data class Failure(val code: Int) : ConditionalTextResult
}

object HttpUtils {

    private const val STREAM_BUFFER_SIZE = 8 * 1024

    fun readLimitedUtf8(input: InputStream, maxBytes: Int): String {
        val output = ByteArrayOutputStream(minOf(32 * 1024, maxBytes.coerceAtLeast(1024)))
        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        var total = 0
        while (total < maxBytes) {
            val read = input.read(buffer, 0, minOf(buffer.size, maxBytes - total))
            if (read <= 0) break
            output.write(buffer, 0, read)
            total += read
        }
        return output.toString(Charsets.UTF_8.name())
    }

    fun fetchLimitedUtf8(
        client: OkHttpClient,
        url: String,
        accept: String,
        maxBytes: Int,
        conditionalCache: ConditionalHttpCache? = null,
        userAgent: String = AppConfig.APP_USER_AGENT
    ): ConditionalTextResult {
        val requestBuilder = Request.Builder()
            .url(url)
            .header("Accept", accept)
            .header("Accept-Encoding", "gzip")
            .header("User-Agent", userAgent)
        conditionalCache?.applyHeaders(url, requestBuilder)

        client.newCall(requestBuilder.build()).execute().use { response ->
            if (response.code == 304) {
                return ConditionalTextResult.NotModified
            }
            if (!response.isSuccessful) {
                return ConditionalTextResult.Failure(response.code)
            }
            conditionalCache?.recordHeaders(url, response)
            val body = response.body ?: return ConditionalTextResult.Failure(response.code)
            val isGzip = response.header("Content-Encoding").equals("gzip", ignoreCase = true)
            val stream = if (isGzip) GZIPInputStream(body.byteStream()) else body.byteStream()
            val text = stream.use { readLimitedUtf8(it, maxBytes) }
            return ConditionalTextResult.Content(text)
        }
    }
}
