package pl.poznan.pyrtransit.ui.details

/** Match the displayed clocks, but evaluate feasibility before rounding to minutes. */
internal class TransferTiming(val startSec: Int, val endSec: Int, walkSec: Int = 0) {
    val totalMinutes = (endSec / 60 - startSec / 60).coerceAtLeast(0)
    val walkMinutes = if (walkSec > 0) ((walkSec + 30) / 60).coerceAtLeast(1) else 0
    val waitMinutes = (totalMinutes - walkMinutes).coerceAtLeast(0)
    val tooShort = endSec - startSec < walkSec
}
