package com.example.drawmap.viewModel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.drawmap.data.model.Route
import com.example.drawmap.di.ServiceLocator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.osmdroid.util.GeoPoint
import java.text.DateFormat
import java.util.Date
import java.util.UUID

/**
 * ViewModel для главного экрана с картой
 * Управляет состоянием записи маршрута и режимом повтора
 */
class HomeViewModel : ViewModel() {

    // Состояние записи маршрута
    private val _recordingState = MutableStateFlow<RecordingState>(RecordingState.Idle)
    val recordingState: StateFlow<RecordingState> = _recordingState.asStateFlow()
    
    private val recordedPoints = mutableListOf<GeoPoint>()
    private val pointTimestamps = mutableListOf<Long>()
    private var startedAt = 0L
    private var recordingId = ""

    private val _recordedPath = MutableStateFlow<List<GeoPoint>>(emptyList())
    val recordedPath = _recordedPath.asStateFlow()

    private val _recordingMessages = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val recordingMessages = _recordingMessages.asSharedFlow()

    // Режим повтора маршрута
    private val _repeatRoute = MutableStateFlow<Route?>(null)
    val repeatRoute: StateFlow<Route?> = _repeatRoute.asStateFlow()

    private val _isRepeatMode = MutableStateFlow(false)
    val isRepeatMode: StateFlow<Boolean> = _isRepeatMode.asStateFlow()

    // Текущее местоположение пользователя
    private val _userLocation = MutableStateFlow<GeoPoint?>(null)
    val userLocation: StateFlow<GeoPoint?> = _userLocation.asStateFlow()

    /**
     * Подготовить экран для повтора маршрута
     */
    fun prepareForRepeat(route: Route) {
        _repeatRoute.value = route
        _isRepeatMode.value = true
    }

    /**
     * Сброс режима повтора
     */
    fun clearRepeat() {
        _repeatRoute.value = null
        _isRepeatMode.value = false
    }

    /**
     * Запуск записи маршрута
     */
    fun startRecording() {
        if (_recordingState.value is RecordingState.Idle || _recordingState.value is RecordingState.Completed) {
            recordedPoints.clear()
            pointTimestamps.clear()
            _recordedPath.value = emptyList()
            startedAt = System.currentTimeMillis()
            recordingId = "local-${UUID.randomUUID()}"
            _recordingState.value = RecordingState.Recording
        }
    }
    
    /**
     * Запуск записи маршрута (старый API для совместимости)
     */
    fun onStartRecordingClick(onStart: () -> Unit) {
        if (_recordingState.value is RecordingState.Idle || _recordingState.value is RecordingState.Completed) {
            startRecording()
            onStart()
        }
    }
    
    /**
     * Пауза записи маршрута
     */
    fun pauseRecording() {
        if (_recordingState.value is RecordingState.Recording) {
            _recordingState.value = RecordingState.Paused(recordedPoints.size)
        }
    }
    
    /**
     * Возобновление записи маршрута
     */
    fun resumeRecording() {
        if (_recordingState.value is RecordingState.Paused) {
            _recordingState.value = RecordingState.Recording
        }
    }

    /**
     * Остановка записи маршрута
     */
    fun stopRecording(): List<GeoPoint> {
        val points = recordedPoints.toList()
        _recordingState.value = RecordingState.Completed(points.size)
        recordedPoints.clear()
        pointTimestamps.clear()
        return points
    }

    fun finishRecording() {
        if (_recordingState.value !is RecordingState.Recording &&
            _recordingState.value !is RecordingState.Paused) return

        if (recordedPoints.size < 2) {
            recordedPoints.clear()
            pointTimestamps.clear()
            _recordedPath.value = emptyList()
            _recordingState.value = RecordingState.Idle
            _recordingMessages.tryEmit("Недостаточно GPS-точек для сохранения маршрута")
            return
        }

        val points = recordedPoints.toList()
        val endedAt = System.currentTimeMillis()
        val route = Route(
            id = recordingId,
            title = "Маршрут ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(startedAt))}",
            coordinates = points,
            durationSeconds = (endedAt - startedAt).coerceAtLeast(0) / 1000,
            distanceMeters = points.zipWithNext().sumOf { (from, to) -> from.distanceToAsDouble(to) },
            startedAtMillis = startedAt,
            endedAtMillis = endedAt,
            pointTimestampsMillis = pointTimestamps.toList()
        )

        _recordingState.value = RecordingState.Saving
        viewModelScope.launch {
            try {
                ServiceLocator.saveRecordedRoute(route)
                stopRecording()
                _recordingMessages.emit("Маршрут сохранён в галерее")
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                _recordingState.value = RecordingState.Paused(recordedPoints.size)
                _recordingMessages.emit("Не удалось сохранить маршрут. Попробуйте ещё раз")
            }
        }
    }

    /**
     * Добавление точки в записываемый маршрут
     */
    fun addPoint(point: GeoPoint, timestamp: Long = System.currentTimeMillis()) {
        if (_recordingState.value is RecordingState.Recording) {
            if (recordedPoints.lastOrNull()?.distanceToAsDouble(point)?.let { it < 3.0 } == true) return
            recordedPoints.add(point)
            pointTimestamps.add(timestamp)
            _recordedPath.value = recordedPoints.toList()
        }
    }
    
    /**
     * Добавление точки по координатам
     */
    fun addPoint(latitude: Double, longitude: Double) {
        addPoint(GeoPoint(latitude, longitude))
    }

    /**
     * Обновление текущего местоположения пользователя
     */
    fun updateUserLocation(latitude: Double, longitude: Double) {
        _userLocation.value = GeoPoint(latitude, longitude)
    }
    
    /**
     * Обновление местоположения из GeoPoint
     */
    fun updateUserLocation(location: GeoPoint) {
        _userLocation.value = location
    }

    /**
     * Получить количество записанных точек
     */
    fun getRecordedPointsCount(): Int = recordedPoints.size
    
    /**
     * Проверить, идет ли запись
     */
    fun isRecordingActive(): Boolean = _recordingState.value is RecordingState.Recording

    /**
     * Состояния записи маршрута
     */
    sealed class RecordingState {
        object Idle : RecordingState()
        object Recording : RecordingState()
        object Saving : RecordingState()
        data class Paused(val pointsRecorded: Int) : RecordingState()
        data class Completed(val totalPoints: Int) : RecordingState()
    }
}
