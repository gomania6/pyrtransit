package pl.poznan.pyrtransit.domain.model

/** Классификация стандартных и расширенных GTFS `route_type`. */
object GtfsRouteTypes {
    fun isTram(routeType: Int): Boolean = routeType == 0 || routeType == 900

    fun isRailExtended(routeType: Int): Boolean = routeType == 2 || routeType in 100..117

    fun isRailCore(routeType: Int): Boolean = routeType == 2 || routeType == 100 || routeType == 109

    fun isBus(routeType: Int): Boolean = routeType == 3 || routeType in 700..799
}
