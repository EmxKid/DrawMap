package com.example.drawmap

import com.example.drawmap.api.HeatMapDto
import com.example.drawmap.ui.HeatMap.HeatmapPoint
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.osmdroid.util.GeoPoint

class HeatmapDataTest {
    @Test
    fun fractionalVisitFrequencyDeserializes() {
        val dto = Gson().fromJson(
            """{"visitFrequency":0.54644805,"location":{"latitude":56.5,"longitude":84.9}}""",
            HeatMapDto::class.java
        )

        assertEquals(0.54644805f, dto.visitFrequency, 0.000001f)
    }

    @Test
    fun equalFrequenciesRemainVisibleWithoutFalseHotspots() {
        val points = HeatmapPoint.fromFrequencies(
            listOf(GeoPoint(56.5, 84.9) to 0.5f, GeoPoint(56.6, 85.0) to 0.5f)
        )

        assertEquals(2, points.size)
        assertTrue(points.all { it.intensity > 0f && it.intensity < 0.5f })
    }

    @Test
    fun differentFrequenciesMapToIncreasingIntensity() {
        val points = HeatmapPoint.fromFrequencies(
            listOf(GeoPoint(56.5, 84.9) to 0.5f, GeoPoint(56.6, 85.0) to 2f)
        )

        assertTrue(points.first().intensity < points.last().intensity)
        assertEquals(1f, points.last().intensity, 0.000001f)
    }
}
