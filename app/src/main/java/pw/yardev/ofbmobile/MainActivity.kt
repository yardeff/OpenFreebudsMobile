package pw.yardev.ofbmobile

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import pw.yardev.ofbmobile.bluetooth.*
import pw.yardev.ofbmobile.ui.theme.OpenFreebudsMobileTheme

sealed interface Screen {
    data object Home : Screen
    data class Details(val device: PairedBudDevice) : Screen
}

class MainActivity : ComponentActivity() {
    private lateinit var freeBudsManager: FreeBudsManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        freeBudsManager = FreeBudsManager(this)

        setContent {
            OpenFreebudsMobileTheme {
                MainAppNavigation(freeBudsManager = freeBudsManager)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        freeBudsManager.refreshPairedDevices()
    }

    override fun onDestroy() {
        super.onDestroy()
        freeBudsManager.release()
    }
}

@Composable
fun MainAppNavigation(freeBudsManager: FreeBudsManager) {
    val context = LocalContext.current
    var currentScreen by remember { mutableStateOf<Screen>(Screen.Home) }

    var hasPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.BLUETOOTH_CONNECT
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        )
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
        if (granted) {
            freeBudsManager.refreshPairedDevices()
            freeBudsManager.connect()
        }
    }

    LaunchedEffect(hasPermission) {
        if (hasPermission) {
            freeBudsManager.refreshPairedDevices()
            freeBudsManager.connect()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            launcher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        }
    }

    when (val s = currentScreen) {
        is Screen.Home -> {
            HomeScreen(
                freeBudsManager = freeBudsManager,
                onOpenDevice = { budDevice ->
                    currentScreen = Screen.Details(budDevice)
                },
                onRequestPermission = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        launcher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                    }
                }
            )
        }
        is Screen.Details -> {
            BackHandler {
                currentScreen = Screen.Home
            }
            DeviceDetailsScreen(
                freeBudsManager = freeBudsManager,
                onBack = {
                    currentScreen = Screen.Home
                },
                onRequestPermission = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        launcher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                    }
                }
            )
        }
    }
}

/**
 * Screen 1: Home Screen (Pixel Buds Companion App style)
 * Lists paired FreeBuds with big open-case illustrations, connection state, and pairing tip.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    freeBudsManager: FreeBudsManager,
    onOpenDevice: (PairedBudDevice) -> Unit,
    onRequestPermission: () -> Unit
) {
    val pairedDevices by freeBudsManager.pairedDevices.collectAsState()
    val connectionState by freeBudsManager.connectionState.collectAsState()
    val isDark = isSystemInDarkTheme()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    val backgroundColor = MaterialTheme.colorScheme.background
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 4.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.gs_tws_buds_vd_theme_24),
                            contentDescription = null,
                            modifier = Modifier.size(28.dp),
                            tint = onSurfaceColor
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "My FreeBuds",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Normal,
                                fontSize = 22.sp,
                                color = onSurfaceColor
                            )
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = backgroundColor
                )
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = backgroundColor
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            if (pairedDevices.isEmpty()) {
                // If scanning hasn't found or bluetooth not granted
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    shape = RoundedCornerShape(28.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "No paired FreeBuds found",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                color = onSurfaceColor
                            )
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Make sure your FreeBuds are paired in Android Bluetooth settings.",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = onSurfaceVariantColor,
                                textAlign = TextAlign.Center
                            )
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = {
                                onRequestPermission()
                                freeBudsManager.refreshPairedDevices()
                                freeBudsManager.connect()
                            },
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            Text("Refresh devices")
                        }
                    }
                }
            } else {
                pairedDevices.forEach { deviceItem ->
                    val isConnected = deviceItem.isConnected || (connectionState is ConnectionState.Connected && (connectionState as ConnectionState.Connected).address.equals(deviceItem.device.address, ignoreCase = true))

                    DeviceHomeCard(
                        device = deviceItem,
                        isConnected = isConnected,
                        onClick = {
                            if (isConnected) {
                                onOpenDevice(deviceItem)
                            } else {
                                coroutineScope.launch {
                                    snackbarHostState.showSnackbar("Earbuds are disconnected. Open the case to connect.")
                                }
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Footer info instruction matching Pixel Buds UI
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.gs_info_vd_theme_24),
                    contentDescription = null,
                    modifier = Modifier
                        .size(22.dp)
                        .padding(top = 2.dp),
                    tint = onSurfaceVariantColor
                )
                Spacer(modifier = Modifier.width(14.dp))
                Text(
                    text = "To pair new earbuds, open the earbuds case and keep the earbuds inside. Press and hold the pairing button until the light starts pulsing. Tap the notification on your phone.",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = onSurfaceVariantColor,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                )
            }

            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

/**
 * Pixel Buds style large device card with open case illustration
 */
@Composable
fun DeviceHomeCard(
    device: PairedBudDevice,
    isConnected: Boolean,
    onClick: () -> Unit
) {
    val isDark = isSystemInDarkTheme()
    val surfaceContainer = MaterialTheme.colorScheme.surfaceContainer
    val surfaceContainerHigh = MaterialTheme.colorScheme.surfaceContainerHigh
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant

    // Subtle gradient background matching Google Pixel Buds app aesthetics
    val cardBrush = if (isConnected) {
        if (isDark) {
            Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF2E3035),
                    Color(0xFF222428)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    Color(0xFFECEFF2),
                    Color(0xFFD6DBE2)
                )
            )
        }
    } else {
        if (isDark) {
            Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF262A3B),
                    Color(0xFF1B1E2B)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    Color(0xFFE4E8F7),
                    Color(0xFF6A82C4)
                )
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(270.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(cardBrush)
            .clickable(enabled = isConnected) { onClick() }
            .padding(top = 22.dp, start = 22.dp, end = 22.dp, bottom = 0.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header: Name + Status on left, Icon on right
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = device.displayName,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 19.sp,
                            color = onSurfaceColor
                        )
                    )
                    Text(
                        text = if (isConnected) "Active" else "Disconnected",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Normal,
                            color = onSurfaceVariantColor
                        ),
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }

                // Top right icon
                if (isConnected) {
                    Icon(
                        painter = painterResource(id = R.drawable.gs_chevron_right_vd_theme_24),
                        contentDescription = "Active (tap to open)",
                        modifier = Modifier.size(24.dp),
                        tint = onSurfaceColor
                    )
                } else {
                    Icon(
                        painter = painterResource(id = R.drawable.gs_bluetooth_disabled_vd_theme_24),
                        contentDescription = "Disconnected",
                        modifier = Modifier.size(24.dp),
                        tint = onSurfaceVariantColor
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // Large open-case illustration filling bottom of card
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(185.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                Image(
                    painter = painterResource(id = device.openCaseRes),
                    contentDescription = device.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(185.dp)
                )
            }
        }
    }
}

/**
 * Screen 2: Device Details Screen (Real Photorealistic Gauges, ANC, Controls, About device)
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DeviceDetailsScreen(
    freeBudsManager: FreeBudsManager,
    onBack: () -> Unit,
    onRequestPermission: () -> Unit = {}
) {
    val isDark = isSystemInDarkTheme()
    val coroutineScope = rememberCoroutineScope()

    val connectionState by freeBudsManager.connectionState.collectAsState()
    val batteryState by freeBudsManager.batteryState.collectAsState()
    val deviceInfo by freeBudsManager.deviceInfo.collectAsState()
    val deviceColor by freeBudsManager.deviceColor.collectAsState()

    val isConnected = connectionState is ConnectionState.Connected

    var selectedAncMode by remember { mutableIntStateOf(0) }
    var inEarDetectionEnabled by remember { mutableStateOf(true) }
    var dualConnectEnabled by remember { mutableStateOf(true) }

    var showDeviceInfoSheet by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val backgroundColor = MaterialTheme.colorScheme.background
    val surfaceContainer = MaterialTheme.colorScheme.surfaceContainer
    val surfaceContainerHigh = MaterialTheme.colorScheme.surfaceContainerHigh
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(surfaceContainerHigh)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.gs_arrow_back_vd_theme_24),
                            contentDescription = "Back",
                            modifier = Modifier.size(22.dp),
                            tint = onSurfaceColor
                        )
                    }
                },
                title = {
                    Text(
                        text = "Device details",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 22.sp,
                            color = onSurfaceColor
                        ),
                        modifier = Modifier.padding(start = 6.dp)
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = backgroundColor
                )
            )
        },
        containerColor = backgroundColor
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(14.dp))

            // 1. Device Header: Title + Edit icon
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "HUAWEI FreeBuds 5i",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp,
                        color = onSurfaceColor
                    )
                )
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    painter = painterResource(id = R.drawable.gs_edit_vd_theme_24),
                    contentDescription = "Edit name",
                    modifier = Modifier
                        .size(20.dp)
                        .clickable { },
                    tint = onSurfaceColor
                )
            }

            // Connection status subtitle
            val (statusText, statusColor) = when (val s = connectionState) {
                is ConnectionState.Connected -> Pair("Active • Connected", Color(0xFF34A853))
                is ConnectionState.Connecting -> Pair("Connecting...", MaterialTheme.colorScheme.primary)
                is ConnectionState.Disconnected -> Pair("Disconnected (tap to connect)", onSurfaceVariantColor)
                is ConnectionState.Error -> Pair("Disconnected (tap to connect)", onSurfaceVariantColor)
            }

            Text(
                text = statusText,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.sp,
                    color = statusColor,
                    fontWeight = if (isConnected) FontWeight.Medium else FontWeight.Normal
                ),
                modifier = Modifier
                    .padding(top = 2.dp)
                    .clickable {
                        if (!isConnected && connectionState !is ConnectionState.Connecting) {
                            onRequestPermission()
                            freeBudsManager.connect()
                        }
                    }
            )

            Spacer(modifier = Modifier.height(16.dp))

            // 2. Battery Gauges Row dynamically bound to hardware color and live percentages
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                StockPhotorealisticBatteryGauge(
                    imageRes = deviceColor.leftRes,
                    percentage = if (isConnected) batteryState.leftLevel else null,
                    label = if (isConnected && batteryState.leftLevel != null) "Left: ${batteryState.leftLevel}%" else "Left: --%",
                    isCharging = isConnected && batteryState.leftCharging,
                    isCase = false
                )
                StockPhotorealisticBatteryGauge(
                    imageRes = deviceColor.caseRes,
                    percentage = if (isConnected) batteryState.caseLevel else null,
                    label = if (isConnected && batteryState.caseLevel != null) "Case: ${batteryState.caseLevel}%" else "Case: --%",
                    isCharging = isConnected && batteryState.caseCharging,
                    isCase = true
                )
                StockPhotorealisticBatteryGauge(
                    imageRes = deviceColor.rightRes,
                    percentage = if (isConnected) batteryState.rightLevel else null,
                    label = if (isConnected && batteryState.rightLevel != null) "Right: ${batteryState.rightLevel}%" else "Right: --%",
                    isCharging = isConnected && batteryState.rightCharging,
                    isCase = false
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 3. Forget & Disconnect actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(72.dp, Alignment.CenterHorizontally)
            ) {
                StockCompactPillAction(
                    icon = Icons.Outlined.Delete,
                    label = "Forget",
                    onClick = {
                        freeBudsManager.disconnect()
                        onBack()
                    }
                )

                StockCompactPillAction(
                    drawableRes = if (isConnected) R.drawable.gs_close_vd_theme_24 else R.drawable.gs_bluetooth_connected_vd_theme_24,
                    label = if (isConnected) "Disconnect" else "Connect",
                    onClick = {
                        if (isConnected) {
                            freeBudsManager.disconnect()
                        } else {
                            onRequestPermission()
                            freeBudsManager.connect()
                        }
                    }
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 4. Section: Active noise control Header
            Text(
                text = "Active noise control",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = onSurfaceVariantColor
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            )

            val ancTiles = listOf(
                AncModeItem("Noise\ncancellation", R.drawable.gs_noise_control_on_vd_theme_24, 0),
                AncModeItem("Off", R.drawable.gs_noise_control_off_vd_theme_24, 1),
                AncModeItem("Adaptive", R.drawable.gs_noise_adaptive_vd_theme_24, 2),
                AncModeItem("Transparency", R.drawable.gs_noise_aware_vd_theme_24, 3)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
            ) {
                ancTiles.forEachIndexed { index, tile ->
                    val isFirst = index == 0
                    val isLast = index == ancTiles.lastIndex
                    val isSelected = selectedAncMode == tile.id
                    val shapes = when {
                        isFirst -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        isLast -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    }

                    ToggleButton(
                        checked = isSelected,
                        onCheckedChange = { if (it) selectedAncMode = tile.id },
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp),
                        shapes = shapes,
                        contentPadding = PaddingValues(0.dp),
                        colors = ToggleButtonDefaults.colors(
                            checkedContainerColor = if (isDark) MaterialTheme.colorScheme.primaryContainer else Color(0xFF4A4D51),
                            checkedContentColor = if (isDark) MaterialTheme.colorScheme.onPrimaryContainer else Color.White,
                            containerColor = if (isDark) MaterialTheme.colorScheme.surfaceContainerHigh else Color(0xFFE2E2E2),
                            contentColor = if (isDark) MaterialTheme.colorScheme.onSurfaceVariant else Color(0xFF1F1F1F)
                        )
                    ) {
                        Icon(
                            painter = painterResource(id = tile.iconRes),
                            contentDescription = tile.title,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
            ) {
                ancTiles.forEach { tile ->
                    val isSelected = selectedAncMode == tile.id
                    Text(
                        text = tile.title,
                        textAlign = TextAlign.Center,
                        fontSize = 11.sp,
                        lineHeight = 13.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = onSurfaceColor,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // 5. Section: More controls
            Text(
                text = "More controls",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = onSurfaceVariantColor
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            )

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(
                    containerColor = surfaceContainer
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    StockMoreControlRow(
                        drawableRes = R.drawable.gs_button_magic_vd_theme_24,
                        title = "Digital assistant",
                        subtitle = "Notifications and preferences",
                        onClick = { }
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    StockMoreControlRow(
                        drawableRes = R.drawable.gs_android_find_my_device_vd_theme_48,
                        title = "Find device",
                        subtitle = "See location info or ring device",
                        onClick = { }
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    StockMoreControlRow(
                        drawableRes = R.drawable.gs_touch_app_vd_theme_24,
                        title = "Controls and gestures",
                        subtitle = "Customize press and hold",
                        onClick = { }
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    StockMoreControlRow(
                        drawableRes = R.drawable.gs_graphic_eq_vd_theme_24,
                        title = "Sound",
                        subtitle = "Equalizer and audio features",
                        onClick = { }
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    StockMoreControlRow(
                        drawableRes = R.drawable.gs_hearing_vd_theme_24,
                        title = "In-ear detection",
                        subtitle = "Pause audio when earbuds are removed",
                        trailing = {
                            Switch(
                                checked = inEarDetectionEnabled,
                                onCheckedChange = { inEarDetectionEnabled = it }
                            )
                        }
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    StockMoreControlRow(
                        drawableRes = R.drawable.gs_call_split_vd_theme_24,
                        title = "Multipoint (Dual connect)",
                        subtitle = "Connect to 2 devices simultaneously",
                        trailing = {
                            Switch(
                                checked = dualConnectEnabled,
                                onCheckedChange = { dualConnectEnabled = it }
                            )
                        }
                    )

                    // 6. "About device" item at the end of the list
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    val aboutSubtitle = if (isConnected && deviceInfo.isLoaded) {
                        "${deviceColor.colorName} • ${deviceInfo.firmwareVersion}"
                    } else if (isConnected) {
                        "Reading device info..."
                    } else {
                        "Not connected"
                    }
                    StockMoreControlRow(
                        drawableRes = R.drawable.gs_info_vd_theme_24,
                        title = "About device",
                        subtitle = aboutSubtitle,
                        onClick = {
                            showDeviceInfoSheet = true
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(48.dp))
        }
    }

    // ModalBottomSheet displaying Device Info with clean Android Settings vertical layout
    if (showDeviceInfoSheet) {
        ModalBottomSheet(
            onDismissRequest = { showDeviceInfoSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 32.dp)
            ) {
                Text(
                    text = "About device",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        color = onSurfaceColor
                    )
                )

                Spacer(modifier = Modifier.height(14.dp))

                if (!isConnected || !deviceInfo.isLoaded) {
                    Text(
                        text = "Device is currently disconnected.\nConnect your HUAWEI FreeBuds to view hardware information.",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = onSurfaceVariantColor,
                            fontSize = 14.sp,
                            lineHeight = 20.sp
                        ),
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                } else {
                    DeviceInfoProperty(
                        label = "Model",
                        value = "${deviceInfo.modelName} (${deviceInfo.modelCode})"
                    )
                    DeviceInfoProperty(
                        label = "Color edition",
                        value = "${deviceColor.colorName} (Submodel: ${deviceInfo.submodelCode})"
                    )
                    DeviceInfoProperty(
                        label = "Firmware version",
                        value = deviceInfo.firmwareVersion
                    )
                    if (deviceInfo.hardwareVersion.isNotEmpty()) {
                        DeviceInfoProperty(
                            label = "Hardware version",
                            value = deviceInfo.hardwareVersion
                        )
                    }
                    if (deviceInfo.serialNumber.isNotEmpty()) {
                        DeviceInfoProperty(
                            label = "Case Serial",
                            value = deviceInfo.serialNumber
                        )
                    }
                    if (deviceInfo.leftSerial.isNotEmpty()) {
                        DeviceInfoProperty(
                            label = "Left earbud Serial",
                            value = deviceInfo.leftSerial
                        )
                    }
                    if (deviceInfo.rightSerial.isNotEmpty()) {
                        DeviceInfoProperty(
                            label = "Right earbud Serial",
                            value = deviceInfo.rightSerial
                        )
                    }
                    if (deviceInfo.macAddress.isNotEmpty()) {
                        DeviceInfoProperty(
                            label = "Bluetooth address",
                            value = deviceInfo.macAddress
                        )
                    }
                    DeviceInfoProperty(
                        label = "Communication protocol",
                        value = "Huawei SPP RFCOMM (Port 16)"
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                Button(
                    onClick = {
                        coroutineScope.launch {
                            sheetState.hide()
                            showDeviceInfoSheet = false
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Text("Close")
                }
            }
        }
    }
}

/**
 * Clean Android Settings style vertical property item (label on top, value below)
 * prevents awkward text wrapping or squishing.
 */
@Composable
fun DeviceInfoProperty(label: String, value: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.sp
            ),
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}

data class AncModeItem(
    val title: String,
    val iconRes: Int,
    val id: Int
)

/**
 * Battery Gauge with Green Ring and Real Photorealistic Image of Earbud / Case
 */
@Composable
fun StockPhotorealisticBatteryGauge(
    imageRes: Int,
    percentage: Int?,
    label: String,
    isCharging: Boolean = false,
    isCase: Boolean = false
) {
    val greenColor = Color(0xFF34A853) // Google Green
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f)
    val displayPercentage = percentage ?: 0

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(92.dp)
    ) {
        Box(
            modifier = Modifier.size(84.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize().padding(5.dp)) {
                val strokeWidth = 5.dp.toPx()
                val radius = (size.minDimension - strokeWidth) / 2
                val topLeft = Offset(strokeWidth / 2, strokeWidth / 2)
                val arcSize = Size(radius * 2, radius * 2)

                // Track
                drawArc(
                    color = trackColor,
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                )

                // Progress (only if percentage is valid)
                if (displayPercentage > 0) {
                    val sweep = (displayPercentage / 100f) * 360f
                    drawArc(
                        color = greenColor,
                        startAngle = -90f,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )
                }
            }

            // Green battery badge at 12 o'clock if charging
            if (isCharging) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = (-3).dp)
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(greenColor),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BatteryChargingFull,
                        contentDescription = "Charging",
                        tint = Color.White,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }

            // Real Photorealistic Image
            Image(
                painter = painterResource(id = imageRes),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(if (isCase) 52.dp else 48.dp)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
        )
    }
}

/**
 * Forget and Disconnect pills
 */
@Composable
fun StockCompactPillAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    drawableRes: Int? = null,
    label: String,
    onClick: () -> Unit
) {
    val isDark = isSystemInDarkTheme()
    val containerColor = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        Color(0xFF323336)
    }
    val contentColor = if (isDark) {
        MaterialTheme.colorScheme.onSurface
    } else {
        Color.White
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(width = 74.dp, height = 54.dp)
                .clip(RoundedCornerShape(27.dp))
                .background(containerColor)
                .clickable { onClick() },
            contentAlignment = Alignment.Center
        ) {
            if (drawableRes != null) {
                Icon(
                    painter = painterResource(id = drawableRes),
                    contentDescription = label,
                    tint = contentColor,
                    modifier = Modifier.size(24.dp)
                )
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = contentColor,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
        )
    }
}

/**
 * Row inside "More controls" card (Dark/Light theme aware)
 */
@Composable
fun StockMoreControlRow(
    drawableRes: Int,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(id = drawableRes),
            contentDescription = title,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(24.dp)
        )

        Spacer(modifier = Modifier.width(16.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier.padding(top = 2.dp)
            )
        }

        if (trailing != null) {
            trailing()
        }
    }
}
