package com.geotrace

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Group as OutlinedGroup
import androidx.compose.material.icons.outlined.Map as OutlinedMap
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.compose.material.icons.filled.NotificationsActive
import com.geotrace.model.AppThemeMode
import com.geotrace.ui.components.adaptiveContentWidth
import com.geotrace.ui.screens.CellularDiagnosticScreen
import com.geotrace.ui.screens.GeofenceScreen
import com.geotrace.ui.screens.GroupScreen
import com.geotrace.ui.screens.HistoryScreen
import com.geotrace.ui.screens.MapScreen
import com.geotrace.ui.screens.ResearchAnalysisScreen
import com.geotrace.ui.screens.SettingsScreen
import com.geotrace.ui.screens.settings.SettingsCategory
import com.geotrace.ui.theme.GISTrackerTheme
import com.geotrace.ui.theme.JetBrainsMonoFontFamily
import com.geotrace.ui.theme.LocalCustomColors
import com.geotrace.viewmodel.GroupViewModel
import com.geotrace.viewmodel.TrackerViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class Screen(val title: String, val testTag: String) {
    MAP("Live Map & Telemetry", "nav_map"),
    CELLULAR("Cellular Signal Hub", "nav_cellular"),
    GROUPS("Devices & Tracking Groups", "nav_groups"),
    GEOFENCE("Safe Zones & Geofencing", "nav_geofence"),
    HISTORY("Saved Trails & Exports", "nav_history"),
    RESEARCH("Telemetry Lab & Field Advisor", "nav_research"),
    SETTINGS("Telemetry Settings", "nav_settings")
}

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_NAV_TARGET_SCREEN = "com.geotrace.EXTRA_NAV_TARGET_SCREEN"
    }

    private val viewModel: TrackerViewModel by viewModels()
    private val groupViewModel: GroupViewModel by viewModels()
    private val _pendingDeepLinkScreen = MutableStateFlow<Screen?>(null)
    private val pendingDeepLinkScreen: StateFlow<Screen?> = _pendingDeepLinkScreen.asStateFlow()

    private fun handleDeepLinkIntent(intent: Intent?) {
        val rawScreen = intent?.getStringExtra(EXTRA_NAV_TARGET_SCREEN)?.trim()
        if (!rawScreen.isNullOrEmpty()) {
            val target = runCatching { Screen.valueOf(rawScreen) }.getOrNull()
            if (target != null) {
                _pendingDeepLinkScreen.value = target
            }
            intent.removeExtra(EXTRA_NAV_TARGET_SCREEN)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLinkIntent(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null || intent?.hasExtra(EXTRA_NAV_TARGET_SCREEN) == true) {
            handleDeepLinkIntent(intent)
        }
        lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onStart(owner: androidx.lifecycle.LifecycleOwner) {
                viewModel.setUiForeground(true)
                groupViewModel.setUiForeground(true)
            }

            override fun onStop(owner: androidx.lifecycle.LifecycleOwner) {
                viewModel.setUiForeground(false)
                groupViewModel.setUiForeground(false)
            }
        })
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )

        setContent {
            val themeSettings by viewModel.settings.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val useDarkTheme = when (themeSettings.themeMode) {
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
                AppThemeMode.SYSTEM -> systemDark
            }
            LaunchedEffect(useDarkTheme) {
                val barStyle = if (useDarkTheme) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT
                    )
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle
                )
            }
            GISTrackerTheme(darkTheme = useDarkTheme) {
                val deepLinkTarget by pendingDeepLinkScreen.collectAsState()
                MainAppScreen(
                    viewModel = viewModel,
                    groupViewModel = groupViewModel,
                    deepLinkScreen = deepLinkTarget,
                    onConsumeDeepLinkScreen = { _pendingDeepLinkScreen.value = null }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppScreen(
    viewModel: TrackerViewModel,
    groupViewModel: GroupViewModel,
    deepLinkScreen: Screen? = null,
    onConsumeDeepLinkScreen: () -> Unit = {}
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val customColors = LocalCustomColors.current
    val scope = rememberCoroutineScope()

    val stateHolder = rememberSaveableStateHolder()
    val backStackSaver = remember {
        listSaver<List<Screen>, String>(
            save = { list -> list.map { it.name } },
            restore = { names -> names.mapNotNull { runCatching { Screen.valueOf(it) }.getOrNull() } }
        )
    }
    var currentScreen by rememberSaveable { mutableStateOf(Screen.MAP) }
    var backStack by rememberSaveable(stateSaver = backStackSaver) { mutableStateOf(emptyList()) }
    var requestedSettingsCategory by rememberSaveable { mutableStateOf<SettingsCategory?>(null) }
    var showMenuSheet by rememberSaveable { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val currentLocation by viewModel.currentLocation.collectAsState()
    val activeSession by viewModel.activeSession.collectAsState()
    val allSessions by viewModel.allSessions.collectAsState()
    val cellTowers by viewModel.cellTowers.collectAsState()
    val geofenceZones by viewModel.geofenceZones.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val activeGroup by groupViewModel.activeGroup.collectAsState()
    val isRingingAlarm by groupViewModel.isRingingAlarm.collectAsState()
    val ringCallerName by groupViewModel.ringCallerName.collectAsState()
    val isPickingGeofenceCenter by viewModel.isPickingGeofenceCenter.collectAsState()

    fun navigateTo(
        target: Screen,
        clearToMapRoot: Boolean = false,
        preserveOriginOnStack: Boolean = false
    ) {
        if (isPickingGeofenceCenter && target != Screen.MAP && target != Screen.GEOFENCE) {
            groupViewModel.clearMapFocusTarget()
            viewModel.cancelMapPick()
        }
        if (target == currentScreen) {
            if (clearToMapRoot && target == Screen.MAP) {
                backStack = emptyList()
            }
            return
        }
        if ((clearToMapRoot || target == Screen.MAP) && !preserveOriginOnStack) {
            backStack = emptyList()
            currentScreen = target
        } else {
            backStack = (backStack + currentScreen).takeLast(12)
            currentScreen = target
        }
    }

    fun popBack() {
        if (backStack.isNotEmpty()) {
            val prev = backStack.last()
            backStack = backStack.dropLast(1)
            currentScreen = prev
        } else if (currentScreen != Screen.MAP) {
            currentScreen = Screen.MAP
        }
    }

    LaunchedEffect(deepLinkScreen) {
        val target = deepLinkScreen ?: return@LaunchedEffect
        showMenuSheet = false
        navigateTo(target, clearToMapRoot = (target == Screen.MAP))
        onConsumeDeepLinkScreen()
    }

    // Fallback BackHandler for screens without their own inner BackHandler
    if (currentScreen != Screen.MAP && !showMenuSheet) {
        BackHandler {
            popBack()
        }
    }

    // Background Location Permission Flow (Android 10+)
    val backgroundPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    // Foreground Permission Request Flow
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val fineGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] ?: false
        val coarseGranted = permissions[Manifest.permission.ACCESS_COARSE_LOCATION] ?: false
        val postNotifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions[Manifest.permission.POST_NOTIFICATIONS] ?: false
        } else false
        val hasAnyLocation = fineGranted || coarseGranted ||
            com.geotrace.service.LocationForegroundService.hasLocationPermission(context)

        if (hasAnyLocation && (fineGranted || coarseGranted || postNotifGranted)) {
            scope.launch {
                viewModel.awaitInitialRestore()
                val restored = viewModel.activeSession.value
                if (restored != null) {
                    viewModel.stopStandbyLocationUpdates()
                    if (!com.geotrace.service.LocationForegroundService.isServiceActive) {
                        if (restored.isPaused) {
                            com.geotrace.service.LocationForegroundService.startServicePaused(context, restored.trackingMode)
                        } else {
                            com.geotrace.service.LocationForegroundService.startService(context, restored.trackingMode)
                        }
                    }
                } else if (!viewModel.hasActiveStandbyUpdates()) {
                    viewModel.startStandbyLocationUpdates()
                }
                if (fineGranted || coarseGranted) {
                    viewModel.refreshCellTowers()
                }
                groupViewModel.ensureProtectionStartedIfEligible(refreshNotification = true)
            }
            if ((fineGranted || coarseGranted) && Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                    backgroundPermissionLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        val permissions = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val notGranted = permissions.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (notGranted.isNotEmpty()) {
            permissionLauncher.launch(notGranted.toTypedArray())
        } else {
            viewModel.awaitInitialRestore()
            val restored = viewModel.activeSession.value
            if (restored != null) {
                viewModel.stopStandbyLocationUpdates()
                if (!com.geotrace.service.LocationForegroundService.isServiceActive) {
                    if (restored.isPaused) {
                        com.geotrace.service.LocationForegroundService.startServicePaused(context, restored.trackingMode)
                    } else {
                        com.geotrace.service.LocationForegroundService.startService(context, restored.trackingMode)
                    }
                }
            } else if (!viewModel.hasActiveStandbyUpdates()) {
                viewModel.startStandbyLocationUpdates()
            }
            viewModel.refreshCellTowers()
            groupViewModel.ensureProtectionStartedIfEligible(refreshNotification = true)
            if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                    backgroundPermissionLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                }
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val showPrimaryNav = (currentScreen == Screen.MAP && !isPickingGeofenceCenter) || currentScreen == Screen.GROUPS
    val useNavigationRail = maxWidth >= 720.dp
    val showBottomBar = showPrimaryNav && !useNavigationRail
    val showSideRail = showPrimaryNav && useNavigationRail

    Row(modifier = Modifier.fillMaxSize()) {
        if (showSideRail) {
            NavigationRail(
                containerColor = colorScheme.surface,
                modifier = Modifier
                    .fillMaxHeight()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .testTag("nav_rail")
            ) {
                Spacer(modifier = Modifier.height(12.dp))
                val navTabs = listOf(
                    Triple(Screen.MAP, "Map", Icons.Default.Map to Icons.Outlined.OutlinedMap),
                    Triple(Screen.GROUPS, "Devices", Icons.Default.Group to Icons.Outlined.OutlinedGroup)
                )
                navTabs.forEach { (screen, label, icons) ->
                    val selected = currentScreen == screen
                    val (filledIcon, outlinedIcon) = icons
                    NavigationRailItem(
                        selected = selected,
                        onClick = { navigateTo(screen, clearToMapRoot = (screen == Screen.MAP)) },
                        icon = {
                            Icon(
                                imageVector = if (selected) filledIcon else outlinedIcon,
                                contentDescription = if (screen == Screen.MAP) "Map" else "Devices and Tracking Groups"
                            )
                        },
                        label = { Text(label, fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium) },
                        colors = NavigationRailItemDefaults.colors(
                            selectedIconColor = colorScheme.primary,
                            selectedTextColor = colorScheme.primary,
                            indicatorColor = colorScheme.primary.copy(alpha = 0.14f),
                            unselectedIconColor = colorScheme.onSurfaceVariant,
                            unselectedTextColor = colorScheme.onSurfaceVariant
                        ),
                        modifier = Modifier.testTag(if (screen == Screen.MAP) "nav_bottom_map" else "nav_bottom_groups")
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                NavigationRailItem(
                    selected = showMenuSheet,
                    onClick = {
                        scope.launch {
                            showMenuSheet = true
                            sheetState.show()
                        }
                    },
                    icon = { Icon(Icons.Default.Menu, contentDescription = "Open GeoTrace Menu") },
                    label = { Text("Menu", fontSize = 11.sp, fontWeight = FontWeight.Medium) },
                    modifier = Modifier.padding(bottom = 12.dp).testTag("nav_rail_menu")
                )
            }
            VerticalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.6f))
        }

    Scaffold(
        modifier = Modifier.weight(1f).fillMaxHeight(),
        contentWindowInsets = WindowInsets.safeDrawing,
        // Compact 48dp Bottom Bar (Map & Devices) — hidden during Geofence Map-Pick mode or wide-screen rail
        bottomBar = {
            if (showBottomBar) {
                val navShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
                val navTopBorderColor = colorScheme.outlineVariant.copy(alpha = 0.7f)
                Surface(
                    shape = navShape,
                    color = colorScheme.surface,
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(navShape)
                        .drawWithContent {
                            drawContent()
                            val radiusPx = 24.dp.toPx()
                            val strokePx = 1.dp.toPx()
                            val halfStroke = strokePx / 2f
                            val fadeEndY = radiusPx + 12.dp.toPx()
                            val topBorderPath = Path().apply {
                                moveTo(halfStroke, fadeEndY)
                                lineTo(halfStroke, radiusPx)
                                arcTo(
                                    rect = Rect(
                                        left = halfStroke,
                                        top = halfStroke,
                                        right = radiusPx * 2f - halfStroke,
                                        bottom = radiusPx * 2f - halfStroke
                                    ),
                                    startAngleDegrees = 180f,
                                    sweepAngleDegrees = 90f,
                                    forceMoveTo = false
                                )
                                lineTo(size.width - radiusPx, halfStroke)
                                arcTo(
                                    rect = Rect(
                                        left = size.width - radiusPx * 2f + halfStroke,
                                        top = halfStroke,
                                        right = size.width - halfStroke,
                                        bottom = radiusPx * 2f - halfStroke
                                    ),
                                    startAngleDegrees = 270f,
                                    sweepAngleDegrees = 90f,
                                    forceMoveTo = false
                                )
                                lineTo(size.width - halfStroke, fadeEndY)
                            }
                            drawPath(
                                path = topBorderPath,
                                brush = Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.0f to navTopBorderColor,
                                        (radiusPx / fadeEndY) to navTopBorderColor.copy(alpha = 0.35f),
                                        1.0f to Color.Transparent
                                    ),
                                    startY = 0f,
                                    endY = fadeEndY
                                ),
                                style = Stroke(width = strokePx)
                            )
                        }
                        .testTag("bottom_nav_bar")
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding(),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            modifier = Modifier
                                .adaptiveContentWidth()
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val navTabs = listOf(
                                Triple(Screen.MAP, "Map", Icons.Default.Map to Icons.Outlined.OutlinedMap),
                                Triple(Screen.GROUPS, "Devices", Icons.Default.Group to Icons.Outlined.OutlinedGroup)
                            )
                            navTabs.forEach { (screen, label, icons) ->
                                val selected = currentScreen == screen
                                val (filledIcon, outlinedIcon) = icons
                                val contentTint = if (selected) {
                                    colorScheme.primary
                                } else {
                                    colorScheme.onSurfaceVariant.copy(alpha = 0.82f)
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(CircleShape)
                                        .clickable { navigateTo(screen, clearToMapRoot = (screen == Screen.MAP)) }
                                        .testTag(if (screen == Screen.MAP) "nav_bottom_map" else "nav_bottom_groups"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .height(36.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (selected) colorScheme.primary.copy(alpha = 0.12f)
                                                else Color.Transparent
                                            )
                                            .padding(horizontal = 18.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = if (selected) filledIcon else outlinedIcon,
                                            contentDescription = if (screen == Screen.MAP) "Map" else "Devices and Tracking Groups",
                                            tint = contentTint,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = label,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            letterSpacing = 0.02.sp,
                                            color = contentTint,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        val layoutDirection = LocalLayoutDirection.current
        val mapBottomOverlayPadding = innerPadding.calculateBottomPadding()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = innerPadding.calculateStartPadding(layoutDirection),
                    top = innerPadding.calculateTopPadding(),
                    end = innerPadding.calculateEndPadding(layoutDirection),
                    bottom = if (currentScreen == Screen.MAP) 0.dp else mapBottomOverlayPadding
                )
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Urgent Full-Width Banner stacked cleanly above screen chrome when a Find/Ring Alarm is active
                if (isRingingAlarm) {
                    Surface(
                        color = colorScheme.errorContainer,
                        border = BorderStroke(2.dp, colorScheme.error),
                        shape = RoundedCornerShape(24.dp),
                        shadowElevation = 10.dp,
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .adaptiveContentWidth()
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .testTag("find_alarm_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    Icons.Default.NotificationsActive,
                                    contentDescription = "Find Device Alarm Active",
                                    tint = colorScheme.error,
                                    modifier = Modifier.size(28.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "DEVICE FIND ALARM",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colorScheme.error
                                    )
                                    Text(
                                        text = "Triggered by ${ringCallerName ?: "Remote Device"}",
                                        fontSize = 11.sp,
                                        color = colorScheme.onErrorContainer
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            androidx.compose.material3.Button(
                                onClick = { groupViewModel.stopRingingAlarm() },
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                    containerColor = colorScheme.error,
                                    contentColor = colorScheme.onError
                                ),
                                shape = CircleShape,
                                modifier = Modifier.heightIn(min = 48.dp).testTag("stop_find_alarm_btn")
                            ) {
                                Text("Stop Alarm", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    stateHolder.SaveableStateProvider(key = currentScreen.name) {
                        when (currentScreen) {
                            Screen.MAP -> MapScreen(
                                viewModel = viewModel,
                                groupViewModel = groupViewModel,
                                bottomOverlayPadding = mapBottomOverlayPadding,
                                onOpenMenu = {
                                    scope.launch {
                                        showMenuSheet = true
                                        sheetState.show()
                                    }
                                },
                                onNavigateToGroups = {
                                    navigateTo(Screen.GROUPS)
                                },
                                onReturnToGeofence = {
                                    if (backStack.lastOrNull() == Screen.GEOFENCE) {
                                        popBack()
                                    } else {
                                        navigateTo(Screen.GEOFENCE)
                                    }
                                }
                            )
                            Screen.CELLULAR -> CellularDiagnosticScreen(
                                viewModel = viewModel,
                                onNavigateBack = { popBack() },
                                onOpenMenu = {
                                    scope.launch {
                                        showMenuSheet = true
                                        sheetState.show()
                                    }
                                },
                                onLocateTowerOnMap = { towerLoc ->
                                    viewModel.clearInspectedTrail()
                                    viewModel.clearSelectedSearchPin()
                                    if (!settings.showCellTowerPin) {
                                        viewModel.toggleCellTowerPin(true)
                                    }
                                    groupViewModel.focusMapOnTarget(
                                        com.geotrace.model.MapFocusTarget(
                                            id = "cell_mast_${towerLoc.cellId}_${towerLoc.lac}",
                                            label = "${towerLoc.operatorName} (${towerLoc.radioType} Mast)",
                                            latitude = towerLoc.latitude,
                                            longitude = towerLoc.longitude,
                                            subtitle = "CID ${towerLoc.cellId} • LAC ${towerLoc.lac} • ~${towerLoc.rangeMeters.toInt()}m radius",
                                            targetZoom = 15.4
                                        )
                                    )
                                    navigateTo(Screen.MAP, clearToMapRoot = true)
                                },
                                onOpenSettings = {
                                    requestedSettingsCategory = SettingsCategory.CELLULAR_ENGINE
                                    navigateTo(Screen.SETTINGS)
                                }
                            )
                            Screen.GROUPS -> GroupScreen(
                                groupViewModel = groupViewModel,
                                currentLocation = currentLocation,
                                speedUnit = settings.speedUnit,
                                onOpenMenu = {
                                    scope.launch {
                                        showMenuSheet = true
                                        sheetState.show()
                                    }
                                },
                                onLocateOnMap = { target ->
                                    viewModel.clearInspectedTrail()
                                    viewModel.clearSelectedSearchPin()
                                    groupViewModel.focusMapOnTarget(target)
                                    navigateTo(Screen.MAP, clearToMapRoot = true)
                                }
                            )
                            Screen.GEOFENCE -> GeofenceScreen(
                                viewModel = viewModel,
                                onNavigateBack = { popBack() },
                                onPickOnMap = { draft ->
                                    viewModel.clearInspectedTrail()
                                    viewModel.clearSelectedSearchPin()
                                    viewModel.beginMapPickForGeofence(draft)
                                    if (draft.latitude != 0.0 || draft.longitude != 0.0) {
                                        groupViewModel.focusMapOnTarget(
                                            com.geotrace.model.MapFocusTarget(
                                                id = draft.zoneId ?: "draft_pick",
                                                label = draft.name,
                                                latitude = draft.latitude,
                                                longitude = draft.longitude,
                                                subtitle = "Tap exact rooftop or gate to update coordinates"
                                            )
                                        )
                                    }
                                    navigateTo(Screen.MAP, preserveOriginOnStack = true)
                                },
                                onLocateOnMap = { zone ->
                                    viewModel.clearInspectedTrail()
                                    viewModel.clearSelectedSearchPin()
                                    groupViewModel.focusMapOnTarget(
                                        com.geotrace.model.MapFocusTarget(
                                            id = zone.id,
                                            label = zone.name,
                                            latitude = zone.latitude,
                                            longitude = zone.longitude,
                                            subtitle = "${zone.category.label} • ${zone.radiusMeters.toInt()}m perimeter",
                                            targetZoom = if (zone.radiusMeters >= 500f) 15.2 else 16.5
                                        )
                                    )
                                    navigateTo(Screen.MAP, clearToMapRoot = true)
                                }
                            )
                            Screen.HISTORY -> HistoryScreen(
                                viewModel = viewModel,
                                onNavigateBack = { popBack() },
                                onViewTrailOnMap = { session ->
                                    viewModel.inspectSessionOnMap(session) { hasData ->
                                        if (hasData) {
                                            viewModel.clearSelectedSearchPin()
                                            groupViewModel.clearMapFocusTarget()
                                            navigateTo(Screen.MAP, clearToMapRoot = true)
                                        } else {
                                            android.widget.Toast.makeText(
                                                context,
                                                "No coordinates logged in this trail yet.",
                                                android.widget.Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                },
                                onViewWaypointOnMap = { session, wp ->
                                    viewModel.clearInspectedTrail()
                                    groupViewModel.clearMapFocusTarget()
                                    viewModel.selectSearchResult(
                                        com.geotrace.model.SearchPlaceResult(
                                            id = "wp_${wp.id}",
                                            name = wp.name,
                                            subtitle = listOfNotNull(
                                                wp.note.takeIf { it.isNotBlank() },
                                                session.name,
                                                "Field Waypoint"
                                            ).joinToString(" • "),
                                            latitude = wp.latitude,
                                            longitude = wp.longitude,
                                            source = com.geotrace.model.SearchResultSource.SAVED_PLACE,
                                            photoUri = wp.photoUri
                                        ),
                                        saveRecent = false
                                    )
                                    navigateTo(Screen.MAP, clearToMapRoot = true)
                                }
                            )
                            Screen.RESEARCH -> ResearchAnalysisScreen(
                                viewModel = viewModel,
                                onNavigateBack = { popBack() },
                                onOpenCellularSettings = {
                                    requestedSettingsCategory = SettingsCategory.CELLULAR_ENGINE
                                    navigateTo(Screen.SETTINGS)
                                }
                            )
                            Screen.SETTINGS -> SettingsScreen(
                                viewModel = viewModel,
                                onNavigateBack = { popBack() },
                                groupViewModel = groupViewModel,
                                initialCategory = requestedSettingsCategory,
                                onConsumeInitialCategory = { requestedSettingsCategory = null },
                                onJumpToOfflineRegion = { target ->
                                    viewModel.clearInspectedTrail()
                                    viewModel.clearSelectedSearchPin()
                                    groupViewModel.focusMapOnTarget(target)
                                    navigateTo(Screen.MAP, clearToMapRoot = true)
                                }
                            )
                        }
                    }
                }
            }

        // Auto-Expanded Scrollable Bottom Sheet for Secondary Utilities
        if (showMenuSheet) {
            ModalBottomSheet(
                onDismissRequest = { showMenuSheet = false },
                sheetState = sheetState,
                containerColor = colorScheme.surface,
                tonalElevation = 0.dp,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                dragHandle = {
                    Surface(
                        modifier = Modifier.padding(top = 10.dp, bottom = 6.dp),
                        color = colorScheme.outlineVariant,
                        shape = RoundedCornerShape(2.dp)
                    ) {
                        Box(modifier = Modifier.size(width = 36.dp, height = 4.dp))
                    }
                },
                modifier = Modifier.testTag("geo_trace_menu_sheet")
            ) {
                Column(
                    modifier = Modifier
                        .adaptiveContentWidth()
                        .fillMaxWidth()
                        .align(Alignment.CenterHorizontally)
                        .verticalScroll(rememberScrollState())
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    // Header Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "GeoTrace Menu",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.onSurface
                            )
                            Text(
                                text = "Secondary telemetry & analytical tools",
                                fontSize = 11.sp,
                                color = colorScheme.onSurfaceVariant
                            )
                        }

                        IconButton(
                            onClick = {
                                scope.launch {
                                    try {
                                        sheetState.hide()
                                    } finally {
                                        showMenuSheet = false
                                    }
                                }
                            },
                            modifier = Modifier.size(48.dp).testTag("close_sheet_btn")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Close Sheet", tint = colorScheme.onSurface)
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Live Status Pill Card in Sheet (Tap to copy coordinates, Long-Press to share)
                    val menuHaptic = LocalHapticFeedback.current
                    var menuCoordsCopied by remember { mutableStateOf(false) }
                    LaunchedEffect(menuCoordsCopied) {
                        if (menuCoordsCopied) {
                            kotlinx.coroutines.delay(1600L)
                            menuCoordsCopied = false
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (menuCoordsCopied) colorScheme.primary.copy(alpha = 0.10f) else customColors.surfaceContainerLow,
                        border = BorderStroke(
                            1.dp,
                            if (menuCoordsCopied) colorScheme.primary.copy(alpha = 0.5f) else colorScheme.outlineVariant.copy(alpha = 0.6f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .then(
                                @OptIn(ExperimentalFoundationApi::class)
                                if (currentLocation != null) {
                                    Modifier.combinedClickable(
                                        onClick = {
                                            currentLocation?.let { loc ->
                                                com.geotrace.ui.screens.copyCoordinatesWithFeedback(
                                                    context = context,
                                                    haptic = menuHaptic,
                                                    lat = loc.latitude,
                                                    lon = loc.longitude,
                                                    format = settings.coordinateFormat,
                                                    label = "GeoTrace Current Position"
                                                )
                                                menuCoordsCopied = true
                                            }
                                        },
                                        onLongClick = {
                                            currentLocation?.let { loc ->
                                                menuHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                com.geotrace.ui.screens.shareCoordinatesIntent(
                                                    context = context,
                                                    lat = loc.latitude,
                                                    lon = loc.longitude,
                                                    format = settings.coordinateFormat,
                                                    title = "GeoTrace Live Position"
                                                )
                                            }
                                        }
                                    )
                                } else Modifier
                            )
                            .testTag("menu_copy_coord_btn")
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val statusColor = when {
                                activeSession != null -> colorScheme.error
                                currentLocation != null -> colorScheme.tertiary
                                else -> customColors.warning
                            }
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(statusColor)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = when {
                                        activeSession != null -> "RECORDING IN PROGRESS • ${activeSession?.name}"
                                        currentLocation != null -> "LOCATION LOCKED (±${currentLocation?.accuracy?.toInt()}m)"
                                        else -> "STANDBY • AWAITING LOCATION FIX"
                                    },
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.04.sp,
                                    color = statusColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (currentLocation != null) {
                                    val loc = currentLocation!!
                                    val convertedSpeed = loc.speed * settings.speedUnit.multiplier
                                    val gait = loc.gaitLabel
                                    val coordText = com.geotrace.ui.screens.formatCoordinates(loc.latitude, loc.longitude, settings.coordinateFormat)
                                    Text(
                                        text = "$coordText • ${String.format(java.util.Locale.US, "%.1f", convertedSpeed)} ${settings.speedUnit.label} ($gait)",
                                        fontSize = 10.sp,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = colorScheme.onSurfaceVariant,
                                        maxLines = 2
                                    )
                                }
                            }
                            if (currentLocation != null) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Surface(
                                    shape = CircleShape,
                                    color = if (menuCoordsCopied) colorScheme.primary else colorScheme.surface
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = if (menuCoordsCopied) Icons.Default.Check else Icons.Default.ContentCopy,
                                            contentDescription = "Copy Coordinates",
                                            tint = if (menuCoordsCopied) colorScheme.onPrimary else colorScheme.primary,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        if (menuCoordsCopied) {
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text(
                                                text = "Copied",
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = colorScheme.onPrimary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Card 0: Cellular Signal Hub (Secondary RF Telemetry)
                    val servingNetwork = cellTowers.firstOrNull { it.isRegistered }?.type
                    MenuNavigationCard(
                        title = "Cellular Signal Hub",
                        subtitle = "Serving mast telemetry, neighbor PCI/EARFCN & GPS vs Cell",
                        badgeText = if (currentScreen == Screen.CELLULAR) "Active" else (servingNetwork ?: "RF Hub"),
                        badgeColor = colorScheme.primary,
                        isSelected = currentScreen == Screen.CELLULAR,
                        icon = { Icon(Icons.Default.CellTower, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(22.dp)) },
                        onClick = {
                            scope.launch {
                                try {
                                    sheetState.hide()
                                } finally {
                                    showMenuSheet = false
                                    navigateTo(Screen.CELLULAR)
                                }
                            }
                        },
                        modifier = Modifier.testTag("menu_nav_cellular")
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Card 1: Saved Trails & Exports
                    MenuNavigationCard(
                        title = "Saved Trails & Exports",
                        subtitle = "Inspect logged tracks, export GPX, KML or CSV files",
                        badgeText = if (currentScreen == Screen.HISTORY) "Active" else "${allSessions.size} trails",
                        badgeColor = colorScheme.secondary,
                        isSelected = currentScreen == Screen.HISTORY,
                        icon = { Icon(Icons.Default.History, contentDescription = null, tint = colorScheme.secondary, modifier = Modifier.size(22.dp)) },
                        onClick = {
                            scope.launch {
                                try {
                                    sheetState.hide()
                                } finally {
                                    showMenuSheet = false
                                    navigateTo(Screen.HISTORY)
                                }
                            }
                        },
                        modifier = Modifier.testTag("menu_nav_history")
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Card 2: Geofencing & Safe Zones
                    val activeZonesCount = geofenceZones.count { it.isEnabled }
                    MenuNavigationCard(
                        title = "Geofencing & Safe Zones",
                        subtitle = "Perimeter surveillance, safety radii & transition alerts",
                        badgeText = if (currentScreen == Screen.GEOFENCE) "Active" else if (activeZonesCount == 0) "Off (${geofenceZones.size})" else "$activeZonesCount/${geofenceZones.size} on",
                        badgeColor = colorScheme.tertiary,
                        isSelected = currentScreen == Screen.GEOFENCE,
                        icon = { Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = colorScheme.tertiary, modifier = Modifier.size(22.dp)) },
                        onClick = {
                            scope.launch {
                                try {
                                    sheetState.hide()
                                } finally {
                                    showMenuSheet = false
                                    navigateTo(Screen.GEOFENCE)
                                }
                            }
                        },
                        modifier = Modifier.testTag("menu_nav_geofence")
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Card 3: Telemetry Lab & Field Advisor
                    MenuNavigationCard(
                        title = "Telemetry Lab & Field Advisor",
                        subtitle = "GNSS vs cell benchmarks, positioning tech & field advisor",
                        badgeText = if (currentScreen == Screen.RESEARCH) "Active" else "Lab",
                        badgeColor = colorScheme.tertiary,
                        isSelected = currentScreen == Screen.RESEARCH,
                        icon = { Icon(Icons.Default.Analytics, contentDescription = null, tint = colorScheme.tertiary, modifier = Modifier.size(22.dp)) },
                        onClick = {
                            scope.launch {
                                try {
                                    sheetState.hide()
                                } finally {
                                    showMenuSheet = false
                                    navigateTo(Screen.RESEARCH)
                                }
                            }
                        },
                        modifier = Modifier.testTag("menu_nav_research")
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Card 4: Telemetry & System Settings
                    MenuNavigationCard(
                        title = "Telemetry & System Setup",
                        subtitle = "Velocity units, DD/DMS coords, tile sources & jitter filters",
                        badgeText = if (currentScreen == Screen.SETTINGS) "Active" else "Settings",
                        badgeColor = colorScheme.primary,
                        isSelected = currentScreen == Screen.SETTINGS,
                        icon = { Icon(Icons.Default.Settings, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(22.dp)) },
                        onClick = {
                            scope.launch {
                                try {
                                    sheetState.hide()
                                } finally {
                                    showMenuSheet = false
                                    navigateTo(Screen.SETTINGS)
                                }
                            }
                        },
                        modifier = Modifier.testTag("menu_nav_settings")
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Spacer(modifier = Modifier.height(8.dp))

                    // Sheet Footer
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "GeoTrace v${BuildConfig.VERSION_NAME}",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Offline + Cloud Sync",
                            fontSize = 10.sp,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        if (showMenuSheet) {
            BackHandler {
                scope.launch {
                    try {
                        sheetState.hide()
                    } finally {
                        showMenuSheet = false
                    }
                }
            }
        }
        }
    }
    }
    }
}

@Composable
private fun MenuNavigationCard(
    title: String,
    subtitle: String,
    badgeText: String,
    badgeColor: Color,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    isSelected: Boolean = false,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val customColors = LocalCustomColors.current

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) colorScheme.primaryContainer.copy(alpha = 0.35f) else colorScheme.surface
        ),
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) colorScheme.primary else colorScheme.outlineVariant.copy(alpha = 0.8f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = customColors.surfaceContainerLow,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        icon()
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = title,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        fontSize = 10.sp,
                        color = colorScheme.onSurfaceVariant,
                        lineHeight = 14.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Surface(
                shape = CircleShape,
                color = if (isSelected) badgeColor else customColors.surfaceContainerLow,
                border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.5f))
            ) {
                Text(
                    text = badgeText,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isSelected) colorScheme.onPrimary else badgeColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
        }
    }
}
