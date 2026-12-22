package com.example.drawmap.data.mapper

import android.os.Build
import androidx.annotation.RequiresApi
import com.example.drawmap.api.LocationDto
import com.example.drawmap.api.RouteDto
import com.example.drawmap.data.model.Route
import org.osmdroid.util.GeoPoint
import java.time.Duration
import java.time.Instant
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Mapper для преобразования между DTO и Domain моделями маршрутов
 */
object RouteMapper {
    @RequiresApi(Build.VERSION_CODES.O)
    fun RouteDto.toDomainModel(): Route {
        val geoPoints = locations?.map { 
            GeoPoint(it.latitude, it.longitude) 
        } ?: emptyList()
        
        // Используем расстояние из бэкенда или вычисляем локально
        val distance = totalDistance ?: calculateDistance(geoPoints)
        
        // Вычисляем длительность из startTime и endTime
        val duration = calculateDuration(startTime, endTime)
        
        return Route(
            id = id ?: "",
            title = "Route ${id?.take(8) ?: ""}",
            coordinates = geoPoints,
            photoUris = emptyList(), // TODO: конвертировать photos из DTO
            distanceMeters = distance,
            durationSeconds = duration
        )
    }

    fun Route.toDto(): RouteDto {
        val locationDtos = coordinates.mapIndexed { index, point ->
            LocationDto(
                id = null,
                latitude = point.latitude,
                longitude = point.longitude,
                timestamp = formatTimestamp(pointTimestampsMillis.getOrNull(index) ?: startedAtMillis),
                photo = null,
                routeId = id
            )
        }
        
        return RouteDto(
            id = id.takeIf { it.isNotEmpty() },
            totalDistance = distanceMeters,
            startTime = formatTimestamp(startedAtMillis),
            endTime = formatTimestamp(endedAtMillis),
            locations = locationDtos
        )
    }

    private fun formatTimestamp(timestamp: Long?): String? {
        if (timestamp == null) return null
        val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        format.timeZone = TimeZone.getTimeZone("UTC")
        return format.format(Date(timestamp))
    }

    private fun calculateDistance(points: List<GeoPoint>): Double {
        var sum = 0.0
        for (i in 0 until points.size - 1) {
            sum += points[i].distanceToAsDouble(points[i + 1])
        }
        return sum
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun calculateDuration(startTime: String?, endTime: String?): Long? {
        if (startTime == null || endTime == null) return null
        
        return try {
            val start = Instant.parse(startTime)
            val end = Instant.parse(endTime)
            Duration.between(start, end).seconds
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}
