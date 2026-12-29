package pl.poznan.pyrtransit.data.map

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pl.poznan.pyrtransit.ui.onboarding.OnboardingStep
import pl.poznan.pyrtransit.ui.onboarding.OnboardingUiState

class MapInstallationTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun resumedTransferExcludesSavedBytesAndRoundsRemainingTimeUp() {
        val meter = MapDownloadMeter()
        val first = requireNotNull(meter.sample(8_000_000, 10_000_001, 100))
        assertNull(first.secondsLeft)
        assertNull(meter.sample(8_050_000, 10_000_001, 200))
        val next = requireNotNull(meter.sample(8_500_000, 10_000_001, 600))
        assertEquals(1_000_000L, next.bytesPerSecond)
        assertEquals(2L, next.secondsLeft)
        val restarted = requireNotNull(meter.sample(30, 10_000_001, 700))
        assertEquals(0L, restarted.bytesPerSecond)
    }

    @Test
    fun unknownSizeShowsRateWithoutInventingAnEta() {
        val meter = MapDownloadMeter()
        meter.sample(0, -1, 0)
        val next = requireNotNull(meter.sample(500, -1, 1000))
        assertEquals(500L, next.bytesPerSecond)
        assertNull(next.secondsLeft)
        assertNull(MapDownloadStats(1000, 1000, 500).secondsLeft)
    }

    @Test
    fun mapCoverageUsesSignedE7CoordinatesAndIncludesEdges() {
        val file = folder.newFile()
        val header = ByteBuffer.allocate(140).order(ByteOrder.LITTLE_ENDIAN)
        header.put("PMTiles".toByteArray()).put(3)
        header.putLong(8, 127).putLong(16, 3).putLong(56, 130).putLong(64, 10)
        header.putInt(102, 166000000).putInt(106, 522000000)
        header.putInt(110, 171000000).putInt(114, 526000000)
        file.writeBytes(header.array())
        val bounds = requireNotNull(readMapCoverage(file))
        assertTrue(bounds.contains(52.4, 16.9))
        assertTrue(bounds.contains(52.2, 17.1))
        assertFalse(bounds.contains(52.4, 18.0))
        assertFalse(bounds.contains(53.0, 16.9))
        file.writeBytes(header.putInt(102, -10000000).array())
        assertTrue(requireNotNull(readMapCoverage(file)).contains(52.4, -0.5))
    }

    @Test
    fun absentOrInvalidBoundsDoNotRejectAnOtherwiseValidMap() {
        val file = folder.newFile()
        assertNull(readMapCoverage(file))
        val header = ByteBuffer.allocate(140).order(ByteOrder.LITTLE_ENDIAN)
        header.put("PMTiles".toByteArray()).put(3)
        header.putLong(8, 127).putLong(16, 3).putLong(56, 130).putLong(64, 10)
        file.writeBytes(header.array())
        assertTrue(hasMapHeader(file))
        assertNull(readMapCoverage(file))
        file.writeBytes(header.putInt(110, 171000000).putInt(114, 910000000).array())
        assertNull(readMapCoverage(file))
    }

    @Test
    fun rejectTruncatedInvalidAndOverflowingArchives() {
        val file = folder.newFile()
        val header = ByteBuffer.allocate(140).order(ByteOrder.LITTLE_ENDIAN)
        header.put("PMTiles".toByteArray()).put(3)
        header.putLong(8, 127).putLong(16, 3).putLong(56, 130).putLong(64, 10)
        file.writeBytes(header.array())
        assertTrue(hasMapHeader(file))
        file.writeBytes(header.array().copyOf(139))
        assertFalse(hasMapHeader(file))
        file.writeBytes(header.putLong(64, Long.MAX_VALUE).array())
        assertFalse(hasMapHeader(file))
        file.writeBytes(header.putLong(64, 10).put(7, 2).array())
        assertFalse(hasMapHeader(file))
        file.writeBytes(byteArrayOf(1))
        assertFalse(hasMapHeader(file))
    }

    @Test
    fun legacyReleaseUsesDigestOfCorrectAsset() {
        val hash = "ab".repeat(32)
        val body = """{"assets":[
            {"name":"other","digest":null,"size":42},
            {"name":"poznan.pmtiles","size":30792767,"digest":"sha256:$hash","updated_at":"2026-11-28"}
        ]}"""
        val version = requireNotNull(mapVersionFromRelease(body))
        assertEquals(hash, version.sha256)
        assertEquals(30792767L, version.sizeBytes)
        assertNull(mapVersionFromRelease(body.replace(hash, "invalid")))
    }

    @Test
    fun mapCanStartAlongsideScheduleButHomeRequiresSchedule() {
        val checking = OnboardingUiState()
        assertFalse(checking.showMapInstall)
        val loading = checking.copy(initialCheckDone = true, gtfsSyncing = true)
        assertTrue(loading.showMapInstall)
        assertFalse(loading.canContinue)
        assertTrue(loading.copy(mapDownloaded = true).showMapInstall)
        assertFalse(loading.copy(mapDownloaded = true, installedPacks = 2).showMapInstall)
        assertFalse(loading.copy(mapDownloaded = true).canContinue)
    }

    @Test
    fun scheduleMustBeReadyBeforeGoingHome() {
        val start = OnboardingUiState()
        assertEquals(OnboardingStep.GTFS, start.currentStep)
        assertFalse(start.copy(backgroundRequested = true).canContinue)
        val ready = start.copy(gtfsReady = true)
        assertEquals(OnboardingStep.MAP, ready.currentStep)
        assertFalse(ready.canContinue)
        assertTrue(ready.copy(backgroundRequested = true).canContinue)
        assertFalse(ready.copy(mapDownloaded = true).canContinue)
        assertTrue(ready.copy(mapDownloaded = true, installedPacks = 2).canContinue)
    }

    @Test
    fun overallProgressWaitsForVerifiedScheduleMapAndBothPacks() {
        val schedule = OnboardingUiState(gtfsReady = true)
        assertEquals(33, schedule.setupPercent(0))
        assertEquals(50, schedule.setupPercent(50))
        val mapped = schedule.copy(mapDownloaded = true)
        assertEquals(66, mapped.setupPercent(0))
        assertEquals(83, mapped.copy(installedPacks = 1).setupPercent(0))
        val ready = mapped.copy(installedPacks = 2)
        assertEquals(100, ready.setupPercent(0))
        assertEquals(99, ready.copy(mapDownloaded = false).setupPercent(100))
        val reloading = ready.copy(gtfsSyncing = true, gtfsProgress = 1f)
        assertFalse(reloading.canContinue)
        assertEquals(99, reloading.setupPercent(100))
    }
}
