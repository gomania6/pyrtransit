package pl.poznan.pyrtransit.domain.routing

import pl.poznan.pyrtransit.config.RoutingConfig
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Матрица реального времени пересадок на крупнейших транспортных узлах Познани
 * и связывание железнодорожных станций (PKP / KW / Polregio) с узлами ZTM.
 *
 * Учитывает подземные переходы, светофоры, спуск/подъём на платформы и развязку путей
 * поверх сырых координат GTFS.
 */
object PoznanHubTransferMatrix {

    const val STOP_CLUSTER_RADIUS_METERS = RoutingConfig.STOP_CLUSTER_RADIUS_METERS
    const val RAIL_LINK_RADIUS_METERS = RoutingConfig.STOP_CLUSTER_RADIUS_METERS
    const val RAIL_ENDPOINT_CLUSTER_RADIUS_METERS = RoutingConfig.RAIL_ENDPOINT_CLUSTER_RADIUS_METERS

    private val RAIL_STATION_NAMES = setOf(
        "poznan glowny",
        "poznan gorczyn",
        "poznan garbary",
        "poznan wschod",
        "poznan staroleka",
        "poznan junikowo",
        "poznan debiec",
        "poznan debon",
        "poznan debina",
        "poznan antoninek",
        "poznan strzeszyn",
        "poznan podolany",
        "poznan wola",
        "poznan franowo",
        "poznan karolin",
        "poznan krzesiny",
        "swarzedz",
        "lubon k. poznania",
        "lubon k poznania",
        "lubon"
    )

    private val KAPONIERA_ADJACENT_SURFACES = setOf(
        "roosevelta",
        "zwierzyniecka",
        "sw. marcin",
        "sw marcin",
        "swiety marcin"
    )

    private val GLOWNY_CLUSTER_STOPS = setOf(
        "poznan glowny",
        "dworzec glowny",
        "dworzec zachodni",
        "most dworcowy",
        "matyi",
        "poznan glowny pkm"
    )

    fun isRailStationStop(stopId: String, stopName: String): Boolean {
        if (stopId.startsWith("rail_", ignoreCase = true)) return true
        val norm = foldName(stopName)
        return norm in RAIL_STATION_NAMES
    }

    /**
     * Возвращает переопределённое минимальное время пересадки (в секундах) для ключевых узлов Познани
     * или `null`, если узел не требует специального коэффициента.
     */
    fun minTransferSeconds(
        fromStopId: String,
        fromStopName: String,
        toStopId: String,
        toStopName: String,
        distanceMeters: Int,
        fromRouteType: Int? = null,
        toRouteType: Int? = null
    ): Int? {
        val fromNorm = foldName(fromStopName)
        val toNorm = foldName(toStopName)
        val fromIsRail = isRailStationStop(fromStopId, fromStopName)
        val toIsRail = isRailStationStop(toStopId, toStopName)
        val isCrossModal = fromRouteType != null && toRouteType != null &&
            isTramType(fromRouteType) != isTramType(toRouteType)

        // 1. Rondo Kaponiera (подземный уровень <-> наземные платформы Roosevelta / Zwierzyniecka / Św. Marcin):
        //    240–300 сек (4–5 мин)
        val fromIsKaponiera = fromNorm == "rondo kaponiera"
        val toIsKaponiera = toNorm == "rondo kaponiera"
        if (fromIsKaponiera && toIsKaponiera) {
            if (fromStopId == toStopId && !isCrossModal) return null
            if (fromRouteType != null && toRouteType != null && !isCrossModal && distanceMeters <= 110) {
                return 120
            }
            return if (isCrossModal || distanceMeters >= 110) 300 else 240
        }
        if ((fromIsKaponiera && toNorm in KAPONIERA_ADJACENT_SURFACES) ||
            (toIsKaponiera && fromNorm in KAPONIERA_ADJACENT_SURFACES)
        ) {
            return 300
        }

        // 2. Poznań Główny / Dworzec Zachodni (ж/д платформы <-> остановки ZTM):
        //    300–360 сек (5–6 мин)
        val fromInGlownyCluster = fromNorm in GLOWNY_CLUSTER_STOPS
        val toInGlownyCluster = toNorm in GLOWNY_CLUSTER_STOPS
        if (fromInGlownyCluster && toInGlownyCluster) {
            if (fromStopId == toStopId && !isCrossModal && fromIsRail == toIsRail) return null
            return if ((fromIsRail != toIsRail && distanceMeters >= 180) || distanceMeters >= 220) {
                360
            } else {
                300
            }
        }
        if ((fromNorm == "poznan glowny" || fromNorm == "dworzec zachodni") &&
            (fromIsRail != toIsRail || toInGlownyCluster)
        ) {
            return if (distanceMeters >= 200) 360 else 300
        }
        if ((toNorm == "poznan glowny" || toNorm == "dworzec zachodni") &&
            (fromIsRail != toIsRail || fromInGlownyCluster)
        ) {
            return if (distanceMeters >= 200) 360 else 300
        }

        // 3. Rondo Rataje (автовокзал <-> трамвайные платформы): 240 сек (4 мин)
        if (fromNorm == "rondo rataje" && toNorm == "rondo rataje") {
            if (fromStopId == toStopId && !isCrossModal) return null
            return 240
        }
        if ((fromNorm == "rondo rataje" && toNorm.startsWith("rondo rataje")) ||
            (toNorm == "rondo rataje" && fromNorm.startsWith("rondo rataje"))
        ) {
            return 240
        }

        // 4. Rondo Śródka, Górczyn PKM / Poznań Górczyn, Głogowska/Hetmańska, Most Teatralny, Ogrody:
        //    Внутритерминальные автобусные стыковки на Górczyn PKM (соседние перроны 20–90 м): 60–75 сек.
        //    Пересадка автобус <-> трамвай внутри терминала Górczyn PKM: 120–150 сек (2–2.5 мин).
        //    Трамвай <-> трамвай на Głogowska/Hetmańska и Most Teatralny (<= 120 м): 120 сек (2 мин).
        if (isGorczynPair(fromNorm, toNorm)) {
            if (fromStopId == toStopId && !isCrossModal && fromIsRail == toIsRail) return null
            if (fromIsRail == toIsRail && !fromIsRail) {
                if (!isCrossModal && distanceMeters <= 90) {
                    return if (distanceMeters <= 50) 60 else 75
                }
                if (distanceMeters <= 120) return 120
                if (distanceMeters <= 180) return 150
            }
            return if (fromIsRail != toIsRail || distanceMeters >= 180) 240 else 180
        }
        if (isMediumHubMatch(fromNorm, toNorm)) {
            if (fromStopId == toStopId && !isCrossModal) return null
            val isQuickTramHub = (fromNorm == "most teatralny" && toNorm == "most teatralny") ||
                (fromNorm.contains("glogowska") && fromNorm.contains("hetmanska") &&
                    toNorm.contains("glogowska") && toNorm.contains("hetmanska"))
            if (isQuickTramHub && !isCrossModal && distanceMeters <= 120) {
                return 120
            }
            return if (distanceMeters >= 120 || (isCrossModal && distanceMeters >= 80)) 240 else 180
        }

        // 5. Общие ж/д пересадки (Poznań Garbary, Poznań Wschód, Poznań Starołęka и др.)
        if (fromIsRail != toIsRail) {
            return if (distanceMeters >= 180) 240 else 180
        }

        return null
    }

    /**
     * Вычисляет реальное время пешего перехода между двумя остановками с учётом матрицы узлов Познани.
     */
    fun effectiveTransferWalkSeconds(
        fromStopId: String,
        fromStopName: String,
        fromLat: Double,
        fromLon: Double,
        toStopId: String,
        toStopName: String,
        toLat: Double,
        toLon: Double,
        baseWalkSeconds: Int,
        distanceMeters: Int,
        fromRouteType: Int? = null,
        toRouteType: Int? = null
    ): Int {
        val rawWalk = if (baseWalkSeconds > 0) {
            baseWalkSeconds
        } else {
            val d = if (distanceMeters > 0) distanceMeters.toDouble() else GeoUtils.haversineMeters(fromLat, fromLon, toLat, toLon)
            ceil(d / RoutingConfig.WALK_SPEED_MPS).toInt().coerceAtLeast(15)
        }
        val hubMin = minTransferSeconds(
            fromStopId = fromStopId,
            fromStopName = fromStopName,
            toStopId = toStopId,
            toStopName = toStopName,
            distanceMeters = distanceMeters,
            fromRouteType = fromRouteType,
            toRouteType = toRouteType
        )?.let { (it * RoutingConfig.HUB_TRANSFER_MULTIPLIER).roundToInt() }
        return if (hubMin != null) {
            maxOf(rawWalk, hubMin)
        } else {
            rawWalk
        }
    }

    private fun isGorczynPair(fromNorm: String, toNorm: String): Boolean {
        val fromGorczyn = fromNorm == "gorczyn pkm" || fromNorm == "gorczyn tramwaj" || fromNorm == "poznan gorczyn" || fromNorm == "gorczyn"
        val toGorczyn = toNorm == "gorczyn pkm" || toNorm == "gorczyn tramwaj" || toNorm == "poznan gorczyn" || toNorm == "gorczyn"
        return fromGorczyn && toGorczyn
    }

    private val MEDIUM_HUBS = setOf(
        "rondo srodka",
        "glogowska/hetmanska",
        "glogowska / hetmanska",
        "hetmanska/glogowska",
        "most teatralny",
        "ogrody"
    )

    private fun isMediumHubMatch(fromNorm: String, toNorm: String): Boolean {
        if (fromNorm == toNorm && fromNorm in MEDIUM_HUBS) return true
        val fromGh = fromNorm.contains("glogowska") && fromNorm.contains("hetmanska")
        val toGh = toNorm.contains("glogowska") && toNorm.contains("hetmanska")
        return fromGh && toGh
    }

    private fun isTramType(routeType: Int): Boolean = routeType == 0 || routeType == 900

    private val WHITESPACE_REGEX = Regex("\\s+")

    private fun foldName(name: String): String =
        TextSearchUtils.foldDiacritics(name)
            .replace(WHITESPACE_REGEX, " ")
            .trim()
}
