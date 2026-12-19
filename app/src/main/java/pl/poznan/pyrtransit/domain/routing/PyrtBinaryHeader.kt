package pl.poznan.pyrtransit.domain.routing

import java.nio.ByteBuffer
import java.nio.ByteOrder

internal data class PyrtBinaryHeader(
    val magic: Int,
    val version: Int,
    val baseEpochDay: Int,
    val expectedCrc: Long,
    val numStops: Int,
    val numPatterns: Int,
    val numTrips: Int,
    val numStopTimes: Int,
    val numTransfers: Int,
    val offStops: Int,
    val offPatterns: Int,
    val offTrips: Int,
    val offStopTimes: Int,
    val offTransfers: Int,
    val offRtLookup: Int,
    val totalSize: Long
) {
    val offStopsUnsigned: Long get() = offStops.toLong() and 0xFFFFFFFFL
    val offPatternsUnsigned: Long get() = offPatterns.toLong() and 0xFFFFFFFFL
    val offTripsUnsigned: Long get() = offTrips.toLong() and 0xFFFFFFFFL

    companion object {
        const val MAGIC_RFL1: Int = 0x314C4652 // "RFL1" little-endian

        fun parse(bytes: ByteArray): PyrtBinaryHeader =
            parse(ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN))

        fun parse(buffer: ByteBuffer): PyrtBinaryHeader = PyrtBinaryHeader(
            magic = buffer.getInt(0),
            version = buffer.getInt(4),
            baseEpochDay = buffer.getInt(8),
            expectedCrc = buffer.getInt(12).toLong() and 0xFFFFFFFFL,
            numStops = buffer.getInt(16),
            numPatterns = buffer.getInt(20),
            numTrips = buffer.getInt(24),
            numStopTimes = buffer.getInt(28),
            numTransfers = buffer.getInt(32),
            offStops = buffer.getInt(36),
            offPatterns = buffer.getInt(40),
            offTrips = buffer.getInt(44),
            offStopTimes = buffer.getInt(48),
            offTransfers = buffer.getInt(52),
            offRtLookup = buffer.getInt(56),
            totalSize = buffer.getInt(60).toLong() and 0xFFFFFFFFL
        )
    }
}
