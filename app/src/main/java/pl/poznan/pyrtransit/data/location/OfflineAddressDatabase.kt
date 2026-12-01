package pl.poznan.pyrtransit.data.location

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.domain.model.AddressResult
import pl.poznan.pyrtransit.domain.routing.TextSearchUtils
import java.io.File
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlin.math.cos

data class ReverseGeocodeHit(
    val title: String,
    val subtitle: String,
    val latitude: Double,
    val longitude: Double,
    val distanceMeters: Double,
    /** 0 = адрес дома, 1 = POI, 2 = улица */
    val kind: Int
)

/**
 * Офлайн-база адресов, улиц и POI Познани и агломерации (`poznan_addresses.db`)
 * с полнотекстовым индексом **SQLite FTS5** (нормализация польских диакритиков)
 * и пространственным B-tree индексом `(lat, lon)` для мгновенного обратного геокодинга.
 */
class OfflineAddressDatabase(private val dbFileProvider: () -> File?) {

    constructor(context: Context) : this({
        File(context.filesDir, AppConfig.LOCAL_ADDRESSES_DB_FILENAME)
    })

    private val dbLock = ReentrantReadWriteLock()

    @Volatile
    private var db: SQLiteDatabase? = null

    @Volatile
    private var dbLastModified: Long = -1L

    @Volatile
    private var fts5Available: Boolean? = null

    fun isAvailable(): Boolean = dbLock.read { getReadableDbLocked() != null }

    fun reloadIfPresent() {
        dbLock.write {
            runCatching { db?.close() }
            db = null
            dbLastModified = -1L
            fts5Available = null
        }
        getReadableDb()
    }

    private fun getReadableDbLocked(): SQLiteDatabase? {
        val file = dbFileProvider() ?: return null
        if (!file.exists() || file.length() < 4096L) return null
        val mod = file.lastModified()
        val existing = db
        if (existing != null && existing.isOpen && dbLastModified == mod) {
            return existing
        }
        return null
    }

    private fun getReadableDb(): SQLiteDatabase? {
        val file = dbFileProvider() ?: return null
        if (!file.exists() || file.length() < 4096L) return null
        val mod = file.lastModified()
        dbLock.read {
            val existing = db
            if (existing != null && existing.isOpen && dbLastModified == mod) {
                return existing
            }
        }
        return dbLock.write {
            val current = db
            if (current != null && current.isOpen && dbLastModified == mod) {
                return@write current
            }
            runCatching { current?.close() }
            db = null
            fts5Available = null
            val opened = runCatching {
                SQLiteDatabase.openDatabase(
                    file.absolutePath,
                    null,
                    SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
                )
            }.getOrNull()
            if (opened != null) {
                db = opened
                dbLastModified = mod
                fts5Available = runCatching {
                    opened.rawQuery("SELECT rowid FROM addresses_fts LIMIT 1", null).use { true }
                }.getOrDefault(false)
            }
            db
        }
    }

    /**
     * Полнотекстовый офлайн-поиск по улицам, номерам домов и POI через SQLite FTS5
     * (с автоматическим откатом на индексированный `LIKE` на старых ROM без модуля FTS5).
     */
    fun search(query: String, limit: Int = 8): List<AddressResult> {
        val folded = TextSearchUtils.foldDiacritics(query)
        val tokens = TextSearchUtils.tokenize(folded)
        if (tokens.isEmpty()) return emptyList()

        val hasNumberToken = tokens.any { tok -> tok.any { it.isDigit() } }
        val fetchLimit = (limit * 4).coerceAtLeast(32)

        if (getReadableDb() == null) return emptyList()
        val rawHits = dbLock.read {
            val database = db?.takeIf { it.isOpen } ?: return@read emptyList()
            if (fts5Available == true) {
                queryWithFts5(database, tokens, fetchLimit, hasNumberToken)
            } else {
                queryWithLikeFallback(database, tokens, fetchLimit, hasNumberToken)
            }
        }
        if (rawHits.isEmpty()) return emptyList()

        // Сортируем: при вводе номера дома приоритет точным адресам домов (kind=0), иначе POI/улицы/дома
        return rawHits
            .sortedWith(
                compareBy<ScoredAddressHit>(
                    { hit ->
                        when {
                            hasNumberToken && hit.kind == 0 -> 0
                            hasNumberToken -> 1 + hit.kind
                            hit.kind == 1 -> 0 // POI
                            hit.kind == 2 -> 1 // Улица
                            else -> 2
                        }
                    },
                    { -it.matchBonus },
                    { it.result.displayName.length }
                )
            )
            .distinctBy { "${it.result.displayName.lowercase()}|${it.result.subtitle.lowercase()}" }
            .take(limit)
            .map { it.result }
    }

    private data class ScoredAddressHit(
        val result: AddressResult,
        val kind: Int,
        val matchBonus: Int
    )

    private fun queryWithFts5(
        database: SQLiteDatabase,
        tokens: List<String>,
        limit: Int,
        hasNumberToken: Boolean
    ): List<ScoredAddressHit> {
        val matchExpr = tokens.joinToString(" ") { tok ->
            val variants = TextSearchUtils.expandTokenVariants(tok)
                .map { it.replace("\"", "") }
                .filter { it.isNotEmpty() }
                .distinct()
            when {
                variants.isEmpty() -> "\"${tok.replace("\"", "")}\"*"
                variants.size == 1 -> "\"${variants[0]}\"*"
                else -> variants.joinToString(" OR ", prefix = "(", postfix = ")") { "\"$it\"*" }
            }
        }
        val orderClause = if (hasNumberToken) {
            "a.kind ASC, length(a.display_name) ASC"
        } else {
            "CASE a.kind WHEN 1 THEN 0 WHEN 2 THEN 1 ELSE 2 END ASC, length(a.display_name) ASC"
        }
        val sql = """
            SELECT a.id, a.street, a.housenumber, a.place, a.city, a.poi_name, a.display_name, a.lat, a.lon, a.kind
            FROM addresses_fts
            JOIN addresses a ON a.id = addresses_fts.rowid
            WHERE addresses_fts MATCH ?
            ORDER BY $orderClause
            LIMIT ?
        """.trimIndent()

        return runCatching {
            database.rawQuery(sql, arrayOf(matchExpr, limit.toString())).use { cursor ->
                readCursorHits(cursor, tokens)
            }
        }.getOrElse {
            if (database.isOpen) {
                fts5Available = false
            }
            queryWithLikeFallback(database, tokens, limit, hasNumberToken)
        }
    }

    private fun queryWithLikeFallback(
        database: SQLiteDatabase,
        tokens: List<String>,
        limit: Int,
        hasNumberToken: Boolean
    ): List<ScoredAddressHit> {
        val clauseArgs = ArrayList<String>(tokens.size * 2 + 1)
        val whereClauses = tokens.joinToString(" AND ") { tok ->
            val variants = TextSearchUtils.expandTokenVariants(tok).ifEmpty { listOf(tok) }
            if (variants.size == 1) {
                clauseArgs.add("%${variants[0]}%")
                "search_folded LIKE ?"
            } else {
                variants.joinToString(" OR ", prefix = "(", postfix = ")") { v ->
                    clauseArgs.add("%$v%")
                    "search_folded LIKE ?"
                }
            }
        }
        clauseArgs.add(limit.toString())
        val orderClause = if (hasNumberToken) {
            "kind ASC, length(display_name) ASC"
        } else {
            "CASE kind WHEN 1 THEN 0 WHEN 2 THEN 1 ELSE 2 END ASC, length(display_name) ASC"
        }
        val sql = """
            SELECT id, street, housenumber, place, city, poi_name, display_name, lat, lon, kind
            FROM addresses
            WHERE $whereClauses
            ORDER BY $orderClause
            LIMIT ?
        """.trimIndent()

        return runCatching {
            database.rawQuery(sql, clauseArgs.toTypedArray()).use { cursor ->
                readCursorHits(cursor, tokens)
            }
        }.getOrDefault(emptyList())
    }

    private fun readCursorHits(
        cursor: android.database.Cursor,
        queryTokens: List<String>
    ): List<ScoredAddressHit> {
        val out = ArrayList<ScoredAddressHit>(cursor.count)
        while (cursor.moveToNext()) {
            val id = cursor.getLong(0)
            val street = cursor.getString(1).orEmpty()
            val house = cursor.getString(2).orEmpty()
            val place = cursor.getString(3).orEmpty()
            val city = cursor.getString(4).orEmpty().ifBlank { "Poznań" }
            val poiName = cursor.getString(5).orEmpty()
            val displayName = cursor.getString(6).orEmpty()
            val lat = cursor.getDouble(7)
            val lon = cursor.getDouble(8)
            val kind = cursor.getInt(9)

            val formattedTitle = when (kind) {
                0 -> {
                    val base = street.ifBlank { place }
                    if (house.isNotBlank()) "$base $house" else displayName
                }
                2 -> if (street.isNotBlank()) "ul. $street" else displayName
                else -> displayName.ifBlank { poiName }
            }

            var bonus = 0
            val foldedHouse = TextSearchUtils.foldDiacritics(house)
            if (foldedHouse.isNotEmpty() && queryTokens.any { it == foldedHouse }) {
                bonus += 100
            }
            val foldedStreet = TextSearchUtils.foldDiacritics(street.ifBlank { place })
            if (foldedStreet.isNotEmpty() && queryTokens.any { foldedStreet.startsWith(it) }) {
                bonus += 40
            }

            out.add(
                ScoredAddressHit(
                    result = AddressResult(
                        id = "off_$id",
                        displayName = formattedTitle,
                        subtitle = city,
                        latitude = lat,
                        longitude = lon,
                        isPoi = kind == 1
                    ),
                    kind = kind,
                    matchBonus = bonus
                )
            )
        }
        return out
    }

    /**
     * Быстрый офлайн обратный геокодинг по пространственному индексу `(lat, lon)` в радиусе [radiusMeters].
     * Приоритет: ближайший дом (`ul. Fabianowska 144, Komorniki`) -> POI -> ближайшая улица (`ul. Poznańska`).
     */
    fun reverseGeocode(
        lat: Double,
        lon: Double,
        radiusMeters: Double = 150.0
    ): ReverseGeocodeHit? {
        if (getReadableDb() == null) return null
        val cosLat = cos(Math.toRadians(lat)).coerceAtLeast(0.2)
        val latDelta = radiusMeters / 111_132.0
        val lonDelta = radiusMeters / (111_412.0 * cosLat)
        val lonScaleSq = cosLat * cosLat

        val sql = """
            SELECT street, housenumber, place, city, poi_name, display_name, lat, lon, kind
            FROM addresses
            WHERE lat BETWEEN ? AND ? AND lon BETWEEN ? AND ?
            ORDER BY ((lat - ?) * (lat - ?) + (lon - ?) * (lon - ?) * ?) ASC
            LIMIT 120
        """.trimIndent()
        val latStr = lat.toString()
        val lonStr = lon.toString()
        val args = arrayOf(
            (lat - latDelta).toString(),
            (lat + latDelta).toString(),
            (lon - lonDelta).toString(),
            (lon + lonDelta).toString(),
            latStr,
            latStr,
            lonStr,
            lonStr,
            lonScaleSq.toString()
        )

        var bestHouse: ReverseGeocodeHit? = null
        var bestPoi: ReverseGeocodeHit? = null
        var bestStreet: ReverseGeocodeHit? = null

        dbLock.read {
            val database = db?.takeIf { it.isOpen } ?: return@read
            runCatching {
                database.rawQuery(sql, args).use { cursor ->
                while (cursor.moveToNext()) {
                    val street = cursor.getString(0).orEmpty().trim()
                    val house = cursor.getString(1).orEmpty().trim()
                    val place = cursor.getString(2).orEmpty().trim()
                    val city = cursor.getString(3).orEmpty().trim().ifEmpty { "Poznań" }
                    val poiName = cursor.getString(4).orEmpty().trim()
                    val displayName = cursor.getString(5).orEmpty().trim()
                    val rLat = cursor.getDouble(6)
                    val rLon = cursor.getDouble(7)
                    val kind = cursor.getInt(8)

                    val dist = GeoUtils.haversineMeters(lat, lon, rLat, rLon)
                    if (dist > radiusMeters) continue

                    when (kind) {
                        0 -> {
                            val title = formatHouseLabel(street, house, place, city)
                            if (title.isNotEmpty() && (bestHouse == null || dist < bestHouse!!.distanceMeters)) {
                                bestHouse = ReverseGeocodeHit(
                                    title = title,
                                    subtitle = city,
                                    latitude = lat,
                                    longitude = lon,
                                    distanceMeters = dist,
                                    kind = 0
                                )
                            }
                        }
                        1 -> {
                            if (dist <= 120.0 && (bestPoi == null || dist < bestPoi!!.distanceMeters)) {
                                val title = poiName.ifEmpty { displayName }
                                if (title.isNotEmpty()) {
                                    bestPoi = ReverseGeocodeHit(
                                        title = title,
                                        subtitle = city,
                                        latitude = lat,
                                        longitude = lon,
                                        distanceMeters = dist,
                                        kind = 1
                                    )
                                }
                            }
                        }
                        2 -> {
                            if (bestStreet == null || dist < bestStreet!!.distanceMeters) {
                                val rawSt = street.ifEmpty { displayName }
                                if (rawSt.isNotEmpty()) {
                                    val title = prefixStreet(rawSt)
                                    bestStreet = ReverseGeocodeHit(
                                        title = title,
                                        subtitle = city,
                                        latitude = lat,
                                        longitude = lon,
                                        distanceMeters = dist,
                                        kind = 2
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        }

        return bestHouse ?: bestPoi ?: bestStreet
    }

    companion object {
        fun formatHouseLabel(
            street: String,
            housenumber: String,
            place: String,
            city: String
        ): String {
            val base = when {
                street.isNotBlank() -> "${prefixStreet(street)} $housenumber".trim()
                place.isNotBlank() -> "$place $housenumber".trim()
                else -> ""
            }
            if (base.isEmpty()) return ""
            return if (city.isNotBlank() && !city.equals("Poznań", ignoreCase = true) && !base.contains(city, ignoreCase = true)) {
                "$base, $city"
            } else {
                base
            }
        }

        private fun prefixStreet(street: String): String {
            val lower = street.lowercase()
            return if (lower.startsWith("ul.") ||
                lower.startsWith("al.") ||
                lower.startsWith("os.") ||
                lower.startsWith("pl.") ||
                lower.startsWith("rondo ") ||
                lower.startsWith("most ") ||
                lower.startsWith("rynek ")
            ) {
                street
            } else {
                "ul. $street"
            }
        }
    }
}
