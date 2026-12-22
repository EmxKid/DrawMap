package com.example.drawmap.ui.home

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Looper
import android.preference.PreferenceManager
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.example.drawmap.R
import com.example.drawmap.data.model.Route
import com.example.drawmap.di.AppModeManager
import com.example.drawmap.di.ServiceLocator
import com.example.drawmap.ui.components.BottomNavBar
import com.example.drawmap.ui.navigation.Navigator
import com.example.drawmap.utils.RouteBuilder
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.material.card.MaterialCardView
import com.google.android.material.floatingactionbutton.FloatingActionButton
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import androidx.core.graphics.createBitmap
import androidx.core.graphics.toColorInt
import com.example.drawmap.ui.base.BaseActivity
import com.example.drawmap.ui.base.UiConstants
import com.example.drawmap.utils.NetworkConnectivityChecker
import androidx.core.view.isVisible
import com.example.drawmap.config.AppConfig
import com.example.drawmap.viewModel.HomeViewModel
import com.example.drawmap.viewModel.HomeViewModel.RecordingState
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job

class HomeActivity : BaseActivity() {

    private lateinit var viewModel: HomeViewModel
    private lateinit var navigator: Navigator
    private lateinit var mapView: MapView
    private lateinit var bottomNavBar: BottomNavBar
    private lateinit var fabMyLocation: FloatingActionButton
    private lateinit var fabStartRecording: FloatingActionButton
    private lateinit var fabStopRecording: FloatingActionButton
    private lateinit var recordingStatus: TextView
    private lateinit var permissionOverlay: FrameLayout
    private lateinit var btnRequestLocation: Button
    private lateinit var connectionStatusCard: MaterialCardView
    private lateinit var connectionStatusText: TextView

    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private var locationCancellationToken = CancellationTokenSource()
    private lateinit var myLocationOverlay: MyLocationNewOverlay
    private lateinit var recordedPolyline: Polyline
    private var recordingLocationCallback: LocationCallback? = null
    private var isScreenResumed = false
    private val recordingBackCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            showMessage("Сначала завершите запись маршрута")
        }
    }

    private var ghostOverlays = mutableListOf<Any>()
    
    // Job для автоматического скрытия плашки статуса
    private var hideStatusJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(R.layout.activity_home)

        viewModel = ViewModelProvider(this)[HomeViewModel::class.java]
        navigator = Navigator(this)
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)

        initViews()

        setupMap()
        setupNavigation()
        setupButtons()
        setupLocationPermission()
        observeRecording()
        onBackPressedDispatcher.addCallback(this, recordingBackCallback)
        setupConnectionStatusObserver()

        handleIntent(intent)
    }

    private fun initViews() {
        mapView = findViewById(R.id.mapView)
        bottomNavBar = findViewById(R.id.bottomNavBar)
        fabMyLocation = findViewById(R.id.fabMyLocation)
        fabStartRecording = findViewById(R.id.fabStartRecording)
        fabStopRecording = findViewById(R.id.fabStopRecording)
        recordingStatus = findViewById(R.id.recordingStatus)
        permissionOverlay = findViewById(R.id.locationPermissionOverlay)
        btnRequestLocation = findViewById(R.id.btnRequestLocation)
        connectionStatusCard = findViewById(R.id.connectionStatusCard)
        connectionStatusText = findViewById(R.id.connectionStatusText)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        intent?.let { handleIntent(it) }
    }

    private fun handleIntent(intent: Intent) {
        val repeatId = intent.getStringExtra("repeat_route_id")

        findViewById<View>(R.id.tvOffline).let { placeholder ->
            placeholder.visibility = if (NetworkConnectivityChecker.hasInternetConnection(this)) View.GONE else View.VISIBLE
        }

        if (!repeatId.isNullOrEmpty()) {
            lifecycleScope.launch {
                val route = ServiceLocator.provideRouteRepository().getRouteById(repeatId)
                if (route != null) {
                    clearGhostOverlays()
                    applyGhostRoute(route)
                    viewModel.prepareForRepeat(route)
                    showMessage("Наложен призрачный маршрут: ${route.title}")
                } else {
                    showError("Не найден маршрут для повтора")
                }
            }
        }
    }

    private fun setupMap() {
        mapView.apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(15.0)

            myLocationOverlay = MyLocationNewOverlay(mapView)
            val directionArrow = ContextCompat.getDrawable(this@HomeActivity, R.drawable.ic_marker_blue)
            if (directionArrow != null) {
                val bitmap = drawableToBitmap(directionArrow)
                val personBitmap = android.graphics.BitmapFactory.decodeResource(
                    resources,
                    org.osmdroid.library.R.drawable.person
                )
                // Первый параметр - иконка при движении, второй - статичная иконка
                myLocationOverlay.setDirectionArrow(bitmap, bitmap)
            }
            overlays.add(myLocationOverlay)
            recordedPolyline = Polyline(mapView).apply {
                outlinePaint.color = "#1956B3".toColorInt()
                outlinePaint.strokeWidth = UiConstants.Map.ROUTE_LINE_WIDTH
                outlinePaint.isAntiAlias = true
            }
            overlays.add(recordedPolyline)
            controller.setCenter(AppConfig.GeoPosition.DEFAULT_GEO_POSITION)
        }
    }

    private fun applyGhostRoute(route: Route) {
        val points = route.coordinates
        if (points.isEmpty()) return

        val routePolyline = Polyline(mapView).apply {
            setPoints(points)
            outlinePaint.color = UiConstants.Colors.GHOST_ROUTE_COLOR.toColorInt()
            outlinePaint.strokeWidth = 8f
            outlinePaint.isAntiAlias = true
        }
        mapView.overlays.add(routePolyline)
        ghostOverlays.add(routePolyline)

        val startMarker = Marker(mapView).apply {
            position = points.first()
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            title = "🚩 Старт: ${route.title}"
            val greenMarker = ContextCompat.getDrawable(this@HomeActivity, R.drawable.ic_marker_green)
            if (greenMarker != null) {
                icon = greenMarker
            }
            setInfoWindow(null)
        }
        mapView.overlays.add(startMarker)
        ghostOverlays.add(startMarker)

        requestCurrentLocation { userLocation ->
            drawPathToStart(userLocation, points.first())
        }

        mapView.invalidate()
    }

    private fun drawPathToStart(from: GeoPoint, to: GeoPoint) {
        RouteBuilder.buildRouteAlongRoads(from, to) { routePoints ->
            if (routePoints != null && routePoints.isNotEmpty()) {
                val pathPolyline = Polyline(mapView).apply {
                    setPoints(routePoints)
                    outlinePaint.apply {
                        color = UiConstants.Colors.PATH_TO_START_COLOR.toColorInt()
                        strokeWidth = 8f
                        isAntiAlias = true
                        pathEffect = DashPathEffect(floatArrayOf(30f, 15f), 0f)
                        alpha = 255
                    }
                }
                mapView.overlays.add(pathPolyline)
                ghostOverlays.add(pathPolyline)
            } else {
                val pathPoints = listOf(from, to)
                val pathPolyline = Polyline(mapView).apply {
                    setPoints(pathPoints)
                    outlinePaint.apply {
                        color = UiConstants.Colors.PATH_TO_START_COLOR.toColorInt()
                        strokeWidth = 8f
                        isAntiAlias = true
                        pathEffect = DashPathEffect(floatArrayOf(30f, 15f), 0f)
                        alpha = 255
                    }
                }
                mapView.overlays.add(pathPolyline)
                ghostOverlays.add(pathPolyline)
            }
            mapView.invalidate()
        }
    }

    private fun clearGhostOverlays() {
        ghostOverlays.forEach { overlay ->
            mapView.overlays.remove(overlay)
        }
        ghostOverlays.clear()
    }

    private fun setupNavigation() {
        bottomNavBar.setSelectedItem(R.id.nav_home)
        bottomNavBar.onItemSelected { itemId ->
            if (itemId != R.id.nav_home && recordingSessionOpen()) {
                showMessage("Сначала завершите запись маршрута")
                return@onItemSelected false
            }
            when (itemId) {
                R.id.nav_home -> true
                R.id.nav_gallery -> {
                    navigator.navigateTo(Navigator.SCREEN_GALLERY)
                    true
                }
                R.id.nav_heatmap -> {
                    navigator.navigateTo(Navigator.SCREEN_HEATMAP)
                    true
                }
                else -> false
            }
        }
    }

    private fun setupButtons() {
        fabMyLocation.setOnClickListener {
            requestCurrentLocation { geoPoint ->
                mapView.controller.animateTo(geoPoint, 15.0, 500)
                showMessage("📍 Центрируем на вас")
            }
        }

        fabStartRecording.setOnClickListener {
            if (permissionHelper.hasPermissions(UiConstants.Permissions.LOCATION_PERMISSIONS)) {
                when (viewModel.recordingState.value) {
                    RecordingState.Recording -> viewModel.pauseRecording()
                    is RecordingState.Paused -> viewModel.resumeRecording()
                    RecordingState.Idle, is RecordingState.Completed -> viewModel.startRecording()
                    RecordingState.Saving -> Unit
                }
            } else {
                showPermissionOverlay()
                showMessage("🔓 Сначала разрешите доступ к локации")
            }
        }
        fabStopRecording.setOnClickListener {
            stopRecordingLocationUpdates()
            viewModel.finishRecording()
        }
    }

    private fun recordingSessionOpen(): Boolean {
        return when (viewModel.recordingState.value) {
            RecordingState.Recording, is RecordingState.Paused, RecordingState.Saving -> true
            else -> false
        }
    }

    private fun observeRecording() {
        lifecycleScope.launch {
            viewModel.recordingState.collect(::renderRecordingState)
        }
        lifecycleScope.launch {
            viewModel.recordedPath.collect { points ->
                recordedPolyline.setPoints(points)
                mapView.invalidate()
            }
        }
        lifecycleScope.launch {
            viewModel.recordingMessages.collect { showMessage(it) }
        }
    }

    private fun renderRecordingState(state: RecordingState) {
        val active = state is RecordingState.Recording
        val paused = state is RecordingState.Paused
        val saving = state is RecordingState.Saving
        val sessionOpen = active || paused || saving

        recordingBackCallback.isEnabled = sessionOpen
        fabStartRecording.isVisible = !permissionOverlay.isVisible || sessionOpen
        fabStopRecording.isVisible = sessionOpen
        fabStartRecording.isEnabled = !saving
        fabStopRecording.isEnabled = !saving
        recordingStatus.isVisible = sessionOpen
        recordingStatus.text = when {
            active -> getString(R.string.recording_in_progress)
            paused -> getString(R.string.recording_paused)
            saving -> getString(R.string.recording_saving)
            else -> ""
        }

        val icon = when {
            active -> R.drawable.ic_record_pause
            paused -> R.drawable.ic_record_resume
            saving -> R.drawable.ic_record_stop
            else -> R.drawable.ic_record_start
        }
        fabStartRecording.setImageResource(icon)
        fabStartRecording.backgroundTintList = ColorStateList.valueOf(
            getColor(if (sessionOpen) R.color.theme1 else R.color.record_button)
        )
        fabStartRecording.imageTintList = ColorStateList.valueOf(
            getColor(if (sessionOpen) R.color.theme2 else R.color.white)
        )
        fabStartRecording.contentDescription = getString(when {
            active -> R.string.desc_pause_route
            paused -> R.string.desc_resume_route
            saving -> R.string.recording_saving
            else -> R.string.desc_start_route
        })

        if (active && isScreenResumed) startRecordingLocationUpdates()
        else stopRecordingLocationUpdates()
    }

    private fun startRecordingLocationUpdates() {
        if (recordingLocationCallback != null) return
        if (!permissionHelper.hasPermissions(UiConstants.Permissions.LOCATION_PERMISSIONS)) {
            viewModel.pauseRecording()
            showPermissionOverlay()
            return
        }

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2000L)
            .setMinUpdateIntervalMillis(1000L)
            .setMaxUpdateAgeMillis(0L)
            .setMinUpdateDistanceMeters(3f)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                if (recordingLocationCallback !== this) return
                result.locations.forEach { location ->
                    val point = GeoPoint(location.latitude, location.longitude)
                    viewModel.updateUserLocation(point)
                    viewModel.addPoint(point, location.time)
                }
            }
        }
        recordingLocationCallback = callback
        try {
            fusedLocationClient.requestLocationUpdates(request, callback, Looper.getMainLooper())
                .addOnFailureListener {
                    if (recordingLocationCallback === callback) {
                        stopRecordingLocationUpdates()
                        viewModel.pauseRecording()
                        showError("Не удалось запустить получение GPS-точек")
                    }
                }
        } catch (exception: SecurityException) {
            stopRecordingLocationUpdates()
            viewModel.pauseRecording()
            showPermissionOverlay()
        }
    }

    private fun stopRecordingLocationUpdates() {
        val callback = recordingLocationCallback ?: return
        recordingLocationCallback = null
        fusedLocationClient.removeLocationUpdates(callback)
    }

    private fun setupLocationPermission() {
        if (permissionHelper.hasPermissions(UiConstants.Permissions.LOCATION_PERMISSIONS)) {
            hidePermissionOverlay()
            enableMapControls(true)
            myLocationOverlay.enableMyLocation()
            myLocationOverlay.enableFollowLocation()
            requestCurrentLocation { geoPoint ->
                centerMapOnUser(geoPoint)
            }
        } else {
            showPermissionOverlay()
            enableMapControls(false)
            myLocationOverlay.disableMyLocation()
            myLocationOverlay.disableFollowLocation()
        }

        btnRequestLocation.setOnClickListener {
            requestLocationPermission()
        }
    }

    private fun requestLocationPermission() {
        permissionHelper.requestLocationPermissions(
            onGranted = {
                onGrantedLocationPermission()
            },
            onDenied = { _ ->
                onDeniedLocationPermission()
            }
        )
    }

    private fun onGrantedLocationPermission() {
        showMessage("🎉 Доступ к локации разрешён")
        hidePermissionOverlay()
        enableMapControls(true)
        myLocationOverlay.enableMyLocation()
        myLocationOverlay.enableFollowLocation()
        requestCurrentLocation { geoPoint ->
            centerMapOnUser(geoPoint)
        }
    }

    private fun onDeniedLocationPermission() {
        showError("⚠️ Без доступа к локации карта не сможет показать ваше местоположение")
    }

    private fun requestCurrentLocation(onLocationReceived: (GeoPoint) -> Unit) {
        if (!permissionHelper.hasPermissions(UiConstants.Permissions.LOCATION_PERMISSIONS)) {
            showPermissionOverlay()
            return
        }

        try {
            fusedLocationClient.getCurrentLocation(
                Priority.PRIORITY_HIGH_ACCURACY,
                locationCancellationToken.token
            ).addOnSuccessListener { location ->
                if (location != null) {
                    val geoPoint = GeoPoint(location.latitude, location.longitude)
                    viewModel.updateUserLocation(location.latitude, location.longitude)
                    onLocationReceived(geoPoint)
                } else {
                    showMessage("📡 Не удалось получить локацию")
                }
            }.addOnFailureListener {
                showError("❌ Ошибка получения локации")
            }
        } catch (e: SecurityException) {
            showPermissionOverlay()
        }
    }

    private fun centerMapOnUser(geoPoint: GeoPoint) {
        mapView.controller.animateTo(geoPoint, 15.0, 500)
        mapView.invalidate()
    }

    private fun showPermissionOverlay() {
        permissionOverlay.visibility = FrameLayout.VISIBLE
        fabMyLocation.visibility = FloatingActionButton.GONE
        renderRecordingState(viewModel.recordingState.value)
    }

    private fun hidePermissionOverlay() {
        permissionOverlay.visibility = FrameLayout.GONE
        fabMyLocation.visibility = FloatingActionButton.VISIBLE
        renderRecordingState(viewModel.recordingState.value)
    }

    private fun enableMapControls(enabled: Boolean) {
        mapView.isClickable = enabled
        mapView.setMultiTouchControls(enabled)
    }

    override fun onResume() {
        super.onResume()
        isScreenResumed = true
        mapView.onResume()
        myLocationOverlay.onResume()

        if (permissionHelper.hasPermissions(UiConstants.Permissions.LOCATION_PERMISSIONS) &&
            permissionOverlay.isVisible) {
            hidePermissionOverlay()
            enableMapControls(true)
            myLocationOverlay.enableMyLocation()
            myLocationOverlay.enableFollowLocation()
            requestCurrentLocation { geoPoint ->
                centerMapOnUser(geoPoint)
            }
        }
        renderRecordingState(viewModel.recordingState.value)
    }

    override fun onPause() {
        isScreenResumed = false
        stopRecordingLocationUpdates()
        super.onPause()
        myLocationOverlay.onPause()
        mapView.onPause()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) viewModel.pauseRecording()
    }

    override fun onDestroy() {
        stopRecordingLocationUpdates()
        super.onDestroy()
        hideStatusJob?.cancel()
        locationCancellationToken.cancel()
        Configuration.getInstance().save(
            this,
            PreferenceManager.getDefaultSharedPreferences(this)
        )
    }

    private fun drawableToBitmap(drawable: Drawable): Bitmap {
        val bitmap = createBitmap(drawable.intrinsicWidth, drawable.intrinsicHeight)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }
    private fun setupConnectionStatusObserver() {
        lifecycleScope.launch {
            AppModeManager.isOnlineMode.collect { isOnline ->
                hideStatusJob?.cancel()
                
                // Показываем плашку с текстом статуса
                connectionStatusCard.visibility = View.VISIBLE
                if(isOnline){
                    connectionStatusText.text = "✓ Подключено к серверу"
                    connectionStatusCard.setCardBackgroundColor(ContextCompat.getColor(this@HomeActivity, R.color.status_success))
                    connectionStatusText.setTextColor(ContextCompat.getColor(this@HomeActivity, R.color.theme2))
                }
                else {
                    connectionStatusText.text = "⚠ ${AppModeManager.getStatusMessage()}"
                    connectionStatusCard.setCardBackgroundColor(ContextCompat.getColor(this@HomeActivity, R.color.status_warning))
                    connectionStatusText.setTextColor(ContextCompat.getColor(this@HomeActivity, R.color.theme2))
                }
                
                hideStatusJob = lifecycleScope.launch {
                    delay(UiConstants.Timing.CONNECTION_STATUS_DISPLAY_DURATION)
                    connectionStatusCard.visibility = View.GONE
                }
            }
        }
    }
}
