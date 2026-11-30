package pl.poznan.pyrtransit.data.location

import java.util.Locale

data class ParsedCoordinates(
    val latitude: Double,
    val longitude: Double
) {
    fun format(): String = String.format(Locale.US, "%.6f, %.6f", latitude, longitude)
}

/**
 * Умный парсер координат из буфера обмена и ручного ввода.
 * Поддерживает форматы:
 * - `52.406374, 16.925168` (стандартный копипаст Google Maps с пробелом или без)
 * - `52.406374; 16.925168`
 * - `52.406374 16.925168`
 * - ссылки вида `https://maps.google.com/?q=52.406374,16.925168`, `geo:52.406374,16.925168`,
 *   `@52.406374,16.925168` или `!3d52.406374!4d16.925168`.
 */
object CoordinateParser {

    private val GOOGLE_3D4D_REGEX =
        Regex("!3d(-?\\d{1,2}(?:\\.\\d+)?)!4d(-?\\d{1,3}(?:\\.\\d+)?)")

    private val AT_OR_PARAM_REGEX =
        Regex("(?:@|[?&](?:q|ll|query|destination|center)=|geo:)(-?\\d{1,2}(?:\\.\\d+)?)\\s*[,;]\\s*(-?\\d{1,3}(?:\\.\\d+)?)", RegexOption.IGNORE_CASE)

    private val PLAIN_PAIR_REGEX =
        Regex("^\\s*\\(?\\s*(-?\\d{1,2}(?:\\.\\d+)?)\\s*(?:[,;]|\\s+)\\s*(-?\\d{1,3}(?:\\.\\d+)?)\\s*\\)?\\s*$")

    fun parse(raw: String?): ParsedCoordinates? {
        if (raw.isNullOrBlank()) return null
        val text = raw.trim()

        // 1. Google Maps place URL (!3dLAT!4dLON — точные координаты пина, приоритетнее центра карты @lat,lon)
        GOOGLE_3D4D_REGEX.find(text)?.let { m ->
            validate(m.groupValues[1], m.groupValues[2])?.let { return it }
        }

        // 2. Ссылки с ?q=lat,lon, @lat,lon, geo:lat,lon и т.д.
        AT_OR_PARAM_REGEX.find(text)?.let { m ->
            validate(m.groupValues[1], m.groupValues[2])?.let { return it }
        }

        // 3. Прямой ввод: "52.406374, 16.925168", "52.406374; 16.925168", "52.406374 16.925168"
        PLAIN_PAIR_REGEX.matchEntire(text)?.let { m ->
            validate(m.groupValues[1], m.groupValues[2])?.let { return it }
        }

        return null
    }

    private fun validate(latStr: String, lonStr: String): ParsedCoordinates? {
        val lat = latStr.toDoubleOrNull() ?: return null
        val lon = lonStr.toDoubleOrNull() ?: return null
        if (!lat.isFinite() || !lon.isFinite()) return null
        if (lat < -90.0 || lat > 90.0) return null
        if (lon < -180.0 || lon > 180.0) return null
        return ParsedCoordinates(latitude = lat, longitude = lon)
    }
}
