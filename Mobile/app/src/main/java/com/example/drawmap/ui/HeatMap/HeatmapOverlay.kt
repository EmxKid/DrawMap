package com.example.drawmap.ui.HeatMap

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Point
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import kotlin.math.roundToInt

class HeatmapOverlay(mapView: MapView) : Overlay() {
    private var points: List<HeatmapPoint> = emptyList()
    private val density = mapView.resources.displayMetrics.density
    private val screenPoint = Point()

    // Градиент от центра пятна к прозрачным краям. Цвет зависит от частоты посещений.
    private val heatPaints = Array(21) { index ->
        val intensity = index / 20f
        val color = if (intensity < 0.5f) {
            ColorUtils.blendARGB(Color.rgb(38, 196, 75), Color.rgb(255, 215, 0), intensity * 2f)
        } else {
            ColorUtils.blendARGB(Color.rgb(255, 215, 0), Color.rgb(237, 58, 45), (intensity - 0.5f) * 2f)
        }
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                0f, 0f, 1f,
                intArrayOf(
                    ColorUtils.setAlphaComponent(color, 205),
                    ColorUtils.setAlphaComponent(color, 115),
                    ColorUtils.setAlphaComponent(color, 0)
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
    }

    fun setPoints(points: List<HeatmapPoint>) {
        this.points = points.filter { it.intensity.isFinite() && it.intensity > 0f }
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow || points.isEmpty()) return

        val projection = mapView.projection
        // Ограничиваем прозрачность всего слоя, даже когда много пятен накладывается друг на друга.
        val layer = canvas.saveLayerAlpha(null, 150)
        for (point in points) {
            projection.toPixels(point.location, screenPoint)
            val x = screenPoint.x.toFloat()
            val y = screenPoint.y.toFloat()
            val intensity = point.intensity.coerceIn(0f, 1f)
            val radius = (10f + 12f * intensity) * density

            if (x + radius < 0 || x - radius > mapView.width ||
                y + radius < 0 || y - radius > mapView.height) continue

            val paint = heatPaints[(intensity * (heatPaints.size - 1)).roundToInt()]
            canvas.save()
            canvas.translate(x, y)
            canvas.scale(radius, radius)
            canvas.drawCircle(0f, 0f, 1f, paint)
            canvas.restore()
        }
        canvas.restoreToCount(layer)
    }
}

/**
 * Точка тепловой карты с относительной интенсивностью посещения (0..1).
 */
data class HeatmapPoint(
    val location: GeoPoint,
    val intensity: Float = 1.0f
) {
    companion object {
        fun fromFrequencies(points: List<Pair<GeoPoint, Float>>): List<HeatmapPoint> {
            val validPoints = points.filter { (_, frequency) -> frequency.isFinite() && frequency > 0f }
            val max = validPoints.maxOfOrNull { it.second } ?: return emptyList()
            val min = validPoints.minOf { it.second }

            return validPoints.map { (location, frequency) ->
                // При равной частоте нет выделяющихся горячих зон.
                val intensity = if (max == min) 0.15f else 0.15f + 0.85f * (frequency - min) / (max - min)
                HeatmapPoint(location, intensity)
            }
        }
    }
}
