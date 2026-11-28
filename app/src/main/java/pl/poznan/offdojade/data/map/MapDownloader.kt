package pl.poznan.offdojade.data.map

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import pl.poznan.offdojade.config.AppConfig
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.GZIPInputStream

data class MapDownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val percent: Int,
    val downloadedMb: Double,
    val totalMb: Double,
    val isCompleted: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Загрузчик офлайн-векторной карты `poznan.pmtiles` с GitHub Releases.
 * Скачивает поток через OkHttp во временный файл `.tmp` и атомарно переименовывает
 * в `context.filesDir/poznan.pmtiles` после успешной загрузки.
 */
class MapDownloader(
    private val context: Context,
    private val okHttpClient: OkHttpClient
) {
    fun getLocalMapFile(): File = File(context.filesDir, AppConfig.LOCAL_MAP_FILENAME)

    fun getLocalPedestrianGraphFile(): File =
        File(context.filesDir, AppConfig.LOCAL_PEDESTRIAN_GRAPH_FILENAME)

    fun getLocalAddressesDbFile(): File =
        File(context.filesDir, AppConfig.LOCAL_ADDRESSES_DB_FILENAME)

    fun isMapDownloaded(): Boolean {
        val file = getLocalMapFile()
        return file.exists() && file.length() > 0L
    }

    /**
     * Фоновая догрузка офлайн-графа пешеходных дорожек (`pedestrian_graph.bin.gz`) и
     * адресной базы FTS5 (`poznan_addresses.db.gz`) из GitHub Releases, если их ещё нет на устройстве.
     * Ошибка (например, отсутствие сети) не критична — приложение продолжает работать.
     */
    suspend fun syncOfflineOsmPacksIfMissing(
        onGraphUpdated: (() -> Unit)? = null,
        onAddressesUpdated: (() -> Unit)? = null
    ) = withContext(Dispatchers.IO) {
        val graphFile = getLocalPedestrianGraphFile()
        if (!graphFile.exists() || graphFile.length() < 40L) {
            if (downloadAndGunzipAsset(AppConfig.PEDESTRIAN_GRAPH_GZ_URL, graphFile)) {
                onGraphUpdated?.invoke()
            }
        }
        val addrFile = getLocalAddressesDbFile()
        if (!addrFile.exists() || addrFile.length() < 4096L) {
            if (downloadAndGunzipAsset(AppConfig.ADDRESSES_DB_GZ_URL, addrFile)) {
                onAddressesUpdated?.invoke()
            }
        }
    }

    private fun downloadAndGunzipAsset(url: String, targetFile: File): Boolean {
        val tmpFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        return runCatching {
            if (tmpFile.exists()) tmpFile.delete()
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "PyrTransit-Poznan/1.0")
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching false
                val body = resp.body ?: return@runCatching false
                GZIPInputStream(BufferedInputStream(body.byteStream(), 64 * 1024), 64 * 1024).use { gz ->
                    BufferedOutputStream(FileOutputStream(tmpFile), 128 * 1024).use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val read = gz.read(buf)
                            if (read == -1) break
                            out.write(buf, 0, read)
                        }
                        out.flush()
                    }
                }
            }
            if (tmpFile.length() <= 0L) {
                tmpFile.delete()
                return@runCatching false
            }
            if (targetFile.exists()) targetFile.delete()
            tmpFile.renameTo(targetFile)
        }.getOrElse {
            if (tmpFile.exists()) tmpFile.delete()
            false
        }
    }

    fun downloadMap(
        url: String = AppConfig.MAP_DOWNLOAD_URL
    ): Flow<MapDownloadProgress> = flow {
        val targetFile = getLocalMapFile()
        if (targetFile.exists() && targetFile.length() > 0L) {
            val mb = targetFile.length() / BYTES_PER_MB
            emit(
                MapDownloadProgress(
                    downloadedBytes = targetFile.length(),
                    totalBytes = targetFile.length(),
                    percent = 100,
                    downloadedMb = mb,
                    totalMb = mb,
                    isCompleted = true
                )
            )
            return@flow
        }

        val tmpFile = File(context.filesDir, "${AppConfig.LOCAL_MAP_FILENAME}.tmp")
        if (tmpFile.exists()) {
            tmpFile.delete()
        }

        val request = Request.Builder()
            .url(url)
            .build()

        try {
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code} при скачивании карты")
                }
                val body = response.body ?: throw IOException("Пустой ответ при загрузке карты")
                val totalBytes = body.contentLength()
                val totalMb = if (totalBytes > 0) totalBytes / BYTES_PER_MB else 0.0

                var downloaded = 0L
                var lastEmitTime = 0L
                val buffer = ByteArray(64 * 1024)

                body.byteStream().use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            if (now - lastEmitTime >= 150L) {
                                lastEmitTime = now
                                val percent = if (totalBytes > 0) {
                                    ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 99)
                                } else {
                                    0
                                }
                                emit(
                                    MapDownloadProgress(
                                        downloadedBytes = downloaded,
                                        totalBytes = totalBytes,
                                        percent = percent,
                                        downloadedMb = downloaded / BYTES_PER_MB,
                                        totalMb = totalMb
                                    )
                                )
                            }
                        }
                        output.fd.sync()
                    }
                }

                if (targetFile.exists()) {
                    targetFile.delete()
                }
                if (!tmpFile.renameTo(targetFile)) {
                    throw IOException("Не удалось атомарно сохранить ${AppConfig.LOCAL_MAP_FILENAME}")
                }

                val finalMb = targetFile.length() / BYTES_PER_MB
                emit(
                    MapDownloadProgress(
                        downloadedBytes = targetFile.length(),
                        totalBytes = targetFile.length(),
                        percent = 100,
                        downloadedMb = finalMb,
                        totalMb = finalMb,
                        isCompleted = true
                    )
                )
            }
        } catch (e: Exception) {
            if (tmpFile.exists()) tmpFile.delete()
            throw e
        }
    }.flowOn(Dispatchers.IO)

    companion object {
        private const val BYTES_PER_MB = 1024.0 * 1024.0
    }
}
