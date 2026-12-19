package pl.poznan.pyrtransit.ui.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import pl.poznan.pyrtransit.ui.components.drawTransitVectorIconOnCanvas
import pl.poznan.pyrtransit.ui.designsystem.PyrMarkerHex

/**
 * Единая фабрика стилей статической геометрии на картах MapLibre:
 * - Маркеры `Start` и `Meta` в строгом белом стиле (`#FFFFFF` заливка, `#0D1512` контур и глиф/подпись).
 * - Остановки в едином стиле: аккуратные белые кружки `#FFFFFF` с тёмной обводкой `#0D1512`,
 *   масштабируемые по `zoom` без разнобойных цветных иконок.
 */
object PyrMapMarkerHelper {

    const val PIN_FILL_HEX: String = PyrMarkerHex.NEUTRAL_WHITE
    const val PIN_STROKE_HEX: String = PyrMarkerHex.NEUTRAL_STROKE
    const val STOP_FILL_HEX: String = PyrMarkerHex.NEUTRAL_WHITE
    const val STOP_STROKE_HEX: String = PyrMarkerHex.NEUTRAL_STROKE

    /**
     * Генерирует строгий белый пин `Start` или `Meta` с тёмным контрастным контуром `#0D1512`,
     * лаконичной пиктограммой (точка старта / флажок финиша) и подписью внутри (`iconAnchor = BOTTOM`).
     */
    fun createRouteEndpointPinBitmap(
        label: String,
        isStart: Boolean,
        density: Float = 2.5f
    ): Bitmap {
        val scale = (density / 2.5f).coerceIn(0.8f, 1.45f)
        val fillColor = android.graphics.Color.parseColor(PIN_FILL_HEX)
        val strokeColor = android.graphics.Color.parseColor(PIN_STROKE_HEX)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = strokeColor
            textSize = 23f * scale
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.LEFT
        }
        val textWidth = textPaint.measureText(label)
        val iconSize = 18f * scale
        val iconTextGap = 7f * scale
        val padH = 15f * scale
        val contentWidth = iconSize + iconTextGap + textWidth
        val pillW = (contentWidth + padH * 2f).coerceAtLeast(94f * scale)
        val pillH = 44f * scale
        val tailH = 13f * scale
        val strokeW = 3.6f * scale
        val margin = 5f * scale

        val width = (pillW + margin * 2f).toInt().coerceAtLeast(104)
        val height = (pillH + tailH + margin * 2f).toInt().coerceAtLeast(66)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val left = (width - pillW) / 2f
        val top = margin
        val right = left + pillW
        val bottom = top + pillH
        val cornerR = pillH / 2f
        val cx = width / 2f
        val cy = top + pillH / 2f
        val tipY = bottom + tailH

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fillColor
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = strokeColor
            style = Paint.Style.STROKE
            strokeWidth = strokeW
            strokeJoin = Paint.Join.ROUND
        }

        // Треугольный хвостик пина
        val tailPath = Path().apply {
            moveTo(cx - 10.5f * scale, bottom - 3.5f * scale)
            lineTo(cx, tipY)
            lineTo(cx + 10.5f * scale, bottom - 3.5f * scale)
            close()
        }
        canvas.drawPath(tailPath, borderPaint)
        canvas.drawPath(tailPath, bgPaint)

        // Белая капсула с тёмной обводкой #0D1512
        val pillRect = RectF(left, top, right, bottom)
        canvas.drawRoundRect(pillRect, cornerR, cornerR, bgPaint)
        canvas.drawRoundRect(pillRect, cornerR, cornerR, borderPaint)

        // Перекрываем внутренний шов между капсулой и хвостиком
        canvas.drawRect(
            cx - 7.5f * scale,
            bottom - strokeW * 0.9f,
            cx + 7.5f * scale,
            bottom + 1.5f * scale,
            bgPaint
        )

        // Лаконичная монохромная пиктограмма слева от подписи
        val contentStartX = cx - contentWidth / 2f
        val iconCx = contentStartX + iconSize / 2f
        val glyphFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = strokeColor
            style = Paint.Style.FILL
        }
        val glyphStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = strokeColor
            style = Paint.Style.STROKE
            strokeWidth = 2.4f * scale
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        if (isStart) {
            // Пиктограмма Start: контрастное кольцо + заполненный центр
            canvas.drawCircle(iconCx, cy, iconSize * 0.42f, glyphStroke)
            canvas.drawCircle(iconCx, cy, iconSize * 0.19f, glyphFill)
        } else {
            // Пиктограмма Meta: лаконичный флажок финиша
            val poleX = iconCx - iconSize * 0.24f
            val poleTop = cy - iconSize * 0.44f
            val poleBottom = cy + iconSize * 0.44f
            canvas.drawLine(poleX, poleTop, poleX, poleBottom, glyphStroke)
            val flagPath = Path().apply {
                moveTo(poleX, poleTop)
                lineTo(poleX + iconSize * 0.62f, poleTop + iconSize * 0.22f)
                lineTo(poleX, poleTop + iconSize * 0.48f)
                close()
            }
            canvas.drawPath(flagPath, glyphFill)
        }

        val fm = textPaint.fontMetrics
        val textY = cy - (fm.ascent + fm.descent) / 2f
        canvas.drawText(label, contentStartX + iconSize + iconTextGap, textY, textPaint)
        return bitmap
    }

    /**
     * Единый слой остановок для карты (`LiveMap`, `MapLocationPicker`, `MapPinPicker`, `RouteDetails`, `Timetables`):
     * аккуратные белые кружки `#FFFFFF` с тёмным контрастным контуром `#0D1512`, масштабируемые по `zoom`.
     */
    fun createUnifiedStopCircleLayer(
        layerId: String,
        sourceId: String,
        minZoomLevel: Float? = null,
        emphasized: Boolean = false
    ): CircleLayer {
        val radiusExpr = if (emphasized) {
            Expression.interpolate(
                Expression.linear(),
                Expression.zoom(),
                Expression.stop(10.5, 4.0f),
                Expression.stop(13.0, 5.4f),
                Expression.stop(15.0, 6.6f),
                Expression.stop(17.0, 7.8f)
            )
        } else {
            Expression.interpolate(
                Expression.linear(),
                Expression.zoom(),
                Expression.stop(11.5, 2.8f),
                Expression.stop(13.5, 4.4f),
                Expression.stop(15.5, 5.8f),
                Expression.stop(17.0, 7.0f)
            )
        }
        val strokeExpr = if (emphasized) {
            Expression.interpolate(
                Expression.linear(),
                Expression.zoom(),
                Expression.stop(10.5, 2.0f),
                Expression.stop(14.5, 2.8f),
                Expression.stop(17.0, 3.2f)
            )
        } else {
            Expression.interpolate(
                Expression.linear(),
                Expression.zoom(),
                Expression.stop(11.5, 1.5f),
                Expression.stop(14.5, 2.2f),
                Expression.stop(17.0, 2.6f)
            )
        }

        return CircleLayer(layerId, sourceId).withProperties(
            PropertyFactory.circleRadius(radiusExpr),
            PropertyFactory.circleColor(STOP_FILL_HEX),
            PropertyFactory.circleOpacity(0.98f),
            PropertyFactory.circleStrokeColor(STOP_STROKE_HEX),
            PropertyFactory.circleStrokeWidth(strokeExpr)
        ).apply {
            if (minZoomLevel != null) {
                minZoom = minZoomLevel
            }
        }
    }

    /**
     * Слой подсветки выбранной остановки поверх единого белого стиля остановок.
     */
    fun createSelectedStopHaloLayer(
        layerId: String,
        sourceId: String,
        accentHex: String = "#34D399"
    ): CircleLayer = CircleLayer(layerId, sourceId).withProperties(
        PropertyFactory.circleRadius(14.0f),
        PropertyFactory.circleColor(accentHex),
        PropertyFactory.circleOpacity(0.30f)
    )

    fun createSelectedStopDotLayer(
        layerId: String,
        sourceId: String
    ): CircleLayer = CircleLayer(layerId, sourceId).withProperties(
        PropertyFactory.circleRadius(7.4f),
        PropertyFactory.circleColor(STOP_FILL_HEX),
        PropertyFactory.circleStrokeColor(STOP_STROKE_HEX),
        PropertyFactory.circleStrokeWidth(3.2f)
    )

    private fun contrastColorForBackground(bgColor: Int): Int {
        val r = Color.red(bgColor) / 255f
        val g = Color.green(bgColor) / 255f
        val b = Color.blue(bgColor) / 255f
        val isLightBg = (0.299f * r + 0.587f * g + 0.114f * b) > 0.52f
        return if (isLightBg) Color.parseColor("#0B1215") else Color.WHITE
    }

    /** Единый круглый маркер транспорта (иконка + номер линии) для экранов деталей и навигации. */
    fun createVehicleCircleBitmap(
        label: String,
        isTram: Boolean,
        isRail: Boolean = false,
        colorHex: String,
        density: Float = 2.5f
    ): Bitmap {
        val scale = (density / 2.5f).coerceIn(0.75f, 1.45f)
        val size = (88f * scale).toInt().coerceAtLeast(66)
        val cx = size / 2f
        val cy = size / 2f
        val radius = size / 2f - 5f * scale

        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val parsedBg = Color.parseColor(colorHex)
        val fgInt = contrastColorForBackground(parsedBg)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = parsedBg
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fgInt
            style = Paint.Style.STROKE
            strokeWidth = 5f * scale
        }
        canvas.drawCircle(cx, cy, radius, bgPaint)
        canvas.drawCircle(cx, cy, radius, borderPaint)

        val iconSize = 31f * scale
        drawTransitVectorIconOnCanvas(
            canvas = canvas,
            isTram = isTram,
            isRail = isRail,
            left = cx - iconSize / 2f,
            top = 13f * scale,
            sizePx = iconSize,
            tintColor = fgInt
        )

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fgInt
            textSize = (if (label.length >= 3) 22f else 25f) * scale
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(label, cx, size - 14.5f * scale, textPaint)
        return bitmap
    }

    /** Направленный треугольный указатель движения по контуру маркера транспорта (0° = север). */
    fun createVehicleDirectionPointerBitmap(
        colorHex: String,
        badgeDiameterBasePx: Float = 88f,
        density: Float = 2.5f
    ): Bitmap {
        val scale = (density / 2.5f).coerceIn(0.75f, 1.45f)
        val badgeRadius = (badgeDiameterBasePx * scale) / 2f - 5f * scale
        val arrowHeight = 19f * scale
        val arrowHalfWidth = 12.5f * scale
        val canvasSize = ((badgeRadius + arrowHeight + 6f * scale) * 2f).toInt().coerceAtLeast(96)
        val cx = canvasSize / 2f
        val cy = canvasSize / 2f

        val bitmap = Bitmap.createBitmap(canvasSize, canvasSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val parsedBg = Color.parseColor(colorHex)
        val strokeInt = contrastColorForBackground(parsedBg)

        val tipY = cy - badgeRadius - arrowHeight + 3f * scale
        val baseY = cy - badgeRadius + 4f * scale
        val path = Path().apply {
            moveTo(cx, tipY)
            lineTo(cx + arrowHalfWidth, baseY)
            lineTo(cx - arrowHalfWidth, baseY)
            close()
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = parsedBg
            style = Paint.Style.FILL
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = strokeInt
            style = Paint.Style.STROKE
            strokeWidth = 3.5f * scale
            strokeJoin = Paint.Join.ROUND
        }
        canvas.drawPath(path, fillPaint)
        canvas.drawPath(path, strokePaint)
        return bitmap
    }
}
