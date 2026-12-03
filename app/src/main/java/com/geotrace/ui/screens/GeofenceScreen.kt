package com.geotrace.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.geotrace.model.GeofenceCategory
import com.geotrace.model.GeofenceZone
import com.geotrace.ui.components.GeoTraceStatusBadge
import com.geotrace.ui.components.GeoTraceTopBar
import com.geotrace.ui.components.ScreenListContentPadding
import com.geotrace.ui.components.StatusBadgeTone
import com.geotrace.ui.components.adaptiveContentWidth
import com.geotrace.ui.screens.devices.BackgroundLocationSettingsDialog
import com.geotrace.ui.screens.devices.hasBackgroundLocationPermission
import com.geotrace.ui.screens.devices.openAppLocationSettings
import com.geotrace.ui.screens.geofence.GeofenceAlertsPrecisionSubScreen
import com.geotrace.ui.screens.geofence.GeofencePresetsSubScreen
import com.geotrace.ui.screens.geofence.GeofenceSubgroup
import com.geotrace.ui.screens.geofence.GeofenceSubgroupCard
import com.geotrace.ui.screens.geofence.GeofenceTransitionsSubScreen
import com.geotrace.ui.screens.geofence.GeofenceZonesSubScreen
import com.geotrace.ui.theme.JetBrainsMonoFontFamily
import com.geotrace.ui.theme.LocalCustomColors
import com.geotrace.ui.theme.TelemetryHeaderLabelStyle
import com.geotrace.viewmodel.TrackerViewModel
import java.util.Locale
import java.util.UUID

data class ZonePreset(
    val name: String,
    val latitude: Double?,
    val longitude: Double?,
    val radiusMeters: Float,
    val category: GeofenceCategory,
    val colorHex: String,
    val description: String
)

internal fun isUsableMapCenterBounds(
    latNorth: Double,
    latSouth: Double,
    lonEast: Double,
    lonWest: Double,
    centerLat: Double,
    centerLon: Double
): Boolean {
    if (!latNorth.isFinite() || !latSouth.isFinite() || !lonEast.isFinite() || !lonWest.isFinite() ||
        !centerLat.isFinite() || !centerLon.isFinite()
    ) {
        return false
    }
    if (centerLat !in -90.0..90.0 || centerLon !in -180.0..180.0) {
        return false
    }
    if (kotlin.math.abs(centerLat) <= 0.01 && kotlin.math.abs(centerLon) <= 0.01) {
        return false
    }
    val latSpan = kotlin.math.abs(latNorth - latSouth)
    val rawLonSpan = kotlin.math.abs(lonEast - lonWest)
    val lonSpan = if (rawLonSpan > 180.0) 360.0 - rawLonSpan else rawLonSpan
    return latSpan < 30.0 && lonSpan < 30.0
}

internal fun org.osmdroid.util.BoundingBox.isUsableMapCenter(): Boolean =
    isUsableMapCenterBounds(
        latNorth = latNorth,
        latSouth = latSouth,
        lonEast = lonEast,
        lonWest = lonWest,
        centerLat = centerLatitude,
        centerLon = centerLongitude
    )

@Composable
fun GeofenceScreen(
    viewModel: TrackerViewModel,
    onNavigateBack: () -> Unit,
    onPickOnMap: ((TrackerViewModel.GeofencePickDraft) -> Unit)? = null,
    onLocateOnMap: ((GeofenceZone) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val customColors = LocalCustomColors.current

    val context = LocalContext.current
    val zones by viewModel.geofenceZones.collectAsState()
    val currentLocation by viewModel.currentLocation.collectAsState()
    val currentMapBounds by viewModel.currentMapBoundingBox.collectAsState()
    val recentAlerts by viewModel.recentAlerts.collectAsState()
    val filteredJitterMeters by viewModel.filteredJitterMeters.collectAsState()
    val filteredJitterCount by viewModel.filteredJitterCount.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val geofenceApiStatus by viewModel.geofenceApiStatus.collectAsState()
    val geofencePickDraft by viewModel.geofencePickDraft.collectAsState()
    val isPickingGeofenceCenter by viewModel.isPickingGeofenceCenter.collectAsState()

    var activeSubgroup by rememberSaveable { mutableStateOf<GeofenceSubgroup?>(null) }
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var editingZoneId by rememberSaveable { mutableStateOf<String?>(null) }
    var preloadedPresetName by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDeleteZoneId by rememberSaveable { mutableStateOf<String?>(null) }
    var showBgSettingsDialog by rememberSaveable { mutableStateOf(false) }
    val activePickDraft = if (!isPickingGeofenceCenter) geofencePickDraft else null

    BackHandler {
        if (activeSubgroup != null) {
            activeSubgroup = null
        } else {
            onNavigateBack()
        }
    }

    LaunchedEffect(geofencePickDraft, isPickingGeofenceCenter) {
        val draft = geofencePickDraft
        if (!isPickingGeofenceCenter && draft != null) {
            preloadedPresetName = null
            if (draft.isNew) {
                editingZoneId = null
                showAddDialog = true
            } else {
                showAddDialog = false
                editingZoneId = draft.zoneId ?: "draft_edit"
            }
        }
    }

    val backgroundPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted && !hasBackgroundLocationPermission(context)) {
            showBgSettingsDialog = true
        }
        viewModel.resyncGeofencingApi()
    }

    val requestBackgroundLocation: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            showBgSettingsDialog = true
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            backgroundPermissionLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
    }

    val notificationAndLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        viewModel.toggleGeofenceNotifications(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            !hasBackgroundLocationPermission(context)
        ) {
            requestBackgroundLocation()
        }
    }

    val handleNotificationToggle: (Boolean) -> Unit = { enable ->
        if (!enable) {
            viewModel.toggleGeofenceNotifications(false)
        } else {
            val needed = mutableListOf<String>()
            if (ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_FINE_LOCATION
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                needed.add(Manifest.permission.POST_NOTIFICATIONS)
            }

            if (needed.isNotEmpty()) {
                notificationAndLocationLauncher.launch(needed.toTypedArray())
            } else {
                viewModel.toggleGeofenceNotifications(true)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                    !hasBackgroundLocationPermission(context)
                ) {
                    requestBackgroundLocation()
                }
            }
        }
    }

    val usableMapBounds = currentMapBounds?.takeIf { it.isUsableMapCenter() }
    val templateLat = currentLocation?.latitude ?: usableMapBounds?.centerLatitude
    val templateLon = currentLocation?.longitude ?: usableMapBounds?.centerLongitude
    val presets = remember(templateLat, templateLon) {
        listOf(
            ZonePreset(
                name = "Home Base",
                latitude = templateLat,
                longitude = templateLon,
                radiusMeters = 150f,
                category = GeofenceCategory.HOME,
                colorHex = "#006948",
                description = "Residential home perimeter with entry & exit alerts"
            ),
            ZonePreset(
                name = "Workplace / Office",
                latitude = templateLat,
                longitude = templateLon,
                radiusMeters = 200f,
                category = GeofenceCategory.WORK,
                colorHex = "#0051D5",
                description = "Daily workplace, studio, or office boundary"
            ),
            ZonePreset(
                name = "Family Safe Zone",
                latitude = templateLat,
                longitude = templateLon,
                radiusMeters = 300f,
                category = GeofenceCategory.SAFE_ZONE,
                colorHex = "#006948",
                description = "Trusted neighborhood or emergency rendezvous perimeter"
            ),
            ZonePreset(
                name = "School / Campus",
                latitude = templateLat,
                longitude = templateLon,
                radiusMeters = 250f,
                category = GeofenceCategory.SCHOOL,
                colorHex = "#006194",
                description = "School, college, or training facility boundary"
            ),
            ZonePreset(
                name = "Study / Library",
                latitude = templateLat,
                longitude = templateLon,
                radiusMeters = 100f,
                category = GeofenceCategory.LIBRARY,
                colorHex = "#0051D5",
                description = "Quiet study center or local community library"
            ),
            ZonePreset(
                name = "Transit Caution Hub",
                latitude = templateLat,
                longitude = templateLon,
                radiusMeters = 160f,
                category = GeofenceCategory.BODA_HOTSPOT,
                colorHex = "#D97706",
                description = "High-traffic transit hub or intersection caution zone"
            )
        )
    }

    AnimatedContent(
        targetState = activeSubgroup,
        transitionSpec = {
            if (targetState != null) {
                (slideInHorizontally(tween(200)) { it / 6 } + fadeIn(tween(200)))
                    .togetherWith(slideOutHorizontally(tween(180)) { -it / 8 } + fadeOut(tween(150)))
            } else {
                (slideInHorizontally(tween(200)) { -it / 6 } + fadeIn(tween(200)))
                    .togetherWith(slideOutHorizontally(tween(180)) { it / 8 } + fadeOut(tween(150)))
            }
        },
        modifier = modifier
            .fillMaxSize()
            .background(colorScheme.background),
        label = "geofence_subgroup_transition"
    ) { selectedSubgroup ->
        when (selectedSubgroup) {
            null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colorScheme.background),
                    contentAlignment = Alignment.TopCenter
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .adaptiveContentWidth()
                            .fillMaxSize(),
                        contentPadding = ScreenListContentPadding,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            GeoTraceTopBar(
                                title = "Geofencing & Safe Zones",
                                subtitle = "Perimeters, precision tuning & transition logs",
                                backContentDescription = "Back to Map",
                                backTestTag = "geofence_back_btn",
                                onBack = onNavigateBack,
                                trailingContent = {
                                    Button(
                                        onClick = {
                                            preloadedPresetName = null
                                            viewModel.clearGeofencePickDraft()
                                            showAddDialog = true
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = colorScheme.primary,
                                            contentColor = colorScheme.onPrimary
                                        ),
                                        shape = CircleShape,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("add_geofence_btn")
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Add Zone", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                }
                            )
                        }

                        // Compact 3-Stat Overview Card
                        val enabledCount = zones.count { it.isEnabled }
                        val insideCount = zones.count { it.isEnabled && it.isInside }
                        item {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(24.dp),
                                colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
                                border = BorderStroke(1.dp, colorScheme.outline.copy(alpha = 0.35f))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 12.dp, horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.SpaceAround
                                ) {
                                    StatBox(
                                        "ACTIVE ZONES",
                                        "$enabledCount/${zones.size}",
                                        if (enabledCount > 0) colorScheme.primary else colorScheme.onSurfaceVariant
                                    )
                                    StatBox(
                                        "INSIDE SAFE ZONE",
                                        "$insideCount",
                                        if (insideCount > 0) colorScheme.tertiary else colorScheme.onSurfaceVariant
                                    )
                                    StatBox("ALERTS LOGGED", "${recentAlerts.size}", colorScheme.secondary)
                                }
                            }
                        }

                        // Subgroup Cards Header
                        item {
                            Text(
                                text = "Surveillance & Tools",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.onSurfaceVariant
                            )
                        }

                        // First Parent Hub Card: Safe Zones & Perimeters
                        item {
                            val zonesBadge = when {
                                insideCount > 0 -> "$insideCount inside"
                                enabledCount > 0 -> "$enabledCount/${zones.size} on"
                                else -> "0/${zones.size} active"
                            }
                            val zonesBadgeColor = when {
                                insideCount > 0 -> colorScheme.tertiary
                                enabledCount > 0 -> colorScheme.primary
                                else -> colorScheme.onSurfaceVariant
                            }
                            GeofenceSubgroupCard(
                                title = GeofenceSubgroup.SAFE_ZONES.title,
                                subtitle = GeofenceSubgroup.SAFE_ZONES.subtitle,
                                badgeText = zonesBadge,
                                badgeColor = zonesBadgeColor,
                                icon = Icons.Default.Shield,
                                testTag = "geofence_group_safe_zones",
                                onClick = { activeSubgroup = GeofenceSubgroup.SAFE_ZONES }
                            )
                        }

                        item {
                            val alertsBadge = buildString {
                                append(if (settings.geofenceNotificationEnabled) "ON" else "OFF")
                                append(" • ")
                                append(
                                    if (settings.geofenceHysteresisMeters > 0f) {
                                        "±${settings.geofenceHysteresisMeters.toInt()}m"
                                    } else {
                                        "Raw"
                                    }
                                )
                            }
                            GeofenceSubgroupCard(
                                title = GeofenceSubgroup.ALERTS_PRECISION.title,
                                subtitle = GeofenceSubgroup.ALERTS_PRECISION.subtitle,
                                badgeText = alertsBadge,
                                badgeColor = if (settings.geofenceNotificationEnabled) colorScheme.tertiary else colorScheme.primary,
                                icon = Icons.Default.Security,
                                testTag = "geofence_group_alerts_precision",
                                onClick = { activeSubgroup = GeofenceSubgroup.ALERTS_PRECISION }
                            )
                        }

                        item {
                            GeofenceSubgroupCard(
                                title = GeofenceSubgroup.QUICK_TEMPLATES.title,
                                subtitle = GeofenceSubgroup.QUICK_TEMPLATES.subtitle,
                                badgeText = "${presets.size} templates",
                                badgeColor = colorScheme.primary,
                                icon = Icons.Default.Map,
                                testTag = "geofence_group_presets",
                                onClick = { activeSubgroup = GeofenceSubgroup.QUICK_TEMPLATES }
                            )
                        }

                        item {
                            GeofenceSubgroupCard(
                                title = GeofenceSubgroup.TRANSITION_HISTORY.title,
                                subtitle = GeofenceSubgroup.TRANSITION_HISTORY.subtitle,
                                badgeText = "${recentAlerts.size} alerts",
                                badgeColor = colorScheme.secondary,
                                icon = Icons.Default.History,
                                testTag = "geofence_group_history",
                                onClick = { activeSubgroup = GeofenceSubgroup.TRANSITION_HISTORY }
                            )
                        }
                    }
                }
            }

            GeofenceSubgroup.SAFE_ZONES -> GeofenceZonesSubScreen(
                zones = zones,
                currentLocation = currentLocation,
                hysteresisMeters = settings.geofenceHysteresisMeters,
                calculateDistanceMeters = { lat1, lon1, lat2, lon2 ->
                    viewModel.calculateDistanceMeters(lat1, lon1, lat2, lon2)
                },
                onAddZone = {
                    preloadedPresetName = null
                    viewModel.clearGeofencePickDraft()
                    showAddDialog = true
                },
                onBrowsePresets = { activeSubgroup = GeofenceSubgroup.QUICK_TEMPLATES },
                onToggleZone = { id, enabled -> viewModel.toggleGeofenceEnabled(id, enabled) },
                onLocateZone = onLocateOnMap,
                onEditZone = { zone ->
                    viewModel.clearGeofencePickDraft()
                    editingZoneId = zone.id
                },
                onDeleteZone = { zone -> pendingDeleteZoneId = zone.id },
                onBack = { activeSubgroup = null }
            )

            GeofenceSubgroup.ALERTS_PRECISION -> GeofenceAlertsPrecisionSubScreen(
                viewModel = viewModel,
                zones = zones,
                settings = settings,
                geofenceApiStatus = geofenceApiStatus,
                filteredJitterCount = filteredJitterCount,
                filteredJitterMeters = filteredJitterMeters,
                onToggleNotifications = handleNotificationToggle,
                onRequestBackgroundLocation = requestBackgroundLocation,
                onBack = { activeSubgroup = null }
            )

            GeofenceSubgroup.QUICK_TEMPLATES -> GeofencePresetsSubScreen(
                presets = presets,
                zones = zones,
                onSelectPreset = { preset, existingMatch ->
                    viewModel.clearGeofencePickDraft()
                    if (existingMatch != null) {
                        preloadedPresetName = null
                        editingZoneId = existingMatch.id
                    } else {
                        preloadedPresetName = preset.name
                        showAddDialog = true
                    }
                },
                onBack = { activeSubgroup = null }
            )

            GeofenceSubgroup.TRANSITION_HISTORY -> GeofenceTransitionsSubScreen(
                recentAlerts = recentAlerts,
                onClearAlerts = { viewModel.clearGeofenceAlerts() },
                onBack = { activeSubgroup = null }
            )
        }
    }

    if (showBgSettingsDialog) {
        BackgroundLocationSettingsDialog(
            onOpenSettings = {
                showBgSettingsDialog = false
                openAppLocationSettings(context)
            },
            onDismiss = { showBgSettingsDialog = false }
        )
    }

    // Delete Confirmation Dialog
    val pendingDeleteZone = pendingDeleteZoneId?.let { delId -> zones.firstOrNull { it.id == delId } }
    pendingDeleteZone?.let { zoneToDelete ->
        AlertDialog(
            onDismissRequest = { pendingDeleteZoneId = null },
            title = {
                Text(
                    text = "Delete Safe Zone?",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = colorScheme.onSurface
                )
            },
            text = {
                Text(
                    text = "Remove \"${zoneToDelete.name}\" (${zoneToDelete.radiusMeters.toInt()}m perimeter) from monitored safe zones?",
                    fontSize = 13.sp,
                    color = colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteGeofence(zoneToDelete.id)
                        pendingDeleteZoneId = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colorScheme.error,
                        contentColor = colorScheme.onError
                    ),
                    shape = CircleShape,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_delete_geofence_btn")
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeleteZoneId = null },
                    shape = CircleShape,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = colorScheme.onSurfaceVariant)
                }
            },
            shape = RoundedCornerShape(28.dp),
            containerColor = colorScheme.surface
        )
    }

    // Dialog for Adding a Zone (with optional preset or map-picked draft)
    if (showAddDialog) {
        val initialPreset = preloadedPresetName?.let { pName -> presets.firstOrNull { it.name == pName } }
        GeofenceEditDialog(
            isNew = true,
            initialZone = null,
            preset = initialPreset,
            draft = activePickDraft?.takeIf { it.isNew },
            currentLocation = currentLocation,
            currentMapBounds = currentMapBounds,
            onPickOnMap = if (onPickOnMap != null) {
                { draft ->
                    showAddDialog = false
                    preloadedPresetName = null
                    viewModel.clearGeofencePickDraft()
                    onPickOnMap(draft)
                }
            } else null,
            onDismiss = {
                showAddDialog = false
                preloadedPresetName = null
                viewModel.clearGeofencePickDraft()
            },
            onSave = { updated ->
                viewModel.addGeofence(
                    name = updated.name,
                    latitude = updated.latitude,
                    longitude = updated.longitude,
                    radius = updated.radiusMeters,
                    category = updated.category,
                    colorHex = updated.colorHex,
                    alertOnEntry = updated.alertOnEntry,
                    alertOnExit = updated.alertOnExit,
                    isEnabled = updated.isEnabled
                )
                showAddDialog = false
                preloadedPresetName = null
                viewModel.clearGeofencePickDraft()
            }
        )
    }

    // Dialog for Editing an Existing Zone
    val editingZone = editingZoneId?.let { editId ->
        zones.firstOrNull { it.id == editId } ?: activePickDraft?.takeIf { !it.isNew }?.let { draft ->
            GeofenceZone(
                id = draft.zoneId ?: editId,
                name = draft.name,
                latitude = draft.latitude,
                longitude = draft.longitude,
                radiusMeters = draft.radiusMeters,
                category = draft.category,
                colorHex = draft.colorHex,
                alertOnEntry = draft.alertOnEntry,
                alertOnExit = draft.alertOnExit,
                isEnabled = draft.isEnabled
            )
        }
    }
    editingZone?.let { zoneToEdit ->
        GeofenceEditDialog(
            isNew = false,
            initialZone = zoneToEdit,
            preset = null,
            draft = activePickDraft?.takeIf { !it.isNew },
            currentLocation = currentLocation,
            currentMapBounds = currentMapBounds,
            onPickOnMap = if (onPickOnMap != null) {
                { draft ->
                    editingZoneId = null
                    viewModel.clearGeofencePickDraft()
                    onPickOnMap(draft)
                }
            } else null,
            onDismiss = {
                editingZoneId = null
                viewModel.clearGeofencePickDraft()
            },
            onSave = { updated ->
                viewModel.updateGeofence(updated)
                editingZoneId = null
                viewModel.clearGeofencePickDraft()
            }
        )
    }
}

@Composable
internal fun GeofenceZoneCard(
    zone: GeofenceZone,
    distanceMeters: Double?,
    hysteresisMeters: Float,
    onToggleEnabled: (Boolean) -> Unit,
    onLocate: (() -> Unit)? = null,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val customColors = LocalCustomColors.current

    val categoryColor = when (zone.category) {
        GeofenceCategory.CAMPUS, GeofenceCategory.SAFE_ZONE, GeofenceCategory.HOME -> colorScheme.tertiary
        GeofenceCategory.LIBRARY, GeofenceCategory.SCHOOL, GeofenceCategory.WORK -> colorScheme.secondary
        GeofenceCategory.HOSTEL -> colorScheme.primary
        GeofenceCategory.BODA_HOTSPOT -> customColors.warning
        GeofenceCategory.CUSTOM -> colorScheme.primary
    }

    val borderColor = when {
        !zone.isEnabled -> colorScheme.outlineVariant.copy(alpha = 0.6f)
        zone.isInside -> colorScheme.tertiary
        else -> colorScheme.outline.copy(alpha = 0.35f)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("geofence_card_${zone.id}"),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (zone.isEnabled) colorScheme.surface else customColors.surfaceContainerLow
        ),
        border = BorderStroke(1.2.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Top Row: Category Icon + Zone Name + (Active/Inside Badge when enabled) + On/Off Switch
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onToggleEnabled(!zone.isEnabled) }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .background(
                                categoryColor.copy(alpha = if (zone.isEnabled) 0.15f else 0.08f),
                                CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(zone.category.iconEmoji, fontSize = 15.sp)
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = zone.name,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (zone.isEnabled) colorScheme.onSurface else colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = zone.category.label,
                            fontSize = 10.sp,
                            color = if (zone.isEnabled) categoryColor else colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (zone.isEnabled) {
                        GeoTraceStatusBadge(
                            text = if (zone.isInside) "INSIDE ZONE" else "ACTIVE",
                            tone = if (zone.isInside) StatusBadgeTone.NOMINAL else StatusBadgeTone.ACTIVE
                        )
                    }

                    Switch(
                        checked = zone.isEnabled,
                        onCheckedChange = onToggleEnabled,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colorScheme.onPrimary,
                            checkedTrackColor = colorScheme.primary,
                            uncheckedThumbColor = colorScheme.outline,
                            uncheckedTrackColor = colorScheme.surfaceVariant
                        ),
                        modifier = Modifier.testTag("toggle_geofence_${zone.id}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Full-width Perimeter Radius & Hysteresis Line (never squeezes mid-number)
            val entryR = (zone.radiusMeters - hysteresisMeters).coerceAtLeast(minOf(10f, zone.radiusMeters * 0.5f))
            val exitR = zone.radiusMeters + hysteresisMeters
            Text(
                text = if (hysteresisMeters > 0f) {
                    "Radius: ${zone.radiusMeters.toInt()}m (Entry ≤${entryR.toInt()}m • Exit >${exitR.toInt()}m)"
                } else {
                    "Radius: ${zone.radiusMeters.toInt()}m • Area: ~${String.format(Locale.US, "%.1f", (Math.PI * zone.radiusMeters * zone.radiusMeters / 10000.0))} ha"
                },
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum"
                ),
                color = colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(6.dp))

            // Bottom Row: Coordinates/Triggers + Distance/Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    val latDir = if (zone.latitude >= 0) "N" else "S"
                    val lonDir = if (zone.longitude >= 0) "E" else "W"
                    Text(
                        text = "Coord: ${String.format(Locale.US, "%.4f", kotlin.math.abs(zone.latitude))}°$latDir, ${String.format(Locale.US, "%.4f", kotlin.math.abs(zone.longitude))}°$lonDir",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 10.sp,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontFeatureSettings = "tnum"
                        ),
                        color = colorScheme.onSurfaceVariant
                    )
                    val triggersLabel = listOfNotNull(
                        if (zone.alertOnEntry) "Entry Alert" else null,
                        if (zone.alertOnExit) "Exit Alert" else null
                    ).joinToString(" • ").ifBlank { "No alerts enabled" }
                    Text(
                        text = "Triggers: $triggersLabel",
                        fontSize = 10.sp,
                        color = colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                // Distance formatting with null-fix awareness and non-hardcoded remote badge
                Column(horizontalAlignment = Alignment.End) {
                    when {
                        distanceMeters == null -> {
                            Text(
                                text = "Awaiting GPS fix",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                        distanceMeters > 1_000_000 -> {
                            Surface(
                                shape = CircleShape,
                                color = colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = "Remote Perimeter",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "~${(distanceMeters / 1000).toInt()} km away",
                                fontSize = 10.sp,
                                color = colorScheme.outline
                            )
                        }
                        distanceMeters >= 1000 -> {
                            Text(
                                text = "${String.format(Locale.US, "%.1f", distanceMeters / 1000)} km away",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.primary
                            )
                        }
                        else -> {
                            Text(
                                text = "${distanceMeters.toInt()} m away",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.primary
                            )
                        }
                    }

                    // Action Controls: Locate, Edit & Delete Buttons (48dp touch targets)
                    Row(
                        modifier = Modifier.padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (onLocate != null) {
                            IconButton(
                                onClick = onLocate,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("locate_geofence_${zone.id}")
                            ) {
                                Icon(
                                    Icons.Default.MyLocation,
                                    contentDescription = "Locate Safe Zone on Map",
                                    tint = colorScheme.tertiary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        IconButton(
                            onClick = onEdit,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("edit_geofence_${zone.id}")
                        ) {
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = "Edit Safe Zone",
                                tint = colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("delete_geofence_${zone.id}")
                        ) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "Delete",
                                tint = colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GeofenceEditDialog(
    isNew: Boolean,
    initialZone: GeofenceZone?,
    preset: ZonePreset?,
    draft: TrackerViewModel.GeofencePickDraft? = null,
    currentLocation: com.geotrace.model.LocationPoint?,
    currentMapBounds: org.osmdroid.util.BoundingBox? = null,
    onPickOnMap: ((TrackerViewModel.GeofencePickDraft) -> Unit)? = null,
    onDismiss: () -> Unit,
    onSave: (GeofenceZone) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val context = androidx.compose.ui.platform.LocalContext.current
    val usableMapBounds = currentMapBounds?.takeIf { it.isUsableMapCenter() }
    val fallbackLat: Double? = initialZone?.latitude ?: currentLocation?.latitude ?: usableMapBounds?.centerLatitude
    val fallbackLon: Double? = initialZone?.longitude ?: currentLocation?.longitude ?: usableMapBounds?.centerLongitude

    var name by rememberSaveable(draft?.latitude, draft?.longitude, preset?.name, initialZone?.id, isNew) {
        mutableStateOf(
            draft?.name ?: preset?.name ?: initialZone?.name ?: "Safe Zone"
        )
    }

    var radius by rememberSaveable(draft?.latitude, draft?.longitude, preset?.name, initialZone?.id, isNew) {
        mutableFloatStateOf(
            draft?.radiusMeters ?: preset?.radiusMeters ?: initialZone?.radiusMeters ?: 250f
        )
    }

    var selectedCategoryName by rememberSaveable(draft?.latitude, draft?.longitude, preset?.name, initialZone?.id, isNew) {
        mutableStateOf(
            (draft?.category ?: preset?.category ?: initialZone?.category ?: GeofenceCategory.SAFE_ZONE).name
        )
    }
    val selectedCategory = GeofenceCategory.entries.firstOrNull { it.name == selectedCategoryName } ?: GeofenceCategory.SAFE_ZONE

    var colorHex by rememberSaveable(draft?.latitude, draft?.longitude, preset?.name, initialZone?.id, isNew) {
        mutableStateOf(
            draft?.colorHex ?: preset?.colorHex ?: initialZone?.colorHex ?: selectedCategory.defaultColor
        )
    }

    val initialLatValue = draft?.latitude ?: preset?.latitude ?: initialZone?.latitude ?: fallbackLat
    val initialLonValue = draft?.longitude ?: preset?.longitude ?: initialZone?.longitude ?: fallbackLon

    var lat by rememberSaveable(draft?.latitude, draft?.longitude, preset?.name, initialZone?.id, isNew) {
        mutableStateOf(
            initialLatValue?.let { String.format(Locale.US, "%.5f", it) } ?: ""
        )
    }

    var lon by rememberSaveable(draft?.latitude, draft?.longitude, preset?.name, initialZone?.id, isNew) {
        mutableStateOf(
            initialLonValue?.let { String.format(Locale.US, "%.5f", it) } ?: ""
        )
    }

    var alertOnEntry by rememberSaveable(draft?.latitude, draft?.longitude, preset?.name, initialZone?.id, isNew) {
        mutableStateOf(draft?.alertOnEntry ?: initialZone?.alertOnEntry ?: true)
    }

    var alertOnExit by rememberSaveable(draft?.latitude, draft?.longitude, preset?.name, initialZone?.id, isNew) {
        mutableStateOf(draft?.alertOnExit ?: initialZone?.alertOnExit ?: true)
    }

    var isEnabled by rememberSaveable(draft?.latitude, draft?.longitude, preset?.name, initialZone?.id, isNew) {
        mutableStateOf(draft?.isEnabled ?: initialZone?.isEnabled ?: false)
    }

    val parsedLat = lat.trim().toDoubleOrNull()
    val parsedLon = lon.trim().toDoubleOrNull()
    val isLatValid = parsedLat != null && parsedLat.isFinite() && parsedLat in -90.0..90.0
    val isLonValid = parsedLon != null && parsedLon.isFinite() && parsedLon in -180.0..180.0
    val isNotNullIsland = parsedLat != null && parsedLon != null && (parsedLat != 0.0 || parsedLon != 0.0)
    val areCoordsValid = isLatValid && isLonValid && isNotNullIsland

    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (isNew) "Add Monitored Safe Zone" else "Edit Safe Zone Parameters",
                color = colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp
            )
        },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Zone Name
                item {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Zone Name") },
                        supportingText = {
                            Text(
                                text = if (name.isBlank()) "Defaults to \"Safe Zone\" if left blank" else "Shown in perimeter alerts & map labels",
                                fontSize = 10.sp
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = ImeAction.Next
                        ),
                        keyboardActions = KeyboardActions(
                            onNext = { focusManager.moveFocus(FocusDirection.Down) }
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("geofence_name_input")
                    )
                }

                // Category Selection Chips (all GeofenceCategory values)
                item {
                    Text(
                        text = "Category & Icon:",
                        color = colorScheme.onSurfaceVariant,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        GeofenceCategory.entries.forEach { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = {
                                    selectedCategoryName = cat.name
                                    colorHex = cat.defaultColor
                                },
                                label = { Text("${cat.iconEmoji} ${cat.label}", fontSize = 11.sp) },
                                shape = CircleShape,
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colorScheme.primary.copy(alpha = 0.15f),
                                    selectedLabelColor = colorScheme.primary
                                ),
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }

                // Editable Radius Slider & Live Calculations
                item {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Perimeter Radius:",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colorScheme.onSurface
                                )
                                Text(
                                    text = "${radius.toInt()} meters",
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = colorScheme.primary
                                )
                            }

                            Slider(
                                value = radius,
                                onValueChange = { radius = it },
                                valueRange = 30f..1500f,
                                colors = SliderDefaults.colors(
                                    thumbColor = colorScheme.primary,
                                    activeTrackColor = colorScheme.primary
                                ),
                                modifier = Modifier.testTag("radius_slider")
                            )

                            // Quick radius increment buttons
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(50f, 100f, 250f, 500f).forEach { r ->
                                    OutlinedButton(
                                        onClick = { radius = r },
                                        shape = CircleShape,
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                    ) {
                                        Text("${r.toInt()}m", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(4.dp))
                            val areaHa = (Math.PI * radius * radius / 10000.0)
                            Text(
                                text = "Enclosed Area: ~${String.format(Locale.US, "%.2f", areaHa)} ha (Diameter: ${(radius * 2).toInt()}m)",
                                fontSize = 10.sp,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Center Coordinates
                item {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Center Coordinates:",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.onSurfaceVariant
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (onPickOnMap != null) {
                                    TextButton(
                                        onClick = {
                                            val pickLat = if (isLatValid && parsedLat != null) parsedLat else (fallbackLat ?: 0.0)
                                            val pickLon = if (isLonValid && parsedLon != null) parsedLon else (fallbackLon ?: 0.0)
                                            onPickOnMap(
                                                TrackerViewModel.GeofencePickDraft(
                                                    isNew = isNew,
                                                    zoneId = initialZone?.id,
                                                    name = name,
                                                    radiusMeters = radius,
                                                    category = selectedCategory,
                                                    colorHex = colorHex,
                                                    alertOnEntry = alertOnEntry,
                                                    alertOnExit = alertOnExit,
                                                    isEnabled = isEnabled,
                                                    latitude = pickLat,
                                                    longitude = pickLon
                                                )
                                            )
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("pick_geofence_map_btn")
                                    ) {
                                        Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text("Pick on Map", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }

                                TextButton(
                                    onClick = {
                                        val fix = currentLocation
                                        if (fix == null) {
                                            android.widget.Toast.makeText(
                                                context,
                                                "Waiting for live GPS fix...",
                                                android.widget.Toast.LENGTH_SHORT
                                            ).show()
                                        } else {
                                            lat = String.format(Locale.US, "%.5f", fix.latitude)
                                            lon = String.format(Locale.US, "%.5f", fix.longitude)
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("geofence_use_gps_btn")
                                ) {
                                    Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text("Use GPS Fix", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }

                        val showLatError = lat.isNotBlank() && (!isLatValid || !isNotNullIsland)
                        val showLonError = lon.isNotBlank() && (!isLonValid || !isNotNullIsland)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = lat,
                                onValueChange = { lat = it },
                                label = { Text("Latitude") },
                                isError = showLatError,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                keyboardActions = KeyboardActions(
                                    onNext = { focusManager.moveFocus(FocusDirection.Right) }
                                ),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("geofence_lat_input")
                            )
                            OutlinedTextField(
                                value = lon,
                                onValueChange = { lon = it },
                                label = { Text("Longitude") },
                                isError = showLonError,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(
                                    onDone = { keyboardController?.hide() }
                                ),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("geofence_lon_input")
                            )
                        }
                        if (lat.isBlank() || lon.isBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Tap 'Pick on Map' or 'Use GPS Fix', or enter WGS84 coordinates.",
                                fontSize = 10.sp,
                                color = colorScheme.onSurfaceVariant
                            )
                        } else if (!areCoordsValid) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Enter valid WGS84 coordinates (Lat -90..90, Lon -180..180, non-zero).",
                                fontSize = 10.sp,
                                color = colorScheme.error
                            )
                        }
                    }
                }

                // Notification Alert Triggers
                item {
                    Column {
                        Text(
                            text = "Alert Triggers:",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { alertOnEntry = !alertOnEntry },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = alertOnEntry,
                                onCheckedChange = { alertOnEntry = it },
                                colors = CheckboxDefaults.colors(checkedColor = colorScheme.primary)
                            )
                            Text("Notify on Perimeter Entry", fontSize = 11.sp, color = colorScheme.onSurface)
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { alertOnExit = !alertOnExit },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = alertOnExit,
                                onCheckedChange = { alertOnExit = it },
                                colors = CheckboxDefaults.colors(checkedColor = colorScheme.primary)
                            )
                            Text("Notify on Perimeter Exit", fontSize = 11.sp, color = colorScheme.onSurface)
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { isEnabled = !isEnabled }
                                .background(
                                    colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                    RoundedCornerShape(16.dp)
                                )
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Enable Zone on Map & Monitoring",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colorScheme.onSurface
                                )
                                Text(
                                    text = "Zones start off by default until turned on",
                                    fontSize = 10.sp,
                                    color = colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Switch(
                                checked = isEnabled,
                                onCheckedChange = { isEnabled = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = colorScheme.onPrimary,
                                    checkedTrackColor = colorScheme.primary,
                                    uncheckedThumbColor = colorScheme.outline,
                                    uncheckedTrackColor = colorScheme.surfaceVariant
                                ),
                                modifier = Modifier.testTag("geofence_enabled_switch")
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = areCoordsValid,
                onClick = {
                    val safeLat = parsedLat ?: return@Button
                    val safeLon = parsedLon ?: return@Button
                    val zone = GeofenceZone(
                        id = initialZone?.id ?: UUID.randomUUID().toString(),
                        name = name.trim().ifBlank { "Safe Zone" },
                        latitude = safeLat,
                        longitude = safeLon,
                        radiusMeters = radius,
                        category = selectedCategory,
                        colorHex = colorHex,
                        alertOnEntry = alertOnEntry,
                        alertOnExit = alertOnExit,
                        isEnabled = isEnabled,
                        isInside = if (isEnabled) (initialZone?.isInside ?: false) else false,
                        lastTransitionTime = initialZone?.lastTransitionTime
                    )
                    onSave(zone)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = colorScheme.primary,
                    contentColor = colorScheme.onPrimary
                ),
                shape = CircleShape,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_save_geofence_btn")
            ) {
                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(if (isNew) "Save Zone" else "Update Zone", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shape = CircleShape,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Cancel", color = colorScheme.onSurfaceVariant)
            }
        },
        shape = RoundedCornerShape(28.dp),
        containerColor = colorScheme.surface
    )
}

@Composable
private fun StatBox(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = TelemetryHeaderLabelStyle.copy(fontSize = 9.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 18.sp,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.ExtraBold,
                fontFeatureSettings = "tnum"
            ),
            color = color
        )
    }
}
