package com.example.drawmap.data.repository.api

import com.example.drawmap.api.ApiClient
import com.example.drawmap.data.common.Result
import com.example.drawmap.data.repository.HeatmapRepository
import com.example.drawmap.ui.HeatMap.HeatmapPoint
import org.osmdroid.util.GeoPoint

class ApiHeatmapRepository : HeatmapRepository {
    
    private val apiService = ApiClient.heatMapApiService

    override suspend fun getHeatmapData(): List<HeatmapPoint> {
        val points = apiService.getHeatMap().filter { dto ->
            dto.location.latitude in -85.05112878..85.05112878 &&
                dto.location.longitude in -180.0..180.0
        }
        return HeatmapPoint.fromFrequencies(points.map { dto ->
            GeoPoint(dto.location.latitude, dto.location.longitude) to dto.visitFrequency
        })
    }

    suspend fun getHeatmapDataResult(): Result<List<HeatmapPoint>> {
        return Result.suspendRunCatching { getHeatmapData() }
    }
}
