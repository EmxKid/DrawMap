package com.example.drawmap.data.repository

import com.example.drawmap.ui.HeatMap.HeatmapPoint

interface HeatmapRepository {
    suspend fun getHeatmapData(): List<HeatmapPoint>
}
