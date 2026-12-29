package pl.poznan.pyrtransit.data.map

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.data.common.AppJson
import pl.poznan.pyrtransit.data.common.Sha256Utils
import pl.poznan.pyrtransit.data.common.toLowerHexString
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
    private val updateMutex = Mutex()
    private val json = AppJson.default

    fun getLocalMapFile(): File = File(context.filesDir, AppConfig.LOCAL_MAP_FILENAME)

    fun getLocalPedestrianGraphFile(): File =
        File(context.filesDir, AppConfig.LOCAL_PEDESTRIAN_GRAPH_FILENAME)

    fun getLocalAddressesDbFile(): File =
        File(context.filesDir, AppConfig.LOCAL_ADDRESSES_DB_FILENAME)

    private fun hasGraph() = getLocalPedestrianGraphFile().let { it.isFile && it.length() >= 40L }
    private fun hasAddresses() = getLocalAddressesDbFile().let { it.isFile && it.length() >= 4096L }

    suspend fun installedPackCount(): Int = withContext(Dispatchers.IO) {
        (if (hasGraph()) 1 else 0) + (if (hasAddresses()) 1 else 0)
    }

    private val _revision = MutableStateFlow(0L)
    val revision = _revision.asStateFlow()
    @Volatile private var verifiedStamp: Pair<Long, Long>? = null

    suspend fun isMapDownloaded(): Boolean = withContext(Dispatchers.IO) {
        verifyLocalMap()
    }

    private suspend fun verifyLocalMap(): Boolean {
        val file = getLocalMapFile()
        if (!file.isFile) return false
        val stamp = file.lastModified() to file.length()
        if (stamp == verifiedStamp) return true
        if (!hasMapHeader(file)) return false
        val expected = preferencesRepository.getSyncMetadata().mapSha256
        if (!expected.isNullOrBlank() && !computeSha256Hex(file).equals(expected, true)) return false
        verifiedStamp = stamp
        return true
    }

    private fun markInstalled(file: File) {
        verifiedStamp = file.lastModified() to file.length()
        _revision.value++
    }

    private fun fetchRemoteMapVersion(): RemoteMapVersion? {
        fun get(url: String): String? {
            val request = Request.Builder().url(url).header("User-Agent", "PyrTransit-Poznan/1.0").build()
            return runCatching {
                okHttpClient.newCall(request).execute().use { response ->
                    if (response.isSuccessful) response.body?.string() else null
                }
            }.getOrNull()
        }
        val manifest = get(AppConfig.MAP_VERSION_URL)?.let {
            runCatching { json.decodeFromString<RemoteMapVersion>(it) }.getOrNull()
        }
        if (!manifest?.sha256.isNullOrBlank()) return manifest
        // Ранние выпуски map-v1 публиковались без map_version.json.
        return get(AppConfig.MAP_RELEASE_API)?.let {
            runCatching { mapVersionFromRelease(it) }.getOrNull()
        } ?: manifest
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
                markInstalled(mapFile)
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
        if (forceDownload || !hasGraph() || graphShaChanged) {
            val expectedPedSha = remote?.pedestrianGraphSha256?.takeIf { it.isNotBlank() }
            if (downloadAndGunzipAsset(AppConfig.PEDESTRIAN_GRAPH_GZ_URL, graphFile, expectedPedSha)) {
                if (expectedPedSha != null) {
                    preferencesRepository.updateOsmPacksMetadata(pedestrianGraphSha256 = expectedPedSha)
                }
                _revision.value++
                onGraphUpdated?.invoke()
                anyUpdated = true
            }
        }

        val addrFile = getLocalAddressesDbFile()
        val addrShaChanged = remote != null &&
            remote.addressesDbSha256.isNotBlank() &&
            !remote.addressesDbSha256.equals(localMeta.addressesDbSha256, ignoreCase = true)
        if (forceDownload || !hasAddresses() || addrShaChanged) {
            val expectedAddrSha = remote?.addressesDbSha256?.takeIf { it.isNotBlank() }
            if (downloadAndGunzipAsset(AppConfig.ADDRESSES_DB_GZ_URL, addrFile, expectedAddrSha)) {
                if (expectedAddrSha != null) {
                    preferencesRepository.updateOsmPacksMetadata(addressesDbSha256 = expectedAddrSha)
                }
                _revision.value++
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
            if (!hasMapHeader(tmpFile)) {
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
        if (!forceRedownload && verifyLocalMap()) {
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
        val tmpFile = File(targetFile.parentFile, "${targetFile.name}.part")
        val expectedSha = remoteMeta?.sha256?.takeIf { it.isNotBlank() }
        // Докачиваем только при наличии хэша всего архива. Сервер может проигнорировать Range.
        val offset = if (expectedSha != null && !forceRedownload) tmpFile.length() else 0L
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "PyrTransit-Poznan/1.0")
            .header("Accept-Encoding", "identity")
            .apply { if (offset > 0) header("Range", "bytes=$offset-") }
            .build()

        val digest = MessageDigest.getInstance("SHA-256")
        okHttpClient.newCall(request).execute().use { response ->
            if (response.code == 416) tmpFile.delete()
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("Пустой ответ при загрузке карты")
            val resume = response.code == 206 && offset > 0
            if (resume) {
                if (response.header("Content-Range")?.startsWith("bytes $offset-") != true) {
                    tmpFile.delete()
                    throw IOException("Неверное смещение карты")
                }
                tmpFile.inputStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                    }
                }
            }
            var downloaded = if (resume) offset else 0L
            val totalBytes = if (body.contentLength() > 0) body.contentLength() + downloaded
                else remoteMeta?.sizeBytes ?: 0L
            val totalMb = if (totalBytes > 0) totalBytes / BYTES_PER_MB else 0.0

            var lastEmitTime = 0L
            val buffer = ByteArray(64 * 1024)

            body.byteStream().use { input ->
                FileOutputStream(tmpFile, resume).use { fos ->
                    DigestOutputStream(fos, digest).use { output ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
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

            val actualSha = digest.digest().toLowerHexString()
            if (!hasMapHeader(tmpFile) || (totalBytes > 0 && downloaded != totalBytes)) {
                tmpFile.delete()
                throw IOException("Некорректный архив PMTiles")
            }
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

            markInstalled(targetFile)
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
    }

    private fun computeSha256Hex(file: File): String = Sha256Utils.computeFileSha256Hex(file)

    companion object {
        private const val BYTES_PER_MB = 1024.0 * 1024.0
    }
}

// PMTiles v3: проверяем границы секций до передачи файла нативному движку.
internal fun hasMapHeader(file: File): Boolean = readMapHeader(file) != null

internal data class MapCoverage(val west: Double, val south: Double, val east: Double, val north: Double) {
    fun contains(lat: Double, lon: Double): Boolean = lat in south..north && lon in west..east
}

internal fun readMapCoverage(file: File): MapCoverage? {
    val data = readMapHeader(file) ?: return null
    // Координаты PMTiles v3 хранятся как знаковые целые в десятимиллионных долях градуса.
    fun degrees(offset: Int) = data.getInt(offset) / 10_000_000.0
    return MapCoverage(degrees(102), degrees(106), degrees(110), degrees(114)).takeIf {
        it.west >= -180 && it.east <= 180 && it.south >= -90 && it.north <= 90 &&
            it.west < it.east && it.south < it.north
    }
}

private fun readMapHeader(file: File): ByteBuffer? = try {
    val size = file.length()
    val header = ByteArray(127)
    java.io.DataInputStream(file.inputStream()).use { it.readFully(header) }
    val data = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
    val valid = String(header, 0, 7, Charsets.US_ASCII) == "PMTiles" && header[7].toInt() == 3 &&
        data.getLong(16) > 0 && data.getLong(64) > 0 &&
        listOf(8, 24, 40, 56).all { start ->
            val offset = data.getLong(start)
            val length = data.getLong(start + 8)
            length == 0L || (offset in 127L..size && length in 1L..(size - offset))
        }
    data.takeIf { valid }
} catch (_: IOException) {
    null
}

@Serializable
private data class MapRelease(val assets: List<Asset>) {
    @Serializable
    data class Asset(
        val name: String,
        val size: Long,
        val digest: String? = null,
        @SerialName("updated_at") val updatedAt: String = ""
    )
}

internal fun mapVersionFromRelease(body: String): RemoteMapVersion? {
    val assets = AppJson.default.decodeFromString<MapRelease>(body).assets.associateBy { it.name }
    fun sha(name: String): String = assets[name]?.digest
        ?.takeIf { it.matches(Regex("sha256:[a-fA-F0-9]{64}")) }
        ?.substringAfter(':').orEmpty()
    val map = assets[AppConfig.LOCAL_MAP_FILENAME] ?: return null
    val hash = sha(map.name).ifEmpty { return null }
    return RemoteMapVersion(
        mapVersion = map.updatedAt,
        buildDate = map.updatedAt,
        sizeBytes = map.size,
        sha256 = hash,
        pedestrianGraphSha256 = sha(AppConfig.LOCAL_PEDESTRIAN_GRAPH_FILENAME + ".gz"),
        addressesDbSha256 = sha(AppConfig.LOCAL_ADDRESSES_DB_FILENAME + ".gz")
    )
}
