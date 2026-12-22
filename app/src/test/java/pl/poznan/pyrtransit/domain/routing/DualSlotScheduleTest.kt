package pl.poznan.pyrtransit.domain.routing

import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pl.poznan.pyrtransit.data.gtfs.DualSlotScheduleUpdater
import pl.poznan.pyrtransit.data.gtfs.PrebuiltScheduleVersion
import pl.poznan.pyrtransit.data.local.RouteUiRow
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.CRC32
import java.util.zip.GZIPOutputStream

class DualSlotScheduleTest {

    @get:Rule
    val tmpDir = TemporaryFolder()

    private data class SyntheticTripSpec(
        val gtfsId: String,
        val patternIdx: Int,
        val serviceMask: Long,
        val firstDepSec: Int,
        val durationSec: Int
    )

    private fun pad8(out: ByteArrayOutputStream) {
        val rem = out.size() and 7
        if (rem != 0) out.write(ByteArray(8 - rem))
    }

    private fun writeInt(out: ByteArrayOutputStream, v: Int) {
        out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
    }

    private fun writeLong(out: ByteArrayOutputStream, v: Long) {
        out.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array())
    }

    /**
     * Генерирует валидный PYRT v1 бинарный граф с 3 остановками (S0, S1, S2) и 3 паттернами:
     * - P0 (линия "10"): S0 -> S1
     * - P1 (линия "12"): S1 -> S2
     * - P2 (линия "201"): S0 -> S2 (прямой)
     */
    private fun buildPyrtBytes(
        baseEpochDay: Int,
        trips: List<SyntheticTripSpec>
    ): ByteArray {
        val sortedByPattern = (0..2).map { pIdx ->
            trips.filter { it.patternIdx == pIdx }.sortedBy { it.firstDepSec }
        }
        val flatTrips = sortedByPattern.flatten()
        val numStops = 3
        val numPatterns = 3
        val numTrips = flatTrips.size
        val numStopTimes = numTrips * 2

        val out = ByteArrayOutputStream()
        out.write(ByteArray(64))

        val offStops = out.size()
        // S0 -> P0@0, P2@0; S1 -> P0@1, P1@0; S2 -> P1@1, P2@1
        for (v in intArrayOf(0, 2, 4, 6)) writeInt(out, v)
        writeInt(out, (0 shl 12) or 0)
        writeInt(out, (2 shl 12) or 0)
        writeInt(out, (0 shl 12) or 1)
        writeInt(out, (1 shl 12) or 0)
        writeInt(out, (1 shl 12) or 1)
        writeInt(out, (2 shl 12) or 1)
        for (i in 0 until numStops) writeInt(out, i shl 16)
        pad8(out)

        val offPatterns = out.size()
        // P0: [0,1], P1: [1,2], P2: [0,2]
        for (v in intArrayOf(0, 2, 4, 6)) writeInt(out, v)
        for (v in intArrayOf(0, 1, 1, 2, 0, 2)) writeInt(out, v)
        var tCursor = 0
        writeInt(out, 0)
        for (pList in sortedByPattern) {
            tCursor += pList.size
            writeInt(out, tCursor)
        }
        for (v in intArrayOf(0, 1, 2)) writeInt(out, v)
        pad8(out)

        val offTrips = out.size()
        for (t in flatTrips) writeLong(out, t.serviceMask)
        for (t in flatTrips) writeInt(out, t.firstDepSec)
        for (i in 0..numTrips) writeInt(out, i * 2)
        for (t in flatTrips) writeInt(out, t.patternIdx)
        pad8(out)

        val offStopTimes = out.size()
        for (t in flatTrips) {
            writeInt(out, 0)
            writeInt(out, (t.durationSec shl 16) or t.durationSec)
        }
        pad8(out)

        val offTransfers = out.size()
        for (i in 0..numStops) writeInt(out, 0)
        pad8(out)

        val offRtLookup = out.size()
        val rtPairs = flatTrips.mapIndexed { idx, t ->
            RaptorBinaryStore.fnv1a64(t.gtfsId) to idx
        }.sortedBy { it.first }
        for ((h, _) in rtPairs) writeLong(out, h)
        for ((_, idx) in rtPairs) writeInt(out, idx)
        pad8(out)

        val bytes = out.toByteArray()
        val hb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        hb.putInt(0, RaptorBinaryStore.MAGIC_PYRT)
        hb.putInt(4, RaptorBinaryStore.FORMAT_VERSION)
        hb.putInt(8, baseEpochDay)
        hb.putInt(12, 0)
        hb.putInt(16, numStops)
        hb.putInt(20, numPatterns)
        hb.putInt(24, numTrips)
        hb.putInt(28, numStopTimes)
        hb.putInt(32, 0)
        hb.putInt(36, offStops)
        hb.putInt(40, offPatterns)
        hb.putInt(44, offTrips)
        hb.putInt(48, offStopTimes)
        hb.putInt(52, offTransfers)
        hb.putInt(56, offRtLookup)
        hb.putInt(60, bytes.size)

        val crc = CRC32()
        crc.update(bytes)
        hb.putInt(12, crc.value.toInt())
        return bytes
    }

    private fun createUiCache(): UiMetaCache {
        val stops = listOf(
            StopEntity("S0", "S0", "Rondo Kaponiera", 52.4077, 16.9122, "A", "1"),
            StopEntity("S1", "S1", "Most Teatralny", 52.4117, 16.9127, "A", "1"),
            StopEntity("S2", "S2", "Os. Sobieskiego", 52.4550, 16.9150, "A", "1")
        )
        val routes = listOf(
            RouteUiRow(0, "10", "10", "Line 10", 0, "0066CC", "FFFFFF", "ZTM", "Most Teatralny", "SH0"),
            RouteUiRow(1, "12", "12", "Line 12", 0, "0066CC", "FFFFFF", "ZTM", "Os. Sobieskiego", "SH1"),
            RouteUiRow(2, "201", "201", "Line 201", 3, "1E293B", "FFFFFF", "ZTM", "Os. Sobieskiego", "SH2")
        )
        return UiMetaCache(stops, routes)
    }

    private fun gzip(bytes: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(bytes) }
        return bos.toByteArray()
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun mockHttpClient(routes: Map<String, Pair<String, ByteArray>>): OkHttpClient {
        val interceptor = Interceptor { chain ->
            val url = chain.request().url.toString()
            val hit = routes[url]
            if (hit != null) {
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(hit.second.toResponseBody(hit.first.toMediaType()))
                    .build()
            } else {
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(404)
                    .message("Not Found")
                    .body("Not Found".toResponseBody("text/plain".toMediaType()))
                    .build()
            }
        }
        return OkHttpClient.Builder().addInterceptor(interceptor).build()
    }

    /**
     * Сценарий 1 — Обычное обновление с ротацией слотов:
     * - Локальный `raptor_engine.bin` покрывает сегодняшний день (`today`).
     * - Приходит свежее обновление, начинающееся только с завтрашнего дня (`tomorrow`).
     * - Старый файл переезжает в `raptor_engine_prev.bin`, новый занимает `raptor_engine.bin`.
     * - Поиск на `today` работает по `prev`, поиск на `tomorrow` — по новому `current`.
     */
    @Test
    fun `normal update rotates current to prev and routes today via prev and tomorrow via current`() = runTest {
        val today = LocalDate.of(2026, 12, 3)
        val tomorrow = today.plusDays(1)
        val todayEpoch = today.toEpochDay().toInt()
        val tomorrowEpoch = tomorrow.toEpochDay().toInt()

        // Старый файл: покрывает ТОЛЬКО today (09:00 -> 09:12, линия 201)
        val oldBinBytes = buildPyrtBytes(
            baseEpochDay = todayEpoch,
            trips = listOf(
                SyntheticTripSpec("OLD_TODAY_0900", patternIdx = 2, serviceMask = 1L, firstDepSec = 9 * 3600, durationSec = 12 * 60)
            )
        )
        // Новый файл: начинается с tomorrow (10:00 -> 10:15, линия 201)
        val newBinBytes = buildPyrtBytes(
            baseEpochDay = tomorrowEpoch,
            trips = listOf(
                SyntheticTripSpec("NEW_TOMORROW_1000", patternIdx = 2, serviceMask = 1L, firstDepSec = 10 * 3600, durationSec = 15 * 60)
            )
        )
        val oldUiBytes = "UI_META_OLD".toByteArray()
        val newUiBytes = "UI_META_NEW".toByteArray()

        val filesDir = tmpDir.newFolder("normal_update")
        val binFile = File(filesDir, "raptor_engine.bin").apply { writeBytes(oldBinBytes) }
        val binPrevFile = File(filesDir, "raptor_engine_prev.bin")
        val uiFile = File(filesDir, "ui_meta.db").apply { writeBytes(oldUiBytes) }
        val uiPrevFile = File(filesDir, "ui_meta_prev.db")

        val baseUrl = "https://example.test/releases/download/schedule-latest"
        val releasesApiUrl = "https://api.example.test/releases?per_page=5"
        val releasesApiCalls = AtomicInteger(0)

        val newBinSha = sha256Hex(newBinBytes)
        val newUiSha = sha256Hex(newUiBytes)
        val remoteVersion = PrebuiltScheduleVersion(
            buildDate = "2026-12-03T14:30:00Z",
            formatVersion = 2,
            baseEpochDay = tomorrowEpoch,
            raptorBinFilename = "raptor_engine.bin.gz",
            raptorBinSha256 = newBinSha,
            raptorBinSizeBytes = newBinBytes.size.toLong(),
            uiMetaFilename = "ui_meta.db.gz",
            uiMetaSha256 = newUiSha,
            uiMetaSizeBytes = newUiBytes.size.toLong(),
            stopsCount = 3,
            tripsCount = 1
        )

        val baseClient = mockHttpClient(
            mapOf(
                "$baseUrl/raptor_engine.bin.gz" to ("application/gzip" to gzip(newBinBytes)),
                "$baseUrl/ui_meta.db.gz" to ("application/gzip" to gzip(newUiBytes))
            )
        ).newBuilder().addInterceptor { chain ->
            if (chain.request().url.toString() == releasesApiUrl) {
                releasesApiCalls.incrementAndGet()
            }
            chain.proceed(chain.request())
        }.build()

        val updater = DualSlotScheduleUpdater(
            okHttpClient = baseClient,
            binFile = binFile,
            binPrevFile = binPrevFile,
            uiFile = uiFile,
            uiPrevFile = uiPrevFile,
            versionUrl = "$baseUrl/version.json",
            releasesApiUrl = releasesApiUrl,
            uiMetaValidator = { f, _ -> f.exists() && f.length() > 0L },
            dateProvider = { today },
            timeSecProvider = { 14 * 3600 }
        )

        val syncRes = updater.sync(
            remote = remoteVersion,
            localSha256 = sha256Hex(oldBinBytes),
            localBinValid = true,
            forceDownload = false
        )

        assertTrue("Expected primary to update", syncRes.primaryUpdated)
        assertTrue("Expected old current to rotate into prev", syncRes.rotatedCurrentToPrev)
        assertFalse("Cold-start GitHub releases fetch should NOT trigger when rotated prev covers today", syncRes.prevDownloadedOnColdStart)
        assertEquals(0, releasesApiCalls.get())
        assertFalse("New current starts tomorrow, so it should not cover today", syncRes.primaryCoversToday)
        assertTrue("Rotated prev must cover today", syncRes.prevCoversToday)
        assertTrue(binFile.exists())
        assertTrue(binPrevFile.exists())
        assertTrue(uiPrevFile.exists())
        assertEquals("UI_META_OLD", uiPrevFile.readText())
        assertEquals("UI_META_NEW", uiFile.readText())

        // Upgrade from graph-only metadata must verify the UI file before skipping.
        assertFalse(updater.sync(remoteVersion, newBinSha, true).primaryUpdated)
        uiFile.writeBytes(oldUiBytes)
        val repaired = updater.sync(remoteVersion, newBinSha, true, localUiSha256 = sha256Hex(oldUiBytes))
        assertTrue(repaired.primaryUpdated)
        assertEquals("UI_META_NEW", uiFile.readText())
        assertEquals("UI_META_OLD", uiPrevFile.readText())

        // Проверяем выбор слота и реальный поиск RAPTOR на сегодня и на завтра
        val uiCache = createUiCache()
        RaptorBinaryStore.open(binFile, verifyCrc = true, todayEpochDay = todayEpoch.toLong(), allowFutureStart = true).use { curStore ->
            RaptorBinaryStore.open(binPrevFile, verifyCrc = true, todayEpochDay = todayEpoch.toLong(), allowFutureStart = false).use { prevStore ->
                val curSlot = ScheduleSlotBundle(ScheduleSlotKind.CURRENT, curStore, uiCache)
                val prevSlot = ScheduleSlotBundle(ScheduleSlotKind.PREVIOUS, prevStore, uiCache)

                val selectedToday = DualSlotScheduleSelector.selectSchedule(curSlot, prevSlot, today, timeOfDaySec = 8 * 3600 + 45 * 60)
                assertNotNull(selectedToday)
                assertEquals(ScheduleSlotKind.PREVIOUS, selectedToday!!.slotKind)
                assertTrue(selectedToday.primarySchedule.hasServiceForDate(today))
                assertFalse(curStore.hasServiceForDate(today))

                val selectedTomorrow = DualSlotScheduleSelector.selectSchedule(curSlot, prevSlot, tomorrow, timeOfDaySec = 9 * 3600 + 45 * 60)
                assertNotNull(selectedTomorrow)
                assertEquals(ScheduleSlotKind.CURRENT, selectedTomorrow!!.slotKind)
                assertTrue(selectedTomorrow.primarySchedule.hasServiceForDate(tomorrow))

                val engine = RaptorEngine()
                val todayJourneys = engine.searchFromStop(
                    data = selectedToday.primarySchedule,
                    originStopId = "S0",
                    targetStopId = "S2",
                    departureTimeSec = 8 * 3600 + 50 * 60
                )
                assertTrue("Expected today route via prev slot", todayJourneys.isNotEmpty())
                assertEquals(9 * 3600 + 12 * 60, todayJourneys.first().arrivalTimeSec)

                val tomorrowJourneys = engine.searchFromStop(
                    data = selectedTomorrow.primarySchedule,
                    originStopId = "S0",
                    targetStopId = "S2",
                    departureTimeSec = 9 * 3600 + 50 * 60
                )
                assertTrue("Expected tomorrow route via new current slot", tomorrowJourneys.isNotEmpty())
                assertEquals(10 * 3600 + 15 * 60, tomorrowJourneys.first().arrivalTimeSec)
            }
        }
    }

    /**
     * Сценарий 2 — «Холодный старт»:
     * - Чистая установка: ни `raptor_engine.bin`, ни `raptor_engine_prev.bin` на диске нет.
     * - Актуальный `schedule-latest` начинается только с завтрашнего дня (`tomorrow`).
     * - Загрузчик автоматически запрашивает `releases?per_page=5`, пропускает `schedule-latest` и `map-v1`,
     *   находит предпоследний валидный выпуск расписания (`schedule-20261202`), сохраняет его в `raptor_engine_prev.bin`
     *   и успешно строит маршруты на сегодня (а на завтра — по новому `raptor_engine.bin`).
     */
    @Test
    fun `cold start fetches previous release from GitHub API when latest starts tomorrow and routes today`() = runTest {
        val today = LocalDate.of(2026, 12, 3)
        val tomorrow = today.plusDays(1)
        val yesterday = today.minusDays(1)
        val todayEpoch = today.toEpochDay().toInt()
        val tomorrowEpoch = tomorrow.toEpochDay().toInt()
        val yesterdayEpoch = yesterday.toEpochDay().toInt()

        // Новый релиз (начинается завтра)
        val latestBinBytes = buildPyrtBytes(
            baseEpochDay = tomorrowEpoch,
            trips = listOf(
                SyntheticTripSpec("LATEST_TOMORROW_0800", patternIdx = 2, serviceMask = 1L, firstDepSec = 8 * 3600, durationSec = 10 * 60)
            )
        )
        // Предыдущий релиз (покрывает yesterday = bit 0 и today = bit 1)
        val prevReleaseBinBytes = buildPyrtBytes(
            baseEpochDay = yesterdayEpoch,
            trips = listOf(
                SyntheticTripSpec("PREV_TODAY_1100", patternIdx = 2, serviceMask = 0b11L, firstDepSec = 11 * 3600, durationSec = 14 * 60)
            )
        )
        val latestUiBytes = "UI_META_LATEST".toByteArray()
        val prevUiBytes = "UI_META_PREV_RELEASE".toByteArray()

        val latestBinSha = sha256Hex(latestBinBytes)
        val latestUiSha = sha256Hex(latestUiBytes)
        val prevBinSha = sha256Hex(prevReleaseBinBytes)
        val prevUiSha = sha256Hex(prevUiBytes)

        val latestBaseUrl = "https://github.com/gomania6/pyrtransit/releases/download/schedule-latest"
        val prevBaseUrl = "https://github.com/gomania6/pyrtransit/releases/download/schedule-20261202"
        val releasesApiUrl = "https://api.github.com/repos/gomania6/pyrtransit/releases?per_page=5"

        val releasesJson = """
            [
              {
                "tag_name": "map-v1",
                "draft": false,
                "assets": [
                  { "name": "poznan.pmtiles", "browser_download_url": "https://github.com/gomania6/pyrtransit/releases/download/map-v1/poznan.pmtiles", "size": 50000000 }
                ]
              },
              {
                "tag_name": "schedule-latest",
                "draft": false,
                "assets": [
                  { "name": "raptor_engine.bin.gz", "browser_download_url": "$latestBaseUrl/raptor_engine.bin.gz", "size": ${latestBinBytes.size} },
                  { "name": "ui_meta.db.gz", "browser_download_url": "$latestBaseUrl/ui_meta.db.gz", "size": ${latestUiBytes.size} },
                  { "name": "version.json", "browser_download_url": "$latestBaseUrl/version.json", "size": 300 }
                ]
              },
              {
                "tag_name": "schedule-20261202",
                "draft": false,
                "assets": [
                  { "name": "raptor_engine.bin.gz", "browser_download_url": "$prevBaseUrl/raptor_engine.bin.gz", "size": ${prevReleaseBinBytes.size} },
                  { "name": "ui_meta.db.gz", "browser_download_url": "$prevBaseUrl/ui_meta.db.gz", "size": ${prevUiBytes.size} },
                  { "name": "version.json", "browser_download_url": "$prevBaseUrl/version.json", "size": 300 }
                ]
              }
            ]
        """.trimIndent()

        val prevVersionJson = """
            {
              "build_date": "2026-12-02T02:10:00Z",
              "format_version": 2,
              "base_epoch_day": $yesterdayEpoch,
              "raptor_bin_filename": "raptor_engine.bin.gz",
              "raptor_bin_sha256": "$prevBinSha",
              "raptor_bin_size_bytes": ${prevReleaseBinBytes.size},
              "ui_meta_filename": "ui_meta.db.gz",
              "ui_meta_sha256": "$prevUiSha",
              "ui_meta_size_bytes": ${prevUiBytes.size},
              "stops_count": 3,
              "trips_count": 1
            }
        """.trimIndent()

        val filesDir = tmpDir.newFolder("cold_start")
        val binFile = File(filesDir, "raptor_engine.bin")
        val binPrevFile = File(filesDir, "raptor_engine_prev.bin")
        val uiFile = File(filesDir, "ui_meta.db")
        val uiPrevFile = File(filesDir, "ui_meta_prev.db")

        val client = mockHttpClient(
            mapOf(
                "$latestBaseUrl/raptor_engine.bin.gz" to ("application/gzip" to gzip(latestBinBytes)),
                "$latestBaseUrl/ui_meta.db.gz" to ("application/gzip" to gzip(latestUiBytes)),
                releasesApiUrl to ("application/json" to releasesJson.toByteArray()),
                "$prevBaseUrl/version.json" to ("application/json" to prevVersionJson.toByteArray()),
                "$prevBaseUrl/raptor_engine.bin.gz" to ("application/gzip" to gzip(prevReleaseBinBytes)),
                "$prevBaseUrl/ui_meta.db.gz" to ("application/gzip" to gzip(prevUiBytes))
            )
        )

        val remoteLatest = PrebuiltScheduleVersion(
            buildDate = "2026-12-03T14:30:00Z",
            formatVersion = 2,
            baseEpochDay = tomorrowEpoch,
            raptorBinFilename = "raptor_engine.bin.gz",
            raptorBinSha256 = latestBinSha,
            raptorBinSizeBytes = latestBinBytes.size.toLong(),
            uiMetaFilename = "ui_meta.db.gz",
            uiMetaSha256 = latestUiSha,
            uiMetaSizeBytes = latestUiBytes.size.toLong(),
            stopsCount = 3,
            tripsCount = 1
        )

        val updater = DualSlotScheduleUpdater(
            okHttpClient = client,
            binFile = binFile,
            binPrevFile = binPrevFile,
            uiFile = uiFile,
            uiPrevFile = uiPrevFile,
            versionUrl = "$latestBaseUrl/version.json",
            releasesApiUrl = releasesApiUrl,
            uiMetaValidator = { f, _ -> f.exists() && f.length() > 0L },
            dateProvider = { today },
            timeSecProvider = { 10 * 3600 + 30 * 60 }
        )

        val syncRes = updater.sync(
            remote = remoteLatest,
            localSha256 = null,
            localBinValid = false,
            forceDownload = false
        )

        assertTrue(syncRes.primaryUpdated)
        assertFalse(syncRes.rotatedCurrentToPrev)
        assertTrue("Cold start must automatically fetch previous release into prev slot", syncRes.prevDownloadedOnColdStart)
        assertFalse(syncRes.primaryCoversToday)
        assertTrue(syncRes.prevCoversToday)
        assertTrue(binFile.exists())
        assertTrue(binPrevFile.exists())
        assertEquals("UI_META_PREV_RELEASE", uiPrevFile.readText())

        // Проверяем построение маршрута на сегодня (из скачанного prev) и на завтра (из latest)
        val uiCache = createUiCache()
        RaptorBinaryStore.open(binFile, verifyCrc = true, todayEpochDay = todayEpoch.toLong(), allowFutureStart = true).use { curStore ->
            RaptorBinaryStore.open(binPrevFile, verifyCrc = true, todayEpochDay = todayEpoch.toLong(), allowFutureStart = false).use { prevStore ->
                val curSlot = ScheduleSlotBundle(ScheduleSlotKind.CURRENT, curStore, uiCache)
                val prevSlot = ScheduleSlotBundle(ScheduleSlotKind.PREVIOUS, prevStore, uiCache)

                val todaySel = DualSlotScheduleSelector.selectSchedule(curSlot, prevSlot, today, timeOfDaySec = 10 * 3600 + 50 * 60)!!
                assertEquals(ScheduleSlotKind.PREVIOUS, todaySel.slotKind)

                val tomorrowSel = DualSlotScheduleSelector.selectSchedule(curSlot, prevSlot, tomorrow, timeOfDaySec = 7 * 3600 + 50 * 60)!!
                assertEquals(ScheduleSlotKind.CURRENT, tomorrowSel.slotKind)

                val engine = RaptorEngine()
                val todayRoutes = engine.searchFromStop(
                    data = todaySel.primarySchedule,
                    originStopId = "S0",
                    targetStopId = "S2",
                    departureTimeSec = 10 * 3600 + 50 * 60
                )
                assertTrue("Expected route for today from cold-start prev slot", todayRoutes.isNotEmpty())
                assertEquals(11 * 3600 + 14 * 60, todayRoutes.first().arrivalTimeSec)

                val tomorrowRoutes = engine.searchFromStop(
                    data = tomorrowSel.primarySchedule,
                    originStopId = "S0",
                    targetStopId = "S2",
                    departureTimeSec = 7 * 3600 + 50 * 60
                )
                assertTrue("Expected route for tomorrow from primary slot", tomorrowRoutes.isNotEmpty())
                assertEquals(8 * 3600 + 10 * 60, tomorrowRoutes.first().arrivalTimeSec)
            }
        }
    }

    /**
     * Экономия трафика на холодном старте:
     * если основной `raptor_engine.bin` уже покрывает сегодняшнюю дату — GitHub API не опрашивается
     * и второй архив не скачивается.
     */
    @Test
    fun `cold start skips previous release download when primary already covers today`() = runTest {
        val today = LocalDate.of(2026, 12, 3)
        val todayEpoch = today.toEpochDay().toInt()
        val binBytes = buildPyrtBytes(
            baseEpochDay = todayEpoch,
            trips = listOf(
                SyntheticTripSpec("TODAY_0900", patternIdx = 2, serviceMask = 0b11L, firstDepSec = 9 * 3600, durationSec = 10 * 60)
            )
        )
        val uiBytes = "UI_META_TODAY".toByteArray()

        val filesDir = tmpDir.newFolder("cold_start_today_covered")
        val binFile = File(filesDir, "raptor_engine.bin")
        val binPrevFile = File(filesDir, "raptor_engine_prev.bin")
        val uiFile = File(filesDir, "ui_meta.db")
        val uiPrevFile = File(filesDir, "ui_meta_prev.db")

        val baseUrl = "https://github.com/gomania6/pyrtransit/releases/download/schedule-latest"
        val releasesApiUrl = "https://api.github.com/repos/gomania6/pyrtransit/releases?per_page=5"
        val releasesCalls = AtomicInteger(0)

        val client = mockHttpClient(
            mapOf(
                "$baseUrl/raptor_engine.bin.gz" to ("application/gzip" to gzip(binBytes)),
                "$baseUrl/ui_meta.db.gz" to ("application/gzip" to gzip(uiBytes))
            )
        ).newBuilder().addInterceptor { chain ->
            if (chain.request().url.toString() == releasesApiUrl) releasesCalls.incrementAndGet()
            chain.proceed(chain.request())
        }.build()

        val remote = PrebuiltScheduleVersion(
            buildDate = "2026-12-03T02:00:00Z",
            formatVersion = 2,
            baseEpochDay = todayEpoch,
            raptorBinFilename = "raptor_engine.bin.gz",
            raptorBinSha256 = sha256Hex(binBytes),
            raptorBinSizeBytes = binBytes.size.toLong(),
            uiMetaFilename = "ui_meta.db.gz",
            uiMetaSha256 = sha256Hex(uiBytes),
            uiMetaSizeBytes = uiBytes.size.toLong(),
            stopsCount = 3,
            tripsCount = 1
        )

        val updater = DualSlotScheduleUpdater(
            okHttpClient = client,
            binFile = binFile,
            binPrevFile = binPrevFile,
            uiFile = uiFile,
            uiPrevFile = uiPrevFile,
            versionUrl = "$baseUrl/version.json",
            releasesApiUrl = releasesApiUrl,
            uiMetaValidator = { f, _ -> f.exists() && f.length() > 0L },
            dateProvider = { today },
            timeSecProvider = { 12 * 3600 }
        )

        val res = updater.sync(remote, localSha256 = null, localBinValid = false)
        assertTrue(res.primaryUpdated)
        assertTrue(res.primaryCoversToday)
        assertFalse(res.prevDownloadedOnColdStart)
        assertFalse(binPrevFile.exists())
        assertEquals(0, releasesCalls.get())
    }

    /**
     * Переход через полночь (`Сегодня 23:45 → Завтра 01:00`) и ночное окно (`00:00–04:00`):
     * - `prev` покрывает только `today` (рейс S0 → S1 в 23:45→23:55 и ночной рейс S0 → S2 в 25:00→25:10).
     * - `current` начинается с `tomorrow` (рейс S1 → S2 в 00:20→01:00 и прямой S0 → S2 в 01:00→01:15).
     * - Движок при поиске в `Сегодня 23:45` бесшовно находит и стыковку `23:45 (prev) → 01:00 (current)`,
     *   и завтрашний рейс `01:00 (current)`.
     * - В ночном окне `Завтра 00:50` движок берёт завтрашние рейсы из `current` и ночной `25:00` (`01:00`) из `prev`.
     */
    @Test
    fun `midnight transition seamlessly combines today prev trips and tomorrow current trips`() {
        val today = LocalDate.of(2026, 12, 3)
        val tomorrow = today.plusDays(1)
        val todayEpoch = today.toEpochDay().toInt()
        val tomorrowEpoch = tomorrow.toEpochDay().toInt()

        val prevBytes = buildPyrtBytes(
            baseEpochDay = todayEpoch,
            trips = listOf(
                // Сегодня 23:45 -> 23:55 (S0 -> S1)
                SyntheticTripSpec("PREV_2345", patternIdx = 0, serviceMask = 1L, firstDepSec = 23 * 3600 + 45 * 60, durationSec = 10 * 60),
                // Ночной prev_-рейс сегодняшнего дня: 25:00 -> 25:10 (01:00 -> 01:10 завтрашнего календарного дня)
                SyntheticTripSpec("PREV_OVERNIGHT_2500", patternIdx = 2, serviceMask = 1L, firstDepSec = 25 * 3600, durationSec = 10 * 60)
            )
        )
        val currentBytes = buildPyrtBytes(
            baseEpochDay = tomorrowEpoch,
            trips = listOf(
                // Завтра 00:20 -> 01:00 (S1 -> S2)
                SyntheticTripSpec("CUR_0020", patternIdx = 1, serviceMask = 1L, firstDepSec = 20 * 60, durationSec = 40 * 60),
                // Завтра 01:00 -> 01:15 (S0 -> S2 прямой)
                SyntheticTripSpec("CUR_0100", patternIdx = 2, serviceMask = 1L, firstDepSec = 1 * 3600, durationSec = 15 * 60)
            )
        )

        val prevFile = tmpDir.newFile("raptor_engine_prev.bin").apply { writeBytes(prevBytes) }
        val curFile = tmpDir.newFile("raptor_engine.bin").apply { writeBytes(currentBytes) }
        val uiCache = createUiCache()

        RaptorBinaryStore.open(curFile, verifyCrc = true, todayEpochDay = todayEpoch.toLong(), allowFutureStart = true).use { curStore ->
            RaptorBinaryStore.open(prevFile, verifyCrc = true, todayEpochDay = todayEpoch.toLong(), allowFutureStart = false).use { prevStore ->
                val curSlot = ScheduleSlotBundle(ScheduleSlotKind.CURRENT, curStore, uiCache)
                val prevSlot = ScheduleSlotBundle(ScheduleSlotKind.PREVIOUS, prevStore, uiCache)

                val todaySel = DualSlotScheduleSelector.selectSchedule(curSlot, prevSlot, today, timeOfDaySec = 23 * 3600 + 40 * 60)!!
                val tomorrowSel = DualSlotScheduleSelector.selectSchedule(curSlot, prevSlot, tomorrow, timeOfDaySec = 50 * 60)!!

                assertEquals(ScheduleSlotKind.PREVIOUS, todaySel.slotKind)
                assertEquals(ScheduleSlotKind.CURRENT, tomorrowSel.slotKind)
                assertNotNull("Expected overnight complement from prev at tomorrow 00:50", tomorrowSel.overnightComplementSchedule)

                val engine = RaptorEngine()
                // 1. Переход через полночь Сегодня 23:45 -> Завтра 01:00
                val crossMidnightResults = engine.searchUpcomingDualSlot(
                    data = todaySel.primarySchedule,
                    searchDate = today,
                    originStopId = "S0",
                    originLat = 52.4077,
                    originLon = 16.9122,
                    targetStopId = "S2",
                    departureTimeSec = 23 * 3600 + 40 * 60,
                    tomorrowData = tomorrowSel.primarySchedule,
                    limit = 8
                )

                assertTrue("Expected cross-midnight journeys", crossMidnightResults.isNotEmpty())
                // Сквозная пересадка 23:45 (prev) -> 00:20..01:00 (current)
                val bridged = crossMidnightResults.firstOrNull { j ->
                    j.transitLegs.size == 2 &&
                        j.transitLegs[0].startTimeSec == 23 * 3600 + 45 * 60 &&
                        j.transitLegs[1].endTimeSec == 25 * 3600
                }
                assertNotNull("Expected stitched journey 23:45 (prev) -> 01:00 (current), got: $crossMidnightResults", bridged)
                assertEquals(today, bridged!!.departureDate)

                // Прямой рейс завтра 01:00 -> 01:15 из нового current-файла
                val tomorrowDirect = crossMidnightResults.firstOrNull { j ->
                    j.departureDate == tomorrow &&
                        j.transitLegs.size == 1 &&
                        j.transitLegs[0].endTimeSec == 25 * 3600 + 15 * 60
                }
                assertNotNull("Expected tomorrow 01:00 direct journey from current slot, got: $crossMidnightResults", tomorrowDirect)

                // 2. Ночное окно 00:00–04:00 на переходный день (Завтра 00:50):
                //    находит и ночной prev_-рейс (01:00->01:10 из prev), и утренний/ночной рейс (01:00->01:15 из current)
                val nightWindowResults = engine.searchUpcomingDualSlot(
                    data = tomorrowSel.primarySchedule,
                    searchDate = tomorrow,
                    originStopId = "S0",
                    originLat = 52.4077,
                    originLon = 16.9122,
                    targetStopId = "S2",
                    departureTimeSec = 50 * 60,
                    overnightComplementData = tomorrowSel.overnightComplementSchedule,
                    limit = 8
                )
                assertTrue(
                    "Expected overnight 01:00->01:10 from prev complement",
                    nightWindowResults.any { it.arrivalTimeSec == 1 * 3600 + 10 * 60 }
                )
                assertTrue(
                    "Expected 01:00->01:15 from current tomorrow schedule",
                    nightWindowResults.any { it.arrivalTimeSec == 1 * 3600 + 15 * 60 }
                )
            }
        }
    }

    /**
     * Защита от повторного дневного обновления фида, когда и текущий `current`, и новый выпуск
     * начинаются только с завтрашнего дня: существующий `prev`, покрывающий сегодня, НЕ затирается.
     */
    @Test
    fun `second future-only update on same day preserves prev covering today`() = runTest {
        val today = LocalDate.of(2026, 12, 3)
        val tomorrow = today.plusDays(1)
        val todayEpoch = today.toEpochDay().toInt()
        val tomorrowEpoch = tomorrow.toEpochDay().toInt()

        val prevTodayBytes = buildPyrtBytes(
            baseEpochDay = todayEpoch,
            trips = listOf(
                SyntheticTripSpec("TODAY_0900", patternIdx = 2, serviceMask = 1L, firstDepSec = 9 * 3600, durationSec = 10 * 60)
            )
        )
        val firstTomorrowBytes = buildPyrtBytes(
            baseEpochDay = tomorrowEpoch,
            trips = listOf(
                SyntheticTripSpec("TOMORROW_V1", patternIdx = 2, serviceMask = 1L, firstDepSec = 8 * 3600, durationSec = 12 * 60)
            )
        )
        val secondTomorrowBytes = buildPyrtBytes(
            baseEpochDay = tomorrowEpoch,
            trips = listOf(
                SyntheticTripSpec("TOMORROW_V2", patternIdx = 2, serviceMask = 1L, firstDepSec = 8 * 3600 + 5 * 60, durationSec = 12 * 60)
            )
        )
        val uiBytesV2 = "UI_META_V2".toByteArray()

        val filesDir = tmpDir.newFolder("second_future_update")
        val binFile = File(filesDir, "raptor_engine.bin").apply { writeBytes(firstTomorrowBytes) }
        val binPrevFile = File(filesDir, "raptor_engine_prev.bin").apply { writeBytes(prevTodayBytes) }
        val uiFile = File(filesDir, "ui_meta.db").apply { writeBytes("UI_V1".toByteArray()) }
        val uiPrevFile = File(filesDir, "ui_meta_prev.db").apply { writeBytes("UI_PREV_TODAY".toByteArray()) }

        val baseUrl = "https://example.test/releases/download/schedule-latest"
        val client = mockHttpClient(
            mapOf(
                "$baseUrl/raptor_engine.bin.gz" to ("application/gzip" to gzip(secondTomorrowBytes)),
                "$baseUrl/ui_meta.db.gz" to ("application/gzip" to gzip(uiBytesV2))
            )
        )

        val remoteV2 = PrebuiltScheduleVersion(
            buildDate = "2026-12-03T16:00:00Z",
            formatVersion = 2,
            baseEpochDay = tomorrowEpoch,
            raptorBinFilename = "raptor_engine.bin.gz",
            raptorBinSha256 = sha256Hex(secondTomorrowBytes),
            raptorBinSizeBytes = secondTomorrowBytes.size.toLong(),
            uiMetaFilename = "ui_meta.db.gz",
            uiMetaSha256 = sha256Hex(uiBytesV2),
            uiMetaSizeBytes = uiBytesV2.size.toLong(),
            stopsCount = 3,
            tripsCount = 1
        )

        val updater = DualSlotScheduleUpdater(
            okHttpClient = client,
            binFile = binFile,
            binPrevFile = binPrevFile,
            uiFile = uiFile,
            uiPrevFile = uiPrevFile,
            versionUrl = "$baseUrl/version.json",
            releasesApiUrl = "https://api.example.test/releases?per_page=5",
            uiMetaValidator = { f, _ -> f.exists() && f.length() > 0L },
            dateProvider = { today },
            timeSecProvider = { 16 * 3600 }
        )

        val res = updater.sync(
            remote = remoteV2,
            localSha256 = sha256Hex(firstTomorrowBytes),
            localBinValid = true
        )

        assertTrue(res.primaryUpdated)
        assertFalse("Existing prev covering today must NOT be overwritten by a future-only current", res.rotatedCurrentToPrev)
        assertTrue(res.prevCoversToday)
        assertEquals("UI_PREV_TODAY", uiPrevFile.readText())
        assertEquals(sha256Hex(prevTodayBytes), sha256Hex(binPrevFile.readBytes()))
        assertEquals(sha256Hex(secondTomorrowBytes), sha256Hex(binFile.readBytes()))
    }

    /**
     * Универсальный генератор PYRT v1 для тестов с произвольными остановками, флагами (`isRail`) и паттернами.
     */
    private fun buildCustomPyrtBytes(
        baseEpochDay: Int,
        numStops: Int,
        stopFlags: IntArray,
        patternStops: List<IntArray>,
        trips: List<SyntheticTripSpec>
    ): ByteArray {
        val numPatterns = patternStops.size
        val sortedByPattern = (0 until numPatterns).map { pIdx ->
            trips.filter { it.patternIdx == pIdx }.sortedBy { it.firstDepSec }
        }
        val flatTrips = sortedByPattern.flatten()
        val numTrips = flatTrips.size
        val numStopTimes = flatTrips.sumOf { patternStops[it.patternIdx].size }

        val out = ByteArrayOutputStream()
        out.write(ByteArray(64))

        // 1. Stops CSR
        val offStops = out.size()
        val stopPatternsLists = Array(numStops) { ArrayList<Int>() }
        for (p in 0 until numPatterns) {
            val stopsArr = patternStops[p]
            for (pos in stopsArr.indices) {
                stopPatternsLists[stopsArr[pos]].add((p shl 12) or pos)
            }
        }
        var spCursor = 0
        writeInt(out, 0)
        for (s in 0 until numStops) {
            spCursor += stopPatternsLists[s].size
            writeInt(out, spCursor)
        }
        for (s in 0 until numStops) {
            for (packed in stopPatternsLists[s]) writeInt(out, packed)
        }
        for (s in 0 until numStops) writeInt(out, stopFlags[s])
        pad8(out)

        // 2. Patterns CSR
        val offPatterns = out.size()
        var psCursor = 0
        writeInt(out, 0)
        for (p in 0 until numPatterns) {
            psCursor += patternStops[p].size
            writeInt(out, psCursor)
        }
        for (p in 0 until numPatterns) {
            for (sIdx in patternStops[p]) writeInt(out, sIdx)
        }
        var ptCursor = 0
        writeInt(out, 0)
        for (pList in sortedByPattern) {
            ptCursor += pList.size
            writeInt(out, ptCursor)
        }
        for (p in 0 until numPatterns) writeInt(out, p)
        pad8(out)

        // 3. Trips
        val offTrips = out.size()
        for (t in flatTrips) writeLong(out, t.serviceMask)
        for (t in flatTrips) writeInt(out, t.firstDepSec)
        var stCursor = 0
        writeInt(out, 0)
        for (t in flatTrips) {
            stCursor += patternStops[t.patternIdx].size
            writeInt(out, stCursor)
        }
        for (t in flatTrips) writeInt(out, t.patternIdx)
        pad8(out)

        // 4. StopTimes
        val offStopTimes = out.size()
        for (t in flatTrips) {
            val len = patternStops[t.patternIdx].size
            for (pos in 0 until len) {
                val delta = if (len <= 1) 0 else (t.durationSec * pos) / (len - 1)
                writeInt(out, (delta shl 16) or delta)
            }
        }
        pad8(out)

        // 5. Transfers (empty)
        val offTransfers = out.size()
        for (i in 0..numStops) writeInt(out, 0)
        pad8(out)

        // 6. RtLookup
        val offRtLookup = out.size()
        val rtPairs = flatTrips.mapIndexed { idx, t ->
            RaptorBinaryStore.fnv1a64(t.gtfsId) to idx
        }.sortedBy { it.first }
        for ((h, _) in rtPairs) writeLong(out, h)
        for ((_, idx) in rtPairs) writeInt(out, idx)
        pad8(out)

        val bytes = out.toByteArray()
        val hb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        hb.putInt(0, RaptorBinaryStore.MAGIC_PYRT)
        hb.putInt(4, RaptorBinaryStore.FORMAT_VERSION)
        hb.putInt(8, baseEpochDay)
        hb.putInt(12, 0)
        hb.putInt(16, numStops)
        hb.putInt(20, numPatterns)
        hb.putInt(24, numTrips)
        hb.putInt(28, numStopTimes)
        hb.putInt(32, 0)
        hb.putInt(36, offStops)
        hb.putInt(40, offPatterns)
        hb.putInt(44, offTrips)
        hb.putInt(48, offStopTimes)
        hb.putInt(52, offTransfers)
        hb.putInt(56, offRtLookup)
        hb.putInt(60, bytes.size)

        val crc = CRC32()
        crc.update(bytes)
        hb.putInt(12, crc.value.toInt())
        return bytes
    }

    /**
     * Воспроизведение инцидента **пятница, 4 декабря 2026, 13:13**:
     * - `current` (`raptor_engine.bin` + `ui_meta.db`) собран 4 декабря (`baseEpochDay == today`),
     *   содержит ж/д рейсы KW/PR на 4 декабря, но все городские рейсы ZTM начинаются только с 5 декабря (`tomorrow`),
     *   причём `stop_id` и порядок индексов остановок в `ui_meta.db` изменились.
     * - `prev` (`raptor_engine_prev.bin` + `ui_meta_prev.db`) покрывает 1–4 декабря со старыми `stop_id`.
     * - Пользователь ищет `Górczyn PKM → Uniwersytet Przyrodniczy` в `13:13`, передавая `stop_id` из `ui_meta.db` (`current`):
     *   1) Селектор гарантированно выбирает `prev` (не обманываясь ж/д рейсами в `current`).
     *   2) `RaptorEngine` резолвит остановки по имени/координатам в `ui_meta_prev.db` и успешно строит маршрут по `prev`.
     */
    @Test
    fun `friday dec 4 13_13 routes Gorczyn PKM to Uniwersytet Przyrodniczy via prev despite shifted stop_ids and rail trips in current`() {
        val dec1 = LocalDate.of(2026, 12, 1)
        val today = LocalDate.of(2026, 12, 4) // пятница
        val tomorrow = LocalDate.of(2026, 12, 5) // суббота
        val searchTimeSec = 13 * 3600 + 13 * 60 // 13:13

        // prev: base = Dec 1, ZTM активен 1–4 декабря (bits 0..3 = 0b1111L)
        val prevBytes = buildCustomPyrtBytes(
            baseEpochDay = dec1.toEpochDay().toInt(),
            numStops = 3,
            stopFlags = intArrayOf(0 shl 16, 1 shl 16, 2 shl 16),
            patternStops = listOf(
                intArrayOf(0, 1), // P0: трамвай 5 (Górczyn PKM -> Rondo Kaponiera)
                intArrayOf(1, 2), // P1: трамвай 11 (Rondo Kaponiera -> Uniwersytet Przyrodniczy)
                intArrayOf(0, 2)  // P2: автобус 182 (Górczyn PKM -> Uniwersytet Przyrodniczy прямой)
            ),
            trips = listOf(
                SyntheticTripSpec("PREV_T5_1318", patternIdx = 0, serviceMask = 0b1111L, firstDepSec = 13 * 3600 + 18 * 60, durationSec = 11 * 60),
                SyntheticTripSpec("PREV_T11_1334", patternIdx = 1, serviceMask = 0b1111L, firstDepSec = 13 * 3600 + 34 * 60, durationSec = 10 * 60),
                SyntheticTripSpec("PREV_B182_1320", patternIdx = 2, serviceMask = 0b1111L, firstDepSec = 13 * 3600 + 20 * 60, durationSec = 22 * 60)
            )
        )
        val prevUiCache = UiMetaCache(
            stops = listOf(
                StopEntity("PREV_GORC_01", "GORC01", "Górczyn PKM", 52.3812, 16.8819, "A", "1"),
                StopEntity("PREV_RKAP_01", "RKAP01", "Rondo Kaponiera", 52.4077, 16.9122, "A", "1"),
                StopEntity("PREV_UPRZ_01", "UPRZ01", "Uniwersytet Przyrodniczy", 52.4266, 16.9016, "A", "1")
            ),
            routesUi = listOf(
                RouteUiRow(0, "5", "5", "Tram 5", 0, "0066CC", "FFFFFF", "ZTM", "Rondo Kaponiera", "SH5"),
                RouteUiRow(1, "11", "11", "Tram 11", 0, "0066CC", "FFFFFF", "ZTM", "Uniwersytet Przyrodniczy", "SH11"),
                RouteUiRow(2, "182", "182", "Bus 182", 3, "1E293B", "FFFFFF", "ZTM", "Uniwersytet Przyrodniczy", "SH182")
            )
        )

        // current: base = Dec 4 (today!), ж/д (flag 1 shl 3) активны с Dec 4 (bits 0..3),
        // а ZTM активны ТОЛЬКО с Dec 5 по Dec 7 (bits 1..3 = 0b1110L), причём stop_id и индексы сдвинуты!
        val railFlag = 1 shl 3
        val curBytes = buildCustomPyrtBytes(
            baseEpochDay = today.toEpochDay().toInt(),
            numStops = 4,
            stopFlags = intArrayOf(
                (0 shl 16) or railFlag, // idx 0: ж/д станция Poznań Główny
                (1 shl 16) or railFlag, // idx 1: ж/д станция Poznań Górczyn
                2 shl 16,               // idx 2: Uniwersytet Przyrodniczy (сдвинут!)
                3 shl 16                // idx 3: Górczyn PKM (сдвинут!)
            ),
            patternStops = listOf(
                intArrayOf(0, 1), // P0: поезд KW на сегодня (Dec 4..Dec 7)
                intArrayOf(3, 2)  // P1: автобус 182 ТОЛЬКО с завтра (Dec 5..Dec 7)
            ),
            trips = listOf(
                SyntheticTripSpec("RAIL_KW_TODAY", patternIdx = 0, serviceMask = 0b1111L, firstDepSec = 13 * 3600 + 25 * 60, durationSec = 7 * 60),
                SyntheticTripSpec("CUR_B182_TOMORROW", patternIdx = 1, serviceMask = 0b1110L, firstDepSec = 13 * 3600 + 30 * 60, durationSec = 20 * 60)
            )
        )
        val curUiCache = UiMetaCache(
            stops = listOf(
                StopEntity("rail_PGL", "PGL", "Poznań Główny", 52.4021, 16.9119, "A", "1"),
                StopEntity("rail_PGO", "PGO", "Poznań Górczyn", 52.3806, 16.8805, "A", "1"),
                StopEntity("CUR_UPRZ_99", "UPRZ99", "Uniwersytet Przyrodniczy", 52.4266, 16.9016, "A", "2"),
                StopEntity("CUR_GORC_99", "GORC99", "Górczyn PKM", 52.3812, 16.8819, "A", "4")
            ),
            routesUi = listOf(
                RouteUiRow(0, "rail_KW", "KW", "Koleje Wielkopolskie", 2, "E6000A", "FFFFFF", "KW", "Poznań Górczyn", "SHKW"),
                RouteUiRow(1, "182_new", "182", "Bus 182", 3, "1E293B", "FFFFFF", "ZTM", "Uniwersytet Przyrodniczy", "SH182N")
            )
        )

        val prevFile = tmpDir.newFile("dec4_prev.bin").apply { writeBytes(prevBytes) }
        val curFile = tmpDir.newFile("dec4_cur.bin").apply { writeBytes(curBytes) }

        RaptorBinaryStore.open(curFile, verifyCrc = true, todayEpochDay = today.toEpochDay(), allowFutureStart = true).use { curStore ->
            RaptorBinaryStore.open(prevFile, verifyCrc = true, todayEpochDay = today.toEpochDay(), allowFutureStart = false).use { prevStore ->
                // 1. Ж/д рейсы в current НЕ должны обманывать проверку покрытия ZTM на 4 декабря
                assertFalse("current has only rail trips on Dec 4 and must NOT report ZTM service for today", curStore.hasServiceForDate(today))
                assertTrue("current must report service starting tomorrow (Dec 5)", curStore.hasServiceForDate(tomorrow))
                assertEquals(tomorrow to LocalDate.of(2026, 12, 7), curStore.activeDateRange())

                assertTrue("prev must cover today (Dec 4)", prevStore.hasServiceForDate(today))
                assertEquals(dec1 to today, prevStore.activeDateRange())

                // Также проверяем RandomAccessFile-инспектор без mmap
                val curSummary = RaptorBinaryStore.inspectDateCoverage(curFile, todayEpochDay = today.toEpochDay(), allowFutureStart = true)
                assertTrue(curSummary.isValid)
                assertFalse(curSummary.hasServiceForDate(today))
                assertTrue(curSummary.hasServiceForDate(tomorrow))
                assertEquals(tomorrow to LocalDate.of(2026, 12, 7), curSummary.activeDateRange())

                val curSlot = ScheduleSlotBundle(ScheduleSlotKind.CURRENT, curStore, curUiCache)
                val prevSlot = ScheduleSlotBundle(ScheduleSlotKind.PREVIOUS, prevStore, prevUiCache)

                // 2. Дневной поиск 4 декабря в 13:13 гарантированно выбирает слот PREVIOUS
                val selectedToday = DualSlotScheduleSelector.selectSchedule(
                    current = curSlot,
                    previous = prevSlot,
                    searchDate = today,
                    timeOfDaySec = searchTimeSec
                )
                assertNotNull(selectedToday)
                assertEquals(ScheduleSlotKind.PREVIOUS, selectedToday!!.slotKind)

                // 3. Поиск маршрута с `stop_id` из будущего `ui_meta.db` (`CUR_GORC_99` -> `CUR_UPRZ_99`)
                //    успешно резолвится в `ui_meta_prev.db` и строит маршрут в 13:13!
                val engine = RaptorEngine()
                val journeysByShiftedIdAndName = engine.searchUpcomingJourneys(
                    data = selectedToday.primarySchedule,
                    originStopId = "CUR_GORC_99",
                    originLat = 52.3812,
                    originLon = 16.8819,
                    targetStopId = "CUR_UPRZ_99",
                    departureTimeSec = searchTimeSec,
                    originName = "Górczyn PKM",
                    targetLat = 52.4266,
                    targetLon = 16.9016,
                    targetName = "Uniwersytet Przyrodniczy"
                )
                assertTrue(
                    "Expected route Górczyn PKM -> Uniwersytet Przyrodniczy at 13:13 via prev slot",
                    journeysByShiftedIdAndName.isNotEmpty()
                )
                assertTrue(
                    "Expected direct 182 (13:20 -> 13:42) among today's results: $journeysByShiftedIdAndName",
                    journeysByShiftedIdAndName.any { it.arrivalTimeSec == 13 * 3600 + 42 * 60 }
                )

                // 4. Даже если название слегка изменилось, fallback по координатам тоже находит маршрут в prev
                val journeysByCoordFallback = engine.searchUpcomingJourneys(
                    data = selectedToday.primarySchedule,
                    originStopId = "CUR_GORC_99",
                    originLat = 52.38125,
                    originLon = 16.88195,
                    targetStopId = "CUR_UPRZ_99",
                    departureTimeSec = searchTimeSec,
                    originName = "Górczyn PKM (new)",
                    targetLat = 52.42655,
                    targetLon = 16.90165,
                    targetName = "Uniwersytet Przyrodniczy (new)"
                )
                assertTrue(
                    "Expected coordinate fallback to resolve stops in prev slot",
                    journeysByCoordFallback.isNotEmpty()
                )

                // 5. На завтра (5 декабря) автоматически выбирается новый слот CURRENT
                val selectedTomorrow = DualSlotScheduleSelector.selectSchedule(
                    current = curSlot,
                    previous = prevSlot,
                    searchDate = tomorrow,
                    timeOfDaySec = searchTimeSec
                )
                assertNotNull(selectedTomorrow)
                assertEquals(ScheduleSlotKind.CURRENT, selectedTomorrow!!.slotKind)
                val tomorrowJourneys = engine.searchUpcomingJourneys(
                    data = selectedTomorrow.primarySchedule,
                    originStopId = "CUR_GORC_99",
                    originLat = 52.3812,
                    originLon = 16.8819,
                    targetStopId = "CUR_UPRZ_99",
                    departureTimeSec = searchTimeSec,
                    originName = "Górczyn PKM",
                    targetLat = 52.4266,
                    targetLon = 16.9016,
                    targetName = "Uniwersytet Przyrodniczy"
                )
                assertTrue(tomorrowJourneys.isNotEmpty())
                assertEquals(13 * 3600 + 50 * 60, tomorrowJourneys.first().arrivalTimeSec)
            }
        }
    }

    /**
     * Повторное ручное обновление и «холодный старт» через прямой URL `schedule-prev`:
     * - На телефоне уже лежит `raptor_engine.bin` с совпадающим SHA-256 (ж/д на 4 дек, ZTM только с 5 дек),
     *   а `raptor_engine_prev.bin` отсутствует.
     * - GitHub REST API (`releases?per_page=10`) недоступен (403 rate limit).
     * - Загрузчик напрямую подтягивает `schedule-prev` и при обычной проверке (`forceDownload = false`),
     *   и при повторном ручном нажатии «Обновить расписание» (`forceDownload = true`), не затирая `prev` будущим файлом.
     */
    @Test
    fun `manual and auto sync pull direct schedule-prev when current has future-only ZTM and prev is missing`() = runTest {
        val today = LocalDate.of(2026, 12, 4)
        val yesterday = today.minusDays(1)
        val railFlag = 1 shl 3

        val futureCurrentBytes = buildCustomPyrtBytes(
            baseEpochDay = today.toEpochDay().toInt(),
            numStops = 4,
            stopFlags = intArrayOf(railFlag, railFlag, 0, 0),
            patternStops = listOf(intArrayOf(0, 1), intArrayOf(2, 3)),
            trips = listOf(
                SyntheticTripSpec("RAIL_TODAY", patternIdx = 0, serviceMask = 0b11L, firstDepSec = 12 * 3600, durationSec = 10 * 60),
                SyntheticTripSpec("ZTM_TOMORROW", patternIdx = 1, serviceMask = 0b10L, firstDepSec = 13 * 3600, durationSec = 15 * 60)
            )
        )
        val prevTodayBytes = buildCustomPyrtBytes(
            baseEpochDay = yesterday.toEpochDay().toInt(),
            numStops = 3,
            stopFlags = intArrayOf(0, 0, 0),
            patternStops = listOf(intArrayOf(0, 2)),
            trips = listOf(
                SyntheticTripSpec("ZTM_TODAY_1320", patternIdx = 0, serviceMask = 0b11L, firstDepSec = 13 * 3600 + 20 * 60, durationSec = 20 * 60)
            )
        )
        val curUiBytes = "UI_CUR_4STOPS".toByteArray()
        val prevUiBytes = "UI_PREV_3STOPS".toByteArray()

        val latestBaseUrl = "https://github.com/gomania6/pyrtransit/releases/download/schedule-latest"
        val prevBaseUrl = "https://github.com/gomania6/pyrtransit/releases/download/schedule-prev"
        val releasesApiUrl = "https://api.github.com/repos/gomania6/pyrtransit/releases?per_page=10"

        val prevVersionJson = """
            {
              "build_date": "2026-12-03T02:15:00Z",
              "format_version": 2,
              "base_epoch_day": ${yesterday.toEpochDay()},
              "raptor_bin_filename": "raptor_engine.bin.gz",
              "raptor_bin_sha256": "${sha256Hex(prevTodayBytes)}",
              "raptor_bin_size_bytes": ${prevTodayBytes.size},
              "ui_meta_filename": "ui_meta.db.gz",
              "ui_meta_sha256": "${sha256Hex(prevUiBytes)}",
              "ui_meta_size_bytes": ${prevUiBytes.size},
              "stops_count": 3,
              "trips_count": 1
            }
        """.trimIndent()

        val remoteLatest = PrebuiltScheduleVersion(
            buildDate = "2026-12-04T10:30:00Z",
            formatVersion = 2,
            baseEpochDay = today.toEpochDay().toInt(),
            raptorBinFilename = "raptor_engine.bin.gz",
            raptorBinSha256 = sha256Hex(futureCurrentBytes),
            raptorBinSizeBytes = futureCurrentBytes.size.toLong(),
            uiMetaFilename = "ui_meta.db.gz",
            uiMetaSha256 = sha256Hex(curUiBytes),
            uiMetaSizeBytes = curUiBytes.size.toLong(),
            stopsCount = 4,
            tripsCount = 2
        )

        val client = mockHttpClient(
            mapOf(
                "$latestBaseUrl/raptor_engine.bin.gz" to ("application/gzip" to gzip(futureCurrentBytes)),
                "$latestBaseUrl/ui_meta.db.gz" to ("application/gzip" to gzip(curUiBytes)),
                "$prevBaseUrl/version.json" to ("application/json" to prevVersionJson.toByteArray()),
                "$prevBaseUrl/raptor_engine.bin.gz" to ("application/gzip" to gzip(prevTodayBytes)),
                "$prevBaseUrl/ui_meta.db.gz" to ("application/gzip" to gzip(prevUiBytes))
                // releasesApiUrl намеренно отсутствует (404 / rate-limit) — должен сработать прямой schedule-prev!
            )
        )

        // Случай A: на телефоне уже лежит futureCurrentBytes, prev отсутствует, forceDownload = false
        val dirA = tmpDir.newFolder("direct_prev_auto")
        val binA = File(dirA, "raptor_engine.bin").apply { writeBytes(futureCurrentBytes) }
        val binPrevA = File(dirA, "raptor_engine_prev.bin")
        val uiA = File(dirA, "ui_meta.db").apply { writeBytes(curUiBytes) }
        val uiPrevA = File(dirA, "ui_meta_prev.db")

        val updaterA = DualSlotScheduleUpdater(
            okHttpClient = client,
            binFile = binA,
            binPrevFile = binPrevA,
            uiFile = uiA,
            uiPrevFile = uiPrevA,
            versionUrl = "$latestBaseUrl/version.json",
            releasesApiUrl = releasesApiUrl,
            uiMetaValidator = { f, _ -> f.exists() && f.length() > 0L },
            dateProvider = { today },
            timeSecProvider = { 13 * 3600 + 13 * 60 }
        )
        val resA = updaterA.sync(
            remote = remoteLatest,
            localSha256 = sha256Hex(futureCurrentBytes),
            localBinValid = true,
            forceDownload = false
        )
        assertFalse("Primary already matched SHA so no redundant re-download", resA.primaryUpdated)
        assertTrue("Must automatically download schedule-prev even when primary SHA matches", resA.prevDownloadedOnColdStart)
        assertFalse(resA.primaryCoversToday)
        assertTrue(resA.prevCoversToday)
        assertEquals("UI_PREV_3STOPS", uiPrevA.readText())

        // Случай B: пользователь повторно вручную нажимает «Обновить расписание» (forceDownload = true)
        val resB = updaterA.sync(
            remote = remoteLatest,
            localSha256 = sha256Hex(futureCurrentBytes),
            localBinValid = true,
            forceDownload = true
        )
        assertTrue(resB.primaryUpdated)
        assertFalse("Future-only current must NEVER overwrite working prev on forceDownload", resB.rotatedCurrentToPrev)
        assertTrue(resB.prevCoversToday)
        assertEquals("UI_PREV_3STOPS", uiPrevA.readText())
        assertEquals(sha256Hex(prevTodayBytes), sha256Hex(binPrevA.readBytes()))
    }

    @Test
    fun mmapRulesAndFirstDayBoundary() {
        val epoch = LocalDate.of(2026, 12, 18).toEpochDay()
        val legacy = buildPyrtBytes(epoch.toInt(), listOf(SyntheticTripSpec("night", 0, 1L, 90000, 300)))
        val file = tmpDir.newFile("rules.bin")
        file.writeBytes(legacy)
        RaptorBinaryStore.open(file, verifyCrc = true, todayEpochDay = epoch).use { store ->
            val day = MmapRaptorSchedule(store, 0, createUiCache(), 20261218)
            assertFalse(day.isTripActiveOnPrevDay(0))
            assertTrue(day.tripCanBoardAt(0, 0))
            assertEquals(0, day.tripWheelchairAccessible(0))
        }
        val bytes = legacy.copyOf(legacy.size + 24)
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        b.position(legacy.size)
        b.put("RFL1".toByteArray()).put(2).put(2).put(4)
        b.putInt(1).putInt(0).putInt(1)
        b.putInt(60, bytes.size)
        b.putInt(12, 0)
        b.putInt(12, CRC32().apply { update(bytes) }.value.toInt())
        val extended = tmpDir.newFile("extended.bin").apply { writeBytes(bytes) }
        RaptorBinaryStore.open(extended, verifyCrc = true, todayEpochDay = epoch).use { store ->
            val day = MmapRaptorSchedule(store, 1, createUiCache(), 20261219)
            assertTrue(day.isTripActiveOnPrevDay(0))
            assertEquals(2, day.tripWheelchairAccessible(0))
            assertFalse(day.tripCanBoardAt(0, 0))
            assertTrue(day.tripCanBoardAt(0, 1))
            assertFalse(day.tripCanAlightAt(0, 1))
            assertTrue(day.transferForbidden(0, 1))
            assertFalse(day.transferForbidden(1, 0))
        }
    }
}
