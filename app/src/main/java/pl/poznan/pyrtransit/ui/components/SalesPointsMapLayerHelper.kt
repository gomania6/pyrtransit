package pl.poznan.pyrtransit.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import pl.poznan.pyrtransit.domain.model.SalesPoint
import pl.poznan.pyrtransit.domain.model.SalesPointType

/**
 * Общий GeoJSON-слой билетоматов и пунктов продаж ZTM Poznań для офлайн-карт MapLibre.
 *
 * - Идентификатор слоя: `sales-points-layer`
 * - Минимальный зум: `minZoom = 15.5f` (проявляется только при сильном приближении к остановке)
 * - Минималистичная иконка билета в фирменной зелёной гамме PyrTransit.
 */
object SalesPointsMapLayerHelper {

    const val SOURCE_SALES_POINTS = "sales-points-source"
    const val LAYER_SALES_POINTS = "sales-points-layer"
    const val SALES_POINTS_MIN_ZOOM = 15.5f

    private const val PROP_POINT_ID = "salesPointId"
    private const val PROP_ICON = "icon"

    class OverlayCache {
        var lastPointsRef: List<SalesPoint>? = null
        var lastSelectedId: Int? = null
        var lastDarkTheme: Boolean? = null

        fun reset() {
            lastPointsRef = null
            lastSelectedId = null
            lastDarkTheme = null
        }
    }

    /**
     * Добавляет или обновляет слой `sales-points-layer` на карте MapLibre.
     * Слой можно разместить под слоем живого транспорта ([belowLayerId]), чтобы маркеры автобусов/трамваев
     * всегда оставались читаемыми поверх билетоматов.
     */
    fun renderSalesPointsLayer(
        style: Style,
        points: List<SalesPoint>,
        isDarkTheme: Boolean,
        density: Float,
        selectedPointId: Int? = null,
        cache: OverlayCache? = null,
        belowLayerId: String? = null
    ) {
        val existingSource = style.getSourceAs<GeoJsonSource>(SOURCE_SALES_POINTS)
        val needsUpdate = existingSource == null ||
            cache == null ||
            cache.lastPointsRef !== points ||
            cache.lastSelectedId != selectedPointId ||
            cache.lastDarkTheme != isDarkTheme

        if (!needsUpdate) return

        cache?.lastPointsRef = points
        cache?.lastSelectedId = selectedPointId
        cache?.lastDarkTheme = isDarkTheme

        val themeKey = if (isDarkTheme) "d" else "l"
        val iconBiletomat = "sp_b_$themeKey"
        val iconPoint = "sp_p_$themeKey"
        val iconSelected = "sp_sel_$themeKey"

        if (style.getImage(iconBiletomat) == null) {
            style.addImage(
                iconBiletomat,
                createTicketBadgeBitmap(
                    isBiletomat = true,
                    isSelected = false,
                    isDarkTheme = isDarkTheme,
                    density = density
                )
            )
        }
        if (style.getImage(iconPoint) == null) {
            style.addImage(
                iconPoint,
                createTicketBadgeBitmap(
                    isBiletomat = false,
                    isSelected = false,
                    isDarkTheme = isDarkTheme,
                    density = density
                )
            )
        }
        if (style.getImage(iconSelected) == null) {
            style.addImage(
                iconSelected,
                createTicketBadgeBitmap(
                    isBiletomat = true,
                    isSelected = true,
                    isDarkTheme = isDarkTheme,
                    density = density
                )
            )
        }

        val features = ArrayList<Feature>(points.size)
        for (p in points) {
            val iconId = when {
                selectedPointId != null && p.id == selectedPointId -> iconSelected
                p.type == SalesPointType.B -> iconBiletomat
                else -> iconPoint
            }
            features.add(
                Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat)).apply {
                    addNumberProperty(PROP_POINT_ID, p.id)
                    addStringProperty(PROP_ICON, iconId)
                }
            )
        }

        val collection = FeatureCollection.fromFeatures(features)
        if (existingSource != null) {
            existingSource.setGeoJson(collection)
        } else {
            style.addSource(GeoJsonSource(SOURCE_SALES_POINTS, collection))
            val layer = SymbolLayer(LAYER_SALES_POINTS, SOURCE_SALES_POINTS)
                .withProperties(
                    PropertyFactory.iconImage(Expression.get(PROP_ICON)),
                    PropertyFactory.iconAllowOverlap(false),
                    PropertyFactory.iconIgnorePlacement(false)
                )
                .apply {
                    minZoom = SALES_POINTS_MIN_ZOOM
                }
            if (belowLayerId != null && style.getLayer(belowLayerId) != null) {
                style.addLayerBelow(layer, belowLayerId)
            } else {
                style.addLayer(layer)
            }
        }
    }

    /**
     * Находит ближайший к точке нажатия [tapScreenPt] маркер билетомата/пункта продаж и его квадрат дистанции в пикселях.
     */
    fun pickNearestSalesPointHit(
        map: MapLibreMap,
        tapScreenPt: PointF,
        hitBox: RectF
    ): Pair<Int, Float>? {
        val hits = map.queryRenderedFeatures(hitBox, LAYER_SALES_POINTS)
        if (hits.isEmpty()) return null
        var bestId: Int? = null
        var bestDistSq = Float.MAX_VALUE
        for (f in hits) {
            val id = f.getNumberProperty(PROP_POINT_ID)?.toInt() ?: continue
            val pt = f.geometry() as? Point
            if (pt != null) {
                val sp = map.projection.toScreenLocation(LatLng(pt.latitude(), pt.longitude()))
                val dx = sp.x - tapScreenPt.x
                val dy = sp.y - tapScreenPt.y
                val dSq = dx * dx + dy * dy
                if (dSq < bestDistSq) {
                    bestDistSq = dSq
                    bestId = id
                }
            } else if (bestId == null) {
                bestId = id
                bestDistSq = 0f
            }
        }
        return bestId?.let { it to bestDistSq }
    }

    /**
     * Рисует компактную минималистичную иконку билета в фирменной зелёной гамме PyrTransit.
     */
    private fun createTicketBadgeBitmap(
        isBiletomat: Boolean,
        isSelected: Boolean,
        isDarkTheme: Boolean,
        density: Float
    ): Bitmap {
        val scale = (density / 2.5f).coerceIn(0.75f, 1.4f)
        val baseSize = if (isSelected) 54f else 42f
        val size = (baseSize * scale).toInt().coerceAtLeast(32)
        val cx = size / 2f
        val cy = size / 2f
        val radius = size / 2f - (if (isSelected) 4.0f else 2.6f) * scale

        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        // Фирменная зелёная гамма PyrTransit / ZTM Poznań
        val fillColor = when {
            isSelected -> Color.parseColor(if (isDarkTheme) "#10B981" else "#15803D")
            isBiletomat -> Color.parseColor(if (isDarkTheme) "#15803D" else "#007A3D")
            else -> Color.parseColor(if (isDarkTheme) "#0F5132" else "#1B7A4B")
        }
        val borderColor = when {
            isSelected -> Color.parseColor("#FBBF24")
            isDarkTheme -> Color.parseColor("#34D399")
            else -> Color.WHITE
        }

        // Тонкое внешнее свечение при выделении
        if (isSelected) {
            val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#4434D399")
                style = Paint.Style.FILL
            }
            canvas.drawCircle(cx, cy, size / 2f - 1f, haloPaint)
        }

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fillColor
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = borderColor
            style = Paint.Style.STROKE
            strokeWidth = (if (isSelected) 3.4f else 2.2f) * scale
        }
        canvas.drawCircle(cx, cy, radius, bgPaint)
        canvas.drawCircle(cx, cy, radius, borderPaint)

        // Минималистичный белый билет с боковыми выемками и линией перфорации
        val ticketW = radius * 1.18f
        val ticketH = radius * 0.78f
        val left = cx - ticketW / 2f
        val top = cy - ticketH / 2f
        val right = cx + ticketW / 2f
        val bottom = cy + ticketH / 2f
        val corner = 2.6f * scale
        val notchR = ticketH * 0.21f

        val ticketPath = Path().apply {
            moveTo(left + corner, top)
            lineTo(right - corner, top)
            quadTo(right, top, right, top + corner)
            lineTo(right, cy - notchR)
            arcTo(
                RectF(right - notchR, cy - notchR, right + notchR, cy + notchR),
                -90f,
                -180f,
                false
            )
            lineTo(right, bottom - corner)
            quadTo(right, bottom, right - corner, bottom)
            lineTo(left + corner, bottom)
            quadTo(left, bottom, left, bottom - corner)
            lineTo(left, cy + notchR)
            arcTo(
                RectF(left - notchR, cy - notchR, left + notchR, cy + notchR),
                90f,
                -180f,
                false
            )
            lineTo(left, top + corner)
            quadTo(left, top, left + corner, top)
            close()
        }

        val ticketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        canvas.drawPath(ticketPath, ticketPaint)

        // Тонкая перфорация внутри билета (2–3 точки в цвет фона)
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fillColor
            style = Paint.Style.FILL
        }
        val perfX = left + ticketW * 0.65f
        val dotR = 1.25f * scale
        canvas.drawCircle(perfX, top + ticketH * 0.26f, dotR, dotPaint)
        canvas.drawCircle(perfX, cy, dotR, dotPaint)
        canvas.drawCircle(perfX, bottom - ticketH * 0.26f, dotR, dotPaint)

        return bmp
    }
}
