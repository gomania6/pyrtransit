package pl.poznan.pyrtransit.data.location

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import pl.poznan.pyrtransit.data.gtfs.GeoUtils
import pl.poznan.pyrtransit.domain.model.AddressResult
import pl.poznan.pyrtransit.domain.model.StopGroup
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * Офлайн обратный геокодер (`lat, lon -> остановка или улица и номер дома`):
 * 0. Приоритет остановки общественного транспорта в радиусе [STOP_SNAP_RADIUS_METERS] (20 м).
 * 1. Мгновенный пространственный запрос в локальную SQLite-базу `poznan_addresses.db` (радиус 150 м):
 *    дом (`ul. Fabianowska 144, Komorniki`) -> POI -> ближайшая улица (`ul. Poznańska`).
 * 2. Если офлайн-база ещё не скачана — системный Android [Geocoder] (при наличии).
 * 3. Резерв для парков/трасс вне застройки: ближайшая остановка (до 250 м) или координаты.
 */
class ReverseGeocoder(
    private val context: Context,
    private val offlineAddressDatabase: OfflineAddressDatabase
) {
    suspend fun reverseGeocode(
        lat: Double,
        lon: Double,
        nearbyStops: List<StopGroup> = emptyList(),
        radiusMeters: Double = 150.0,
        stopSnapRadiusMeters: Double = STOP_SNAP_RADIUS_METERS
    ): AddressResult = withContext(Dispatchers.IO) {
        // 0. Приоритет остановки в радиусе 20 м над адресом соседнего здания
        val snappedStop = findNearestStopWithin(lat, lon, nearbyStops, stopSnapRadiusMeters)
        if (snappedStop != null) {
            return@withContext AddressResult(
                id = "rev_stop_${snappedStop.primaryStopId}",
                displayName = snappedStop.displayName,
                subtitle = snappedStop.zonesLabel,
                latitude = snappedStop.latitude,
                longitude = snappedStop.longitude
            )
        }

        // 1. Офлайн-база адресов (мгновенно, работает без интернета)
        val offlineHit = offlineAddressDatabase.reverseGeocode(lat, lon, radiusMeters)
        if (offlineHit != null) {
            return@withContext AddressResult(
                id = "rev_${String.format(Locale.US, "%.5f_%.5f", lat, lon)}",
                displayName = offlineHit.title,
                subtitle = offlineHit.subtitle,
                latitude = lat,
                longitude = lon,
                isPoi = offlineHit.kind == 1
            )
        }

        // 2. Если база ещё не загружена, пробуем расширенный радиус для улицы (250 м)
        val widerStreet = offlineAddressDatabase.reverseGeocode(lat, lon, 250.0)
        if (widerStreet != null) {
            return@withContext AddressResult(
                id = "rev_${String.format(Locale.US, "%.5f_%.5f", lat, lon)}",
                displayName = widerStreet.title,
                subtitle = widerStreet.subtitle,
                latitude = lat,
                longitude = lon,
                isPoi = widerStreet.kind == 1
            )
        }

        // 3. Резервный системный Android Geocoder (если база адресов ещё не скачана и есть сеть)
        val systemHit = querySystemReverseGeocoder(lat, lon)
        if (systemHit != null) {
            return@withContext systemHit
        }

        // 4. Ближайшая остановка (для парков, развязок и трасс без домов поблизости)
        val nearestStop = nearbyStops
            .asSequence()
            .map { stop -> stop to GeoUtils.haversineMeters(lat, lon, stop.latitude, stop.longitude) }
            .filter { (_, d) -> d <= 250.0 }
            .minByOrNull { (_, d) -> d }
            ?.first
        if (nearestStop != null) {
            return@withContext AddressResult(
                id = "rev_stop_${nearestStop.primaryStopId}",
                displayName = nearestStop.displayName,
                subtitle = "Poznań",
                latitude = lat,
                longitude = lon
            )
        }

        val coordsText = String.format(Locale.US, "%.5f, %.5f", lat, lon)
        AddressResult(
            id = "map_${lat}_${lon}",
            displayName = coordsText,
            subtitle = "Poznań",
            latitude = lat,
            longitude = lon
        )
    }

    @Suppress("DEPRECATION")
    private suspend fun querySystemReverseGeocoder(lat: Double, lon: Double): AddressResult? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale("pl", "PL"))
        return withTimeoutOrNull(1_800L) {
            runCatching {
                val list: List<Address> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    suspendCancellableCoroutine { cont ->
                        geocoder.getFromLocation(
                            lat,
                            lon,
                            1,
                            object : Geocoder.GeocodeListener {
                                override fun onGeocode(addresses: MutableList<Address>) {
                                    if (cont.isActive) cont.resume(addresses)
                                }

                                override fun onError(errorMessage: String?) {
                                    if (cont.isActive) cont.resume(emptyList())
                                }
                            }
                        )
                    }
                } else {
                    geocoder.getFromLocation(lat, lon, 1).orEmpty()
                }
                val addr = list.firstOrNull() ?: return@runCatching null
                val street = addr.thoroughfare?.trim().orEmpty()
                val house = addr.subThoroughfare?.trim().orEmpty()
                val city = addr.locality?.trim()
                    ?: addr.subAdminArea?.trim()
                    ?: "Poznań"
                val title = when {
                    street.isNotEmpty() && house.isNotEmpty() ->
                        OfflineAddressDatabase.formatHouseLabel(street, house, "", city)
                    street.isNotEmpty() -> "ul. $street"
                    else -> addr.featureName?.trim().orEmpty()
                }
                if (title.isBlank()) return@runCatching null
                AddressResult(
                    id = "sysrev_${String.format(Locale.US, "%.5f_%.5f", lat, lon)}",
                    displayName = title,
                    subtitle = city,
                    latitude = lat,
                    longitude = lon
                )
            }.getOrNull()
        }
    }

    companion object {
        const val STOP_SNAP_RADIUS_METERS = 20.0

        /**
         * Находит ближайшую остановку общественного транспорта в радиусе [maxMeters]
         * от координат прицела `(lat, lon)`. Используется для «примагничивания»
         * на карте выбора точки и приоритета остановок над соседними домами.
         */
        fun findNearestStopWithin(
            lat: Double,
            lon: Double,
            stops: List<StopGroup>,
            maxMeters: Double = STOP_SNAP_RADIUS_METERS
        ): StopGroup? {
            if (stops.isEmpty() || maxMeters <= 0.0) return null
            val latDelta = (maxMeters / 111_000.0) * 1.5
            val lonDelta = (maxMeters / 60_000.0) * 1.5
            var best: StopGroup? = null
            var bestDist = maxMeters
            for (stop in stops) {
                if (abs(stop.latitude - lat) > latDelta) continue
                if (abs(stop.longitude - lon) > lonDelta) continue
                val d = GeoUtils.haversineMeters(lat, lon, stop.latitude, stop.longitude)
                if (d <= bestDist) {
                    bestDist = d
                    best = stop
                }
            }
            return best
        }
    }
}
