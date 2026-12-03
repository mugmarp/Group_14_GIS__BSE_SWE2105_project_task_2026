package com.geotrace.ui.screens

import android.Manifest
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.geotrace.model.CellTowerInfo
import com.geotrace.model.CellTowerLocation
import com.geotrace.service.OpenCellIdLookupState
import com.geotrace.service.OpenCellIdStatus
import com.geotrace.ui.components.GeoTraceStatusBadge
import com.geotrace.ui.components.GeoTraceTopBar
import com.geotrace.ui.components.ScreenListContentPadding
import com.geotrace.ui.components.StatusBadgeTone
import com.geotrace.ui.components.adaptiveContentWidth
import com.geotrace.ui.theme.JetBrainsMonoFontFamily
import com.geotrace.ui.theme.LocalCustomColors
import com.geotrace.ui.theme.TelemetryHeaderLabelStyle
import com.geotrace.viewmodel.TrackerViewModel
import java.util.Locale

@Composable
fun CellularDiagnosticScreen(
    viewModel: TrackerViewModel,
    onNavigateBack: (() -> Unit)? = null,
    onOpenMenu: (() -> Unit)? = null,
    onLocateTowerOnMap: ((CellTowerLocation) -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (onNavigateBack != null) {
        BackHandler { onNavigateBack() }
    }

    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val customColors = LocalCustomColors.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasLocationPermission by remember { mutableStateOf(viewModel.hasCellLocationPermission()) }
    var permissionDeniedOnce by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasLocationPermission = granted
        if (granted) {
            permissionDeniedOnce = false
            viewModel.refreshCellTowers()
        } else {
            permissionDeniedOnce = true
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val nowGranted = viewModel.hasCellLocationPermission()
                if (nowGranted && !hasLocationPermission) {
                    viewModel.refreshCellTowers()
                }
                hasLocationPermission = nowGranted
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val cellTowers by viewModel.cellTowers.collectAsState()
    val cachedObservedCells by viewModel.cachedObservedCells.collectAsState()
    val cachedObservedAtMs by viewModel.cachedObservedAtMs.collectAsState()
    val cachedCellTowerCount by viewModel.cachedCellTowerCount.collectAsState()
    val cellTowerLocation by viewModel.cellTowerLocation.collectAsState()
    val allCellTowerLocations by viewModel.allCellTowerLocations.collectAsState()
    val openCellIdStatus by viewModel.openCellIdStatus.collectAsState()
    val isRefreshingCells by viewModel.isRefreshingCells.collectAsState()

    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    val servingCell = cellTowers.firstOrNull { it.isRegistered } ?: cellTowers.firstOrNull()
    val neighborCells = cellTowers.filter { it != servingCell }
    val cachedServingCell = remember(servingCell, cachedObservedCells) {
        if (servingCell != null) null
        else cachedObservedCells.firstOrNull { it.isRegistered } ?: cachedObservedCells.firstOrNull()
    }
    val displayedNeighbors = remember(servingCell, neighborCells, cachedServingCell, cachedObservedCells) {
        when {
            servingCell != null -> neighborCells
            cachedServingCell != null -> cachedObservedCells.filter { it != cachedServingCell }
            else -> emptyList()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .adaptiveContentWidth()
                .fillMaxSize(),
            contentPadding = ScreenListContentPadding,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            item {
                GeoTraceTopBar(
                    title = "Cellular Telemetry Hub",
                    subtitle = "TelephonyManager RF base stations",
                    onBack = onNavigateBack,
                    backContentDescription = "Back to Live Map",
                    trailingContent = {
                        Button(
                            onClick = {
                                if (hasLocationPermission) {
                                    viewModel.refreshCellTowers()
                                } else {
                                    permissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                                }
                            },
                            enabled = !isRefreshingCells,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colorScheme.primary,
                                contentColor = colorScheme.onPrimary
                            ),
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("refresh_cells_btn")
                        ) {
                            if (isRefreshingCells) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(15.dp),
                                    strokeWidth = 2.dp,
                                    color = colorScheme.onPrimary
                                )
                            } else {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (isRefreshingCells) "Scanning" else "Refresh",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }

                        if (onOpenMenu != null) {
                            IconButton(
                                onClick = onOpenMenu,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(customColors.surfaceContainerLow, CircleShape)
                                    .border(1.dp, colorScheme.outlineVariant.copy(alpha = 0.7f), CircleShape)
                                    .testTag("cellular_menu_btn")
                            ) {
                                Icon(
                                    Icons.Default.Menu,
                                    contentDescription = "Open Menu",
                                    tint = colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                )
            }

        // Serving Cell Mast Card / Cached Room Snapshot / Permission Prompt / Empty State
        item {
            if (!hasLocationPermission) {
                val activity = context as? Activity
                val isPermanentlyDenied = permissionDeniedOnce && activity != null &&
                    !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_FINE_LOCATION)
                CellPermissionRequiredCard(
                    showAppSettingsButton = isPermanentlyDenied || permissionDeniedOnce,
                    onGrantPermission = {
                        if (isPermanentlyDenied) {
                            com.geotrace.ui.screens.devices.openAppLocationSettings(context)
                        } else {
                            permissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                        }
                    },
                    onOpenAppSettings = {
                        com.geotrace.ui.screens.devices.openAppLocationSettings(context)
                    }
                )
            } else if (servingCell != null) {
                ServingCellCard(cell = servingCell)
            } else if (cachedServingCell != null) {
                ServingCellCard(
                    cell = cachedServingCell,
                    isCachedSnapshot = true,
                    cachedAgeLabel = cachedObservedAtMs?.let { formatRelativeAge(it, nowMs) },
                    isRefreshing = isRefreshingCells,
                    onRetryRadioScan = { viewModel.refreshCellTowers() }
                )
            } else {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
                    border = BorderStroke(1.dp, colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 36.dp, height = 3.dp)
                                .background(customColors.warning, CircleShape)
                        )
                        Spacer(modifier = Modifier.height(14.dp))

                        Icon(
                            Icons.Default.CellTower,
                            contentDescription = null,
                            tint = customColors.warning,
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "NO CELLULAR BASE STATION DETECTED",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.04.sp,
                            color = colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "No active physical cellular signal detected from TelephonyManager. Ensure an active SIM is inserted and Airplane Mode is disabled.",
                            fontSize = 12.sp,
                            color = colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Button(
                            onClick = { viewModel.refreshCellTowers() },
                            enabled = !isRefreshingCells,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colorScheme.primary,
                                contentColor = colorScheme.onPrimary
                            ),
                            shape = CircleShape,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Query Radio Hardware", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // OpenCellID Geolocation & Mast Map Status Card
        if (hasLocationPermission && (servingCell != null || cachedObservedCells.isNotEmpty() || openCellIdStatus.state != OpenCellIdLookupState.IDLE)) {
            item {
                OpenCellIdStatusCard(
                    status = openCellIdStatus,
                    servingTowerLocation = cellTowerLocation,
                    resolvedCount = allCellTowerLocations.size,
                    cachedRoomTowerCount = cachedCellTowerCount,
                    nowMs = nowMs,
                    isRefreshing = isRefreshingCells,
                    onRefreshMastOnline = { viewModel.refreshServingMastOnline() },
                    onLocateTowerOnMap = onLocateTowerOnMap,
                    onOpenSettings = onOpenSettings
                )
            }
        }

        // Neighboring Base Stations
        item {
            val isCachedNeighbors = servingCell == null && cachedServingCell != null
            Text(
                text = if (isCachedNeighbors) {
                    "CACHED NEIGHBOR MASTS (${displayedNeighbors.size})"
                } else {
                    "DETECTED NEIGHBOR MASTS (${displayedNeighbors.size})"
                },
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.04.sp,
                color = colorScheme.onSurfaceVariant
            )
        }

        if (displayedNeighbors.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
                    border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = when {
                            !hasLocationPermission -> "Grant Precise Location permission above to scan neighbor RF sectors."
                            servingCell != null -> "Single sector serving (no neighbor base stations in immediate measurement frame)"
                            cachedServingCell != null -> "No neighbor sectors stored in last cached radio frame."
                            else -> "No neighbor cells detected"
                        },
                        color = colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        } else {
            itemsIndexed(
                items = displayedNeighbors,
                key = { idx, cell ->
                    "${idx}_${cell.type}_${cell.cid}_${cell.lac}_${cell.pci}_${cell.earfcn}"
                }
            ) { _, neighbor ->
                NeighborCellItem(cell = neighbor)
            }
        }

        // Educational Comparison Card: GPS vs Cell Triangulation
        item {
            TriangulationComparisonCard()
        }
        }
    }
}

@Composable
private fun CellPermissionRequiredCard(
    showAppSettingsButton: Boolean = false,
    onGrantPermission: () -> Unit,
    onOpenAppSettings: () -> Unit = {}
) {
    val colorScheme = MaterialTheme.colorScheme
    val customColors = LocalCustomColors.current

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("cell_permission_card"),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
        border = BorderStroke(1.dp, colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(width = 36.dp, height = 3.dp)
                    .background(customColors.warning, CircleShape)
            )
            Spacer(modifier = Modifier.height(14.dp))
            Icon(
                Icons.Default.LocationOff,
                contentDescription = null,
                tint = customColors.warning,
                modifier = Modifier.size(32.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "PRECISE LOCATION REQUIRED FOR RF SCAN",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.04.sp,
                color = colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Android blocks TelephonyManager cell tower IDs (MCC, MNC, LAC/TAC, CID) until Precise Location permission is granted.",
                fontSize = 12.sp,
                color = colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(14.dp))
            Button(
                onClick = onGrantPermission,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colorScheme.primary,
                    contentColor = colorScheme.onPrimary
                ),
                shape = CircleShape,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("grant_cell_permission_btn")
            ) {
                Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Grant Location Permission", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            if (showAppSettingsButton) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onOpenAppSettings,
                    shape = CircleShape,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("cell_open_app_settings_btn")
                ) {
                    Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open App Settings", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun OpenCellIdStatusCard(
    status: OpenCellIdStatus,
    servingTowerLocation: CellTowerLocation?,
    resolvedCount: Int,
    cachedRoomTowerCount: Int,
    nowMs: Long,
    isRefreshing: Boolean,
    onRefreshMastOnline: (() -> Unit)?,
    onLocateTowerOnMap: ((CellTowerLocation) -> Unit)?,
    onOpenSettings: (() -> Unit)?
) {
    val colorScheme = MaterialTheme.colorScheme

    val (badgeLabel, badgeTone) = when {
        status.state == OpenCellIdLookupState.RESOLVED && servingTowerLocation?.isFromOfflineCache == true ->
            "ROOM CACHE" to StatusBadgeTone.NOMINAL
        status.state == OpenCellIdLookupState.RESOLVED ->
            "MAST RESOLVED" to StatusBadgeTone.NOMINAL
        status.state == OpenCellIdLookupState.NO_API_KEY -> "LOCAL FALLBACK" to StatusBadgeTone.NEUTRAL
        status.state == OpenCellIdLookupState.AUTH_ERROR -> "API AUTH ERROR" to StatusBadgeTone.ERROR
        status.state == OpenCellIdLookupState.RATE_LIMITED || status.state == OpenCellIdLookupState.NETWORK_ERROR ->
            "LOOKUP DEGRADED" to StatusBadgeTone.WARNING
        status.state == OpenCellIdLookupState.NOT_FOUND -> "UNINDEXED SECTOR" to StatusBadgeTone.NEUTRAL
        else -> "OPENCELLID STANDBY" to StatusBadgeTone.NEUTRAL
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("opencellid_status_card"),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
        border = BorderStroke(1.dp, colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "OPENCELLID MAST GEOLOCATION",
                    style = TelemetryHeaderLabelStyle,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(8.dp))
                GeoTraceStatusBadge(
                    text = badgeLabel,
                    tone = badgeTone
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = status.message,
                fontSize = 12.sp,
                color = colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(4.dp))

            val cacheAgeSuffix = servingTowerLocation?.takeIf { it.isFromOfflineCache }?.resolvedAtMs?.let { ts ->
                " • Cached ${formatRelativeAge(ts, nowMs)}"
            } ?: ""
            Text(
                text = "Offline Room Mast Cache: $cachedRoomTowerCount tower(s) persisted locally$cacheAgeSuffix",
                fontSize = 11.sp,
                color = colorScheme.onSurfaceVariant
            )

            if (servingTowerLocation != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = String.format(
                        Locale.US,
                        "Coordinates: %.5f, %.5f • Coverage ~%d m • %d mast(s) pinned",
                        servingTowerLocation.latitude,
                        servingTowerLocation.longitude,
                        servingTowerLocation.rangeMeters.toInt(),
                        resolvedCount.coerceAtLeast(1)
                    ),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 11.sp,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontFeatureSettings = "tnum"
                    ),
                    color = colorScheme.onSurfaceVariant
                )
                if (onLocateTowerOnMap != null || onRefreshMastOnline != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (onLocateTowerOnMap != null) {
                            Button(
                                onClick = { onLocateTowerOnMap(servingTowerLocation) },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colorScheme.primary,
                                    contentColor = colorScheme.onPrimary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("locate_cell_mast_btn")
                            ) {
                                Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Locate on Map", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (onRefreshMastOnline != null) {
                            OutlinedButton(
                                onClick = onRefreshMastOnline,
                                enabled = !isRefreshing,
                                shape = CircleShape,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("refresh_mast_lookup_btn")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Re-query Online", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                    }
                }
            } else if ((status.state == OpenCellIdLookupState.NO_API_KEY || status.state == OpenCellIdLookupState.AUTH_ERROR) && onOpenSettings != null) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onOpenSettings,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("configure_opencellid_key_btn")
                ) {
                    Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open Cellular Engine Settings", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun ServingCellCard(
    cell: CellTowerInfo,
    isCachedSnapshot: Boolean = false,
    cachedAgeLabel: String? = null,
    isRefreshing: Boolean = false,
    onRetryRadioScan: (() -> Unit)? = null
) {
    val colorScheme = MaterialTheme.colorScheme
    val customColors = LocalCustomColors.current

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .testTag("serving_cell_card"),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
        border = BorderStroke(1.dp, colorScheme.outlineVariant)
    ) {
        Column {
            // Top Accent Line (clipped cleanly by Card shape)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(if (isCachedSnapshot) customColors.warning else colorScheme.primary)
            )

            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.CellTower,
                            contentDescription = null,
                            tint = if (isCachedSnapshot) customColors.warning else colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Surface(
                                shape = CircleShape,
                                color = if (isCachedSnapshot) colorScheme.secondaryContainer else customColors.statusActiveBg,
                                border = BorderStroke(
                                    1.dp,
                                    if (isCachedSnapshot) colorScheme.outlineVariant else customColors.statusActiveBorder
                                )
                            ) {
                                Text(
                                    text = if (isCachedSnapshot) {
                                        "CACHED RADIO SNAPSHOT${cachedAgeLabel?.let { " • $it" } ?: ""}"
                                    } else {
                                        "PRIMARY SERVING CELL"
                                    },
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.04.sp,
                                    color = if (isCachedSnapshot) colorScheme.onSecondaryContainer else customColors.statusActiveText,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = cell.operatorDisplayName,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = customColors.surfaceContainerLow,
                        border = BorderStroke(1.dp, colorScheme.outlineVariant)
                    ) {
                        Text(
                            text = cell.type,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                if (isCachedSnapshot && onRetryRadioScan != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onRetryRadioScan,
                        enabled = !isRefreshing,
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("retry_radio_scan_btn")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Scan Live Radio", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Cellular Telemetry Grid (Recessed Level 2 Container with Weighted Columns)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(customColors.surfaceContainerLow, RoundedCornerShape(16.dp))
                        .border(1.dp, colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1.35f).padding(end = 6.dp)) {
                        CellMetricBox(
                            label = "MCC",
                            value = "${cell.mcc ?: "N/A"}",
                            subtext = cell.countryDisplayName
                        )
                    }
                    Box(modifier = Modifier.width(1.dp).height(34.dp).background(colorScheme.outlineVariant.copy(alpha = 0.5f)))
                    Box(modifier = Modifier.weight(0.9f).padding(horizontal = 6.dp)) {
                        CellMetricBox(label = "MNC", value = "${cell.mnc ?: "N/A"}")
                    }
                    Box(modifier = Modifier.width(1.dp).height(34.dp).background(colorScheme.outlineVariant.copy(alpha = 0.5f)))
                    Box(modifier = Modifier.weight(1.05f).padding(horizontal = 6.dp)) {
                        CellMetricBox(label = "CID", value = "${cell.cid ?: "N/A"}")
                    }
                    Box(modifier = Modifier.width(1.dp).height(34.dp).background(colorScheme.outlineVariant.copy(alpha = 0.5f)))
                    Box(modifier = Modifier.weight(0.95f).padding(start = 6.dp)) {
                        CellMetricBox(label = "LAC/TAC", value = "${cell.lac ?: "N/A"}")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Signal Strength & Distance Estimation (Non-overlapping weighted layout)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "SIGNAL LEVEL",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.04.sp,
                            color = colorScheme.onSurfaceVariant
                        )
                        val signalLabel = cell.signalDbm?.let { "$it dBm (${cell.signalLevel}/4 bars)" } ?: "Signal N/A"
                        Text(
                            text = signalLabel,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 12.sp,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = if (cell.signalDbm != null) colorScheme.onSurface else colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "EST. MAST RADIUS",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.04.sp,
                            color = colorScheme.onSurfaceVariant
                        )
                        val radiusLabel = cell.estimatedDistanceKm?.let {
                            "~${String.format(Locale.US, "%.2f", it)} km"
                        } ?: "--"
                        Text(
                            text = radiusLabel,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontFeatureSettings = "tnum"
                            ),
                            color = if (cell.estimatedDistanceKm != null) colorScheme.primary else colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                val signalProgress = cell.signalDbm?.let {
                    ((it + 120) / 70f).coerceIn(0.06f, 1.0f)
                } ?: 0f
                LinearProgressIndicator(
                    progress = { signalProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(CircleShape),
                    color = colorScheme.primary,
                    trackColor = colorScheme.onSurface.copy(alpha = 0.14f),
                    drawStopIndicator = {}
                )

                val extraMeta = buildList {
                    cell.timingAdvance?.let {
                        val radioLabel = if (cell.type.contains("NR")) "NR" else "LTE"
                        add("$radioLabel TA: $it (1 step ≈ 78.12m)")
                    }
                    cell.pci?.let { add("PCI: $it") }
                    cell.earfcn?.let { add("Ch: $it") }
                }
                if (extraMeta.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = extraMeta.joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 11.sp,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontFeatureSettings = "tnum"
                        ),
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun NeighborCellItem(cell: CellTowerInfo) {
    val colorScheme = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
        border = BorderStroke(1.dp, colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.SignalCellularAlt,
                    contentDescription = null,
                    tint = colorScheme.secondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = cell.operatorDisplayName,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val radioDetails = buildString {
                        append(cell.type)
                        if (cell.cid != null) {
                            append(" | CID: ${cell.cid}")
                            if (cell.lac != null) append(" | LAC: ${cell.lac}")
                        } else if (cell.pci != null) {
                            val pciLabel = when {
                                cell.type.contains("WCDMA") -> "PSC"
                                cell.type.contains("GSM") -> "BSIC"
                                else -> "PCI"
                            }
                            append(" | $pciLabel: ${cell.pci}")
                            if (cell.earfcn != null) append(" | Ch: ${cell.earfcn}")
                        } else {
                            append(" | Handover candidate")
                        }
                    }
                    Text(
                        text = radioDetails,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 11.sp,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontFeatureSettings = "tnum"
                        ),
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = cell.signalDbm?.let { "$it dBm" } ?: "Signal N/A",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontFeatureSettings = "tnum"
                    ),
                    color = if (cell.signalDbm != null) colorScheme.primary else colorScheme.onSurfaceVariant
                )
                Text(
                    text = cell.estimatedDistanceKm?.let { "~${String.format(Locale.US, "%.1f", it)} km" } ?: "--",
                    fontSize = 11.sp,
                    color = colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CellMetricBox(label: String, value: String, subtext: String? = null) {
    Column {
        Text(
            text = label,
            style = TelemetryHeaderLabelStyle.copy(fontSize = 9.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 12.sp,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum"
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!subtext.isNullOrBlank()) {
            Text(
                text = subtext,
                fontSize = 9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TriangulationComparisonCard() {
    val colorScheme = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
        border = BorderStroke(1.dp, colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Info, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "GPS VS CELL POSITIONING COMPARISON",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.04.sp,
                    color = colorScheme.onSurface
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            ComparisonRow("Outdoor Accuracy", "2 – 5 meters (GNSS satellites)", "50 – 500m (Urban) / 5–20km (Rural)")
            ComparisonRow("Indoor Penetration", "Fails / Blocked by concrete", "High (Cellular RF penetrates walls)")
            ComparisonRow("Active Power", "20 – 30 mA (high battery drain)", "< 2 mA (piggybacks on radio)")
            ComparisonRow("Global Coverage", "Works anywhere worldwide", "Requires cellular infrastructure")
            ComparisonRow("Fix Time (TTFF)", "1 – 30s (needs satellite lock)", "< 1s (instant network lookup)")
        }
    }
}

@Composable
private fun ComparisonRow(criterion: String, gpsText: String, cellText: String) {
    val colorScheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Text(criterion, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colorScheme.secondary)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("GPS: $gpsText", fontSize = 11.sp, color = colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Cell: $cellText", fontSize = 11.sp, color = colorScheme.primary, modifier = Modifier.weight(1f))
        }
        Spacer(modifier = Modifier.height(3.dp))
    }
}

private fun formatRelativeAge(timestampMs: Long, nowMs: Long): String {
    val diffSec = ((nowMs - timestampMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60L -> "just now"
        diffSec < 3600L -> "${diffSec / 60L}m ago"
        diffSec < 86_400L -> "${diffSec / 3600L}h ago"
        else -> "${diffSec / 86_400L}d ago"
    }
}
