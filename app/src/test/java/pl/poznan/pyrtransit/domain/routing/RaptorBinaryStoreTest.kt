package pl.poznan.pyrtransit.domain.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pl.poznan.pyrtransit.data.local.RouteUiRow
import pl.poznan.pyrtransit.data.local.UiMetaDatabase
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate
import java.util.zip.CRC32

class RaptorBinaryStoreTest {

    @get:Rule
    val tmpDir = TemporaryFolder()

    private fun pad8(out: ByteArrayOutputStream) {
        val rem = out.size() and 7
        if (rem != 0) {
            out.write(ByteArray(8 - rem))
        }
    }

    private fun writeInt(out: ByteArrayOutputStream, v: Int) {
        val b = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()
        out.write(b)
    }

    private fun writeLong(out: ByteArrayOutputStream, v: Long) {
        val b = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array()
        out.write(b)
    }

    /**
     * Builds a synthetic PYRT v1 CSR binary with:
     * - 3 stops (S0=0, S1=1, S2=2)
     * - 2 patterns:
     *   - P0 (line "10"): S0 -> S1, 2 trips:
     *     - T0 ("T_DAY"): dayOffset=0, 08:00 -> 08:05
     *     - T1 ("T_OVERNIGHT"): dayOffset=0, 25:00 -> 25:05 (for dayOffset=1 at 01:00!)
     *   - P1 (line "12"): S1 -> S2, 1 trip:
     *     - T2 ("T_CONN"): dayOffset=0, 08:10 -> 08:16
     */
    private fun createSamplePyrtFile(baseEpochDay: Int, withRules: Boolean = false, reuseId: Boolean = false): File {
        val out = ByteArrayOutputStream()
        out.write(ByteArray(64)) // header placeholder

        val offStops = out.size()
        // stopPatternOffsets: S0->[0..1), S1->[1..3), S2->[3..4)
        for (v in intArrayOf(0, 1, 3, 4)) writeInt(out, v)
        // stopPatterns: (patternIdx << 12) | pos
        writeInt(out, (0 shl 12) or 0) // S0 in P0 at pos 0
        writeInt(out, (0 shl 12) or 1) // S1 in P0 at pos 1
        writeInt(out, (1 shl 12) or 0) // S1 in P1 at pos 0
        writeInt(out, (1 shl 12) or 1) // S2 in P1 at pos 1
        // stopFlags: groupIds 0, 1, 2
        for (i in 0..2) writeInt(out, (i shl 16) or (if (i == 1) 16 else 0))
        pad8(out)

        val offPatterns = out.size()
        // patternStopOffsets: [0, 2, 4]
        for (v in intArrayOf(0, 2, 4)) writeInt(out, v)
        // patternStops: [0, 1, 1, 2]
        for (v in intArrayOf(0, 1, 1, 2)) writeInt(out, v)
        // patternTripOffsets: P0=[0..2), P1=[2..3)
        for (v in intArrayOf(0, 2, 3)) writeInt(out, v)
        // patternRouteUiIdx: [0, 1]
        for (v in intArrayOf(0, 1)) writeInt(out, v)
        pad8(out)

        val offTrips = out.size()
        // tripServiceMasks (3 trips, active on dayOffset=0)
        for (v in longArrayOf(1L, 1L, if (reuseId) 2L else 1L)) writeLong(out, v)
        // tripFirstDepartureSec: T0=28800 (08:00), T1=90000 (25:00), T2=29400 (08:10)
        for (v in intArrayOf(28800, 90000, 29400)) writeInt(out, v)
        // tripStopTimeOffsets: [0, 2, 4, 6]
        for (v in intArrayOf(0, 2, 4, 6)) writeInt(out, v)
        // tripPatternIdx: [0, 0, 1]
        for (v in intArrayOf(0, 0, 1)) writeInt(out, v)
        pad8(out)

        val offStopTimes = out.size()
        // T0: (0,0), (300,300)
        writeInt(out, 0)
        writeInt(out, (300 shl 16) or 300)
        // T1: (0,0), (300,300)
        writeInt(out, 0)
        writeInt(out, (300 shl 16) or 300)
        // T2: (0,0), (360,360)
        writeInt(out, 0)
        writeInt(out, (360 shl 16) or 360)
        pad8(out)

        val offTransfers = out.size()
        // 0 transfers
        for (v in intArrayOf(0, 0, 0, 0)) writeInt(out, v)
        pad8(out)

        val offRtLookup = out.size()
        val rtPairs = listOf(
            RaptorBinaryStore.fnv1a64("T_DAY") to 0,
            RaptorBinaryStore.fnv1a64("T_OVERNIGHT") to 1,
            RaptorBinaryStore.fnv1a64(if (reuseId) "T_DAY" else "T_CONN") to 2
        ).sortedBy { it.first }
        for ((h, _) in rtPairs) writeLong(out, h)
        for ((_, idx) in rtPairs) writeInt(out, idx)
        pad8(out)

        if (withRules) {
            writeInt(out, PyrtBinaryHeader.MAGIC_RFL1)
            out.write(ByteArray(3))
            // На S1 только ночной рейс останавливается по требованию.
            out.write(byteArrayOf(0, 0, 0, 1, 0, 0))
            writeInt(out, 0)
            pad8(out)
        }
        val bytes = out.toByteArray()
        val hb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        hb.putInt(0, RaptorBinaryStore.MAGIC_PYRT)
        hb.putInt(4, RaptorBinaryStore.FORMAT_VERSION)
        hb.putInt(8, baseEpochDay)
        hb.putInt(12, 0)
        hb.putInt(16, 3) // numStops
        hb.putInt(20, 2) // numPatterns
        hb.putInt(24, 3) // numTrips
        hb.putInt(28, 6) // numStopTimes
        hb.putInt(32, 0) // numTransfers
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

        val f = tmpDir.newFile("raptor_engine.bin")
        f.writeBytes(bytes)
        return f
    }

    private fun createSampleUiCache(name: String = "Teatralny"): UiMetaCache {
        val stops = listOf(
            StopEntity("S0", "S0", "Kaponiera", 52.4077, 16.9122, "A", "1"),
            StopEntity("S1", "S1", name, 52.4117, 16.9127, "A", "1"),
            StopEntity("S2", "S2", "Pestka", 52.4200, 16.9150, "A", "1")
        )
        val routesUi = listOf(
            RouteUiRow(0, "10", "10", "Line 10", 0, "0066CC", "FFFFFF", "ZTM", "Teatralny", "SH1"),
            RouteUiRow(1, "12", "12", "Line 12", 0, "0066CC", "FFFFFF", "ZTM", "Pestka", "SH2")
        )
        return UiMetaCache(stops, routesUi)
    }

    @Test
    fun scheduleSnapshotRemainsReadableAfterFileClose() {
        val file = createSamplePyrtFile(20000, reuseId = true)
        val store = RaptorBinaryStore.open(file, verifyCrc = true, todayEpochDay = 20000L)
        store.close()

        // Проверка дат могла получить ссылку до смены расписания, но впервые прочитать маски уже после.
        assertEquals(3L, store.effectiveActiveDaysMask)
        assertEquals(1L, store.overnightActiveDaysMask)
        assertEquals(2, store.findTripIndexByGtfsId("T_DAY", 1))
    }

    @Test
    fun repeatedTripIdUsesServiceDate() {
        val file = createSamplePyrtFile(20000, reuseId = true)
        RaptorBinaryStore.open(file, verifyCrc = true, todayEpochDay = 20000L).use { store ->
            assertEquals(0, store.findTripIndexByGtfsId("T_DAY", 0))
            assertEquals(2, store.findTripIndexByGtfsId("T_DAY", 1))
            assertEquals(2, store.findTripIndexByGtfsId("T_DAY", 2))
        }
    }

    @Test
    fun legacyScheduleKeepsExplicitRequestStopName() {
        val file = createSamplePyrtFile(20000)
        RaptorBinaryStore.open(file, verifyCrc = true, todayEpochDay = 20000L).use { store ->
            val schedule = MmapRaptorSchedule(store, 0, uiCache = createSampleUiCache("Teatralny N/Ż"),
                serviceDateYyyymmdd = 20241004)
            assertTrue(schedule.tripIsOnDemandAt(0, 1))
        }
    }

    @Test
    fun requestStopDependsOnTripWhenRulesAreAvailable() {
        val file = createSamplePyrtFile(20000, withRules = true)
        RaptorBinaryStore.open(file, verifyCrc = true, todayEpochDay = 20000L).use { store ->
            val schedule = MmapRaptorSchedule(store, dayOffset = 0, uiCache = createSampleUiCache(), serviceDateYyyymmdd = 20241004)
            assertFalse(schedule.tripIsOnDemandAt(0, 1))
            assertTrue(schedule.tripIsOnDemandAt(1, 1))
            assertFalse(schedule.tripIsOnDemandAt(2, 0))
        }
    }

    @Test
    fun `mmap store validates CRC32 expiry and routes via RAPTOR`() {
        val baseDay = 20_000
        val file = createSamplePyrtFile(baseDay)

        val okVal = RaptorBinaryStore.validateFile(file, verifyCrc = true, todayEpochDay = baseDay.toLong())
        assertTrue(okVal.isValid)
        assertEquals(3, okVal.numStops)
        assertEquals(3, okVal.numTrips)

        val expiredVal = RaptorBinaryStore.validateFile(file, verifyCrc = true, todayEpochDay = baseDay + 61L)
        assertFalse(expiredVal.isValid)

        val futureStartVal = RaptorBinaryStore.validateFile(file, verifyCrc = true, todayEpochDay = baseDay - 1L)
        assertFalse(futureStartVal.isValid)
        assertEquals(baseDay, futureStartVal.baseEpochDay)

        val uiCache = createSampleUiCache()
        RaptorBinaryStore.open(file, verifyCrc = true, todayEpochDay = baseDay.toLong()).use { store ->
            // RT hash lookup
            assertEquals(0, store.findTripIndexByGtfsId("T_DAY"))
            assertEquals(1, store.findTripIndexByGtfsId("T_OVERNIGHT"))
            assertEquals(2, store.findTripIndexByGtfsId("T_CONN"))
            assertEquals(-1, store.findTripIndexByGtfsId("MISSING"))

            // Day 0 routing: S0 -> S2 at 07:55 (uses T_DAY 08:00->08:05 + T_CONN 08:10->08:16)
            val scheduleDay0 = MmapRaptorSchedule(store, dayOffset = 0, uiCache = uiCache, serviceDateYyyymmdd = 20241004)
            assertTrue(store.stopIsOnDemand(1))
            assertFalse(scheduleDay0.tripIsOnDemandAt(0, 1))
            val engine = RaptorEngine()
            val journeys = engine.searchFromStop(
                data = scheduleDay0,
                originStopId = "S0",
                targetStopId = "S2",
                departureTimeSec = 7 * 3600 + 55 * 60
            )
            assertTrue("Expected at least 1 journey on day 0", journeys.isNotEmpty())
            val first = journeys.first()
            assertEquals(8 * 3600 + 16 * 60, first.arrivalTimeSec)

            // Day 1 overnight routing at 00:55 (uses T_OVERNIGHT from day 0 shifted by -86400 -> 01:00..01:05)
            val scheduleDay1 = MmapRaptorSchedule(store, dayOffset = 1, uiCache = uiCache, serviceDateYyyymmdd = 20241005)
            val nightJourneys = engine.searchFromStop(
                data = scheduleDay1,
                originStopId = "S0",
                targetStopId = "S1",
                departureTimeSec = 55 * 60
            )
            assertTrue("Expected overnight journey from day 0 on day 1 at 00:55", nightJourneys.isNotEmpty())
            assertEquals(1 * 3600 + 5 * 60, nightJourneys.first().arrivalTimeSec)
        }

        // Corrupt a byte in a copy and verify CRC32 fails
        val corrupted = file.readBytes()
        corrupted[corrupted.size - 1] = (corrupted[corrupted.size - 1].toInt() xor 0xFF).toByte()
        val corruptedFile = tmpDir.newFile("corrupted.bin")
        corruptedFile.writeBytes(corrupted)
        assertFalse(RaptorBinaryStore.validateFile(corruptedFile, verifyCrc = true, todayEpochDay = baseDay.toLong()).isValid)
    }

    @Test
    fun `google polyline decoder decodes coordinates accurately`() {
        val pts = UiMetaDatabase.decodeGooglePolyline("SH1", "_p~iF~ps|U_ulLnnqC_mqNvxq`@")
        assertEquals(3, pts.size)
        assertEquals(38.5, pts[0].lat, 0.001)
        assertEquals(-120.2, pts[0].lon, 0.001)
        assertEquals(40.7, pts[1].lat, 0.001)
        assertEquals(-120.95, pts[1].lon, 0.001)
    }
}
