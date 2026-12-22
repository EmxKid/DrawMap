package com.example.drawmap.data.repository.api

import com.example.drawmap.R
import com.example.drawmap.api.ApiClient
import com.example.drawmap.data.model.GalleryItem
import com.example.drawmap.data.repository.GalleryRepository
import java.util.Locale

class ApiGalleryRepository : GalleryRepository {
    override suspend fun getGalleryItems(): List<GalleryItem> =
        ApiClient.routeApiService.getRoutes().map { route ->
            val id = requireNotNull(route.id) { "Server returned a route without an ID" }
            GalleryItem(
                id = id,
                title = "Маршрут $id",
                subtitle = route.totalDistance?.let {
                    String.format(Locale.getDefault(), "%.2f км", it / 1000.0)
                } ?: "Маршрут",
                imageRes = R.drawable.ic_launcher_background
            )
        }
}