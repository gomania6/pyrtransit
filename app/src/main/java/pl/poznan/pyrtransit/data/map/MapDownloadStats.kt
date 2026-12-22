package pl.poznan.pyrtransit.data.map

import kotlin.math.ceil

internal data class MapDownloadStats(
    val bytes: Long,
    val total: Long,
    val bytesPerSecond: Long = 0
) {
    val secondsLeft: Long?
        get() = if (bytesPerSecond > 0 && total > bytes) {
            ceil((total - bytes).toDouble() / bytesPerSecond).toLong()
        } else null
}

// Первая отметка включает ранее скачанную часть файла. В скорость она не входит.
internal class MapDownloadMeter {
    private var lastTime: Long? = null
    private var lastBytes = 0L
    private var speed = 0.0

    fun sample(bytes: Long, total: Long, nowMs: Long): MapDownloadStats? {
        val elapsed = nowMs - (lastTime ?: nowMs)
        if (lastTime == null || bytes < lastBytes) {
            speed = 0.0
        } else {
            if (elapsed < 500) return null
            val rate = (bytes - lastBytes) * 1000.0 / elapsed
            speed = if (speed == 0.0 || elapsed > 3000) rate else speed * 0.65 + rate * 0.35
        }
        lastTime = nowMs
        lastBytes = bytes
        return MapDownloadStats(bytes, total, speed.toLong())
    }
}
