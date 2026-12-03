package com.geotrace.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.geotrace.LocationTrackerApp
import com.geotrace.data.export.ExportFormat
import com.geotrace.data.export.ImportedRoute
import com.geotrace.data.export.TrackExporter
import com.geotrace.data.export.TrackImporter
import com.geotrace.model.ActiveGuideTarget
import com.geotrace.model.CellTowerInfo
import com.geotrace.model.GeofenceCategory
import com.geotrace.model.GeofenceZone
import com.geotrace.model.LastGaspBeacon
import com.geotrace.model.LocationPoint
import com.geotrace.model.MapFocusTarget
import com.geotrace.model.MapTileType
import com.geotrace.model.OfflineDownloadProgress
import com.geotrace.model.OfflineMapRegion
import com.geotrace.model.ParkedSpot
import com.geotrace.model.SavedPlace
import com.geotrace.model.SearchPlaceResult
import com.geotrace.model.SearchResultSource
import com.geotrace.model.TrackingMode
import com.geotrace.model.TrackingSession
import com.geotrace.model.TrailWaypoint
import com.geotrace.model.TripGroup
import com.geotrace.navigation.ActiveNavigationState
import com.geotrace.navigation.NavPreviewState
import com.geotrace.navigation.NavProfile
import com.geotrace.navigation.NavRoute
import com.geotrace.navigation.NavigationEngine
import com.geotrace.navigation.VoiceGuidanceMode
import com.geotrace.navigation.formatNavDistance
import com.geotrace.navigation.formatNavDuration
import com.geotrace.service.ElevationAnalyzer
import com.geotrace.service.ElevationSummary
import com.geotrace.service.LocationForegroundService
import com.geotrace.service.PlaceSearchManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class TrackerViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as LocationTrackerApp
    private val repository = app.repository
    private val cellManager = app.cellManager
    private val routingProvider = app.routingProvider
    private val offlineRoutingPackManager = app.offlineRoutingPackManager
    private val voiceGuidance = app.voiceGuidanceManager
    private val navEngine = NavigationEngine()

    val currentLocation: StateFlow<LocationPoint?> = repository.currentLocation
    val lastKnownCachedLocation: StateFlow<LocationPoint?> = repository.lastKnownCachedLocation
    val cachedObservedCells: StateFlow<List<CellTowerInfo>> = repository.cachedObservedCells
    val cachedObservedAtMs: StateFlow<Long?> = repository.cachedObservedAtMs
    val cachedLocationFixCount: StateFlow<Int> = repository.cachedLocationFixCount
    val cachedCellTowerCount: StateFlow<Int> = repository.cachedCellTowerCount
    val offlinePlacesCountByRegion: StateFlow<Map<String, Int>> = repository.offlinePlacesCountByRegion
    val activeSession: StateFlow<TrackingSession?> = repository.activeSession
    val activeTrailPoints: StateFlow<List<LocationPoint>> = repository.activeTrailPoints
    val activeWaypoints: StateFlow<List<TrailWaypoint>> = repository.activeWaypoints
    val allSessions: StateFlow<List<TrackingSession>> = repository.allSessions
    val geofenceZones: StateFlow<List<GeofenceZone>> = repository.geofenceZones
    val recentAlerts = repository.recentAlerts
    val cellTowers: StateFlow<List<CellTowerInfo>> = repository.cellTowers
    val trackingMode: StateFlow<TrackingMode> = repository.trackingMode
    val filteredJitterMeters: StateFlow<Double> = repository.filteredJitterMeters
    val filteredJitterCount: StateFlow<Int> = repository.filteredJitterCount
    val parkedSpot: StateFlow<ParkedSpot?> = repository.parkedSpot
    val savedPlaces: StateFlow<List<SavedPlace>> = repository.savedPlaces
    val trips: StateFlow<List<TripGroup>> = repository.trips
    val lastGaspBeacon: StateFlow<LastGaspBeacon?> = repository.lastGaspBeacon

    private val _importedRoute = MutableStateFlow<ImportedRoute?>(null)
    val importedRoute: StateFlow<ImportedRoute?> = _importedRoute.asStateFlow()

    private val _isBacktrackingActiveTrail = MutableStateFlow(false)
    val isBacktrackingActiveTrail: StateFlow<Boolean> = _isBacktrackingActiveTrail.asStateFlow()

    private val _activeGuideTarget = MutableStateFlow<ActiveGuideTarget?>(null)
    val activeGuideTarget: StateFlow<ActiveGuideTarget?> = _activeGuideTarget.asStateFlow()

    private val _routeProgress = MutableStateFlow<com.geotrace.service.RouteProgressMatch?>(null)
    val routeProgress: StateFlow<com.geotrace.service.RouteProgressMatch?> = _routeProgress.asStateFlow()

    private val _navPreviewState = MutableStateFlow<NavPreviewState>(NavPreviewState.Idle)
    val navPreviewState: StateFlow<NavPreviewState> = _navPreviewState.asStateFlow()

    private val _activeNavRouteFlow = MutableStateFlow<NavRoute?>(null)

    private val _activeNavigation = MutableStateFlow<ActiveNavigationState?>(null)
    val activeNavigation: StateFlow<ActiveNavigationState?> = _activeNavigation.asStateFlow()

    private val _voiceGuidanceMode = MutableStateFlow(VoiceGuidanceMode.VOICE_ON)
    val voiceGuidanceMode: StateFlow<VoiceGuidanceMode> = _voiceGuidanceMode.asStateFlow()

    private var routePreviewJob: Job? = null
    private var rerouteJob: Job? = null

    @Volatile
    private var isReroutingActive: Boolean = false
    @Volatile
    private var isOfflineRerouteBlockedFlag: Boolean = false
    @Volatile
    private var rerouteStatusNoteText: String? = null
    @Volatile
    private var lastNavNotifSyncMs: Long = 0L
    @Volatile
    private var lastNavNotifStepIdx: Int = -1

    @Volatile
    private var lastRouteNavKey: String? = null
    @Volatile
    private var lastRouteMatchedIdx: Int? = null
    @Volatile
    private var lastBacktrackPointCount: Int = 0

    data class InspectedTrail(
        val session: TrackingSession,
        val points: List<LocationPoint>,
        val waypoints: List<TrailWaypoint>
    )

    data class ExportPayload(
        val sessionName: String,
        val format: ExportFormat,
        val content: String,
        val suggestedFileName: String,
        val trackpointCount: Int,
        val waypointCount: Int,
        val lineCount: Int,
        val byteSize: Int
    )

    private val _exportingSessionId = MutableStateFlow<String?>(null)
    val exportingSessionId: StateFlow<String?> = _exportingSessionId.asStateFlow()

    private val _pendingExportPayload = MutableStateFlow<ExportPayload?>(null)
    val pendingExportPayload: StateFlow<ExportPayload?> = _pendingExportPayload.asStateFlow()

    fun clearPendingExportPayload() {
        _pendingExportPayload.value = null
    }

    private val _inspectedTrail = MutableStateFlow<InspectedTrail?>(null)
    val inspectedTrail: StateFlow<InspectedTrail?> = _inspectedTrail.asStateFlow()

    private val _cellTowerLocation = MutableStateFlow<com.geotrace.model.CellTowerLocation?>(null)
    val cellTowerLocation: StateFlow<com.geotrace.model.CellTowerLocation?> = _cellTowerLocation.asStateFlow()

    private val _allCellTowerLocations = MutableStateFlow<List<com.geotrace.model.CellTowerLocation>>(emptyList())
    val allCellTowerLocations: StateFlow<List<com.geotrace.model.CellTowerLocation>> = _allCellTowerLocations.asStateFlow()

    val openCellIdStatus: StateFlow<com.geotrace.service.OpenCellIdStatus> =
        com.geotrace.service.OpenCellIdClient.lookupStatus

    private val _isRefreshingCells = MutableStateFlow(false)
    val isRefreshingCells: StateFlow<Boolean> = _isRefreshingCells.asStateFlow()

    private val cellLookupRefreshTrigger = MutableStateFlow(0)
    private var cellRefreshJob: Job? = null

    private val _settings = MutableStateFlow(
        com.geotrace.model.TrackerSettings(
            speedUnit = repository.getSavedSpeedUnit(),
            coordinateFormat = repository.getSavedCoordinateFormat(),
            themeMode = repository.getSavedThemeMode(),
            mapTileType = repository.getSavedMapTileType(),
            showAccuracyRing = repository.getSavedShowAccuracyRing(),
            followUserLocation = repository.getSavedFollowUserLocation(),
            autoRotateHeadingUp = repository.getSavedAutoRotateHeadingUp(),
            stationaryJitterThresholdMeters = repository.getSavedJitterThreshold(),
            keepScreenOn = repository.getSavedKeepScreenOn(),
            showCellTowerPin = repository.getSavedShowCellTowerPin(),
            showOfflineRegionsOverlay = repository.getSavedShowOfflineRegionsOverlay(),
            openCellIdApiKey = repository.getSavedOpenCellIdApiKey(),
            geofenceNotificationEnabled = repository.geofenceNotificationsEnabled,
            geofenceHysteresisMeters = repository.getSavedGeofenceHysteresis(),
            geofenceAccuracyGateEnabled = repository.getSavedGeofenceAccuracyGate()
        )
    )
    val settings: StateFlow<com.geotrace.model.TrackerSettings> = _settings.asStateFlow()

    data class GeofencePickDraft(
        val isNew: Boolean,
        val zoneId: String? = null,
        val name: String,
        val radiusMeters: Float,
        val category: GeofenceCategory,
        val colorHex: String,
        val alertOnEntry: Boolean,
        val alertOnExit: Boolean,
        val isEnabled: Boolean = false,
        val latitude: Double,
        val longitude: Double
    )

    private val _geofencePickDraft = MutableStateFlow<GeofencePickDraft?>(null)
    val geofencePickDraft: StateFlow<GeofencePickDraft?> = _geofencePickDraft.asStateFlow()

    private val _isPickingGeofenceCenter = MutableStateFlow(false)
    val isPickingGeofenceCenter: StateFlow<Boolean> = _isPickingGeofenceCenter.asStateFlow()

    val geofenceManager = com.geotrace.service.GeofenceManager(application)
    val geofenceApiStatus: StateFlow<com.geotrace.service.GeofenceApiStatus> = geofenceManager.apiStatus

    val appUpdateManager = com.geotrace.service.AppUpdateManager(application)
    val updateStatus = appUpdateManager.updateStatus

    val offlineMapManager = app.offlineMapManager
    val offlineMapRegions: StateFlow<List<OfflineMapRegion>> = repository.offlineMapRegions
    val offlineDownloadProgress: StateFlow<OfflineDownloadProgress> = offlineMapManager.downloadProgress
    val offlineCacheSizeMb: StateFlow<Float> = offlineMapManager.cacheSizeMb
    val offlinePlacesCount: StateFlow<Int> = repository.offlinePlacesCount
    val offlinePoiStatus: StateFlow<String?> = app.offlinePoiStatus
    val poiIndexingRegionIds: StateFlow<Set<String>> = app.poiIndexingRegionIds
    val offlineRoutingPacks: StateFlow<List<com.geotrace.data.cache.OfflineRoutingPackEntity>> =
        offlineRoutingPackManager.packsFlow.stateIn(
            scope = viewModelScope,
            started = kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )
    val routingIndexingRegionIds: StateFlow<Set<String>> = offlineRoutingPackManager.indexingRegionIds
    val offlineRoutingStatus: StateFlow<String?> = offlineRoutingPackManager.statusMessage
    val offlineRoutingSizeMb: StateFlow<Float> = offlineRoutingPackManager.totalPacksSizeMb

    private val _localMapFocusTarget = MutableStateFlow<MapFocusTarget?>(null)
    val localMapFocusTarget: StateFlow<MapFocusTarget?> = _localMapFocusTarget.asStateFlow()

    val placeSearchManager = app.placeSearchManager
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()
    private val _searchResults = MutableStateFlow<List<SearchPlaceResult>>(emptyList())
    val searchResults: StateFlow<List<SearchPlaceResult>> = _searchResults.asStateFlow()
    private val _isSearchingOnline = MutableStateFlow(false)
    val isSearchingOnline: StateFlow<Boolean> = _isSearchingOnline.asStateFlow()
    private val _isNetworkOnline = MutableStateFlow(placeSearchManager.isNetworkConnected())
    val isNetworkOnline: StateFlow<Boolean> = _isNetworkOnline.asStateFlow()
    private val _searchError = MutableStateFlow<String?>(null)
    val searchError: StateFlow<String?> = _searchError.asStateFlow()
    private val _selectedSearchPin = MutableStateFlow<SearchPlaceResult?>(null)
    val selectedSearchPin: StateFlow<SearchPlaceResult?> = _selectedSearchPin.asStateFlow()
    private var searchJob: Job? = null
    private var networkCallback: android.net.ConnectivityManager.NetworkCallback? = null
    private val forceNextCellRefresh = java.util.concurrent.atomic.AtomicBoolean(false)
    private val cellScanToken = java.util.concurrent.atomic.AtomicLong(0L)

    @Volatile
    var lastHandledFocusRequestMs: Long = 0L
    @Volatile
    var lastHandledSearchRequestMs: Long = 0L
    @Volatile
    var lastHandledInspectedTrailId: String? = null
    @Volatile
    var lastHandledImportedRouteId: String? = null

    private val _currentMapBoundingBox = MutableStateFlow<org.osmdroid.util.BoundingBox?>(null)
    val currentMapBoundingBox: StateFlow<org.osmdroid.util.BoundingBox?> = _currentMapBoundingBox.asStateFlow()

    @Volatile
    var savedMapCenter: org.osmdroid.util.GeoPoint? = null
    @Volatile
    var savedMapZoom: Double? = null
    @Volatile
    var savedMapOrientation: Float = 0f

    private val _isMapFollowPaused = MutableStateFlow(false)
    val isMapFollowPaused: StateFlow<Boolean> = _isMapFollowPaused.asStateFlow()

    private val fusedLocationClient = com.google.android.gms.location.LocationServices.getFusedLocationProviderClient(application)
    private val systemLocationManager = application.getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager
    private var standbyCallback: com.google.android.gms.location.LocationCallback? = null
    private var standbyNetworkListener: android.location.LocationListener? = null
    private var quickFixCancellation: com.google.android.gms.tasks.CancellationTokenSource? = null
    private var osQuickFixCancellation: android.os.CancellationSignal? = null
    private var standbyCellJob: Job? = null
    @Volatile
    private var lastCellularFallbackKey: String? = null
    @Volatile
    private var lastCellularFallbackTimeMs: Long = 0L
    @Volatile
    private var lastModeSwitchMs: Long = 0L
    @Volatile
    private var lastModeSwitchElapsedNs: Long = 0L
    @Volatile
    private var isUiForeground: Boolean = true

    init {
        viewModelScope.launch {
            repository.awaitInitialRestore()
            val restoredNav = repository.getActiveNavRoute()
            if (restoredNav != null) {
                navEngine.setRoute(restoredNav, resetRerouteCooldown = true)
                _activeNavRouteFlow.value = restoredNav
                voiceGuidance.resetForRoute(restoredNav.id)
                val seedLoc = currentLocation.value ?: lastKnownCachedLocation.value
                if (seedLoc != null) {
                    navEngine.onLocationUpdate(seedLoc, _voiceGuidanceMode.value)?.let { out ->
                        _activeNavigation.value = out.state
                    }
                }
                if (LocationForegroundService.hasLocationPermission(app)) {
                    LocationForegroundService.startNavigationMode(app)
                }
            } else {
                val restoredImported = repository.loadImportedRoute()
                if (restoredImported != null && _importedRoute.value == null) {
                    _importedRoute.value = restoredImported
                }
            }
            if (activeSession.value == null && isUiForeground) {
                startStandbyLocationUpdates()
            }
        }
        viewModelScope.launch {
            activeSession.collect { session ->
                if (session != null) {
                    stopStandbyLocationUpdates()
                }
            }
        }
        startStandbyCellPolling()
        observeCellTowerLocation()
        observeNetworkConnectivity()
        observeGeofencingSync()
        observeRouteNavigation()
        observeActiveNavigation()
        observeServiceNavStopSignal()
    }

    private fun observeNetworkConnectivity() {
        try {
            val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return
            val callback = object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    _isNetworkOnline.value = placeSearchManager.isNetworkConnected()
                }
                override fun onCapabilitiesChanged(network: android.net.Network, networkCapabilities: android.net.NetworkCapabilities) {
                    _isNetworkOnline.value = placeSearchManager.isNetworkConnected()
                }
                override fun onLost(network: android.net.Network) {
                    _isNetworkOnline.value = placeSearchManager.isNetworkConnected()
                }
            }
            cm.registerDefaultNetworkCallback(callback)
            networkCallback = callback
        } catch (_: Exception) {
        }
    }

    private fun observeRouteNavigation() {
        viewModelScope.launch {
            combine(
                currentLocation,
                importedRoute,
                isBacktrackingActiveTrail,
                activeTrailPoints
            ) { loc, route, backtracking, trailPts ->
                Tuple4Nav(loc, route, backtracking, trailPts)
            }.collect { (loc, route, backtracking, trailPts) ->
                val navPoints = when {
                    route != null -> route.points
                    backtracking && trailPts.size >= 2 -> trailPts.reversed()
                    else -> emptyList()
                }
                if (navPoints.isEmpty()) {
                    lastRouteNavKey = null
                    lastRouteMatchedIdx = null
                    lastBacktrackPointCount = 0
                    _routeProgress.value = null
                    return@collect
                }

                val navKey = if (route != null) {
                    "route_${route.id}"
                } else {
                    "backtrack_${activeSession.value?.id ?: "live"}"
                }
                if (navKey != lastRouteNavKey) {
                    lastRouteNavKey = navKey
                    lastRouteMatchedIdx = null
                    lastBacktrackPointCount = navPoints.size
                } else if (route == null && navPoints.size != lastBacktrackPointCount) {
                    // activeTrailPoints appends at end, so reversed() prepends new points at index 0
                    val delta = navPoints.size - lastBacktrackPointCount
                    if (delta > 0 && lastRouteMatchedIdx != null) {
                        lastRouteMatchedIdx = (lastRouteMatchedIdx!! + delta)
                            .coerceIn(0, (navPoints.lastIndex - 1).coerceAtLeast(0))
                    }
                    lastBacktrackPointCount = navPoints.size
                }

                if (loc == null) {
                    _routeProgress.value = null
                    return@collect
                }

                val match = ElevationAnalyzer.evaluateRouteProgress(
                    currentLat = loc.latitude,
                    currentLon = loc.longitude,
                    routePoints = navPoints,
                    previousPointIndex = lastRouteMatchedIdx
                )
                if (match != null) {
                    lastRouteMatchedIdx = match.nearestPointIndex
                }
                _routeProgress.value = match

                val currentGuide = _activeGuideTarget.value
                if (match != null && currentGuide != null &&
                    (currentGuide.badge == "ROUTE" || currentGuide.badge == "BACKTRACK")
                ) {
                    val isNearEnd = match.distanceToEndMeters <= 50.0 ||
                        match.nearestPointIndex >= (navPoints.size - 2).coerceAtLeast(0)
                    val updatedLabel = if (currentGuide.badge == "BACKTRACK") {
                        val base = activeSession.value?.name ?: "Return"
                        if (isNearEnd) "Trail Start ($base)" else "Backtrack Leg ($base)"
                    } else {
                        val base = route?.name ?: "Route"
                        if (isNearEnd) "$base Finish" else "Next Turn ($base)"
                    }
                    _activeGuideTarget.value = currentGuide.copy(
                        label = updatedLabel,
                        latitude = match.targetLatitude,
                        longitude = match.targetLongitude
                    )
                }
            }
        }
    }

    private data class Tuple4Nav(
        val loc: LocationPoint?,
        val route: ImportedRoute?,
        val backtracking: Boolean,
        val trailPts: List<LocationPoint>
    )

    fun setUiForeground(foreground: Boolean) {
        if (isUiForeground == foreground) return
        isUiForeground = foreground
        if (!foreground) {
            stopStandbyLocationUpdates()
            standbyCellJob?.cancel()
            standbyCellJob = null
        } else {
            startStandbyCellPolling(forceFreshOnFirstTick = (trackingMode.value == TrackingMode.POWER_SAVER))
            if (activeSession.value == null) {
                startStandbyLocationUpdates(forceImmediateFix = false)
            }
        }
    }

    private fun observeGeofencingSync() {
        viewModelScope.launch {
            combine(geofenceZones, settings) { zones, currentSettings ->
                Triple(zones, currentSettings.geofenceNotificationEnabled, currentSettings.geofenceHysteresisMeters)
            }.collect { (zones, enabled, hysteresis) ->
                if (enabled) {
                    geofenceManager.syncGeofences(zones, true, hysteresis)
                } else {
                    geofenceManager.syncGeofences(emptyList(), false, hysteresis)
                }
            }
        }
    }

    private fun startStandbyCellPolling(forceFreshOnFirstTick: Boolean = false) {
        standbyCellJob?.cancel()
        if (!isUiForeground) return
        standbyCellJob = viewModelScope.launch {
            var useFreshRead = forceFreshOnFirstTick
            while (isActive && isUiForeground) {
                val serviceActivelyDrivesCells = LocationForegroundService.isServiceActive &&
                    LocationForegroundService.isCellDiagnosticsActive &&
                    !LocationForegroundService.isProtectionPausedFlow.value
                if (activeSession.value == null && !serviceActivelyDrivesCells) {
                    var towers = if (useFreshRead) {
                        useFreshRead = false
                        cellManager.requestFreshCellTowers()
                    } else {
                        cellManager.readCurrentCellTowers()
                    }
                    if (towers.isEmpty()) {
                        towers = cellManager.requestFreshCellTowers()
                    }
                    repository.updateCellTowers(towers)
                }
                val delayMs = if (trackingMode.value == TrackingMode.POWER_SAVER) 20_000L else 30_000L
                delay(delayMs)
            }
        }
    }

    private data class CellLookupInputs(
        val liveTowers: List<CellTowerInfo>,
        val cachedTowers: List<CellTowerInfo>,
        val mode: TrackingMode,
        val apiKey: String
    )

    private fun observeCellTowerLocation() {
        viewModelScope.launch {
            combine(
                cellTowers,
                cachedObservedCells,
                trackingMode,
                settings.map { it.openCellIdApiKey }.distinctUntilChanged(),
                cellLookupRefreshTrigger
            ) { liveTowers, cachedTowers, mode, apiKey, _ ->
                CellLookupInputs(liveTowers, cachedTowers, mode, apiKey)
            }.collect { (liveTowers, cachedTowers, mode, apiKey) ->
                val forceRefresh = forceNextCellRefresh.getAndSet(false)
                val loc = currentLocation.value ?: lastKnownCachedLocation.value
                val hasLiveRadioScan = liveTowers.isNotEmpty()
                val effectiveTowers = if (hasLiveRadioScan) liveTowers else cachedTowers
                val servingCell = effectiveTowers.firstOrNull { it.isRegistered } ?: effectiveTowers.firstOrNull()

                try {
                    if (servingCell != null) {
                        val location = com.geotrace.service.OpenCellIdClient.resolveCellLocation(
                            cellInfo = servingCell,
                            apiKey = apiKey,
                            userLatitude = loc?.latitude,
                            userLongitude = loc?.longitude,
                            forceRefresh = forceRefresh
                        )
                        _cellTowerLocation.value = location
                    } else {
                        _cellTowerLocation.value = null
                    }

                    // Resolve all visible (or Room-cached fallback) towers detected by TelephonyManager
                    val allResolved = com.geotrace.service.OpenCellIdClient.resolveAllCellLocations(
                        towers = effectiveTowers,
                        apiKey = apiKey,
                        userLatitude = loc?.latitude,
                        userLongitude = loc?.longitude,
                        forceRefresh = forceRefresh
                    )
                    _allCellTowerLocations.value = allResolved
                } finally {
                    if (forceRefresh && !forceNextCellRefresh.get()) {
                        _isRefreshingCells.value = false
                    }
                }

                // In Cell-Only mode with a live modem scan: fall back to OpenCellID-resolved serving tower
                if (hasLiveRadioScan && mode == TrackingMode.POWER_SAVER) {
                    val liveLoc = currentLocation.value
                    _cellTowerLocation.value?.let { towerLoc ->
                        val now = System.currentTimeMillis()
                        val towerKey = "${towerLoc.cellId}_${towerLoc.lac}"
                        val isCurrentNonCellular = liveLoc != null && liveLoc.provider != "cellular"
                        val isCurrentStale = liveLoc == null || (now - liveLoc.timestamp > 25_000L)
                        val changedTower = lastCellularFallbackKey != towerKey
                        val serviceDrivesCell = LocationForegroundService.isServiceActive &&
                            LocationForegroundService.isCellDiagnosticsActive &&
                            !LocationForegroundService.isProtectionPausedFlow.value
                        if (isCurrentNonCellular || (!serviceDrivesCell && (isCurrentStale || (changedTower && (now - lastCellularFallbackTimeMs >= 10_000L))))) {
                            lastCellularFallbackKey = towerKey
                            lastCellularFallbackTimeMs = now
                            val fallbackPoint = LocationPoint(
                                latitude = towerLoc.latitude,
                                longitude = towerLoc.longitude,
                                accuracy = towerLoc.rangeMeters.toFloat(),
                                speed = 0f,
                                altitude = 0.0,
                                bearing = 0f,
                                provider = "cellular",
                                timestamp = now,
                                sessionId = activeSession.value?.id ?: "cellular_standby"
                            )
                            repository.recordLocation(fallbackPoint)
                        }
                    }
                }
            }
        }
    }

    fun hasActiveStandbyUpdates(): Boolean = standbyCallback != null || standbyNetworkListener != null

    @android.annotation.SuppressLint("MissingPermission")
    fun startStandbyLocationUpdates(
        targetMode: TrackingMode = trackingMode.value,
        forceImmediateFix: Boolean = false
    ) {
        stopStandbyLocationUpdates()
        if (activeSession.value != null || !isUiForeground) return
        if (!LocationForegroundService.hasLocationPermission(getApplication())) return
        if (targetMode == TrackingMode.HIGH_ACCURACY || targetMode == TrackingMode.BALANCED) {
            requestLastKnownLocation(
                forceIfCellular = true,
                targetMode = targetMode,
                forceImmediateFix = forceImmediateFix
            )
        }

        when (targetMode) {
            TrackingMode.HIGH_ACCURACY -> {
                val request = com.google.android.gms.location.LocationRequest.Builder(
                    com.google.android.gms.location.Priority.PRIORITY_HIGH_ACCURACY,
                    targetMode.intervalMs
                )
                    .setMinUpdateDistanceMeters(targetMode.minDistanceMeters)
                    .setMinUpdateIntervalMillis(targetMode.intervalMs)
                    .build()

                standbyCallback = createStandbyFusedCallback(targetMode)
                try {
                    fusedLocationClient.requestLocationUpdates(
                        request,
                        standbyCallback!!,
                        android.os.Looper.getMainLooper()
                    )
                } catch (_: SecurityException) {
                    standbyCallback = null
                } catch (_: Exception) {
                    standbyCallback = null
                }
            }

            TrackingMode.BALANCED -> {
                val request = com.google.android.gms.location.LocationRequest.Builder(
                    com.google.android.gms.location.Priority.PRIORITY_BALANCED_POWER_ACCURACY,
                    targetMode.intervalMs
                )
                    .setMinUpdateDistanceMeters(targetMode.minDistanceMeters)
                    .setMinUpdateIntervalMillis(targetMode.intervalMs)
                    .build()
                standbyCallback = createStandbyFusedCallback(targetMode)
                try {
                    fusedLocationClient.requestLocationUpdates(
                        request,
                        standbyCallback!!,
                        android.os.Looper.getMainLooper()
                    )
                } catch (_: SecurityException) {
                    standbyCallback = null
                } catch (_: Exception) {
                    standbyCallback = null
                    val lm = systemLocationManager
                    val networkEnabled = try {
                        lm?.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER) == true
                    } catch (_: Exception) {
                        false
                    }
                    if (networkEnabled && lm != null) {
                        val listener = createStandbyNetworkListener(targetMode)
                        standbyNetworkListener = listener
                        try {
                            lm.requestLocationUpdates(
                                android.location.LocationManager.NETWORK_PROVIDER,
                                targetMode.intervalMs,
                                targetMode.minDistanceMeters,
                                listener,
                                android.os.Looper.getMainLooper()
                            )
                        } catch (_: SecurityException) {
                            standbyNetworkListener = null
                        } catch (_: Exception) {
                            standbyNetworkListener = null
                        }
                    }
                }
            }

            TrackingMode.POWER_SAVER -> {
                // When active unpaused foreground protection is running, it drives cell diagnostics + coarse fallback
                val serviceActivelyRunsProtection = LocationForegroundService.isServiceActive &&
                    !LocationForegroundService.isProtectionPausedFlow.value
                if (serviceActivelyRunsProtection) {
                    return
                }
                if (forceImmediateFix && _cellTowerLocation.value == null) {
                    requestImmediateQuickFix(targetMode, forceReplace = true)
                }
                // Register coarse NETWORK_PROVIDER / LOW_POWER fallback if OpenCellID returns null or protection is paused
                val lm = systemLocationManager
                val networkEnabled = try {
                    lm?.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER) == true
                } catch (_: Exception) {
                    false
                }
                if (networkEnabled && lm != null) {
                    val listener = createStandbyNetworkListener(targetMode)
                    standbyNetworkListener = listener
                    try {
                        lm.requestLocationUpdates(
                            android.location.LocationManager.NETWORK_PROVIDER,
                            targetMode.intervalMs,
                            targetMode.minDistanceMeters,
                            listener,
                            android.os.Looper.getMainLooper()
                        )
                    } catch (_: SecurityException) {
                        standbyNetworkListener = null
                    } catch (_: Exception) {
                        standbyNetworkListener = null
                    }
                } else {
                    val request = com.google.android.gms.location.LocationRequest.Builder(
                        com.google.android.gms.location.Priority.PRIORITY_LOW_POWER,
                        targetMode.intervalMs
                    )
                        .setMinUpdateDistanceMeters(targetMode.minDistanceMeters)
                        .setMinUpdateIntervalMillis(targetMode.intervalMs)
                        .build()
                    standbyCallback = createStandbyFusedCallback(targetMode)
                    try {
                        fusedLocationClient.requestLocationUpdates(
                            request,
                            standbyCallback!!,
                            android.os.Looper.getMainLooper()
                        )
                    } catch (_: SecurityException) {
                        standbyCallback = null
                    } catch (_: Exception) {
                        standbyCallback = null
                    }
                }
            }
        }
    }

    private fun createStandbyFusedCallback(registeredMode: TrackingMode): com.google.android.gms.location.LocationCallback {
        return object : com.google.android.gms.location.LocationCallback() {
            override fun onLocationResult(result: com.google.android.gms.location.LocationResult) {
                val loc = result.lastLocation ?: return
                handleStandbyPlatformLocation(loc, registeredMode)
            }
        }
    }

    private fun createStandbyNetworkListener(registeredMode: TrackingMode): android.location.LocationListener {
        return object : android.location.LocationListener {
            override fun onLocationChanged(location: android.location.Location) {
                handleStandbyPlatformLocation(location, registeredMode)
            }
            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }
    }

    private fun handleStandbyPlatformLocation(loc: android.location.Location, registeredMode: TrackingMode) {
        val currentMode = trackingMode.value
        if (currentMode != registeredMode) return
        val switchElapsedNs = maxOf(lastModeSwitchElapsedNs, repository.lastModeSwitchElapsedNs)
        if (switchElapsedNs > 0L && loc.elapsedRealtimeNanos > 0L &&
            loc.elapsedRealtimeNanos < switchElapsedNs - 2_000_000_000L
        ) return

        // In Balanced mode, block GPS hardware updates so it stays strictly Network/Fused
        if (currentMode == TrackingMode.BALANCED && loc.provider == android.location.LocationManager.GPS_PROVIDER) {
            return
        }

        // In Cell-Only mode, block GPS updates and defer to OpenCellID mast coordinates whenever resolved
        if (currentMode == TrackingMode.POWER_SAVER) {
            if (loc.provider == android.location.LocationManager.GPS_PROVIDER) return
            if (_cellTowerLocation.value != null) return
        }

        if (activeSession.value == null) {
            val normalizedTime = loc.time.takeIf { it > 0L } ?: System.currentTimeMillis()
            val p = LocationPoint(
                latitude = loc.latitude,
                longitude = loc.longitude,
                accuracy = loc.accuracy,
                speed = if (loc.hasSpeed()) loc.speed else 0f,
                altitude = if (loc.hasAltitude()) loc.altitude else 0.0,
                bearing = if (loc.hasBearing()) loc.bearing else 0f,
                provider = loc.provider ?: "fused",
                timestamp = normalizedTime,
                sessionId = "standby"
            )
            viewModelScope.launch {
                repository.recordLocation(p)
            }
        }
    }

    fun stopStandbyLocationUpdates() {
        quickFixCancellation?.cancel()
        quickFixCancellation = null
        osQuickFixCancellation?.cancel()
        osQuickFixCancellation = null
        standbyCallback?.let {
            fusedLocationClient.removeLocationUpdates(it)
            standbyCallback = null
        }
        standbyNetworkListener?.let { listener ->
            try {
                systemLocationManager?.removeUpdates(listener)
            } catch (_: Exception) {
            }
            standbyNetworkListener = null
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun requestLastKnownLocation(
        forceIfCellular: Boolean = false,
        targetMode: TrackingMode = trackingMode.value,
        forceImmediateFix: Boolean = false
    ) {
        if (targetMode == TrackingMode.POWER_SAVER) return
        if (!LocationForegroundService.hasLocationPermission(getApplication())) return
        if (forceImmediateFix) {
            requestImmediateQuickFix(mode = targetMode, forceReplace = true)
            return
        }
        try {
            fusedLocationClient.lastLocation.addOnSuccessListener { loc ->
                if (trackingMode.value != targetMode) return@addOnSuccessListener
                val cur = currentLocation.value
                val switchElapsedNs = maxOf(lastModeSwitchElapsedNs, repository.lastModeSwitchElapsedNs)
                val isFreshLastKnown = loc != null && loc.time > 0L &&
                    (System.currentTimeMillis() - loc.time) < 20_000L &&
                    (switchElapsedNs <= 0L || loc.elapsedRealtimeNanos <= 0L ||
                        loc.elapsedRealtimeNanos >= switchElapsedNs - 5_000_000_000L)
                val isBalancedBlockedGps = targetMode == TrackingMode.BALANCED &&
                    loc?.provider == android.location.LocationManager.GPS_PROVIDER
                val shouldApply = cur == null ||
                    (forceIfCellular && cur.provider == "cellular" && isFreshLastKnown)
                if (loc != null && shouldApply && !isBalancedBlockedGps) {
                    val normalizedTime = loc.time.takeIf { it > 0L } ?: System.currentTimeMillis()
                    val p = LocationPoint(
                        latitude = loc.latitude,
                        longitude = loc.longitude,
                        accuracy = loc.accuracy,
                        speed = if (loc.hasSpeed()) loc.speed else 0f,
                        altitude = if (loc.hasAltitude()) loc.altitude else 0.0,
                        bearing = if (loc.hasBearing()) loc.bearing else 0f,
                        provider = loc.provider ?: "fused",
                        timestamp = normalizedTime,
                        sessionId = "real_initial"
                    )
                    viewModelScope.launch {
                        repository.recordLocation(p)
                    }
                } else if (cur == null || (forceIfCellular && cur.provider == "cellular")) {
                    requestImmediateQuickFix(
                        mode = targetMode,
                        forceReplace = (cur?.provider == "cellular")
                    )
                }
            }.addOnFailureListener {
                if (currentLocation.value == null || currentLocation.value?.provider == "cellular") {
                    requestImmediateQuickFix(
                        mode = targetMode,
                        forceReplace = (currentLocation.value?.provider == "cellular")
                    )
                }
            }
        } catch (e: SecurityException) {
            // Permission flow handled in UI
        } catch (e: Exception) {
            // Hardware unavailable
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun requestImmediateQuickFix(
        mode: TrackingMode,
        forceReplace: Boolean = false,
        allowBalancedFallback: Boolean = true
    ) {
        if (!LocationForegroundService.hasLocationPermission(getApplication())) return
        if (mode == TrackingMode.POWER_SAVER) {
            if (_cellTowerLocation.value != null) return
            val lm = systemLocationManager
            val networkEnabled = try {
                lm?.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER) == true
            } catch (_: Exception) {
                false
            }
            if (networkEnabled && lm != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                try {
                    quickFixCancellation?.cancel()
                    quickFixCancellation = null
                    osQuickFixCancellation?.cancel()
                    val osCancel = android.os.CancellationSignal()
                    osQuickFixCancellation = osCancel
                    lm.getCurrentLocation(
                        android.location.LocationManager.NETWORK_PROVIDER,
                        osCancel,
                        getApplication<Application>().mainExecutor
                    ) { netLoc ->
                        if (trackingMode.value != TrackingMode.POWER_SAVER || _cellTowerLocation.value != null) return@getCurrentLocation
                        if (netLoc != null) {
                            val cur = currentLocation.value
                            if (cur == null || forceReplace || cur.provider == "cellular") {
                                val normalizedTime = netLoc.time.takeIf { it > 0L } ?: System.currentTimeMillis()
                                val p = LocationPoint(
                                    latitude = netLoc.latitude,
                                    longitude = netLoc.longitude,
                                    accuracy = netLoc.accuracy,
                                    speed = if (netLoc.hasSpeed()) netLoc.speed else 0f,
                                    altitude = if (netLoc.hasAltitude()) netLoc.altitude else 0.0,
                                    bearing = if (netLoc.hasBearing()) netLoc.bearing else 0f,
                                    provider = netLoc.provider ?: "network",
                                    timestamp = normalizedTime,
                                    sessionId = activeSession.value?.id ?: "real_initial"
                                )
                                viewModelScope.launch { repository.recordLocation(p) }
                            }
                        } else {
                            requestNetworkLastKnownFallback(mode, forceReplace)
                        }
                    }
                    return
                } catch (_: SecurityException) {
                } catch (_: Exception) {
                }
            }
        }

        val priority = when {
            mode == TrackingMode.HIGH_ACCURACY && allowBalancedFallback ->
                com.google.android.gms.location.Priority.PRIORITY_HIGH_ACCURACY
            mode == TrackingMode.HIGH_ACCURACY ->
                com.google.android.gms.location.Priority.PRIORITY_BALANCED_POWER_ACCURACY
            mode == TrackingMode.BALANCED ->
                com.google.android.gms.location.Priority.PRIORITY_BALANCED_POWER_ACCURACY
            else ->
                com.google.android.gms.location.Priority.PRIORITY_LOW_POWER
        }
        try {
            quickFixCancellation?.cancel()
            val cancellation = com.google.android.gms.tasks.CancellationTokenSource()
            quickFixCancellation = cancellation
            val currentRequest = com.google.android.gms.location.CurrentLocationRequest.Builder()
                .setPriority(priority)
                .setMaxUpdateAgeMillis(if (forceReplace) 0L else 10_000L)
                .setDurationMillis(if (mode == TrackingMode.HIGH_ACCURACY) 6_000L else 8_000L)
                .build()
            fusedLocationClient.getCurrentLocation(currentRequest, cancellation.token)
                .addOnSuccessListener { loc ->
                    if (trackingMode.value != mode) return@addOnSuccessListener
                    if (loc == null) {
                        if (mode == TrackingMode.HIGH_ACCURACY && allowBalancedFallback &&
                            (forceReplace || currentLocation.value == null || currentLocation.value?.provider == "cellular")
                        ) {
                            requestImmediateQuickFix(
                                mode = TrackingMode.HIGH_ACCURACY,
                                forceReplace = forceReplace,
                                allowBalancedFallback = false
                            )
                        } else {
                            requestNetworkLastKnownFallback(mode, forceReplace)
                        }
                        return@addOnSuccessListener
                    }
                    if (mode == TrackingMode.BALANCED && loc.provider == android.location.LocationManager.GPS_PROVIDER) {
                        requestNetworkLastKnownFallback(mode, forceReplace)
                        return@addOnSuccessListener
                    }
                    if (mode == TrackingMode.POWER_SAVER && (loc.provider == android.location.LocationManager.GPS_PROVIDER || _cellTowerLocation.value != null)) {
                        if (loc.provider == android.location.LocationManager.GPS_PROVIDER) {
                            requestNetworkLastKnownFallback(mode, forceReplace)
                        }
                        return@addOnSuccessListener
                    }
                    val cur = currentLocation.value
                    val shouldApply = cur == null || forceReplace || cur.provider == "cellular"
                    if (shouldApply) {
                        val normalizedTime = loc.time.takeIf { it > 0L } ?: System.currentTimeMillis()
                        val p = LocationPoint(
                            latitude = loc.latitude,
                            longitude = loc.longitude,
                            accuracy = loc.accuracy,
                            speed = if (loc.hasSpeed()) loc.speed else 0f,
                            altitude = if (loc.hasAltitude()) loc.altitude else 0.0,
                            bearing = if (loc.hasBearing()) loc.bearing else 0f,
                            provider = loc.provider ?: "fused",
                            timestamp = normalizedTime,
                            sessionId = activeSession.value?.id ?: "real_initial"
                        )
                        viewModelScope.launch {
                            repository.recordLocation(p)
                        }
                    }
                }
                .addOnFailureListener {
                    if (trackingMode.value == mode && (mode != TrackingMode.POWER_SAVER || _cellTowerLocation.value == null)) {
                        requestNetworkLastKnownFallback(mode, forceReplace)
                    }
                }
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun requestNetworkLastKnownFallback(mode: TrackingMode, forceReplace: Boolean) {
        if (!LocationForegroundService.hasLocationPermission(getApplication())) return
        if (mode == TrackingMode.POWER_SAVER && _cellTowerLocation.value != null) return
        try {
            val lm = systemLocationManager ?: return
            val netLoc = lm.getLastKnownLocation(android.location.LocationManager.NETWORK_PROVIDER)
            if (netLoc != null && trackingMode.value == mode) {
                val cur = currentLocation.value
                if (cur == null || forceReplace || cur.provider == "cellular") {
                    val normalizedTime = netLoc.time.takeIf { it > 0L } ?: System.currentTimeMillis()
                    val p = LocationPoint(
                        latitude = netLoc.latitude,
                        longitude = netLoc.longitude,
                        accuracy = netLoc.accuracy,
                        speed = if (netLoc.hasSpeed()) netLoc.speed else 0f,
                        altitude = if (netLoc.hasAltitude()) netLoc.altitude else 0.0,
                        bearing = if (netLoc.hasBearing()) netLoc.bearing else 0f,
                        provider = netLoc.provider ?: "network",
                        timestamp = normalizedTime,
                        sessionId = activeSession.value?.id ?: "real_initial"
                    )
                    viewModelScope.launch {
                        repository.recordLocation(p)
                    }
                }
            }
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
    }

    suspend fun awaitInitialRestore() {
        repository.awaitInitialRestore()
    }

    fun startTracking(sessionName: String, mode: TrackingMode, tripId: String? = null): Boolean {
        if (!LocationForegroundService.hasLocationPermission(getApplication())) {
            return false
        }
        viewModelScope.launch {
            _inspectedTrail.value = null
            stopStandbyLocationUpdates()
            repository.setTrackingMode(mode)
            repository.startNewSession(sessionName, mode, tripId)
            LocationForegroundService.startService(getApplication(), mode)
        }
        return true
    }

    fun pauseTracking() {
        viewModelScope.launch {
            repository.pauseCurrentSession()
            LocationForegroundService.pauseTracking(getApplication())
        }
    }

    fun resumeTracking() {
        viewModelScope.launch {
            repository.resumeCurrentSession()
            LocationForegroundService.resumeTracking(getApplication())
        }
    }

    fun stopTracking() {
        viewModelScope.launch {
            repository.stopCurrentSession()
            LocationForegroundService.stopTrackingOrDowngrade(getApplication())
            startStandbyLocationUpdates()
        }
    }

    fun dropWaypoint(
        name: String,
        note: String = "",
        photoPickerUri: String? = null,
        onResult: ((TrailWaypoint?, Boolean) -> Unit)? = null
    ) {
        viewModelScope.launch {
            if (activeSession.value == null || currentLocation.value == null) {
                onResult?.invoke(null, false)
                return@launch
            }
            val hadPhoto = !photoPickerUri.isNullOrBlank()
            val savedPath = photoPickerUri?.takeIf { it.isNotBlank() }?.let {
                repository.copyPhotoToAppStorage(it)
            }
            val photoFailed = hadPhoto && savedPath == null
            val wp = repository.dropWaypoint(name, note, savedPath ?: "")
            if (wp == null && !savedPath.isNullOrBlank()) {
                repository.deleteAppPhotoFileIfUnused(savedPath)
            }
            onResult?.invoke(wp, photoFailed)
        }
    }

    fun savePlace(
        name: String,
        category: String = "Spot",
        note: String = "",
        latitude: Double,
        longitude: Double,
        altitude: Double = 0.0,
        photoPickerUri: String? = null,
        tripId: String? = null,
        onSaved: ((SavedPlace, Boolean) -> Unit)? = null
    ) {
        if (!latitude.isFinite() || !longitude.isFinite() || (latitude == 0.0 && longitude == 0.0)) return
        viewModelScope.launch {
            val hadPhoto = !photoPickerUri.isNullOrBlank()
            val savedPath = photoPickerUri?.takeIf { it.isNotBlank() }?.let {
                repository.copyPhotoToAppStorage(it)
            }
            val photoFailed = hadPhoto && savedPath == null
            val place = try {
                repository.savePlace(
                    name = name,
                    category = category,
                    note = note,
                    latitude = latitude,
                    longitude = longitude,
                    altitude = altitude,
                    photoUri = savedPath ?: "",
                    tripId = tripId
                )
            } catch (e: Exception) {
                if (!savedPath.isNullOrBlank()) {
                    repository.deleteAppPhotoFileIfUnused(savedPath)
                }
                throw e
            }
            onSaved?.invoke(place, photoFailed)
        }
    }

    fun updateSavedPlace(
        id: String,
        name: String,
        category: String,
        note: String,
        tripId: String?,
        photoPickerUri: String? = null,
        removePhoto: Boolean = false,
        onUpdated: ((Boolean) -> Unit)? = null
    ) {
        viewModelScope.launch {
            var photoFailed = false
            val newPhotoPath: String? = if (!removePhoto && !photoPickerUri.isNullOrBlank()) {
                if (photoPickerUri.startsWith("/")) {
                    photoPickerUri
                } else {
                    repository.copyPhotoToAppStorage(photoPickerUri).also { copied ->
                        if (copied == null) photoFailed = true
                    }
                }
            } else {
                null
            }
            try {
                repository.updateSavedPlace(
                    id = id,
                    name = name,
                    category = category,
                    note = note,
                    tripId = tripId,
                    newPhotoUri = newPhotoPath,
                    clearPhoto = removePhoto
                )
            } catch (e: Exception) {
                if (!newPhotoPath.isNullOrBlank() && !newPhotoPath.equals(photoPickerUri)) {
                    repository.deleteAppPhotoFileIfUnused(newPhotoPath)
                }
                throw e
            }
            onUpdated?.invoke(photoFailed)
        }
    }

    fun deleteSavedPlace(id: String) {
        viewModelScope.launch {
            repository.deleteSavedPlace(id)
        }
    }

    fun assignPlaceToTrip(placeId: String, tripId: String?) {
        viewModelScope.launch {
            repository.assignPlaceToTrip(placeId, tripId)
        }
    }

    fun createTrip(name: String, notes: String = "", onCreated: ((TripGroup) -> Unit)? = null) {
        viewModelScope.launch {
            val trip = repository.createTrip(name, notes)
            onCreated?.invoke(trip)
        }
    }

    fun updateTrip(tripId: String, name: String, notes: String = "", onUpdated: (() -> Unit)? = null) {
        viewModelScope.launch {
            repository.updateTrip(tripId, name, notes)
            onUpdated?.invoke()
        }
    }

    fun deleteTrip(tripId: String) {
        viewModelScope.launch {
            repository.deleteTrip(tripId)
            val currentInspected = _inspectedTrail.value
            if (currentInspected != null && currentInspected.session.tripId == tripId) {
                _inspectedTrail.value = currentInspected.copy(
                    session = currentInspected.session.copy(tripId = null)
                )
            }
        }
    }

    fun assignSessionToTrip(sessionId: String, tripId: String?) {
        viewModelScope.launch {
            repository.assignSessionToTrip(sessionId, tripId)
            val currentInspected = _inspectedTrail.value
            if (currentInspected != null && currentInspected.session.id == sessionId) {
                _inspectedTrail.value = currentInspected.copy(
                    session = currentInspected.session.copy(tripId = tripId)
                )
            }
        }
    }

    fun clearLastGaspBeacon() {
        repository.clearLastGaspBeacon()
    }

    fun buildCurrentSosMessage(batteryPercent: Int? = null): String {
        val point = currentLocation.value
            ?: lastGaspBeacon.value?.let { beacon ->
                LocationPoint(
                    latitude = beacon.latitude,
                    longitude = beacon.longitude,
                    accuracy = beacon.accuracy,
                    speed = 0f,
                    altitude = beacon.altitude,
                    bearing = 0f,
                    provider = "last_gasp",
                    timestamp = beacon.timestamp,
                    sessionId = activeSession.value?.id ?: "last_gasp"
                )
            }
            ?: lastKnownCachedLocation.value?.let { cached ->
                val tag = if (cached.provider.startsWith("cached_")) cached.provider else "cached_${cached.provider}"
                cached.copy(provider = tag)
            }
            ?: _cellTowerLocation.value?.let { tower ->
                LocationPoint(
                    latitude = tower.latitude,
                    longitude = tower.longitude,
                    accuracy = tower.rangeMeters.toFloat(),
                    speed = 0f,
                    altitude = 0.0,
                    bearing = 0f,
                    provider = "cellular",
                    timestamp = System.currentTimeMillis(),
                    sessionId = activeSession.value?.id ?: "cellular_fallback"
                )
            }
        val servingCell = cellTowers.value.firstOrNull { it.isRegistered }
            ?: cellTowers.value.firstOrNull()
            ?: cachedObservedCells.value.firstOrNull { it.isRegistered }
            ?: cachedObservedCells.value.firstOrNull()
        val resolvedBattery = batteryPercent
            ?: lastGaspBeacon.value?.takeIf { currentLocation.value == null }?.batteryPercent
            ?: try {
                val bm = getApplication<Application>().getSystemService(Context.BATTERY_SERVICE) as? android.os.BatteryManager
                bm?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
            } catch (_: Exception) {
                null
            }
        return TrackExporter.buildEmergencyShareMessage(
            point = point,
            cellTower = servingCell,
            batteryPercent = resolvedBattery,
            altitudeMeters = point?.altitude?.takeIf { it != 0.0 }
        )
    }

    private fun observeServiceNavStopSignal() {
        var lastHandledSignal = repository.navStopRequestedSignal.value
        viewModelScope.launch {
            repository.navStopRequestedSignal.collect { signalTs ->
                if (signalTs > lastHandledSignal) {
                    lastHandledSignal = signalTs
                    if (_activeNavRouteFlow.value != null) {
                        stopActiveNavigation(calledFromService = true)
                    }
                }
            }
        }
    }

    private fun observeActiveNavigation() {
        viewModelScope.launch {
            combine(
                currentLocation,
                _activeNavRouteFlow,
                _voiceGuidanceMode
            ) { loc, route, voiceMode ->
                Triple(loc, route, voiceMode)
            }.collect { (loc, route, voiceMode) ->
                if (route == null) {
                    _activeNavigation.value = null
                    return@collect
                }
                if (loc == null) {
                    val existing = _activeNavigation.value
                    if (existing != null && existing.route.id == route.id) {
                        _activeNavigation.value = existing.copy(voiceMode = voiceMode)
                    }
                    return@collect
                }

                val tick = navEngine.onLocationUpdate(
                    location = loc,
                    voiceMode = voiceMode,
                    isRerouting = isReroutingActive,
                    isOfflineRerouteBlocked = isOfflineRerouteBlockedFlag,
                    rerouteStatusNote = rerouteStatusNoteText
                ) ?: return@collect

                var activeState = tick.state
                if (!activeState.isOffRoute && isOfflineRerouteBlockedFlag) {
                    isOfflineRerouteBlockedFlag = false
                    rerouteStatusNoteText = null
                    activeState = activeState.copy(
                        isOfflineRerouteBlocked = false,
                        rerouteStatusNote = null
                    )
                }
                _activeNavigation.value = activeState

                voiceGuidance.evaluateAndSpeak(activeState, loc.speed)

                val nowMs = System.currentTimeMillis()
                val stepChanged = activeState.currentStepIndex != lastNavNotifStepIdx
                if (stepChanged || nowMs - lastNavNotifSyncMs >= 2_500L || activeState.hasArrived || activeState.isOffRoute) {
                    lastNavNotifStepIdx = activeState.currentStepIndex
                    lastNavNotifSyncMs = nowMs
                    val notifSummary = when {
                        activeState.hasArrived -> "Arrived at ${route.destinationName}"
                        activeState.isRerouting -> "Off route • Recalculating..."
                        activeState.isOffRoute -> "Off route (${activeState.crossTrackDistanceMeters.toInt()}m) • ${formatNavDistance(activeState.remainingDistanceMeters)} left"
                        else -> {
                            val stepInstr = (activeState.nextStep ?: activeState.currentStep)?.instruction ?: route.destinationName
                            "${formatNavDistance(activeState.distanceToNextTurnMeters)} • $stepInstr (${formatNavDistance(activeState.remainingDistanceMeters)} • ${formatNavDuration(activeState.remainingDurationSeconds)})"
                        }
                    }
                    repository.updateActiveNavNotificationText(notifSummary)
                    if (stepChanged || activeState.hasArrived) {
                        LocationForegroundService.refreshNavigationNotification(app)
                    }
                }

                if (tick.shouldRequestReroute) {
                    navEngine.markRerouteTriggered()
                    val online = placeSearchManager.isNetworkConnected()
                    _isNetworkOnline.value = online
                    val hasOfflineRoads = if (online) {
                        true
                    } else {
                        offlineRoutingPackManager.hasPackCovering(
                            loc.latitude,
                            loc.longitude,
                            route.destinationLat,
                            route.destinationLon
                        )
                    }
                    if (online || hasOfflineRoads) {
                        launchAutoReroute(loc, route)
                    } else {
                        isOfflineRerouteBlockedFlag = true
                        rerouteStatusNoteText = "Offline — return to highlighted route"
                        _activeNavigation.value = activeState.copy(
                            isOfflineRerouteBlocked = true,
                            rerouteStatusNote = rerouteStatusNoteText
                        )
                    }
                }
            }
        }
    }

    private fun launchAutoReroute(origin: LocationPoint, oldRoute: NavRoute) {
        rerouteJob?.cancel()
        isReroutingActive = true
        isOfflineRerouteBlockedFlag = false
        rerouteStatusNoteText = "Recalculating route..."
        _activeNavigation.value = _activeNavigation.value?.copy(
            isRerouting = true,
            isOfflineRerouteBlocked = false,
            rerouteStatusNote = rerouteStatusNoteText
        )
        rerouteJob = viewModelScope.launch {
            val res = routingProvider.computeRoutes(
                originLat = origin.latitude,
                originLon = origin.longitude,
                destinationName = oldRoute.destinationName,
                destinationLat = oldRoute.destinationLat,
                destinationLon = oldRoute.destinationLon,
                profile = oldRoute.profile,
                includeAlternatives = false
            )
            if (_activeNavRouteFlow.value == null) return@launch
            res.onSuccess { routes ->
                val updated = routes.firstOrNull()
                if (updated != null) {
                    isReroutingActive = false
                    isOfflineRerouteBlockedFlag = false
                    rerouteStatusNoteText = null
                    navEngine.setRoute(updated, resetRerouteCooldown = false)
                    val firstInstr = updated.steps.firstOrNull()?.instruction?.takeIf { it.isNotBlank() }
                    val suppressStart = _voiceGuidanceMode.value == VoiceGuidanceMode.VOICE_ON && firstInstr != null
                    voiceGuidance.resetForRoute(updated.id, suppressStartPrompt = suppressStart)
                    _activeNavRouteFlow.value = updated
                    repository.saveCachedNavRoute(updated, isActive = true)
                    val rerouteMsg = if (suppressStart) {
                        "Route updated. $firstInstr"
                    } else {
                        "Route updated."
                    }
                    voiceGuidance.speakAlert(rerouteMsg, _voiceGuidanceMode.value)
                } else {
                    isReroutingActive = false
                    rerouteStatusNoteText = "No alternate road route found"
                    _activeNavigation.value = _activeNavigation.value?.copy(
                        isRerouting = false,
                        rerouteStatusNote = rerouteStatusNoteText
                    )
                }
            }.onFailure { err ->
                isReroutingActive = false
                val offlineNow = !placeSearchManager.isNetworkConnected()
                _isNetworkOnline.value = !offlineNow
                isOfflineRerouteBlockedFlag = offlineNow
                rerouteStatusNoteText = if (offlineNow) {
                    "Offline — return to highlighted route"
                } else {
                    err.message?.take(60) ?: "Reroute failed; retrying soon"
                }
                _activeNavigation.value = _activeNavigation.value?.copy(
                    isRerouting = false,
                    isOfflineRerouteBlocked = isOfflineRerouteBlockedFlag,
                    rerouteStatusNote = rerouteStatusNoteText
                )
            }
        }
    }

    fun requestDirectionsPreview(
        destinationName: String,
        destinationLat: Double,
        destinationLon: Double,
        profile: NavProfile = NavProfile.DRIVING
    ) {
        if (!destinationLat.isFinite() || !destinationLon.isFinite()) return
        val origin = currentLocation.value ?: lastKnownCachedLocation.value
        if (origin == null) {
            _navPreviewState.value = NavPreviewState.Error(
                destinationName = destinationName,
                destinationLat = destinationLat,
                destinationLon = destinationLon,
                profile = profile,
                message = "Waiting for a GPS or cached position before calculating directions.",
                cachedFallbackRoute = null
            )
            return
        }

        routePreviewJob?.cancel()
        _isMapFollowPaused.value = true
        _navPreviewState.value = NavPreviewState.Loading(
            destinationName = destinationName,
            destinationLat = destinationLat,
            destinationLon = destinationLon,
            profile = profile
        )

        routePreviewJob = viewModelScope.launch {
            val onlineNow = placeSearchManager.isNetworkConnected()
            _isNetworkOnline.value = onlineNow
            val cachedFallback = repository.findCachedNavRouteNear(
                originLat = origin.latitude,
                originLon = origin.longitude,
                destinationLat = destinationLat,
                destinationLon = destinationLon,
                profile = profile
            )

            val result = routingProvider.computeRoutes(
                originLat = origin.latitude,
                originLon = origin.longitude,
                destinationName = destinationName,
                destinationLat = destinationLat,
                destinationLon = destinationLon,
                profile = profile,
                includeAlternatives = true
            )
            result.onSuccess { routes ->
                if (routes.isNotEmpty()) {
                    repository.saveCachedNavRoute(routes.first(), isActive = false)
                    _navPreviewState.value = NavPreviewState.Ready(
                        destinationName = destinationName,
                        destinationLat = destinationLat,
                        destinationLon = destinationLon,
                        profile = profile,
                        routes = routes,
                        selectedIndex = 0
                    )
                } else {
                    _navPreviewState.value = NavPreviewState.Error(
                        destinationName = destinationName,
                        destinationLat = destinationLat,
                        destinationLon = destinationLon,
                        profile = profile,
                        message = "No road route could be calculated for ${profile.label}.",
                        cachedFallbackRoute = cachedFallback
                    )
                }
            }.onFailure { err ->
                val offlineMsg = if (!onlineNow) {
                    if (cachedFallback != null) {
                        "Offline: a cached route to this destination is available."
                    } else {
                        err.message ?: "Offline and no local road pack covers this route."
                    }
                } else {
                    err.message ?: "Unable to fetch directions."
                }
                _navPreviewState.value = NavPreviewState.Error(
                    destinationName = destinationName,
                    destinationLat = destinationLat,
                    destinationLon = destinationLon,
                    profile = profile,
                    message = offlineMsg,
                    cachedFallbackRoute = cachedFallback
                )
            }
        }
    }

    fun selectPreviewRoute(index: Int) {
        val current = _navPreviewState.value as? NavPreviewState.Ready ?: return
        if (current.routes.isEmpty()) return
        _navPreviewState.value = current.copy(selectedIndex = index.coerceIn(0, current.routes.lastIndex))
    }

    fun dismissDirectionsPreview() {
        routePreviewJob?.cancel()
        _navPreviewState.value = NavPreviewState.Idle
    }

    fun startActiveNavigation(routeOverride: NavRoute? = null): Boolean {
        val chosenRoute = routeOverride
            ?: (_navPreviewState.value as? NavPreviewState.Ready)?.selectedRoute
            ?: (_navPreviewState.value as? NavPreviewState.Error)?.cachedFallbackRoute
            ?: return false

        routePreviewJob?.cancel()
        rerouteJob?.cancel()
        _navPreviewState.value = NavPreviewState.Idle
        _importedRoute.value = null
        viewModelScope.launch { repository.saveImportedRoute(null) }
        _isBacktrackingActiveTrail.value = false
        if (_activeGuideTarget.value?.badge == "ROUTE" || _activeGuideTarget.value?.badge == "BACKTRACK") {
            _activeGuideTarget.value = null
        }
        _inspectedTrail.value = null
        _selectedSearchPin.value = null
        toggleFollowUser(true)

        isReroutingActive = false
        isOfflineRerouteBlockedFlag = false
        rerouteStatusNoteText = null
        lastNavNotifStepIdx = -1
        lastNavNotifSyncMs = 0L

        navEngine.setRoute(chosenRoute, resetRerouteCooldown = true)
        voiceGuidance.ensureInitialized()
        voiceGuidance.resetForRoute(chosenRoute.id)
        _activeNavRouteFlow.value = chosenRoute

        val seedLoc = currentLocation.value ?: lastKnownCachedLocation.value
        if (seedLoc != null) {
            navEngine.onLocationUpdate(seedLoc, _voiceGuidanceMode.value)?.let { tick ->
                _activeNavigation.value = tick.state
                voiceGuidance.evaluateAndSpeak(tick.state, seedLoc.speed)
            }
        } else {
            val firstStep = chosenRoute.steps.firstOrNull()
            val secondStep = chosenRoute.steps.getOrNull(1)
            val fallbackPoint = chosenRoute.points.firstOrNull()
            val fallbackLat = fallbackPoint?.latitude ?: chosenRoute.originLat
            val fallbackLon = fallbackPoint?.longitude ?: chosenRoute.originLon
            _activeNavigation.value = ActiveNavigationState(
                route = chosenRoute,
                currentStepIndex = 0,
                currentStep = firstStep,
                nextStep = secondStep,
                distanceToNextTurnMeters = firstStep?.distanceMeters ?: chosenRoute.totalDistanceMeters,
                remainingDistanceMeters = chosenRoute.totalDistanceMeters,
                remainingDurationSeconds = chosenRoute.totalDurationSeconds,
                etaEpochMs = System.currentTimeMillis() + (chosenRoute.totalDurationSeconds * 1000.0).toLong(),
                nearestPointIndex = 0,
                crossTrackDistanceMeters = 0.0,
                snappedLatitude = fallbackLat,
                snappedLongitude = fallbackLon,
                snappedBearingDegrees = 0f,
                isSnappedToRoad = true,
                isOffRoute = false,
                voiceMode = _voiceGuidanceMode.value,
                nearestRouteLat = fallbackLat,
                nearestRouteLon = fallbackLon,
                currentSpeedLimitKmh = if (chosenRoute.profile == NavProfile.DRIVING || chosenRoute.profile == NavProfile.MOTORCYCLE) {
                    chosenRoute.segmentSpeedLimitsKmh.firstOrNull()?.takeIf { it > 0 }
                        ?: firstStep?.maxSpeedKmh?.takeIf { it > 0 }
                } else null
            )
        }

        val firstInstr = chosenRoute.steps.firstOrNull()?.instruction ?: "Proceed to ${chosenRoute.destinationName}"
        repository.updateActiveNavNotificationText(
            "$firstInstr • ${chosenRoute.formattedDistance} (${chosenRoute.formattedDuration})"
        )
        viewModelScope.launch {
            repository.saveCachedNavRoute(chosenRoute, isActive = true)
        }
        LocationForegroundService.startNavigationMode(app)
        return true
    }

    fun stopActiveNavigation(calledFromService: Boolean = false) {
        rerouteJob?.cancel()
        isReroutingActive = false
        isOfflineRerouteBlockedFlag = false
        rerouteStatusNoteText = null
        lastNavNotifStepIdx = -1
        lastNavNotifSyncMs = 0L

        navEngine.clear()
        voiceGuidance.stopSpeaking()
        _activeNavRouteFlow.value = null
        _activeNavigation.value = null
        repository.updateActiveNavNotificationText(null)
        viewModelScope.launch {
            repository.clearActiveNavRouteFlag()
        }
        if (!calledFromService) {
            LocationForegroundService.stopNavigationMode(app)
        }
        if (activeSession.value == null && isUiForeground) {
            startStandbyLocationUpdates()
        }
    }

    fun cycleVoiceGuidanceMode() {
        val next = when (_voiceGuidanceMode.value) {
            VoiceGuidanceMode.VOICE_ON -> VoiceGuidanceMode.ALERTS_ONLY
            VoiceGuidanceMode.ALERTS_ONLY -> VoiceGuidanceMode.MUTED
            VoiceGuidanceMode.MUTED -> VoiceGuidanceMode.VOICE_ON
        }
        _voiceGuidanceMode.value = next
        if (next == VoiceGuidanceMode.MUTED) {
            voiceGuidance.stopSpeaking()
        } else {
            val prompt = if (next == VoiceGuidanceMode.VOICE_ON) "Voice guidance on." else "Voice alerts only."
            voiceGuidance.speakAlert(prompt, next)
        }
    }

    fun triggerManualReroute() {
        val route = _activeNavRouteFlow.value ?: return
        val loc = currentLocation.value ?: lastKnownCachedLocation.value ?: return
        val online = placeSearchManager.isNetworkConnected()
        _isNetworkOnline.value = online
        viewModelScope.launch {
            val hasOfflineRoads = if (online) {
                true
            } else {
                offlineRoutingPackManager.hasPackCovering(
                    loc.latitude,
                    loc.longitude,
                    route.destinationLat,
                    route.destinationLon
                )
            }
            if (!online && !hasOfflineRoads) {
                isOfflineRerouteBlockedFlag = true
                rerouteStatusNoteText = "Offline — return to highlighted route"
                _activeNavigation.value = _activeNavigation.value?.copy(
                    isOfflineRerouteBlocked = true,
                    rerouteStatusNote = rerouteStatusNoteText
                )
                return@launch
            }
            navEngine.markRerouteTriggered()
            launchAutoReroute(loc, route)
        }
    }

    fun cacheRouteCorridor(route: NavRoute): String {
        if (route.points.size < 2) return "Route has too few points to cache."
        val isActive = _activeNavRouteFlow.value?.id == route.id
        viewModelScope.launch {
            repository.saveCachedNavRoute(route, isActive = isActive)
        }
        return app.cacheNavRouteCorridor(route, settings.value.mapTileType)
    }

    override fun onCleared() {
        super.onCleared()
        routePreviewJob?.cancel()
        rerouteJob?.cancel()
        voiceGuidance.stopSpeaking()
        stopStandbyLocationUpdates()
        standbyCellJob?.cancel()
        networkCallback?.let { cb ->
            try {
                val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
                cm?.unregisterNetworkCallback(cb)
            } catch (_: Exception) {}
        }
        networkCallback = null
    }

    fun setTrackingMode(mode: TrackingMode) {
        lastModeSwitchMs = System.currentTimeMillis()
        lastModeSwitchElapsedNs = android.os.SystemClock.elapsedRealtimeNanos()
        repository.setTrackingModeSync(mode)
        stopStandbyLocationUpdates()
        cellRefreshJob?.cancel()

        if (mode == TrackingMode.POWER_SAVER) {
            lastCellularFallbackKey = null
            lastCellularFallbackTimeMs = 0L
        }

        viewModelScope.launch {
            repository.setTrackingMode(mode)
            startStandbyCellPolling(forceFreshOnFirstTick = (mode == TrackingMode.POWER_SAVER))
            if (mode == TrackingMode.POWER_SAVER) {
                // Force immediate cellular fix check if cached mast exists, then refresh fresh modem towers
                val curLoc = currentLocation.value
                _cellTowerLocation.value?.let { towerLoc ->
                    if (curLoc == null || curLoc.provider != "cellular") {
                        lastCellularFallbackKey = "${towerLoc.cellId}_${towerLoc.lac}"
                        lastCellularFallbackTimeMs = System.currentTimeMillis()
                        repository.recordLocation(
                            LocationPoint(
                                latitude = towerLoc.latitude,
                                longitude = towerLoc.longitude,
                                accuracy = towerLoc.rangeMeters.toFloat(),
                                speed = 0f,
                                altitude = 0.0,
                                bearing = 0f,
                                provider = "cellular",
                                timestamp = lastCellularFallbackTimeMs,
                                sessionId = activeSession.value?.id ?: "cellular_standby"
                            )
                        )
                    }
                }
                refreshCellTowers()
            }
            val currentSession = activeSession.value
            if (currentSession != null) {
                if (LocationForegroundService.isServiceActive) {
                    LocationForegroundService.updateMode(getApplication(), mode)
                } else if (currentSession.isPaused) {
                    LocationForegroundService.startServicePaused(getApplication(), mode)
                } else {
                    LocationForegroundService.startService(getApplication(), mode)
                }
            } else {
                // Keep foreground protection service synchronized with newly selected mode first,
                // then align client standby updates so both use the same active mode immediately.
                LocationForegroundService.updateMode(getApplication(), mode)
                startStandbyLocationUpdates(mode, forceImmediateFix = true)
            }
        }
    }

    fun addGeofence(
        name: String,
        latitude: Double,
        longitude: Double,
        radius: Float,
        category: GeofenceCategory,
        colorHex: String,
        alertOnEntry: Boolean = true,
        alertOnExit: Boolean = true,
        isEnabled: Boolean = false
    ) {
        viewModelScope.launch {
            val zone = GeofenceZone(
                id = UUID.randomUUID().toString(),
                name = name,
                latitude = latitude,
                longitude = longitude,
                radiusMeters = radius,
                category = category,
                colorHex = colorHex,
                alertOnEntry = alertOnEntry,
                alertOnExit = alertOnExit,
                isEnabled = isEnabled
            )
            repository.addGeofence(zone)
            syncGeofencesIfEnabled()
        }
    }

    fun updateGeofence(zone: GeofenceZone) {
        viewModelScope.launch {
            repository.updateGeofence(zone)
            syncGeofencesIfEnabled()
        }
    }

    fun toggleGeofenceEnabled(id: String, enabled: Boolean) {
        viewModelScope.launch {
            repository.setGeofenceEnabled(id, enabled)
            syncGeofencesIfEnabled()
        }
    }

    fun deleteGeofence(id: String) {
        viewModelScope.launch {
            repository.deleteGeofence(id)
            syncGeofencesIfEnabled()
        }
    }

    fun clearGeofenceAlerts() {
        viewModelScope.launch {
            repository.clearGeofenceAlerts()
        }
    }

    private fun syncGeofencesIfEnabled() {
        if (_settings.value.geofenceNotificationEnabled) {
            geofenceManager.syncGeofences(
                repository.geofenceZones.value,
                true,
                _settings.value.geofenceHysteresisMeters
            )
        }
    }

    fun beginMapPickForGeofence(draft: GeofencePickDraft) {
        _geofencePickDraft.value = draft
        _isPickingGeofenceCenter.value = true
    }

    fun completeMapPick(lat: Double, lon: Double) {
        val current = _geofencePickDraft.value
        if (current != null) {
            _geofencePickDraft.value = current.copy(latitude = lat, longitude = lon)
        }
        _isPickingGeofenceCenter.value = false
    }

    fun cancelMapPick() {
        _isPickingGeofenceCenter.value = false
        _geofencePickDraft.value = null
    }

    fun clearGeofencePickDraft() {
        _geofencePickDraft.value = null
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            if (_inspectedTrail.value?.session?.id == sessionId) {
                _inspectedTrail.value = null
                lastHandledInspectedTrailId = null
            }
            val wasActive = repository.deleteSession(sessionId)
            if (wasActive) {
                LocationForegroundService.stopTrackingOrDowngrade(getApplication())
                startStandbyLocationUpdates()
            }
        }
    }

    fun renameSession(sessionId: String, newName: String) {
        viewModelScope.launch {
            repository.renameSession(sessionId, newName)
            val currentInspected = _inspectedTrail.value
            if (currentInspected != null && currentInspected.session.id == sessionId) {
                _inspectedTrail.value = currentInspected.copy(
                    session = currentInspected.session.copy(name = newName.trim())
                )
            }
        }
    }

    fun loadWaypointsForSession(sessionId: String, onResult: (List<TrailWaypoint>) -> Unit) {
        viewModelScope.launch {
            onResult(repository.getWaypointsForSession(sessionId))
        }
    }

    fun deleteWaypoint(
        waypointId: String,
        sessionId: String,
        onUpdated: ((List<TrailWaypoint>) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val remaining = repository.deleteWaypoint(waypointId, sessionId)
            val currentInspected = _inspectedTrail.value
            if (currentInspected != null && currentInspected.session.id == sessionId) {
                _inspectedTrail.value = currentInspected.copy(
                    session = currentInspected.session.copy(waypointCount = remaining.size),
                    waypoints = remaining
                )
            }
            onUpdated?.invoke(remaining)
        }
    }

    fun updateWaypoint(
        waypointId: String,
        sessionId: String,
        name: String,
        note: String,
        photoPickerUri: String? = null,
        removePhoto: Boolean = false,
        onUpdated: ((List<TrailWaypoint>, Boolean) -> Unit)? = null
    ) {
        viewModelScope.launch {
            var photoFailed = false
            val newPhotoPath: String? = if (!removePhoto && !photoPickerUri.isNullOrBlank()) {
                if (photoPickerUri.startsWith("/")) {
                    photoPickerUri
                } else {
                    repository.copyPhotoToAppStorage(photoPickerUri).also { copied ->
                        if (copied == null) photoFailed = true
                    }
                }
            } else {
                null
            }
            val updated = try {
                repository.updateWaypoint(
                    waypointId = waypointId,
                    sessionId = sessionId,
                    name = name,
                    note = note,
                    newPhotoUri = newPhotoPath,
                    clearPhoto = removePhoto
                )
            } catch (e: Exception) {
                if (!newPhotoPath.isNullOrBlank() && !newPhotoPath.equals(photoPickerUri)) {
                    repository.deleteAppPhotoFileIfUnused(newPhotoPath)
                }
                throw e
            }
            val currentInspected = _inspectedTrail.value
            if (currentInspected != null && currentInspected.session.id == sessionId) {
                _inspectedTrail.value = currentInspected.copy(
                    session = currentInspected.session.copy(waypointCount = updated.size),
                    waypoints = updated
                )
            }
            onUpdated?.invoke(updated, photoFailed)
        }
    }

    fun inspectSessionOnMap(session: TrackingSession, onResult: ((Boolean) -> Unit)? = null) {
        viewModelScope.launch {
            val points = repository.getPointsForSession(session.id)
            val waypoints = repository.getWaypointsForSession(session.id)
            if (points.isEmpty() && waypoints.isEmpty()) {
                onResult?.invoke(false)
                return@launch
            }
            _isMapFollowPaused.value = true
            lastHandledInspectedTrailId = null
            _inspectedTrail.value = InspectedTrail(session, points, waypoints)
            onResult?.invoke(true)
        }
    }

    fun clearInspectedTrail() {
        _inspectedTrail.value = null
        lastHandledInspectedTrailId = null
    }

    fun saveParkedSpot(
        latitude: Double,
        longitude: Double,
        name: String = "Parked Vehicle / Camp",
        note: String = ""
    ) {
        if (!latitude.isFinite() || !longitude.isFinite() || (latitude == 0.0 && longitude == 0.0)) return
        repository.saveParkedSpot(
            ParkedSpot(
                name = name.trim().ifBlank { "Parked Vehicle / Camp" },
                note = note.trim(),
                latitude = latitude,
                longitude = longitude,
                savedAtMs = System.currentTimeMillis()
            )
        )
    }

    fun clearParkedSpot() {
        val currentSpot = repository.parkedSpot.value
        if (currentSpot != null && _activeGuideTarget.value?.let {
                it.latitude == currentSpot.latitude && it.longitude == currentSpot.longitude
            } == true
        ) {
            _activeGuideTarget.value = null
        }
        repository.clearParkedSpot()
    }

    fun setTargetFinder(label: String, latitude: Double, longitude: Double, badge: String = "TARGET") {
        if (!latitude.isFinite() || !longitude.isFinite() || (latitude == 0.0 && longitude == 0.0)) return
        _activeGuideTarget.value = ActiveGuideTarget(
            label = label.ifBlank { "Target Location" },
            badge = badge,
            latitude = latitude,
            longitude = longitude
        )
    }

    fun clearTargetFinder() {
        _activeGuideTarget.value = null
    }

    fun importRouteFromContent(
        rawContent: String,
        fallbackName: String,
        extensionHint: String?,
        onResult: (Result<ImportedRoute>) -> Unit
    ) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                TrackImporter.parse(
                    rawContent = rawContent,
                    fallbackName = fallbackName,
                    hintExtension = extensionHint
                )
            }
            result.onSuccess { route ->
                _isBacktrackingActiveTrail.value = false
                _isMapFollowPaused.value = true
                lastHandledImportedRouteId = null
                _importedRoute.value = route
                repository.saveImportedRoute(route)
            }
            onResult(result)
        }
    }

    fun clearImportedRoute() {
        _importedRoute.value = null
        lastHandledImportedRouteId = null
        viewModelScope.launch { repository.saveImportedRoute(null) }
    }

    fun startBacktrackActiveTrail(): Boolean {
        val pts = activeTrailPoints.value
        if (pts.size < 2) return false
        _importedRoute.value = null
        viewModelScope.launch { repository.saveImportedRoute(null) }
        lastRouteNavKey = null
        lastRouteMatchedIdx = null
        _isBacktrackingActiveTrail.value = true
        val reversed = pts.reversed()
        lastBacktrackPointCount = reversed.size
        val loc = currentLocation.value
        val match = loc?.let {
            ElevationAnalyzer.evaluateRouteProgress(it.latitude, it.longitude, reversed, null)
        }
        if (match != null) {
            lastRouteMatchedIdx = match.nearestPointIndex
            _routeProgress.value = match
        }
        val targetPt = if (match != null) {
            match.targetLatitude to match.targetLongitude
        } else {
            val nextBack = reversed.getOrElse(1) { reversed.first() }
            nextBack.latitude to nextBack.longitude
        }
        val baseName = activeSession.value?.name ?: "Return"
        _activeGuideTarget.value = ActiveGuideTarget(
            label = "Backtrack Leg ($baseName)",
            badge = "BACKTRACK",
            latitude = targetPt.first,
            longitude = targetPt.second
        )
        return true
    }

    fun startRouteGuidance(): Boolean {
        val route = _importedRoute.value ?: return false
        val pts = route.points
        if (pts.isEmpty()) return false
        val loc = currentLocation.value
        val match = loc?.let {
            ElevationAnalyzer.evaluateRouteProgress(it.latitude, it.longitude, pts, lastRouteMatchedIdx)
        }
        if (match != null) {
            lastRouteMatchedIdx = match.nearestPointIndex
            _routeProgress.value = match
        }
        val targetLat = match?.targetLatitude ?: pts.first().latitude
        val targetLon = match?.targetLongitude ?: pts.first().longitude
        val isNearEnd = match != null && (match.distanceToEndMeters <= 50.0 || match.nearestPointIndex >= (pts.size - 2).coerceAtLeast(0))
        _activeGuideTarget.value = ActiveGuideTarget(
            label = if (isNearEnd) "${route.name} Finish" else "Next Turn (${route.name})",
            badge = "ROUTE",
            latitude = targetLat,
            longitude = targetLon
        )
        return true
    }

    fun stopBacktrackActiveTrail() {
        _isBacktrackingActiveTrail.value = false
        lastRouteNavKey = null
        lastRouteMatchedIdx = null
        lastBacktrackPointCount = 0
        if (_activeGuideTarget.value?.badge == "BACKTRACK") {
            _activeGuideTarget.value = null
        }
    }

    fun loadElevationSummaryForSession(
        sessionId: String,
        onResult: (ElevationSummary) -> Unit
    ) {
        viewModelScope.launch {
            val points = repository.getPointsForSession(sessionId)
            val summary = withContext(Dispatchers.Default) {
                ElevationAnalyzer.analyze(points)
            }
            onResult(summary)
        }
    }

    fun exportSession(
        session: TrackingSession,
        format: ExportFormat,
        onReady: (ExportPayload?) -> Unit
    ) {
        if (_exportingSessionId.value != null) return
        _exportingSessionId.value = session.id
        viewModelScope.launch {
            try {
                val points = repository.getPointsForSession(session.id)
                val waypoints = repository.getWaypointsForSession(session.id)
                if (points.isEmpty() && waypoints.isEmpty()) {
                    onReady(null)
                    return@launch
                }
                val payload = withContext(Dispatchers.Default) {
                    val content = TrackExporter.export(session, points, waypoints, format)
                    val fileName = TrackExporter.buildSafeFileName(session.name, format)
                    val lineCount = if (content.isEmpty()) 0 else content.count { it == '\n' } + 1
                    val byteSize = content.toByteArray(Charsets.UTF_8).size
                    ExportPayload(
                        sessionName = session.name,
                        format = format,
                        content = content,
                        suggestedFileName = fileName,
                        trackpointCount = points.size,
                        waypointCount = waypoints.size,
                        lineCount = lineCount,
                        byteSize = byteSize
                    )
                }
                _pendingExportPayload.value = payload
                onReady(payload)
            } finally {
                _exportingSessionId.value = null
            }
        }
    }

    fun hasCellLocationPermission(): Boolean = cellManager.hasFineLocationPermission()

    fun refreshCellTowers() {
        val scanToken = cellScanToken.incrementAndGet()
        cellRefreshJob?.cancel()
        cellRefreshJob = viewModelScope.launch {
            _isRefreshingCells.value = true
            try {
                val towers = cellManager.requestFreshCellTowers()
                repository.updateCellTowers(towers)
                cellLookupRefreshTrigger.value += 1
            } finally {
                if (cellScanToken.get() == scanToken && !forceNextCellRefresh.get()) {
                    _isRefreshingCells.value = false
                }
            }
        }
    }

    fun refreshServingMastOnline() {
        cellScanToken.incrementAndGet()
        _isRefreshingCells.value = true
        forceNextCellRefresh.set(true)
        cellLookupRefreshTrigger.value += 1
    }

    fun focusLocalMapTarget(target: MapFocusTarget) {
        _localMapFocusTarget.value = target
    }

    fun clearLocalMapFocusTarget() {
        _localMapFocusTarget.value = null
    }

    fun updateSpeedUnit(unit: com.geotrace.model.SpeedUnit) {
        repository.saveSpeedUnit(unit)
        _settings.value = _settings.value.copy(speedUnit = unit)
    }

    fun updateCoordinateFormat(format: com.geotrace.model.CoordinateFormat) {
        repository.saveCoordinateFormat(format)
        _settings.value = _settings.value.copy(coordinateFormat = format)
    }

    fun updateMapTileType(tileType: com.geotrace.model.MapTileType) {
        repository.saveMapTileType(tileType)
        _settings.value = _settings.value.copy(mapTileType = tileType)
    }

    fun updateMapViewportBounds(box: org.osmdroid.util.BoundingBox) {
        _currentMapBoundingBox.value = box
    }

    fun computeBoundingBoxAround(lat: Double, lng: Double, radiusKm: Double): org.osmdroid.util.BoundingBox {
        return offlineMapManager.computeBoundingBoxAround(lat, lng, radiusKm)
    }

    fun estimateOfflineRegion(
        box: org.osmdroid.util.BoundingBox,
        tileType: MapTileType,
        minZoom: Int,
        maxZoom: Int
    ): Pair<Int, Float> {
        return offlineMapManager.estimateRegionTilesAndMb(box, tileType, minZoom, maxZoom)
    }

    fun estimateCorridorRegion(
        points: List<LocationPoint>,
        halfWidthKm: Double = 1.5,
        tileType: MapTileType,
        minZoom: Int,
        maxZoom: Int
    ): Pair<Int, Float> {
        val (tiles, mb, _) = com.geotrace.service.OfflineMapManager.estimateCorridorTilesAndMb(
            points = points,
            halfWidthKm = halfWidthKm,
            tileType = tileType,
            minZoom = minZoom,
            maxZoom = maxZoom
        )
        return tiles to mb
    }

    fun startOfflineRegionDownload(
        name: String,
        box: org.osmdroid.util.BoundingBox,
        tileType: MapTileType,
        minZoom: Int,
        maxZoom: Int,
        includeRoads: Boolean = true
    ) {
        app.startOfflineRegionDownload(name, box, tileType, minZoom, maxZoom, includeRoads)
    }

    fun startCorridorOfflineDownload(
        name: String,
        points: List<LocationPoint>,
        halfWidthKm: Double = 1.5,
        tileType: MapTileType,
        minZoom: Int,
        maxZoom: Int,
        includeRoads: Boolean = true
    ) {
        app.startCorridorOfflineDownload(name, points, halfWidthKm, tileType, minZoom, maxZoom, includeRoads)
    }

    fun startRoadOnlyRegionDownload(
        name: String,
        box: org.osmdroid.util.BoundingBox?,
        corridorPoints: List<LocationPoint>?,
        halfWidthKm: Double = 1.5,
        tileType: MapTileType
    ) {
        app.startRoadOnlyRegionDownload(name, box, corridorPoints, halfWidthKm, tileType)
    }

    fun refreshOfflineRegionPois(region: OfflineMapRegion) {
        app.refreshOfflineRegionPois(region)
    }

    fun refreshOfflineRegionRoads(region: OfflineMapRegion) {
        app.refreshOfflineRegionRoads(region)
    }

    fun cancelOfflineRegionRoads(regionId: String) {
        app.cancelOfflineRegionRoads(regionId)
    }

    fun clearOfflinePoiStatus() {
        app.clearOfflinePoiStatus()
    }

    fun clearOfflineRoutingStatus() {
        offlineRoutingPackManager.clearStatusMessage()
    }

    fun cancelOfflineRegionDownload() {
        offlineMapManager.cancelActiveDownload()
    }

    fun clearOfflineDownloadError() {
        offlineMapManager.clearDownloadError()
    }

    fun deleteOfflineMapRegion(id: String) {
        viewModelScope.launch {
            offlineRoutingPackManager.cancelIndexing(id)
            val (deleted, remaining) = repository.deleteOfflineMapRegion(id)
            offlineRoutingPackManager.deletePack(id)
            if (deleted != null && deleted.tileCount > 0) {
                offlineMapManager.deleteTilesForRegion(deleted, remaining)
            }
        }
    }

    fun toggleOfflineRegionsOverlay(show: Boolean) {
        repository.saveShowOfflineRegionsOverlay(show)
        _settings.value = _settings.value.copy(showOfflineRegionsOverlay = show)
    }

    fun clearAllTileCache() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            offlineMapManager.clearAllTileCache()
            offlineRoutingPackManager.clearAllPacks()
            repository.clearAllOfflineMapRegions()
        }
    }

    fun refreshTileCacheSize() {
        viewModelScope.launch {
            offlineMapManager.refreshCacheSizeAsync()
            offlineRoutingPackManager.refreshTotalSizeAsync()
        }
    }

    fun toggleAccuracyRing(show: Boolean) {
        repository.saveShowAccuracyRing(show)
        _settings.value = _settings.value.copy(showAccuracyRing = show)
    }

    fun toggleFollowUser(follow: Boolean) {
        repository.saveFollowUserLocation(follow)
        _settings.value = _settings.value.copy(followUserLocation = follow)
        if (follow) {
            _isMapFollowPaused.value = false
        }
    }

    fun toggleAutoRotateHeadingUp(enabled: Boolean) {
        repository.saveAutoRotateHeadingUp(enabled)
        _settings.value = _settings.value.copy(autoRotateHeadingUp = enabled)
    }

    fun setMapFollowPaused(paused: Boolean) {
        _isMapFollowPaused.value = paused
    }

    fun updateJitterThreshold(thresholdMeters: Float) {
        repository.saveJitterThreshold(thresholdMeters)
        _settings.value = _settings.value.copy(stationaryJitterThresholdMeters = thresholdMeters)
    }

    fun calculateDistanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        return repository.calculateDistanceMeters(lat1, lon1, lat2, lon2)
    }

    fun toggleKeepScreenOn(keepOn: Boolean) {
        repository.saveKeepScreenOn(keepOn)
        _settings.value = _settings.value.copy(keepScreenOn = keepOn)
    }

    fun updateThemeMode(mode: com.geotrace.model.AppThemeMode) {
        repository.saveThemeMode(mode)
        _settings.value = _settings.value.copy(themeMode = mode)
    }

    fun toggleCellTowerPin(show: Boolean) {
        repository.saveShowCellTowerPin(show)
        _settings.value = _settings.value.copy(showCellTowerPin = show)
    }

    fun updateOpenCellIdApiKey(apiKey: String) {
        val cleaned = apiKey.trim()
        repository.saveOpenCellIdApiKey(cleaned)
        _settings.value = _settings.value.copy(openCellIdApiKey = cleaned)
        viewModelScope.launch {
            com.geotrace.service.OpenCellIdClient.clearCache()
            refreshCellTowers()
        }
    }

    fun clearOfflineTelemetryCache() {
        viewModelScope.launch {
            cellRefreshJob?.cancel()
            repository.clearOfflineGpsAndCellCache()
            _cellTowerLocation.value = null
            _allCellTowerLocations.value = emptyList()
        }
    }

    fun toggleGeofenceNotifications(enabled: Boolean) {
        repository.setGeofenceNotificationsEnabled(enabled)
        _settings.value = _settings.value.copy(geofenceNotificationEnabled = enabled)
        geofenceManager.syncGeofences(geofenceZones.value, enabled, _settings.value.geofenceHysteresisMeters)
    }

    fun updateGeofenceHysteresis(meters: Float) {
        repository.saveGeofenceHysteresis(meters)
        _settings.value = _settings.value.copy(geofenceHysteresisMeters = meters)
        if (_settings.value.geofenceNotificationEnabled) {
            geofenceManager.syncGeofences(geofenceZones.value, true, meters)
        }
    }

    fun toggleGeofenceAccuracyGate(enabled: Boolean) {
        repository.saveGeofenceAccuracyGate(enabled)
        _settings.value = _settings.value.copy(geofenceAccuracyGateEnabled = enabled)
    }

    fun resyncGeofencingApi() {
        val enabled = _settings.value.geofenceNotificationEnabled
        geofenceManager.syncGeofences(geofenceZones.value, enabled, _settings.value.geofenceHysteresisMeters)
    }

    fun sendTestGeofenceNotification(): Boolean {
        if (!_settings.value.geofenceNotificationEnabled) return false
        val targetZone = geofenceZones.value.firstOrNull { it.isEnabled }
            ?: geofenceZones.value.firstOrNull()
        val zoneName = targetZone?.name ?: "Safe Zone Perimeter"
        val emoji = targetZone?.category?.iconEmoji ?: "🛡️"
        val label = targetZone?.category?.label ?: "Safe Zone"
        return com.geotrace.service.GeofenceBroadcastReceiver.sendNotification(
            context = getApplication(),
            title = "$emoji $label: Entered (Test Alert)",
            content = "Geofencing API alert active for $zoneName",
            notificationId = 2999
        )
    }

    fun refreshSearchNetworkStatus() {
        _isNetworkOnline.value = placeSearchManager.isNetworkConnected()
    }

    fun updateSearchQuery(
        query: String,
        deviceAndPeerTargets: List<SearchPlaceResult> = emptyList()
    ) {
        _searchQuery.value = query
        searchJob?.cancel()
        val trimmed = query.trim()
        val onlineNow = placeSearchManager.isNetworkConnected()
        _isNetworkOnline.value = onlineNow
        _searchError.value = null

        searchJob = viewModelScope.launch {
            val curLoc = currentLocation.value
            fun withDist(item: SearchPlaceResult): SearchPlaceResult {
                val d = curLoc?.let { repository.calculateDistanceMeters(it.latitude, it.longitude, item.latitude, item.longitude) }
                return item.copy(distanceMeters = d)
            }

            val localMatches = mutableListOf<SearchPlaceResult>()

            // 1. Direct coordinate / DMS / geo URI / Maps link parser (0ms offline)
            val parsedCoord = placeSearchManager.parseDirectCoordinates(trimmed)
            if (parsedCoord != null) {
                localMatches.add(withDist(parsedCoord))
            }

            // 2. Recent searches (shown when blank or matching query)
            val recents = placeSearchManager.loadRecentSearches().filter {
                trimmed.isBlank() ||
                    it.name.contains(trimmed, ignoreCase = true) ||
                    it.subtitle.contains(trimmed, ignoreCase = true)
            }.map { withDist(it) }

            // 3. Local Geofence Safe Zones
            val safeZoneMatches = geofenceZones.value.filter {
                trimmed.isBlank() ||
                    it.name.contains(trimmed, ignoreCase = true) ||
                    it.category.label.contains(trimmed, ignoreCase = true)
            }.take(if (trimmed.isBlank()) 4 else 8).map { z ->
                withDist(
                    SearchPlaceResult(
                        id = "zone_${z.id}",
                        name = z.name,
                        subtitle = "${z.category.label} • ${z.radiusMeters.toInt()}m radius${if (!z.isEnabled) " (Off)" else ""}",
                        latitude = z.latitude,
                        longitude = z.longitude,
                        source = SearchResultSource.SAFE_ZONE
                    )
                )
            }

            // 4. Saved Offline Map Regions
            val regionMatches = offlineMapRegions.value.filter {
                trimmed.isBlank() || it.name.contains(trimmed, ignoreCase = true)
            }.take(4).map { reg ->
                withDist(
                    SearchPlaceResult(
                        id = "reg_${reg.id}",
                        name = reg.name,
                        subtitle = "${reg.tileType.label} • Offline cached area",
                        latitude = reg.centerLat,
                        longitude = reg.centerLng,
                        source = SearchResultSource.OFFLINE_REGION,
                        bboxNorth = reg.northLat,
                        bboxSouth = reg.southLat,
                        bboxEast = reg.eastLng,
                        bboxWest = reg.westLng
                    )
                )
            }

            // 5. Active, Inspected & Historical Saved Waypoints across all trails
            val liveAndInspectedWpts = (activeWaypoints.value + (inspectedTrail.value?.waypoints ?: emptyList()))
            val dbSavedWpts = if (trimmed.isNotBlank()) repository.searchSavedWaypoints(trimmed, limit = 12) else emptyList()
            val wpts = (liveAndInspectedWpts + dbSavedWpts)
                .distinctBy { it.id }
                .filter {
                    trimmed.isNotBlank() && (
                        it.name.contains(trimmed, ignoreCase = true) ||
                            it.note.contains(trimmed, ignoreCase = true)
                        )
                }
                .take(8)
                .map { wp ->
                    withDist(
                        SearchPlaceResult(
                            id = "wpt_${wp.id}",
                            name = wp.name,
                            subtitle = wp.note.ifBlank { "Manual Trail Waypoint" },
                            latitude = wp.latitude,
                            longitude = wp.longitude,
                            source = SearchResultSource.WAYPOINT,
                            photoUri = wp.photoUri
                        )
                    )
                }

            // 6. Active Group Members, Personal Fleet Devices & P2P Peers
            val deviceMatches = deviceAndPeerTargets.filter {
                trimmed.isNotBlank() && (
                    it.name.contains(trimmed, ignoreCase = true) ||
                        it.subtitle.contains(trimmed, ignoreCase = true)
                    )
            }.take(6).map { withDist(it) }

            // 7. Cached Offline POIs from downloaded regions (SQLite LIKE query or nearest-first blank suggestions)
            val offlinePoiMatches = if (trimmed.isNotBlank()) {
                repository.searchOfflinePlaces(trimmed, limit = 15).map { poi ->
                    withDist(
                        SearchPlaceResult(
                            id = "poi_${poi.id}",
                            name = poi.name,
                            subtitle = poi.subtitle,
                            latitude = poi.latitude,
                            longitude = poi.longitude,
                            source = SearchResultSource.OFFLINE_POI
                        )
                    )
                }
            } else if (offlinePlacesCount.value > 0) {
                repository.searchOfflinePlaces(
                    query = "",
                    limit = 12,
                    nearLat = curLoc?.latitude,
                    nearLon = curLoc?.longitude
                ).map { poi ->
                    withDist(
                        SearchPlaceResult(
                            id = "poi_${poi.id}",
                            name = poi.name,
                            subtitle = poi.subtitle,
                            latitude = poi.latitude,
                            longitude = poi.longitude,
                            source = SearchResultSource.OFFLINE_POI
                        )
                    )
                }.sortedBy { it.distanceMeters ?: Double.MAX_VALUE }.take(10)
            } else {
                emptyList()
            }

            // 7b. Saved Parked Vehicle / Base Camp spot
            val parkedMatches = repository.parkedSpot.value?.let { spot ->
                if (trimmed.isBlank() ||
                    spot.name.contains(trimmed, ignoreCase = true) ||
                    spot.note.contains(trimmed, ignoreCase = true) ||
                    "park".contains(trimmed, ignoreCase = true) ||
                    "camp".contains(trimmed, ignoreCase = true) ||
                    "car".contains(trimmed, ignoreCase = true)
                ) {
                    listOf(
                        withDist(
                            SearchPlaceResult(
                                id = "parked_spot_pin",
                                name = spot.name,
                                subtitle = spot.note.ifBlank { "Saved Parked Vehicle / Base Camp" },
                                latitude = spot.latitude,
                                longitude = spot.longitude,
                                source = SearchResultSource.WAYPOINT
                            )
                        )
                    )
                } else emptyList()
            } ?: emptyList()

            // 7c. Standalone Saved Places (offline SQLite bookmarks)
            val savedPlaceMatches = repository.searchSavedPlaces(trimmed, limit = if (trimmed.isBlank()) 4 else 10)
                .map { sp ->
                    withDist(
                        SearchPlaceResult(
                            id = "saved_${sp.id}",
                            name = sp.name,
                            subtitle = listOfNotNull(
                                sp.category.takeIf { it.isNotBlank() },
                                sp.note.takeIf { it.isNotBlank() },
                                "Saved Place"
                            ).joinToString(" • "),
                            latitude = sp.latitude,
                            longitude = sp.longitude,
                            source = SearchResultSource.SAVED_PLACE,
                            photoUri = sp.photoUri
                        )
                    )
                }

            if (trimmed.isBlank()) {
                // On blank query show Recents, Saved Places, Parked Spot, Safe Zones, Offline Regions & nearby Offline POIs
                localMatches.addAll(parkedMatches)
                localMatches.addAll(savedPlaceMatches)
                localMatches.addAll(recents)
                localMatches.addAll(safeZoneMatches)
                localMatches.addAll(regionMatches)
                localMatches.addAll(offlinePoiMatches)
            } else {
                // On active search prefer authoritative typed local sources before Recents
                localMatches.addAll(parkedMatches)
                localMatches.addAll(savedPlaceMatches)
                localMatches.addAll(safeZoneMatches)
                localMatches.addAll(wpts)
                localMatches.addAll(deviceMatches)
                localMatches.addAll(regionMatches)
                localMatches.addAll(offlinePoiMatches)
                localMatches.addAll(recents)
            }

            val dedupLocal = deduplicateSearchResults(localMatches)
            _searchResults.value = dedupLocal

            // 8. Online Geocoding (debounced) when query >= 2 chars, not a direct coordinate, and device is online
            if (trimmed.length >= 2 && parsedCoord == null && onlineNow) {
                _isSearchingOnline.value = true
                delay(350L)
                if (!isActive) return@launch
                val viewBox = _currentMapBoundingBox.value
                val biasLat = curLoc?.latitude ?: viewBox?.centerLatitude
                val biasLon = curLoc?.longitude ?: viewBox?.centerLongitude
                val outcome = placeSearchManager.searchOnline(trimmed, biasLat, biasLon, viewBox)
                if (isActive) {
                    val onlineWithDist = outcome.results.map { withDist(it) }
                    _searchError.value = outcome.errorMessage
                    _searchResults.value = deduplicateSearchResults(dedupLocal + onlineWithDist)
                    _isSearchingOnline.value = false
                }
            } else {
                _isSearchingOnline.value = false
            }
        }
    }

    private fun deduplicateSearchResults(items: List<SearchPlaceResult>): List<SearchPlaceResult> {
        val seen = HashSet<String>()
        val out = mutableListOf<SearchPlaceResult>()
        for (item in items) {
            // Omit source from key so a recently selected Safe Zone / Offline POI / OSM place never renders twice
            val key = "${item.name.trim().lowercase(java.util.Locale.US)}:${
                String.format(java.util.Locale.US, "%.4f,%.4f", item.latitude, item.longitude)
            }"
            if (seen.add(key)) {
                out.add(item)
            }
        }
        return out
    }

    fun selectSearchResult(place: SearchPlaceResult, saveRecent: Boolean = true) {
        if (saveRecent && place.source != SearchResultSource.DEVICE_OR_PEER) {
            placeSearchManager.saveRecentSearch(place)
        }
        _isMapFollowPaused.value = true
        _selectedSearchPin.value = place.copy(requestedAtMs = System.currentTimeMillis())
    }

    fun clearSelectedSearchPin() {
        _selectedSearchPin.value = null
    }

    fun clearRecentSearches(deviceAndPeerTargets: List<SearchPlaceResult> = emptyList()) {
        placeSearchManager.clearRecentSearches()
        updateSearchQuery(_searchQuery.value, deviceAndPeerTargets)
    }
}
