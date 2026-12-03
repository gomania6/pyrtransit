package pl.poznan.pyrtransit.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.data.local.entity.RouteEntity
import pl.poznan.pyrtransit.data.local.entity.ShapePointEntity
import pl.poznan.pyrtransit.data.local.entity.StopEntity
import pl.poznan.pyrtransit.domain.routing.TextSearchUtils
import java.io.Closeable
import java.io.File

data class RouteUiRow(
    val routeUiIdx: Int,
    val routeId: String,
    val shortName: String,
    val longName: String,
    val routeType: Int,
    val color: String?,
    val textColor: String?,
    val agency: String,
    val headsign: String,
    val shapeId: String?
)

/**
 * Лёгкая обёртка над `ui_meta.db` (SQLite без `stop_times`, `trips` и `calendar`).
 * Содержит только `stops_ui` + `stops_fts` (FTS5), `routes_ui` и `shapes_ui` (Google Polyline).
 */
class UiMetaDatabase(
    private val context: Context,
    private val fileName: String = AppConfig.LOCAL_UI_META_FILENAME
) : Closeable {

    private var db: SQLiteDatabase? = null

    @Volatile
    private var fts5Available: Boolean? = null

    @Volatile
    var lastValidationError: String? = null
        private set

    fun getFile(): File = File(context.filesDir, fileName)

    fun isAvailable(): Boolean {
        val f = getFile()
        return f.exists() && f.length() > 0L
    }

    /**
     * Строгая проверка целостности `ui_meta.db` перед инициализацией движка:
     * проверяет, что SQLite-файл открывается без ошибок и содержит непустые таблицы
     * `stops_ui`, `routes_ui` и `shapes_ui`. Наличие модуля `fts5` проверяется безопасно
     * (на части устройств AOSP SQLite собран без FTS5 — тогда используется LIKE-fallback).
     */
    @Synchronized
    fun validateIntegrity(expectedStopsCount: Int? = null): Boolean {
        lastValidationError = null
        val database = ensureOpen() ?: run {
            lastValidationError = "Не удалось открыть ui_meta.db"
            return false
        }
        return runCatching {
            val stopsCount = database.rawQuery("SELECT COUNT(*) FROM stops_ui", null).use { c ->
                if (c.moveToFirst()) c.getInt(0) else 0
            }
            val routesCount = database.rawQuery("SELECT COUNT(*) FROM routes_ui", null).use { c ->
                if (c.moveToFirst()) c.getInt(0) else 0
            }
            // Проверяем наличие таблицы shapes_ui
            database.rawQuery("SELECT 1 FROM shapes_ui LIMIT 1", null).use { }
            // Безопасно проверяем поддержку FTS5 на текущем Android-устройстве (без падения, если модуль отсутствует)
            fts5Available = runCatching {
                database.rawQuery("SELECT rowid FROM stops_fts LIMIT 1", null).use { true }
            }.getOrDefault(false)

            val ok = stopsCount > 0 && routesCount > 0 &&
                (expectedStopsCount == null || stopsCount == expectedStopsCount)
            if (!ok) {
                lastValidationError = "ui_meta.db: stops=$stopsCount (expected=$expectedStopsCount), routes=$routesCount"
            }
            ok
        }.getOrElse { e ->
            lastValidationError = "ui_meta.db error: ${e.message ?: e.javaClass.simpleName}"
            close()
            false
        }
    }

    @Synchronized
    private fun ensureOpen(): SQLiteDatabase? {
        db?.let { if (it.isOpen) return it }
        val file = getFile()
        if (!file.exists() || file.length() <= 0L) return null
        return runCatching {
            SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        }.onSuccess {
            db = it
            fts5Available = null
        }.getOrNull()
    }

    @Synchronized
    fun reload() {
        close()
        ensureOpen()
    }

    @Synchronized
    override fun close() {
        runCatching { db?.close() }
        db = null
        fts5Available = null
    }

    fun getAllStops(): List<StopEntity> {
        val database = ensureOpen() ?: return emptyList()
        val out = ArrayList<StopEntity>(3000)
        database.rawQuery(
            """
            SELECT raptor_stop_idx, stop_id, stop_code, stop_name, lat, lon, zone_id, platform_code
            FROM stops_ui
            ORDER BY raptor_stop_idx ASC
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    StopEntity(
                        stopId = c.getString(1),
                        stopCode = c.getString(2) ?: "",
                        stopName = c.getString(3),
                        stopLat = c.getDouble(4),
                        stopLon = c.getDouble(5),
                        zoneId = c.getString(6) ?: "A",
                        platformCode = c.getString(7) ?: ""
                    )
                )
            }
        }
        return out
    }

    fun searchStopsFts(query: String, limit: Int = 30): List<StopEntity> {
        val database = ensureOpen() ?: return emptyList()
        val folded = TextSearchUtils.foldDiacritics(query).trim()
        if (folded.isEmpty()) return emptyList()

        val tokens = folded.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()
        val ftsQuery = tokens.joinToString(" ") { t ->
            val clean = t.replace(Regex("[^a-z0-9]"), "")
            if (clean.isNotEmpty()) "$clean*" else ""
        }.trim()

        val out = ArrayList<StopEntity>(limit)
        if (ftsQuery.isNotEmpty() && fts5Available != false) {
            runCatching {
                database.rawQuery(
                    """
                    SELECT s.stop_id, s.stop_code, s.stop_name, s.lat, s.lon, s.zone_id, s.platform_code
                    FROM stops_fts
                    JOIN stops_ui s ON s.raptor_stop_idx = stops_fts.rowid
                    WHERE stops_fts MATCH ?
                    LIMIT ?
                    """.trimIndent(),
                    arrayOf(ftsQuery, limit.toString())
                ).use { c ->
                    while (c.moveToNext()) {
                        out.add(
                            StopEntity(
                                stopId = c.getString(0),
                                stopCode = c.getString(1) ?: "",
                                stopName = c.getString(2),
                                stopLat = c.getDouble(3),
                                stopLon = c.getDouble(4),
                                zoneId = c.getString(5) ?: "A",
                                platformCode = c.getString(6) ?: ""
                            )
                        )
                    }
                }
                fts5Available = true
            }.onFailure {
                fts5Available = false
            }
        }
        if (out.isEmpty()) {
            val likeArg = "%$folded%"
            database.rawQuery(
                """
                SELECT stop_id, stop_code, stop_name, lat, lon, zone_id, platform_code
                FROM stops_ui
                WHERE stop_name_folded LIKE ? OR stop_code LIKE ?
                LIMIT ?
                """.trimIndent(),
                arrayOf(likeArg, "%${query.trim()}%", limit.toString())
            ).use { c ->
                while (c.moveToNext()) {
                    out.add(
                        StopEntity(
                            stopId = c.getString(0),
                            stopCode = c.getString(1) ?: "",
                            stopName = c.getString(2),
                            stopLat = c.getDouble(3),
                            stopLon = c.getDouble(4),
                            zoneId = c.getString(5) ?: "A",
                            platformCode = c.getString(6) ?: ""
                        )
                    )
                }
            }
        }
        return out
    }

    fun getAllRoutesUi(): List<RouteUiRow> {
        val database = ensureOpen() ?: return emptyList()
        val out = ArrayList<RouteUiRow>(512)
        database.rawQuery(
            """
            SELECT route_ui_idx, route_id, short_name, long_name, route_type, color, text_color, agency, headsign, shape_id
            FROM routes_ui
            ORDER BY route_ui_idx ASC
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    RouteUiRow(
                        routeUiIdx = c.getInt(0),
                        routeId = c.getString(1),
                        shortName = c.getString(2),
                        longName = c.getString(3) ?: "",
                        routeType = c.getInt(4),
                        color = c.getString(5),
                        textColor = c.getString(6),
                        agency = c.getString(7) ?: "ZTM",
                        headsign = c.getString(8) ?: "",
                        shapeId = c.getString(9)
                    )
                )
            }
        }
        return out
    }

    fun getDistinctRoutes(): List<RouteEntity> {
        val database = ensureOpen() ?: return emptyList()
        val out = ArrayList<RouteEntity>(256)
        database.rawQuery(
            """
            SELECT route_id, MIN(agency), short_name, long_name, route_type, color, text_color
            FROM routes_ui
            GROUP BY route_id
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    RouteEntity(
                        routeId = c.getString(0),
                        agencyId = c.getString(1) ?: "ZTM",
                        shortName = c.getString(2),
                        longName = c.getString(3) ?: "",
                        routeType = c.getInt(4),
                        routeColor = c.getString(5),
                        routeTextColor = c.getString(6)
                    )
                )
            }
        }
        return out
    }

    fun getShapePoints(shapeId: String): List<ShapePointEntity> {
        if (shapeId.isBlank()) return emptyList()
        val database = ensureOpen() ?: return emptyList()
        database.rawQuery(
            "SELECT polyline FROM shapes_ui WHERE shape_id = ? LIMIT 1",
            arrayOf(shapeId)
        ).use { c ->
            if (c.moveToFirst()) {
                val poly = c.getString(0) ?: return emptyList()
                return decodeGooglePolyline(shapeId, poly)
            }
        }
        return emptyList()
    }

    fun getMeta(key: String): String? {
        val database = ensureOpen() ?: return null
        return runCatching {
            database.rawQuery("SELECT value FROM meta WHERE key = ? LIMIT 1", arrayOf(key)).use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    companion object {
        fun decodeGooglePolyline(shapeId: String, encoded: String): List<ShapePointEntity> {
            if (encoded.isEmpty()) return emptyList()
            val out = ArrayList<ShapePointEntity>(encoded.length / 4 + 2)
            var index = 0
            val len = encoded.length
            var lat = 0
            var lon = 0
            var seq = 0

            while (index < len) {
                var b: Int
                var shift = 0
                var result = 0
                do {
                    if (index >= len) return out
                    b = encoded[index++].code - 63
                    result = result or ((b and 0x1F) shl shift)
                    shift += 5
                } while (b >= 0x20)
                val dLat = if ((result and 1) != 0) (result shr 1).inv() else (result shr 1)
                lat += dLat

                shift = 0
                result = 0
                do {
                    if (index >= len) return out
                    b = encoded[index++].code - 63
                    result = result or ((b and 0x1F) shl shift)
                    shift += 5
                } while (b >= 0x20)
                val dLon = if ((result and 1) != 0) (result shr 1).inv() else (result shr 1)
                lon += dLon

                out.add(
                    ShapePointEntity(
                        shapeId = shapeId,
                        sequence = seq++,
                        lat = lat / 1e5,
                        lon = lon / 1e5
                    )
                )
            }
            return out
        }
    }
}
