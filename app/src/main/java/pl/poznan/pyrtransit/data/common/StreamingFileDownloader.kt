package pl.poznan.pyrtransit.data.common

import okhttp3.OkHttpClient
import okhttp3.Request
import pl.poznan.pyrtransit.config.AppConfig
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

object StreamingFileDownloader {

    private const val STREAM_BUFFER_SIZE = 32 * 1024

    /**
     * Скачивает [url] в [destFile], при необходимости распаковывает GZIP на лету,
     * проверяет SHA-256 (сжатого потока при [gunzip] = true либо исходного потока) и синхронизирует запись на диск.
     */
    fun downloadToFile(
        client: OkHttpClient,
        url: String,
        destFile: File,
        gunzip: Boolean = false,
        expectedSha256: String? = null,
        userAgent: String = AppConfig.APP_USER_AGENT,
        onProgress: ((downloadedBytes: Long, totalBytes: Long) -> Unit)? = null
    ): Long {
        destFile.parentFile?.mkdirs()
        if (destFile.exists()) {
            destFile.delete()
        }

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .build()

        var succeeded = false
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code} при загрузке $url")
                }
                val body = response.body ?: throw IOException("Пустое тело ответа при загрузке $url")
                val totalBytes = body.contentLength()
                val digest = if (!expectedSha256.isNullOrBlank()) {
                    MessageDigest.getInstance("SHA-256")
                } else {
                    null
                }

                val rawStream = if (digest != null) {
                    DigestInputStream(body.byteStream(), digest)
                } else {
                    body.byteStream()
                }
                val sourceStream = if (gunzip) GZIPInputStream(rawStream, STREAM_BUFFER_SIZE) else rawStream

                var writtenBytes = 0L
                val buffer = ByteArray(STREAM_BUFFER_SIZE)
                sourceStream.use { input ->
                    FileOutputStream(destFile).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            writtenBytes += read
                            onProgress?.invoke(writtenBytes, totalBytes)
                        }
                        output.flush()
                        runCatching { output.fd.sync() }
                    }
                }

                if (digest != null && !expectedSha256.isNullOrBlank()) {
                    val actualSha256 = digest.digest().toLowerHexString()
                    if (!actualSha256.equals(expectedSha256.trim(), ignoreCase = true)) {
                        throw IOException("Несовпадение SHA-256 для $url")
                    }
                }
                if (writtenBytes <= 0L) {
                    throw IOException("Загруженный файл ${destFile.name} пуст")
                }
                succeeded = true
                return writtenBytes
            }
        } finally {
            if (!succeeded && destFile.exists()) {
                runCatching { destFile.delete() }
            }
        }
    }
}
