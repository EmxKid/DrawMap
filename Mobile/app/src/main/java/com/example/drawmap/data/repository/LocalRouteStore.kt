package com.example.drawmap.data.repository

import android.content.Context
import com.example.drawmap.data.model.Route
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.osmdroid.util.GeoPoint

class LocalRouteStore(context: Context) {
    private val preferences = context.getSharedPreferences("recorded_routes", Context.MODE_PRIVATE)
    private val gson = Gson()

    suspend fun save(route: Route, previousId: String? = null) = withContext(Dispatchers.IO) {
        val stored = StoredRoute(
            route.id,
            route.title,
            route.coordinates.map { Point(it.latitude, it.longitude) },
            route.durationSeconds,
            route.distanceMeters,
            route.startedAtMillis,
            route.endedAtMillis,
            route.pointTimestampsMillis
        )
        val edit = preferences.edit().putString(route.id, gson.toJson(stored))
        if (previousId != null && previousId != route.id) edit.remove(previousId)
        check(edit.commit()) { "Не удалось сохранить маршрут на устройстве" }
    }

    suspend fun getRoute(id: String): Route? = withContext(Dispatchers.IO) {
        preferences.getString(id, null)?.let(::decode)
    }

    suspend fun getRoutes(): List<Route> = withContext(Dispatchers.IO) {
        preferences.all.values.filterIsInstance<String>()
            .mapNotNull(::decode)
            .sortedByDescending { it.startedAtMillis }
    }

    private fun decode(json: String): Route? = try {
        val stored = gson.fromJson(json, StoredRoute::class.java)
        Route(
            id = stored.id,
            title = stored.title,
            coordinates = stored.points.map { GeoPoint(it.latitude, it.longitude) },
            durationSeconds = stored.duration,
            distanceMeters = stored.distance,
            startedAtMillis = stored.startedAt,
            endedAtMillis = stored.endedAt,
            pointTimestampsMillis = stored.timestamps
        )
    } catch (exception: Exception) {
        null
    }

    private data class Point(val latitude: Double, val longitude: Double)

    private data class StoredRoute(
        val id: String,
        val title: String,
        val points: List<Point>,
        val duration: Long?,
        val distance: Double?,
        val startedAt: Long?,
        val endedAt: Long?,
        val timestamps: List<Long>
    )
}
