package pl.poznan.pyrtransit.data.map

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.data.local.DatabaseHolder
import pl.poznan.pyrtransit.data.local.PreferencesRepository
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.DigestInputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.time.LocalDate
import java.util.zip.GZIPInputStream

@Serializable
data class RemoteMapVersion(
    @SerialName("map_version") val mapVersion: String = "",
    @SerialName("build_date") val buildDate: String = "",
    @SerialName("filename") val filename: String = AppConfig.LOCAL_MAP_FILENAME,
    @SerialName("sha256") val sha256: String = "",
    @SerialName("size_bytes") val sizeBytes: Long = 0L,
    @SerialName("pedestrian_graph_sha256") val pedestrianGraphSha256: String = "",
    @SerialName("addresses_db_sha256") val addressesDbSha256: String = ""
)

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
 * Загрузчик и автообновлятор офлайн-карты `poznan.pmtiles` и OSM-паков
 * (`pedestrian_graph.bin.gz`, `poznan_addresses.db.gz`) с GitHub Releases.
 *
 * Проверяет `map_version.json`, сверяет SHA-256 на лету (`DigestOutputStream` / `DigestInputStream`)
 * и атомарно заменяет локальные файлы только после успешной проверки контрольной суммы.
 */
class MapDownloader(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val preferencesRepository: PreferencesRepository
) {
    private val updateMutex = kotlinx.coroutines.sync.Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    fun getLocalMapFile(): File = File(context.filesDir, AppConfig.LOCAL_MAP_FILENAME)

    fun getLocalPedestrianGraphFile(): File =
        File(context.filesDir, AppConfig.LOCAL_PEDESTRIAN_GRAPH_FILENAME)

    fun getLocalAddressesDbFile(): File =
        File(context.filesDir, AppConfig.LOCAL_ADDRESSES_DB_FILENAME)

    fun isMapDownloaded(): Boolean {
        val file = getLocalMapFile()
        return file.exists() && file.length() > 0L
    }

    fun fetchRemoteMapVersion(
        url: String = AppConfig.MAP_VERSION_URL
    ): RemoteMapVersion? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "PyrTransit-Poznan/1.0")
            .build()
        return runCatching {
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string() ?: return@runCatching null
                json.decodeFromString<RemoteMapVersion>(body)
            }
        }.getOrNull()
    }

    /**
     * Фоновая проверка `map_version.json` и атомарное обновление `.pmtiles` + пешеходного графа + FTS5-адресов
     * с проверкой контрольной суммы SHA-256. Вызывается из Wi-Fi-only `WorkManager` или вручную.
     */
    suspend fun syncMapAndOsmPacksIfUpdated(
        forceDownload: Boolean = false,
        onGraphUpdated: (() -> Unit)? = null,
        onAddressesUpdated: (() -> Unit)? = null
    ): Boolean = withContext(Dispatchers.IO) {
        updateMutex.withLock { syncPacks(forceDownload, onGraphUpdated, onAddressesUpdated) }
    }

    private suspend fun syncPacks(
        forceDownload: Boolean,
        onGraphUpdated: (() -> Unit)?,
        onAddressesUpdated: (() -> Unit)?
    ): Boolean {
        val localMeta = preferencesRepository.getSyncMetadata()
        val remote = fetchRemoteMapVersion()
        var anyUpdated = false

        // 1. Офлайн-карта poznan.pmtiles (проверяем версию / SHA-256)
        val mapFile = getLocalMapFile()
        val mapNeedsUpdate = when {
            forceDownload -> true
            !mapFile.exists() || mapFile.length() == 0L -> false // Первичную загрузку карты запускает онбординг/пользователь
            remote == null -> false
            remote.sha256.isNotBlank() && !localMeta.mapSha256.isNullOrBlank() ->
                !remote.sha256.equals(localMeta.mapSha256, ignoreCase = true)
            remote.sha256.isNotBlank() -> true
            remote.mapVersion.isNotBlank() && remote.mapVersion != localMeta.mapVersion -> true
            else -> false
        }
        if (mapNeedsUpdate) {
            val expectedSha = remote?.sha256?.takeIf { it.isNotBlank() }
            if (downloadMapAtomicVerified(AppConfig.MAP_DOWNLOAD_URL, mapFile, expectedSha)) {
                val updatedDate = remote?.buildDate?.take(10)?.ifBlank { LocalDate.now().toString() }
                    ?: LocalDate.now().toString()
                val versionTag = remote?.mapVersion?.ifBlank { updatedDate } ?: updatedDate
                val savedSha = expectedSha ?: computeSha256Hex(mapFile)
                preferencesRepository.updateMapMetadata(
                    mapVersion = versionTag,
                    mapSha256 = savedSha,
                    mapUpdatedDate = updatedDate
                )
                anyUpdated = true
            }
        }

        // 2. Пешеходный граф OSM и адресная база FTS5
        val graphFile = getLocalPedestrianGraphFile()
        val graphShaChanged = remote != null &&
            remote.pedestrianGraphSha256.isNotBlank() &&
            !remote.pedestrianGraphSha256.equals(localMeta.pedestrianGraphSha256, ignoreCase = true)
        if (forceDownload || !graphFile.exists() || graphFile.length() < 40L || graphShaChanged) {
            val expectedPedSha = remote?.pedestrianGraphSha256?.takeIf { it.isNotBlank() }
            if (downloadAndGunzipAsset(AppConfig.PEDESTRIAN_GRAPH_GZ_URL, graphFile, expectedPedSha)) {
                if (expectedPedSha != null) {
                    preferencesRepository.updateOsmPacksMetadata(pedestrianGraphSha256 = expectedPedSha)
                }
                onGraphUpdated?.invoke()
                anyUpdated = true
            }
        }

        val addrFile = getLocalAddressesDbFile()
        val addrShaChanged = remote != null &&
            remote.addressesDbSha256.isNotBlank() &&
            !remote.addressesDbSha256.equals(localMeta.addressesDbSha256, ignoreCase = true)
        if (forceDownload || !addrFile.exists() || addrFile.length() < 4096L || addrShaChanged) {
            val expectedAddrSha = remote?.addressesDbSha256?.takeIf { it.isNotBlank() }
            if (downloadAndGunzipAsset(AppConfig.ADDRESSES_DB_GZ_URL, addrFile, expectedAddrSha)) {
                if (expectedAddrSha != null) {
                    preferencesRepository.updateOsmPacksMetadata(addressesDbSha256 = expectedAddrSha)
                }
                onAddressesUpdated?.invoke()
                anyUpdated = true
            }
        }

        return anyUpdated
    }

    /**
     * Фоновая догрузка офлайн-графа пешеходных дорожек и адресной базы FTS5, если их ещё нет.
     */
    suspend fun syncOfflineOsmPacksIfMissing(
        onGraphUpdated: (() -> Unit)? = null,
        onAddressesUpdated: (() -> Unit)? = null
    ) {
        syncMapAndOsmPacksIfUpdated(
            forceDownload = false,
            onGraphUpdated = onGraphUpdated,
            onAddressesUpdated = onAddressesUpdated
        )
    }

    private fun downloadMapAtomicVerified(
        url: String,
        targetFile: File,
        expectedSha256: String?
    ): Boolean {
        targetFile.parentFile?.mkdirs()
        val tmpFile = File(targetFile.parentFile, "${targetFile.name}.update.tmp")
        return runCatching {
            if (tmpFile.exists()) tmpFile.delete()
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "PyrTransit-Poznan/1.0")
                .build()
            val digest = MessageDigest.getInstance("SHA-256")
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching false
                val body = resp.body ?: return@runCatching false
                body.byteStream().use { input ->
                    FileOutputStream(tmpFile).use { fos ->
                        DigestOutputStream(BufferedOutputStream(fos, 128 * 1024), digest).use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buf)
                                if (read == -1) break
                                out.write(buf, 0, read)
                            }
                            out.flush()
                            fos.fd.sync()
                        }
                    }
                }
            }
            if (tmpFile.length() <= 0L) {
                tmpFile.delete()
                return@runCatching false
            }
            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            if (!expectedSha256.isNullOrBlank() && !actualSha.equals(expectedSha256, ignoreCase = true)) {
                tmpFile.delete()
                return@runCatching false
            }
            DatabaseHolder.atomicReplaceFile(tmpFile, targetFile)
            true
        }.getOrElse {
            if (tmpFile.exists()) tmpFile.delete()
            false
        }
    }

    private fun downloadAndGunzipAsset(
        url: String,
        targetFile: File,
        expectedCompressedSha256: String? = null
    ): Boolean {
        targetFile.parentFile?.mkdirs()
        val tmpFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        return runCatching {
            if (tmpFile.exists()) tmpFile.delete()
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "PyrTransit-Poznan/1.0")
                .build()
            val digest = MessageDigest.getInstance("SHA-256")
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching false
                val body = resp.body ?: return@runCatching false
                val digestIn = DigestInputStream(BufferedInputStream(body.byteStream(), 64 * 1024), digest)
                GZIPInputStream(digestIn, 64 * 1024).use { gz ->
                    FileOutputStream(tmpFile).use { fos ->
                        BufferedOutputStream(fos, 128 * 1024).use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val read = gz.read(buf)
                                if (read == -1) break
                                out.write(buf, 0, read)
                            }
                            out.flush()
                            fos.fd.sync()
                        }
                    }
                }
            }
            if (tmpFile.length() <= 0L) {
                tmpFile.delete()
                return@runCatching false
            }
            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            if (!expectedCompressedSha256.isNullOrBlank() &&
                !actualSha.equals(expectedCompressedSha256, ignoreCase = true)
            ) {
                tmpFile.delete()
                return@runCatching false
            }
            DatabaseHolder.atomicReplaceFile(tmpFile, targetFile)
            true
        }.getOrElse {
            if (tmpFile.exists()) tmpFile.delete()
            false
        }
    }

    fun downloadMap(
        url: String = AppConfig.MAP_DOWNLOAD_URL,
        forceRedownload: Boolean = false
    ): Flow<MapDownloadProgress> = flow {
        updateMutex.withLock { downloadMapLocked(url, forceRedownload) }
    }.flowOn(Dispatchers.IO)

    private suspend fun kotlinx.coroutines.flow.FlowCollector<MapDownloadProgress>.downloadMapLocked(
        url: String,
        forceRedownload: Boolean
    ) {
        val targetFile = getLocalMapFile()
        if (!forceRedownload && targetFile.exists() && targetFile.length() > 0L) {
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
            return
        }

        val remoteMeta = fetchRemoteMapVersion()
        targetFile.parentFile?.mkdirs()
        val tmpFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        if (tmpFile.exists()) {
            tmpFile.delete()
        }

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "PyrTransit-Poznan/1.0")
            .build()

        try {
            val digest = MessageDigest.getInstance("SHA-256")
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
                    FileOutputStream(tmpFile).use { fos ->
                        DigestOutputStream(fos, digest).use { output ->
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
                            output.flush()
                            fos.fd.sync()
                        }
                    }
                }

                val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                val expectedSha = remoteMeta?.sha256?.takeIf { it.isNotBlank() }
                if (expectedSha != null && !actualSha.equals(expectedSha, ignoreCase = true)) {
                    tmpFile.delete()
                    throw IOException("Контрольная сумма SHA-256 файла карты не совпала")
                }

                DatabaseHolder.atomicReplaceFile(tmpFile, targetFile)

                val updatedDate = remoteMeta?.buildDate?.take(10)?.ifBlank { LocalDate.now().toString() }
                    ?: LocalDate.now().toString()
                val mapVer = remoteMeta?.mapVersion?.ifBlank { updatedDate } ?: updatedDate
                preferencesRepository.updateMapMetadata(
                    mapVersion = mapVer,
                    mapSha256 = actualSha,
                    mapUpdatedDate = updatedDate
                )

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
    }

    private fun computeSha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read == -1) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val BYTES_PER_MB = 1024.0 * 1024.0
    }
}
