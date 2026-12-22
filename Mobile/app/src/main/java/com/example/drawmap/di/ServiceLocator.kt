package com.example.drawmap.di

import android.content.Context
import com.example.drawmap.R
import com.example.drawmap.data.model.GalleryItem
import com.example.drawmap.data.model.Route
import com.example.drawmap.data.repository.GalleryRepository
import com.example.drawmap.data.repository.HeatmapRepository
import com.example.drawmap.data.repository.RouteRepository
import com.example.drawmap.data.repository.LocalRouteStore
import com.example.drawmap.data.repository.api.ApiHeatmapRepository
import com.example.drawmap.data.repository.api.ApiGalleryRepository
import com.example.drawmap.data.repository.api.ApiRouteRepository
import com.example.drawmap.data.repository.mock.MockGalleryRepository
import com.example.drawmap.data.repository.mock.MockHeatmapRepository
import com.example.drawmap.data.repository.mock.MockRouteRepository
import com.example.drawmap.ui.HeatMap.HeatmapPoint
import kotlinx.coroutines.CancellationException
import org.osmdroid.util.GeoPoint
import java.util.Locale
import kotlin.math.round

object ServiceLocator {
    private lateinit var localRoutes: LocalRouteStore

    fun initialize(context: Context) {
        localRoutes = LocalRouteStore(context.applicationContext)
    }

    // ========== API репозитории ==========
    
    private val apiGalleryRepository: GalleryRepository by lazy { ApiGalleryRepository() }

    private val apiRouteRepository: ApiRouteRepository by lazy {
        ApiRouteRepository() 
    }
    
    private val apiHeatmapRepository: HeatmapRepository by lazy { 
        ApiHeatmapRepository() 
    }

    // ========== Mock репозитории ==========
    
    private val mockRouteRepository: RouteRepository by lazy { 
        MockRouteRepository() 
    }
    
    private val mockHeatmapRepository: HeatmapRepository by lazy { 
        MockHeatmapRepository() 
    }
    
    private val mockGalleryRepository: GalleryRepository by lazy { 
        MockGalleryRepository() 
    }

    // ========== Публичные методы доступа ==========

    /**
     * Возвращает репозиторий маршрутов в зависимости от режима
     */
    fun provideRouteRepository(): RouteRepository = object : RouteRepository {
        private val source get() = if (AppModeManager.isOnline()) apiRouteRepository else mockRouteRepository

        override suspend fun getRouteIdsForUser(userId: String): List<String> {
            return (localRoutes.getRoutes().map { it.id } + source.getRouteIdsForUser(userId)).distinct()
        }

        override suspend fun getRouteById(id: String): Route? {
            return localRoutes.getRoute(id) ?: source.getRouteById(id)
        }
    }

    suspend fun saveRecordedRoute(route: Route) {
        localRoutes.save(route)
        if (AppModeManager.isOnline()) {
            try {
                val serverId = apiRouteRepository.uploadRecordedRoute(route)
                localRoutes.save(route.copy(id = serverId), previousId = route.id)
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                // Локальная копия уже сохранена и доступна в галерее.
            }
        }
    }
    
    /**
     * Возвращает репозиторий тепловой карты в зависимости от режима
     */
    fun provideHeatmapRepository(): HeatmapRepository = object : HeatmapRepository {
        override suspend fun getHeatmapData(): List<HeatmapPoint> {
            val savedRoutes = localRoutes.getRoutes()
            val localPoints = buildLocalHeatmap(savedRoutes)
            if (!AppModeManager.isOnline()) {
                return localPoints.ifEmpty { mockHeatmapRepository.getHeatmapData() }
            }

            return try {
                val serverPoints = apiHeatmapRepository.getHeatmapData()
                val unsyncedPoints = buildLocalHeatmap(savedRoutes.filter { it.id.startsWith("local-") })
                serverPoints + unsyncedPoints
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                if (localPoints.isEmpty()) throw exception
                localPoints
            }
        }
    }

    private fun buildLocalHeatmap(routes: List<Route>): List<HeatmapPoint> {
        val frequencies = routes.flatMap { it.coordinates }
            .filter { it.latitude in -85.05112878..85.05112878 && it.longitude in -180.0..180.0 }
            .groupingBy {
                round(it.latitude * 10_000) / 10_000 to round(it.longitude * 10_000) / 10_000
            }
            .eachCount()
        return HeatmapPoint.fromFrequencies(frequencies.map { (coordinate, count) ->
            GeoPoint(coordinate.first, coordinate.second) to count.toFloat()
        })
    }
    
    /**
     * Возвращает репозиторий галереи
     * Использует API при подключении к серверу
     */
    fun provideGalleryRepository(): GalleryRepository = object : GalleryRepository {
        override suspend fun getGalleryItems(): List<GalleryItem> {
            val recorded = localRoutes.getRoutes().map { route ->
                GalleryItem(
                    id = route.id,
                    title = route.title,
                    subtitle = String.format(Locale.getDefault(), "%.2f км", (route.distanceMeters ?: 0.0) / 1000),
                    imageRes = R.drawable.gallery_preview_placeholder
                )
            }
            val source = if (AppModeManager.isOnline()) apiGalleryRepository else mockGalleryRepository
            val existing = try {
                source.getGalleryItems()
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                if (recorded.isEmpty()) throw exception
                emptyList()
            }
            return (recorded + existing).distinctBy { it.id }
        }
    }
    
    // ========== Устаревшие свойства (для обратной совместимости) ==========
    
    /**
     * @deprecated Используйте provideRouteRepository() вместо прямого доступа
     */
    @Deprecated(
        message = "Use provideRouteRepository() instead",
        replaceWith = ReplaceWith("provideRouteRepository()")
    )
    val routeRepository: RouteRepository
        get() = provideRouteRepository()
    
    /**
     * @deprecated Используйте provideHeatmapRepository() вместо прямого доступа
     */
    @Deprecated(
        message = "Use provideHeatmapRepository() instead",
        replaceWith = ReplaceWith("provideHeatmapRepository()")
    )
    val heatmapRepository: HeatmapRepository
        get() = provideHeatmapRepository()
    
    /**
     * @deprecated Используйте provideGalleryRepository() вместо прямого доступа
     */
    @Deprecated(
        message = "Use provideGalleryRepository() instead",
        replaceWith = ReplaceWith("provideGalleryRepository()")
    )
    val galleryRepository: GalleryRepository
        get() = provideGalleryRepository()
    
    // ========== Утилитарные методы ==========
    
    /**
     * Очистить все кеши (если они есть в репозиториях)
     */
    fun clearCaches() {
        // TODO: Добавить очистку кешей в репозиториях при необходимости
    }
}
