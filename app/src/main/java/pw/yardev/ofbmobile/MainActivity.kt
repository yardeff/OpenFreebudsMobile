package pw.yardev.ofbmobile

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.launch
import pw.yardev.ofbmobile.bluetooth.*
import pw.yardev.ofbmobile.ui.theme.OpenFreebudsMobileTheme

sealed interface Screen {
    data object Home : Screen
    data class Details(val device: PairedBudDevice) : Screen
    data class Multipoint(val device: PairedBudDevice) : Screen
    data class Gestures(val device: PairedBudDevice) : Screen
    data class SoundQuality(val device: PairedBudDevice) : Screen
    data class AboutDevice(val device: PairedBudDevice) : Screen
}

fun Screen.hierarchyOrder(): Int = when (this) {
    is Screen.Home -> 0
    is Screen.Details -> 1
    is Screen.Multipoint,
    is Screen.Gestures,
    is Screen.SoundQuality,
    is Screen.AboutDevice -> 2
}

enum class EarbudSide {
    LEFT, RIGHT
}

class MainActivity : ComponentActivity() {
    private lateinit var freeBudsManager: FreeBudsManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        freeBudsManager = (application as OpenFreebudsApp).freeBudsManager
        val openConnected = intent?.getBooleanExtra(FastPairPopupActivity.EXTRA_OPEN_CONNECTED, false) == true

        setContent {
            OpenFreebudsMobileTheme {
                MainAppNavigation(
                    freeBudsManager = freeBudsManager,
                    openConnectedOnLaunch = openConnected
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        freeBudsManager.isMainAppForeground = true
        freeBudsManager.refreshPairedDevices()
    }

    override fun onPause() {
        super.onPause()
        freeBudsManager.isMainAppForeground = false
    }

    override fun onDestroy() {
        super.onDestroy()
        // Keep freeBudsManager alive in application scope for Quick Settings Tile & Fast Pair Popup
    }
}

@Composable
fun MainAppNavigation(
    freeBudsManager: FreeBudsManager,
    openConnectedOnLaunch: Boolean = false
) {
    val context = LocalContext.current
    var currentScreen by remember { mutableStateOf<Screen>(Screen.Home) }
    val pairedDevices by freeBudsManager.pairedDevices.collectAsState()

    LaunchedEffect(openConnectedOnLaunch, pairedDevices) {
        if (openConnectedOnLaunch && currentScreen is Screen.Home) {
            val active = pairedDevices.firstOrNull { it.isConnected }
            if (active != null) {
                currentScreen = Screen.Details(active)
            }
        }
    }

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

    val connectionState by freeBudsManager.connectionState.collectAsState()

    LaunchedEffect(hasPermission) {
        if (hasPermission) {
            freeBudsManager.refreshPairedDevices()
            freeBudsManager.connect()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            launcher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        }
    }

    // Automatically return to Home when earbuds disconnect
    LaunchedEffect(connectionState) {
        if (connectionState is ConnectionState.Disconnected && currentScreen !is Screen.Home) {
            currentScreen = Screen.Home
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        AnimatedContent(
            targetState = currentScreen,
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            transitionSpec = {
                val isBack = targetState.hierarchyOrder() < initialState.hierarchyOrder()
                if (isBack) {
                    (slideInHorizontally(
                        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
                        initialOffsetX = { fullWidth -> -fullWidth / 4 }
                    ) + fadeIn(animationSpec = tween(durationMillis = 200))).togetherWith(
                        slideOutHorizontally(
                            animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
                            targetOffsetX = { fullWidth -> fullWidth }
                        ) + fadeOut(animationSpec = tween(durationMillis = 200))
                    )
                } else {
                    (slideInHorizontally(
                        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
                        initialOffsetX = { fullWidth -> fullWidth }
                    ) + fadeIn(animationSpec = tween(durationMillis = 200))).togetherWith(
                        slideOutHorizontally(
                            animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
                            targetOffsetX = { fullWidth -> -fullWidth / 4 }
                        ) + fadeOut(animationSpec = tween(durationMillis = 200))
                    )
                }
            },
            label = "ScreenTransition"
        ) { s ->
            when (s) {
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
                        device = s.device,
                        freeBudsManager = freeBudsManager,
                        onBack = {
                            currentScreen = Screen.Home
                        },
                        onOpenMultipoint = {
                            currentScreen = Screen.Multipoint(s.device)
                        },
                        onOpenGestures = {
                            currentScreen = Screen.Gestures(s.device)
                        },
                        onOpenSoundQuality = {
                            currentScreen = Screen.SoundQuality(s.device)
                        },
                        onOpenAboutDevice = {
                            currentScreen = Screen.AboutDevice(s.device)
                        },
                        onRequestPermission = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                launcher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                            }
                        }
                    )
                }
                is Screen.Multipoint -> {
                    BackHandler {
                        currentScreen = Screen.Details(s.device)
                    }
                    MultipointScreen(
                        device = s.device,
                        freeBudsManager = freeBudsManager,
                        onBack = {
                            currentScreen = Screen.Details(s.device)
                        }
                    )
                }
                is Screen.Gestures -> {
                    BackHandler {
                        currentScreen = Screen.Details(s.device)
                    }
                    GesturesScreen(
                        device = s.device,
                        freeBudsManager = freeBudsManager,
                        onBack = {
                            currentScreen = Screen.Details(s.device)
                        }
                    )
                }
                is Screen.SoundQuality -> {
                    BackHandler {
                        currentScreen = Screen.Details(s.device)
                    }
                    SoundQualityScreen(
                        device = s.device,
                        freeBudsManager = freeBudsManager,
                        onBack = {
                            currentScreen = Screen.Details(s.device)
                        }
                    )
                }
                is Screen.AboutDevice -> {
                    BackHandler {
                        currentScreen = Screen.Details(s.device)
                    }
                    AboutDeviceScreen(
                        device = s.device,
                        freeBudsManager = freeBudsManager,
                        onBack = {
                            currentScreen = Screen.Details(s.device)
                        }
                    )
                }
            }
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
    var showSupportedSheet by remember { mutableStateOf(false) }
    var showAppSettingsSheet by remember { mutableStateOf(false) }

    val backgroundColor = MaterialTheme.colorScheme.background
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "My FreeBuds",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Normal,
                            fontSize = 22.sp,
                            color = onSurfaceColor
                        ),
                        modifier = Modifier.padding(start = 4.dp)
                    )
                },
                actions = {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        Surface(
                            onClick = { showAppSettingsSheet = true },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = "App settings",
                                    tint = onSurfaceColor,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Surface(
                            onClick = { showSupportedSheet = true },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    painter = painterResource(id = R.drawable.gs_info_vd_theme_24),
                                    contentDescription = "Supported devices",
                                    tint = onSurfaceColor,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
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
                                freeBudsManager.connect(deviceItem.device)
                                onOpenDevice(deviceItem)
                            } else {
                                coroutineScope.launch {
                                    snackbarHostState.showSnackbar("Earbuds are disconnected. Open the case to connect.")
                                }
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (showSupportedSheet) {
        AboutAppBottomSheet(
            onDismiss = { showSupportedSheet = false }
        )
    }

    if (showAppSettingsSheet) {
        AppSettingsBottomSheet(
            freeBudsManager = freeBudsManager,
            onDismiss = { showAppSettingsSheet = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSettingsBottomSheet(
    freeBudsManager: FreeBudsManager,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val fastPairPopupEnabled by freeBudsManager.fastPairPopupEnabled.collectAsState()
    val popupStyle by freeBudsManager.popupStyle.collectAsState()
    val bottomDurationSec by freeBudsManager.bottomCardDurationSec.collectAsState()
    val pillDurationSec by freeBudsManager.topPillDurationSec.collectAsState()
    var canOverlay by remember { mutableStateOf(Settings.canDrawOverlays(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canOverlay = Settings.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val openOverlaySettings: () -> Unit = {
        val permIntent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )
        context.startActivity(permIntent)
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = "App settings",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Global preferences for OpenFreebuds",
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )

            Spacer(modifier = Modifier.height(16.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    StockMoreControlRow(
                        drawableRes = R.drawable.gs_notifications_vd_theme_24,
                        title = "Connection popup",
                        subtitle = if (canOverlay) {
                            "Show battery popup when earbuds connect"
                        } else {
                            "Tap to grant \"Display over other apps\""
                        },
                        onClick = if (!canOverlay) openOverlaySettings else null,
                        trailing = {
                            Switch(
                                checked = fastPairPopupEnabled && canOverlay,
                                onCheckedChange = { enabled ->
                                    if (enabled && !Settings.canDrawOverlays(context)) {
                                        freeBudsManager.setFastPairPopupEnabled(true)
                                        openOverlaySettings()
                                    } else {
                                        freeBudsManager.setFastPairPopupEnabled(enabled)
                                    }
                                }
                            )
                        }
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                        modifier = Modifier.padding(horizontal = 18.dp)
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 16.dp)
                    ) {
                        Text(
                            text = "Popup style",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            PopupStyle.entries.forEach { style ->
                                val selected = popupStyle == style
                                val isInteractive = fastPairPopupEnabled && canOverlay
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(18.dp))
                                        .clickable(enabled = isInteractive) {
                                            freeBudsManager.setPopupStyle(style)
                                        },
                                    shape = RoundedCornerShape(18.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(
                                            alpha = if (isInteractive) 1f else 0.45f
                                        )
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(
                                            alpha = if (isInteractive) 1f else 0.45f
                                        )
                                    },
                                    border = if (selected) {
                                        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                                    } else null
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Text(
                                            text = style.label,
                                            style = MaterialTheme.typography.titleSmall.copy(
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                }
                                            )
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        val styleSec = if (style == PopupStyle.TOP_PILL) pillDurationSec else bottomDurationSec
                                        val styleSecLabel = if (styleSec % 1f == 0f) "${styleSec.toInt()}s" else "${styleSec}s"
                                        Text(
                                            text = "${style.description} • $styleSecLabel",
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                }
                                            )
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        val activeDuration = if (popupStyle == PopupStyle.TOP_PILL) pillDurationSec else bottomDurationSec
                        val durationLabel = if (activeDuration % 1f == 0f) "${activeDuration.toInt()}.0 s" else "$activeDuration s"
                        val isSliderEnabled = fastPairPopupEnabled && canOverlay

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Auto-hide (${popupStyle.label})",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                            Text(
                                text = durationLabel,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            )
                        }

                        Slider(
                            value = activeDuration,
                            onValueChange = { value ->
                                if (popupStyle == PopupStyle.TOP_PILL) {
                                    freeBudsManager.setTopPillDurationSec(value)
                                } else {
                                    freeBudsManager.setBottomCardDurationSec(value)
                                }
                            },
                            valueRange = 1f..10f,
                            steps = 17,
                            enabled = isSliderEnabled
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        FilledTonalButton(
                            onClick = {
                                if (!Settings.canDrawOverlays(context)) {
                                    openOverlaySettings()
                                } else {
                                    val previewIntent = Intent(context, FastPairPopupActivity::class.java).apply {
                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                        putExtra(FastPairPopupActivity.EXTRA_IS_PREVIEW, true)
                                    }
                                    context.startActivity(previewIntent)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text(
                                text = if (canOverlay) "Preview popup" else "Grant overlay permission"
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutAppBottomSheet(
    onDismiss: () -> Unit
) {
    val uriHandler = LocalUriHandler.current
    val surfaceContainer = MaterialTheme.colorScheme.surfaceContainer
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant

    val compatibleDevices = remember {
        listOf(
            "HUAWEI FreeBuds 4i",
            "HUAWEI FreeBuds 5i",
            "HUAWEI FreeBuds 6i"
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 36.dp)
        ) {
            Text(
                text = "OpenFreebuds Mobile 1.0",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 22.sp,
                    color = onSurfaceColor
                )
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "Companion app for HUAWEI FreeBuds series. Free and open-source.",
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    color = onSurfaceColor
                )
            )

            Spacer(modifier = Modifier.height(4.dp))

            val primaryColor = MaterialTheme.colorScheme.primary
            val authorText = buildAnnotatedString {
                append("by yardev • Based on OpenFreebuds by ")
                withLink(
                    LinkAnnotation.Url(
                        url = "https://github.com/melianmiko/OpenFreebuds",
                        styles = TextLinkStyles(
                            style = SpanStyle(
                                color = primaryColor,
                                textDecoration = TextDecoration.Underline,
                                fontWeight = FontWeight.Medium
                            )
                        )
                    )
                ) {
                    append("melianmiko")
                }
            }

            Text(
                text = authorText,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 13.sp,
                    color = onSurfaceVariantColor
                )
            )

            Spacer(modifier = Modifier.height(14.dp))

            FilledTonalButton(
                onClick = {
                    uriHandler.openUri("https://github.com/yardeff/OpenFreebudsMobile")
                },
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Source code", fontSize = 13.sp)
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = "Compatible devices",
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = onSurfaceVariantColor
                ),
                modifier = Modifier.padding(bottom = 8.dp)
            )

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = surfaceContainer
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    compatibleDevices.forEach { name ->
                        Text(
                            text = name,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                color = onSurfaceColor
                            )
                        )
                    }
                }
            }
        }
    }
}

/**
 * Clean Material 3 compact device card (no giant open-case illustration)
 */
@Composable
fun DeviceHomeCard(
    device: PairedBudDevice,
    isConnected: Boolean,
    onClick: () -> Unit
) {
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant
    val primaryColor = MaterialTheme.colorScheme.primary
    val containerColor = MaterialTheme.colorScheme.surfaceContainer

    Card(
        onClick = { onClick() },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                if (device.modelKey.contains("5i", ignoreCase = true)) {
                    Image(
                        painter = painterResource(id = device.caseRes),
                        contentDescription = device.displayName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(44.dp)
                    )
                } else {
                    Icon(
                        painter = painterResource(id = R.drawable.gs_tws_buds_vd_theme_48),
                        contentDescription = device.displayName,
                        tint = if (isConnected) primaryColor else onSurfaceVariantColor,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.displayName,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 18.sp,
                        color = onSurfaceColor
                    )
                )
                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (isConnected) Color(0xFF34A853) else onSurfaceVariantColor.copy(alpha = 0.5f))
                    )
                    Text(
                        text = if (isConnected) "Active • Connected" else "Disconnected",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 13.sp,
                            fontWeight = if (isConnected) FontWeight.Medium else FontWeight.Normal,
                            color = if (isConnected) Color(0xFF34A853) else onSurfaceVariantColor
                        )
                    )
                }
            }

            if (isConnected) {
                Icon(
                    painter = painterResource(id = R.drawable.gs_chevron_right_vd_theme_24),
                    contentDescription = "Active (tap to open)",
                    modifier = Modifier.size(22.dp),
                    tint = onSurfaceColor
                )
            } else {
                Icon(
                    painter = painterResource(id = R.drawable.gs_bluetooth_disabled_vd_theme_24),
                    contentDescription = "Disconnected",
                    modifier = Modifier.size(22.dp),
                    tint = onSurfaceVariantColor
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
    device: PairedBudDevice,
    freeBudsManager: FreeBudsManager,
    onBack: () -> Unit,
    onOpenMultipoint: () -> Unit,
    onOpenGestures: () -> Unit,
    onOpenSoundQuality: () -> Unit,
    onOpenAboutDevice: () -> Unit,
    onRequestPermission: () -> Unit = {}
) {
    val isDark = isSystemInDarkTheme()
    val coroutineScope = rememberCoroutineScope()

    val connectionState by freeBudsManager.connectionState.collectAsState()
    val batteryState by freeBudsManager.batteryState.collectAsState()
    val deviceInfo by freeBudsManager.deviceInfo.collectAsState()
    val deviceColor by freeBudsManager.deviceColor.collectAsState()
    val ancState by freeBudsManager.ancState.collectAsState()
    val dualConnectState by freeBudsManager.dualConnectState.collectAsState()
    val autoPauseEnabled by freeBudsManager.autoPauseState.collectAsState()
    val lowLatencyEnabled by freeBudsManager.lowLatencyState.collectAsState()
    val soundState by freeBudsManager.soundState.collectAsState()
    val voiceLanguageOptions by freeBudsManager.voiceLanguageOptions.collectAsState()
    var showVoiceLanguageSheet by remember { mutableStateOf(false) }

    val isConnected = connectionState is ConnectionState.Connected

    // Automatically exit details screen back to Home when earbuds disconnect
    LaunchedEffect(connectionState) {
        if (connectionState is ConnectionState.Disconnected) {
            onBack()
        }
    }

    var selectedAncMode by remember { mutableIntStateOf(0) }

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
                        text = deviceInfo.modelName.ifBlank { device.displayName },
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 22.sp,
                            color = onSurfaceColor
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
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
            Spacer(modifier = Modifier.height(10.dp))

            // 1. Hero Battery Showcase (Huge Case + Floating Earbuds + Bottom Progress Strips)
            BatteryHeroShowcase(
                leftRes = deviceColor.leftRes,
                caseRes = deviceColor.caseRes,
                rightRes = deviceColor.rightRes,
                leftLevel = if (isConnected) batteryState.leftLevel else null,
                caseLevel = if (isConnected) batteryState.caseLevel else null,
                rightLevel = if (isConnected) batteryState.rightLevel else null,
                leftCharging = isConnected && batteryState.leftCharging,
                caseCharging = isConnected && batteryState.caseCharging,
                rightCharging = isConnected && batteryState.rightCharging
            )

            Spacer(modifier = Modifier.height(16.dp))

            // 2. Unified Active Noise Control Card (Modes + Animated Depth Selector)
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(32.dp),
                colors = CardDefaults.cardColors(containerColor = surfaceContainer),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Text(
                        text = "Active noise control",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = onSurfaceVariantColor
                        ),
                        modifier = Modifier.padding(start = 4.dp, bottom = 12.dp)
                    )

                    val ancTiles = listOf(
                        AncModeItem("Noise\ncancellation", R.drawable.gs_noise_control_on_vd_theme_24, 1),
                        AncModeItem("Off", R.drawable.gs_noise_control_off_vd_theme_24, 0),
                        AncModeItem("Awareness", R.drawable.gs_noise_aware_vd_theme_24, 2)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
                    ) {
                        ancTiles.forEachIndexed { index, tile ->
                            val isFirst = index == 0
                            val isLast = index == ancTiles.lastIndex
                            val isSelected = ancState.mode == tile.id
                            val shapes = when {
                                isFirst -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                isLast -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            }

                            ToggleButton(
                                checked = isSelected,
                                onCheckedChange = {
                                    if (it) {
                                        freeBudsManager.setAncMode(tile.id)
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp),
                                shapes = shapes,
                                contentPadding = PaddingValues(0.dp),
                                colors = ToggleButtonDefaults.colors(
                                    checkedContainerColor = if (isDark) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.primary,
                                    checkedContentColor = if (isDark) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onPrimary,
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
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
                            val isSelected = ancState.mode == tile.id
                            Text(
                                text = tile.title,
                                textAlign = TextAlign.Center,
                                fontSize = 11.sp,
                                lineHeight = 13.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isSelected) onSurfaceColor else onSurfaceVariantColor,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // ANC Cancellation depth levels for models supporting them (FreeBuds 5i, 6i)
                    AnimatedVisibility(visible = ancState.mode == 1) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                                modifier = Modifier.padding(vertical = 14.dp)
                            )

                            val is4i = deviceInfo.modelName.contains("4i", ignoreCase = true)
                            Text(
                                text = "Cancellation depth",
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = onSurfaceColor
                                ),
                                modifier = Modifier.padding(start = 4.dp, bottom = 10.dp)
                            )

                            if (is4i) {
                                Text(
                                    text = "FreeBuds 4i operates in a single high-efficiency cancellation mode (no sub-levels).",
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        color = onSurfaceVariantColor,
                                        fontSize = 12.sp
                                    )
                                )
                            } else {
                                val levels = listOf(
                                    Pair(3, "Dynamic"),
                                    Pair(1, "Comfort"),
                                    Pair(0, "General"),
                                    Pair(2, "Ultra")
                                )

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                        .padding(4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    levels.forEach { (lvlId, lvlTitle) ->
                                        val isSelected = ancState.level == lvlId
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(
                                                    if (isSelected) {
                                                        if (isDark) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.primary
                                                    } else {
                                                        Color.Transparent
                                                    }
                                                )
                                                .clickable { freeBudsManager.setAncLevel(lvlId) }
                                                .padding(vertical = 10.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = lvlTitle,
                                                fontSize = 12.sp,
                                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (isSelected) {
                                                    if (isDark) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onPrimary
                                                } else {
                                                    onSurfaceVariantColor
                                                },
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }

                                val desc = when (ancState.level) {
                                    3 -> "Dynamic: Automatically adjusts noise depth based on your environment in real time."
                                    1 -> "Comfort: Ideal for quiet environments like offices and libraries."
                                    0 -> "General: Balanced reduction for cafes, streets, and everyday life."
                                    2 -> "Ultra: Maximum depth for airplane cabins and subway trains."
                                    else -> "Dynamic: Automatically adjusts noise depth based on your environment."
                                }

                                Text(
                                    text = desc,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        color = onSurfaceVariantColor,
                                        fontSize = 12.sp
                                    ),
                                    modifier = Modifier.padding(start = 4.dp, top = 10.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // 4. Section: Device (organized by melianmiko/OpenFreebuds tabs)
            Text(
                text = "Device",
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
                shape = RoundedCornerShape(32.dp),
                colors = CardDefaults.cardColors(
                    containerColor = surfaceContainer
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    val aboutSubtitle = if (isConnected && deviceInfo.isLoaded) {
                        "${deviceColor.colorName} • ${deviceInfo.firmwareVersion}"
                    } else if (isConnected) {
                        "Reading device info..."
                    } else {
                        "Not connected"
                    }
                    StockMoreControlRow(
                        drawableRes = R.drawable.gs_info_vd_theme_24,
                        title = "Device info",
                        subtitle = aboutSubtitle,
                        onClick = onOpenAboutDevice,
                        trailing = {
                            Icon(
                                painter = painterResource(id = R.drawable.gs_chevron_right_vd_theme_24),
                                contentDescription = null,
                                tint = onSurfaceVariantColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    val is4i = device.modelKey.contains("4i", ignoreCase = true)
                    val activeDcCount = dualConnectState.devices.count { it.isConnected }
                    val multipointSubtitle = when {
                        is4i -> "Not supported on FreeBuds 4i"
                        !dualConnectState.isEnabled -> "Off"
                        activeDcCount > 0 -> "$activeDcCount connected ${if (activeDcCount == 1) "device" else "devices"}"
                        else -> "On"
                    }

                    StockMoreControlRow(
                        drawableRes = R.drawable.gs_call_split_vd_theme_24,
                        title = "Dual-connect",
                        subtitle = multipointSubtitle,
                        onClick = {
                            if (!is4i) {
                                onOpenMultipoint()
                            }
                        },
                        trailing = {
                            Icon(
                                painter = painterResource(id = R.drawable.gs_chevron_right_vd_theme_24),
                                contentDescription = null,
                                tint = onSurfaceVariantColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    StockMoreControlRow(
                        drawableRes = R.drawable.gs_touch_app_vd_theme_24,
                        title = "Gestures",
                        subtitle = "Double-tap, triple-tap, touch & hold, swipe",
                        onClick = onOpenGestures,
                        trailing = {
                            Icon(
                                painter = painterResource(id = R.drawable.gs_chevron_right_vd_theme_24),
                                contentDescription = null,
                                tint = onSurfaceVariantColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    StockMoreControlRow(
                        drawableRes = R.drawable.gs_graphic_eq_vd_theme_24,
                        title = "Sound quality",
                        subtitle = "${soundState.eqPreset.title} • ${if (soundState.qualityPreference == SoundQualityPreference.QUALITY) "LDAC" else "Stability"}",
                        onClick = onOpenSoundQuality,
                        trailing = {
                            Icon(
                                painter = painterResource(id = R.drawable.gs_chevron_right_vd_theme_24),
                                contentDescription = null,
                                tint = onSurfaceVariantColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // 5. Section: Other settings (from OpenFreebuds OfbQtDeviceOtherSettingsModule)
            Text(
                text = "Other settings",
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
                shape = RoundedCornerShape(32.dp),
                colors = CardDefaults.cardColors(
                    containerColor = surfaceContainer
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    StockMoreControlRow(
                        drawableRes = R.drawable.gs_hearing_vd_theme_24,
                        title = "In-ear detection",
                        subtitle = "Pause audio when earbuds are removed",
                        trailing = {
                            Switch(
                                checked = autoPauseEnabled,
                                onCheckedChange = { freeBudsManager.setAutoPause(it) }
                            )
                        }
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    StockMoreControlRow(
                        drawableRes = R.drawable.gs_spark_vd_theme_40,
                        title = "Low-latency mode",
                        subtitle = "Reduce audio delay • Applies to current session only",
                        trailing = {
                            Switch(
                                checked = lowLatencyEnabled,
                                onCheckedChange = { freeBudsManager.setLowLatency(it) }
                            )
                        }
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    StockMoreControlRow(
                        drawableRes = R.drawable.gs_translate_vd_theme_24,
                        title = "Voice prompt language",
                        subtitle = "Current language cannot be read from earbuds",
                        onClick = { showVoiceLanguageSheet = true },
                        trailing = {
                            Icon(
                                painter = painterResource(id = R.drawable.gs_chevron_right_vd_theme_24),
                                contentDescription = null,
                                tint = onSurfaceVariantColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(48.dp))
        }
    }

    if (showVoiceLanguageSheet) {
        val langLabels = mapOf(
            "en-GB" to "English (British)",
            "en-US" to "English (US)",
            "zh-CN" to "Chinese"
        )
        ModalBottomSheet(
            onDismissRequest = { showVoiceLanguageSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
            dragHandle = {
                BottomSheetDefaults.DragHandle(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                )
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 36.dp)
            ) {
                Text(
                    text = "Voice prompt language",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                        color = onSurfaceColor
                    )
                )
                Text(
                    text = "Current language cannot be read from earbuds (write-only). Tap a language to apply it.",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = onSurfaceVariantColor
                    ),
                    modifier = Modifier.padding(top = 4.dp, bottom = 16.dp)
                )

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    voiceLanguageOptions.forEach { locale ->
                        val label = langLabels[locale] ?: locale
                        Surface(
                            onClick = {
                                freeBudsManager.setVoiceLanguage(locale)
                                showVoiceLanguageSheet = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            color = surfaceContainer
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 18.dp, vertical = 16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.gs_translate_vd_theme_24),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 15.sp,
                                            color = onSurfaceColor
                                        )
                                    )
                                    Text(
                                        text = locale,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontSize = 12.sp,
                                            color = onSurfaceVariantColor
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Screen 3: Multipoint (Dual Connect) Management Screen
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultipointScreen(
    device: PairedBudDevice,
    freeBudsManager: FreeBudsManager,
    onBack: () -> Unit
) {
    val dualConnectState by freeBudsManager.dualConnectState.collectAsState()
    val isDark = isSystemInDarkTheme()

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
                        text = "Multipoint",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 22.sp,
                            color = onSurfaceColor
                        ),
                        modifier = Modifier.padding(start = 6.dp)
                    )
                },
                actions = {
                    IconButton(
                        onClick = { freeBudsManager.queryDualConnect() },
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(surfaceContainerHigh)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.gs_rotate_left_vd_theme_24),
                            contentDescription = "Refresh",
                            modifier = Modifier.size(22.dp),
                            tint = onSurfaceColor
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = backgroundColor)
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

            // 1. Master Toggle Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = surfaceContainer),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Use Multipoint",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp,
                                color = onSurfaceColor
                            )
                        )
                        Text(
                            text = "Connect to two devices simultaneously and switch audio between them seamlessly",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 13.sp,
                                color = onSurfaceVariantColor,
                                lineHeight = 18.sp
                            ),
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(16.dp))

                    Switch(
                        checked = dualConnectState.isEnabled,
                        onCheckedChange = { freeBudsManager.setDualConnectEnabled(it) }
                    )
                }
            }

            if (dualConnectState.isEnabled) {
                val connectedDevices = dualConnectState.devices.filter { it.isConnected }
                val savedDevices = dualConnectState.devices.filter { !it.isConnected }

                Spacer(modifier = Modifier.height(24.dp))

                // 2. Connected Devices Section
                Text(
                    text = "Connected (${connectedDevices.size} / 2)",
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
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = surfaceContainer),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    if (connectedDevices.isEmpty()) {
                        Text(
                            text = if (dualConnectState.devices.isEmpty()) "Scanning paired devices..." else "No active secondary device connected",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = onSurfaceVariantColor,
                                fontSize = 14.sp
                            ),
                            modifier = Modifier.padding(20.dp)
                        )
                    } else {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            connectedDevices.forEachIndexed { index, dev ->
                                if (index > 0) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                                        modifier = Modifier.padding(horizontal = 16.dp)
                                    )
                                }
                                DualConnectDeviceRow(
                                    device = dev,
                                    isConnected = true,
                                    onDisconnect = { freeBudsManager.disconnectDualConnectDevice(dev.mac) },
                                    onConnect = { freeBudsManager.connectDualConnectDevice(dev.mac) },
                                    onSetPreferred = { freeBudsManager.setPreferredDualConnectDevice(dev.mac) },
                                    onToggleAutoConnect = { enabled -> freeBudsManager.setAutoConnectDualConnectDevice(dev.mac, enabled) },
                                    onUnpair = { freeBudsManager.unpairDualConnectDevice(dev.mac) }
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                // 3. Saved in Earbuds Memory Section
                Text(
                    text = "Saved in earbuds (${savedDevices.size})",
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
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = surfaceContainer),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    if (savedDevices.isEmpty()) {
                        Text(
                            text = if (dualConnectState.devices.isEmpty()) "Scanning memory..." else "No other devices in earbuds memory",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = onSurfaceVariantColor,
                                fontSize = 14.sp
                            ),
                            modifier = Modifier.padding(20.dp)
                        )
                    } else {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            savedDevices.forEachIndexed { index, dev ->
                                if (index > 0) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                                        modifier = Modifier.padding(horizontal = 16.dp)
                                    )
                                }
                                DualConnectDeviceRow(
                                    device = dev,
                                    isConnected = false,
                                    onDisconnect = { freeBudsManager.disconnectDualConnectDevice(dev.mac) },
                                    onConnect = { freeBudsManager.connectDualConnectDevice(dev.mac) },
                                    onSetPreferred = { freeBudsManager.setPreferredDualConnectDevice(dev.mac) },
                                    onToggleAutoConnect = { enabled -> freeBudsManager.setAutoConnectDualConnectDevice(dev.mac, enabled) },
                                    onUnpair = { freeBudsManager.unpairDualConnectDevice(dev.mac) }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // 4. Information card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = surfaceContainerHigh.copy(alpha = 0.6f)),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.gs_info_vd_theme_24),
                        contentDescription = null,
                        tint = onSurfaceVariantColor,
                        modifier = Modifier.size(20.dp).padding(top = 2.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "Your FreeBuds can maintain an active connection with 2 devices at the same time. Audio automatically switches when media plays or a phone call arrives. Connecting a 3rd device automatically replaces the least recently used device.",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = onSurfaceVariantColor
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(48.dp))
        }
    }
}

/**
 * Row inside Multipoint device lists with badges and actions
 */
@Composable
fun DualConnectDeviceRow(
    device: DualConnectDevice,
    isConnected: Boolean,
    onDisconnect: () -> Unit,
    onConnect: () -> Unit,
    onSetPreferred: () -> Unit,
    onToggleAutoConnect: (Boolean) -> Unit,
    onUnpair: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant
    val greenColor = Color(0xFF34A853)
    val primaryColor = MaterialTheme.colorScheme.primary

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(
                    id = if (isConnected) R.drawable.gs_bluetooth_connected_vd_theme_24 else R.drawable.gs_bluetooth_vd_theme_48
                ),
                contentDescription = null,
                tint = if (isConnected) primaryColor else onSurfaceVariantColor,
                modifier = Modifier.size(24.dp)
            )

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.name.ifBlank { "Bluetooth Device" },
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        color = onSurfaceColor
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = formatMac(device.mac),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 12.sp,
                        color = onSurfaceVariantColor
                    ),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            if (isConnected) {
                FilledTonalButton(
                    onClick = onDisconnect,
                    modifier = Modifier.height(34.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    shape = RoundedCornerShape(17.dp)
                ) {
                    Text("Disconnect", fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
            } else {
                Button(
                    onClick = onConnect,
                    modifier = Modifier.height(34.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    shape = RoundedCornerShape(17.dp)
                ) {
                    Text("Connect", fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.gs_more_vert_vd_theme_24),
                        contentDescription = "Options",
                        tint = onSurfaceVariantColor,
                        modifier = Modifier.size(20.dp)
                    )
                }

                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    if (!device.isPreferred) {
                        DropdownMenuItem(
                            text = { Text("Set as primary") },
                            onClick = {
                                menuExpanded = false
                                onSetPreferred()
                            }
                        )
                    }
                    if (device.autoConnect != null) {
                        DropdownMenuItem(
                            text = {
                                Text(if (device.autoConnect) "Disable auto-connect" else "Enable auto-connect")
                            },
                            onClick = {
                                menuExpanded = false
                                onToggleAutoConnect(!device.autoConnect)
                            }
                        )
                    }
                    if (isConnected) {
                        DropdownMenuItem(
                            text = { Text("Disconnect") },
                            onClick = {
                                menuExpanded = false
                                onDisconnect()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Forget device", color = MaterialTheme.colorScheme.error) },
                        onClick = {
                            menuExpanded = false
                            onUnpair()
                        }
                    )
                }
            }
        }

        if (device.isPlaying || device.isPreferred || device.autoConnect == true) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, start = 38.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (device.isPlaying) {
                    Surface(
                        color = greenColor.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.gs_graphic_eq_vd_theme_24),
                                contentDescription = null,
                                tint = greenColor,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Playing",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    color = greenColor
                                ),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                if (device.isPreferred) {
                    Surface(
                        color = primaryColor.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.gs_check_circle_vd_theme_24),
                                contentDescription = null,
                                tint = primaryColor,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Primary",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    color = primaryColor
                                ),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                if (device.autoConnect == true) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "Auto-connect",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            ),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Screen 4: Controls and Gestures Screen
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GesturesScreen(
    device: PairedBudDevice,
    freeBudsManager: FreeBudsManager,
    onBack: () -> Unit
) {
    val gesturesState by freeBudsManager.gesturesState.collectAsState()
    val deviceColor by freeBudsManager.deviceColor.collectAsState()
    val isDark = isSystemInDarkTheme()

    var selectedEarbud by remember { mutableStateOf(EarbudSide.LEFT) }
    var dialogActionType by remember { mutableStateOf<String?>(null) }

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
                        text = "Gestures",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 22.sp,
                            color = onSurfaceColor
                        ),
                        modifier = Modifier.padding(start = 6.dp)
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = backgroundColor)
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

            // 1. Earbud Selector Block (Like ANC mode buttons)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                EarbudSelectorCard(
                    modifier = Modifier.weight(1f),
                    title = "Left earbud",
                    imageRes = deviceColor.leftRes,
                    isSelected = selectedEarbud == EarbudSide.LEFT,
                    onClick = { selectedEarbud = EarbudSide.LEFT }
                )
                EarbudSelectorCard(
                    modifier = Modifier.weight(1f),
                    title = "Right earbud",
                    imageRes = deviceColor.rightRes,
                    isSelected = selectedEarbud == EarbudSide.RIGHT,
                    onClick = { selectedEarbud = EarbudSide.RIGHT }
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            // 2. Per-Earbud Gestures Section (Changes based on Left / Right selection)
            val isLeft = selectedEarbud == EarbudSide.LEFT
            Text(
                text = if (isLeft) "Left earbud gestures" else "Right earbud gestures",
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
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = surfaceContainer),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    val doubleCode = if (isLeft) gesturesState.doubleTapLeft else gesturesState.doubleTapRight
                    val doubleAction = DoubleTapAction.fromCode(doubleCode)
                    StockMoreControlRow(
                        drawableRes = R.drawable.gs_touch_double_vd_theme_24,
                        title = "Double-tap",
                        subtitle = doubleAction.title,
                        onClick = { dialogActionType = "double" },
                        trailing = {
                            Icon(
                                painter = painterResource(id = R.drawable.gs_chevron_right_vd_theme_24),
                                contentDescription = null,
                                tint = onSurfaceVariantColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    val tripleCode = if (isLeft) gesturesState.tripleTapLeft else gesturesState.tripleTapRight
                    val tripleAction = TripleTapAction.fromCode(tripleCode)
                    StockMoreControlRow(
                        drawableRes = R.drawable.gs_touch_triple_vd_theme_24,
                        title = "Triple-tap",
                        subtitle = tripleAction.title,
                        onClick = { dialogActionType = "triple" },
                        trailing = {
                            Icon(
                                painter = painterResource(id = R.drawable.gs_chevron_right_vd_theme_24),
                                contentDescription = null,
                                tint = onSurfaceVariantColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    val longCode = if (isLeft) gesturesState.longTapLeft else gesturesState.longTapRight
                    val longAction = LongTapAction.fromCode(longCode)
                    StockMoreControlRow(
                        drawableRes = R.drawable.gs_touch_long_vd_theme_24,
                        title = "Touch & hold",
                        subtitle = longAction.title,
                        onClick = { dialogActionType = "long" },
                        trailing = {
                            Icon(
                                painter = painterResource(id = R.drawable.gs_chevron_right_vd_theme_24),
                                contentDescription = null,
                                tint = onSurfaceVariantColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            // 3. Shared Controls Section (Общие настройки)
            Text(
                text = "Shared controls",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = onSurfaceVariantColor
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            )

            // ANC Cycle Modes Card (Matching OpenFreebuds preset list)
            val currentCyclePreset = AncCyclePreset.fromCode(gesturesState.ancCycleCode)
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = surfaceContainer),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                StockMoreControlRow(
                    drawableRes = R.drawable.gs_noise_adaptive_vd_theme_24,
                    title = "ANC cycle modes",
                    subtitle = currentCyclePreset.title,
                    onClick = { dialogActionType = "anc_cycle" },
                    trailing = {
                        Icon(
                            painter = painterResource(id = R.drawable.gs_chevron_right_vd_theme_24),
                            contentDescription = null,
                            tint = onSurfaceVariantColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                )
            }

            Text(
                text = "Select which noise control modes to cycle between when pressing and holding the earbud",
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 12.sp,
                    color = onSurfaceVariantColor,
                    lineHeight = 16.sp
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, start = 8.dp, end = 8.dp)
            )

            Spacer(modifier = Modifier.height(20.dp))

            // Swipe on stem card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = surfaceContainer),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                StockMoreControlRow(
                    drawableRes = R.drawable.gs_swipe_left_vd_theme_24,
                    title = "Swipe for volume",
                    subtitle = "Slide finger up or down on earbud stem to adjust volume",
                    trailing = {
                        Switch(
                            checked = gesturesState.swipeGesture == 0,
                            onCheckedChange = { freeBudsManager.setSwipe(it) }
                        )
                    }
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            // In-call gestures summary card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = surfaceContainer),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    StockMoreControlRow(
                        drawableRes = R.drawable.gs_call_vd_theme_24,
                        title = "Double-tap in call",
                        subtitle = "Answer or end phone call"
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    StockMoreControlRow(
                        drawableRes = R.drawable.gs_touch_long_vd_theme_24,
                        title = "Touch & hold in call",
                        subtitle = "Reject incoming call"
                    )
                }
            }

            Spacer(modifier = Modifier.height(48.dp))
        }
    }

    // Modal BottomSheet for selecting gesture action or ANC cycle preset
    if (dialogActionType != null) {
        val isLeft = selectedEarbud == EarbudSide.LEFT
        when (dialogActionType) {
            "double" -> {
                val current = DoubleTapAction.fromCode(if (isLeft) gesturesState.doubleTapLeft else gesturesState.doubleTapRight)
                val doubleOptions = listOf(
                    SheetOptionItem(
                        title = DoubleTapAction.PLAY_PAUSE.title,
                        subtitle = "Play or pause current audio playback",
                        iconRes = R.drawable.gs_graphic_eq_vd_theme_24,
                        value = DoubleTapAction.PLAY_PAUSE
                    ),
                    SheetOptionItem(
                        title = DoubleTapAction.NEXT_TRACK.title,
                        subtitle = "Skip to the next song or track",
                        iconRes = R.drawable.gs_chevron_forward_vd_theme_24,
                        value = DoubleTapAction.NEXT_TRACK
                    ),
                    SheetOptionItem(
                        title = DoubleTapAction.PREV_TRACK.title,
                        subtitle = "Restart or jump to previous track",
                        iconRes = R.drawable.gs_rotate_left_vd_theme_24,
                        value = DoubleTapAction.PREV_TRACK
                    ),
                    SheetOptionItem(
                        title = DoubleTapAction.VOICE_ASSISTANT.title,
                        subtitle = "Activate phone's default voice assistant",
                        iconRes = R.drawable.gs_spark_vd_theme_40,
                        value = DoubleTapAction.VOICE_ASSISTANT
                    ),
                    SheetOptionItem(
                        title = DoubleTapAction.OFF.title,
                        subtitle = "Disable double-tap gesture entirely",
                        iconRes = R.drawable.gs_close_vd_theme_24,
                        value = DoubleTapAction.OFF
                    )
                )
                GestureOptionBottomSheet(
                    title = "Double-tap action",
                    subtitle = "Choose what happens when you double-tap the ${if (isLeft) "left" else "right"} earbud",
                    headerIconRes = R.drawable.gs_touch_double_vd_theme_24,
                    options = doubleOptions,
                    selectedOption = current,
                    onDismiss = { dialogActionType = null },
                    onSelect = { action ->
                        dialogActionType = null
                        freeBudsManager.setDoubleTap(isLeft, action.code)
                    }
                )
            }
            "triple" -> {
                val current = TripleTapAction.fromCode(if (isLeft) gesturesState.tripleTapLeft else gesturesState.tripleTapRight)
                val tripleOptions = listOf(
                    SheetOptionItem(
                        title = TripleTapAction.NEXT_TRACK.title,
                        subtitle = "Skip to the next song or track",
                        iconRes = R.drawable.gs_chevron_forward_vd_theme_24,
                        value = TripleTapAction.NEXT_TRACK
                    ),
                    SheetOptionItem(
                        title = TripleTapAction.PREV_TRACK.title,
                        subtitle = "Restart or jump to previous track",
                        iconRes = R.drawable.gs_rotate_left_vd_theme_24,
                        value = TripleTapAction.PREV_TRACK
                    ),
                    SheetOptionItem(
                        title = TripleTapAction.OFF.title,
                        subtitle = "Disable triple-tap gesture entirely",
                        iconRes = R.drawable.gs_close_vd_theme_24,
                        value = TripleTapAction.OFF
                    )
                )
                GestureOptionBottomSheet(
                    title = "Triple-tap action",
                    subtitle = "Choose what happens when you triple-tap the ${if (isLeft) "left" else "right"} earbud",
                    headerIconRes = R.drawable.gs_touch_triple_vd_theme_24,
                    options = tripleOptions,
                    selectedOption = current,
                    onDismiss = { dialogActionType = null },
                    onSelect = { action ->
                        dialogActionType = null
                        freeBudsManager.setTripleTap(isLeft, action.code)
                    }
                )
            }
            "long" -> {
                val current = LongTapAction.fromCode(if (isLeft) gesturesState.longTapLeft else gesturesState.longTapRight)
                val longOptions = listOf(
                    SheetOptionItem(
                        title = LongTapAction.SWITCH_ANC.title,
                        subtitle = "Cycle through selected noise control modes",
                        iconRes = R.drawable.gs_noise_control_on_vd_theme_24,
                        value = LongTapAction.SWITCH_ANC
                    ),
                    SheetOptionItem(
                        title = LongTapAction.VOICE_ASSISTANT.title,
                        subtitle = "Activate phone's default voice assistant",
                        iconRes = R.drawable.gs_spark_vd_theme_40,
                        value = LongTapAction.VOICE_ASSISTANT
                    ),
                    SheetOptionItem(
                        title = LongTapAction.OFF.title,
                        subtitle = "Disable press and hold gesture entirely",
                        iconRes = R.drawable.gs_close_vd_theme_24,
                        value = LongTapAction.OFF
                    )
                )
                GestureOptionBottomSheet(
                    title = "Touch & hold action",
                    subtitle = "Choose what happens when you press and hold the ${if (isLeft) "left" else "right"} earbud",
                    headerIconRes = R.drawable.gs_touch_long_vd_theme_24,
                    options = longOptions,
                    selectedOption = current,
                    onDismiss = { dialogActionType = null },
                    onSelect = { action ->
                        dialogActionType = null
                        freeBudsManager.setLongTap(isLeft, action.code)
                    }
                )
            }
            "anc_cycle" -> {
                val current = AncCyclePreset.fromCode(gesturesState.ancCycleCode)
                val cycleOptions = listOf(
                    SheetOptionItem(
                        title = AncCyclePreset.ALL.title,
                        subtitle = AncCyclePreset.ALL.subtitle,
                        iconRes = R.drawable.gs_noise_aware_vd_theme_24,
                        value = AncCyclePreset.ALL
                    ),
                    SheetOptionItem(
                        title = AncCyclePreset.OFF_AND_ANC.title,
                        subtitle = AncCyclePreset.OFF_AND_ANC.subtitle,
                        iconRes = R.drawable.gs_noise_control_on_vd_theme_24,
                        value = AncCyclePreset.OFF_AND_ANC
                    ),
                    SheetOptionItem(
                        title = AncCyclePreset.AWARENESS_AND_ANC.title,
                        subtitle = AncCyclePreset.AWARENESS_AND_ANC.subtitle,
                        iconRes = R.drawable.gs_noise_aware_vd_theme_40,
                        value = AncCyclePreset.AWARENESS_AND_ANC
                    ),
                    SheetOptionItem(
                        title = AncCyclePreset.OFF_AND_AWARENESS.title,
                        subtitle = AncCyclePreset.OFF_AND_AWARENESS.subtitle,
                        iconRes = R.drawable.gs_noise_control_off_vd_theme_24,
                        value = AncCyclePreset.OFF_AND_AWARENESS
                    )
                )
                GestureOptionBottomSheet(
                    title = "ANC cycle modes",
                    subtitle = "Select which modes to cycle through when pressing and holding",
                    headerIconRes = R.drawable.gs_noise_control_on_vd_theme_24,
                    options = cycleOptions,
                    selectedOption = current,
                    onDismiss = { dialogActionType = null },
                    onSelect = { preset ->
                        dialogActionType = null
                        freeBudsManager.setAncCycleCode(preset.code)
                    }
                )
            }
        }
    }
}

@Composable
fun EarbudSelectorCard(
    modifier: Modifier = Modifier,
    title: String,
    imageRes: Int,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    val contentColor = if (isSelected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Card(
        modifier = modifier
            .height(84.dp)
            .clickable { onClick() },
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Image(
                painter = painterResource(id = imageRes),
                contentDescription = title,
                modifier = Modifier.size(46.dp),
                contentScale = ContentScale.Fit
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 16.sp,
                    color = contentColor
                )
            )
        }
    }
}

data class SheetOptionItem<T>(
    val title: String,
    val subtitle: String = "",
    val iconRes: Int,
    val value: T
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> GestureOptionBottomSheet(
    title: String,
    subtitle: String? = null,
    headerIconRes: Int,
    options: List<SheetOptionItem<T>>,
    selectedOption: T,
    onDismiss: () -> Unit,
    onSelect: (T) -> Unit
) {
    val isDark = isSystemInDarkTheme()
    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceContainer = MaterialTheme.colorScheme.surfaceContainer
    val surfaceContainerHigh = MaterialTheme.colorScheme.surfaceContainerHigh
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 36.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDark) 0.5f else 0.7f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(id = headerIconRes),
                        contentDescription = null,
                        tint = primaryColor,
                        modifier = Modifier.size(24.dp)
                    )
                }

                Spacer(modifier = Modifier.width(16.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp,
                            color = onSurfaceColor
                        )
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                color = onSurfaceVariantColor
                            ),
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                options.forEach { item ->
                    val isSelected = item.value == selectedOption
                    val tileBg = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDark) 0.35f else 0.45f)
                    } else {
                        surfaceContainer.copy(alpha = if (isDark) 0.6f else 0.7f)
                    }
                    val tileBorder = if (isSelected) {
                        BorderStroke(1.5.dp, primaryColor.copy(alpha = 0.5f))
                    } else {
                        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f))
                    }

                    Surface(
                        onClick = { onSelect(item.value) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        color = tileBg,
                        border = tileBorder
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (isSelected) primaryColor else surfaceContainerHigh
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = painterResource(id = item.iconRes),
                                    contentDescription = null,
                                    tint = if (isSelected) MaterialTheme.colorScheme.onPrimary else onSurfaceVariantColor,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            Spacer(modifier = Modifier.width(14.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                        fontSize = 15.sp,
                                        color = if (isSelected) primaryColor else onSurfaceColor
                                    )
                                )
                                if (item.subtitle.isNotBlank()) {
                                    Text(
                                        text = item.subtitle,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontSize = 12.sp,
                                            color = onSurfaceVariantColor
                                        ),
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                }
                            }

                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = primaryColor,
                                    modifier = Modifier.size(22.dp)
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .border(1.5.dp, onSurfaceVariantColor.copy(alpha = 0.35f), CircleShape)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Screen 5: Dedicated Sound Quality & Audio Effects Screen
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoundQualityScreen(
    device: PairedBudDevice,
    freeBudsManager: FreeBudsManager,
    onBack: () -> Unit
) {
    val soundState by freeBudsManager.soundState.collectAsState()
    val isDark = isSystemInDarkTheme()

    val backgroundColor = MaterialTheme.colorScheme.background
    val surfaceContainer = MaterialTheme.colorScheme.surfaceContainer
    val surfaceContainerHigh = MaterialTheme.colorScheme.surfaceContainerHigh
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant
    val primaryColor = MaterialTheme.colorScheme.primary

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
                        text = "Sound quality & effects",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 22.sp,
                            color = onSurfaceColor
                        ),
                        modifier = Modifier.padding(start = 6.dp)
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = backgroundColor)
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

            // 1. Equalizer Section (Пресеты звука)
            Text(
                text = "Equalizer presets",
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
                shape = RoundedCornerShape(32.dp),
                colors = CardDefaults.cardColors(containerColor = surfaceContainer),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    EqPreset.entries.forEach { preset ->
                        val isSelected = soundState.eqPreset == preset
                        val tileBg = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDark) 0.35f else 0.45f)
                        } else {
                            Color.Transparent
                        }
                        val tileBorder = if (isSelected) {
                            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                        } else {
                            null
                        }

                        Surface(
                            onClick = { freeBudsManager.setEqPreset(preset) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            color = tileBg,
                            border = tileBorder
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (isSelected) MaterialTheme.colorScheme.primary else surfaceContainerHigh
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.gs_graphic_eq_vd_theme_24),
                                        contentDescription = null,
                                        tint = if (isSelected) MaterialTheme.colorScheme.onPrimary else onSurfaceVariantColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.width(14.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = preset.title,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                            fontSize = 15.sp,
                                            color = if (isSelected) primaryColor else onSurfaceColor
                                        )
                                    )
                                    Text(
                                        text = preset.subtitle,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontSize = 12.sp,
                                            color = onSurfaceVariantColor
                                        ),
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                }

                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = primaryColor,
                                        modifier = Modifier.size(22.dp)
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .border(1.5.dp, onSurfaceVariantColor.copy(alpha = 0.4f), CircleShape)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            // 2. Sound Quality Preference (Приоритет качества звука / LDAC)
            Text(
                text = "Sound quality priority",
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
                shape = RoundedCornerShape(32.dp),
                colors = CardDefaults.cardColors(containerColor = surfaceContainer),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SoundQualityPreference.entries.forEach { pref ->
                        val isSelected = soundState.qualityPreference == pref
                        val tileBg = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDark) 0.35f else 0.45f)
                        } else {
                            Color.Transparent
                        }
                        val tileBorder = if (isSelected) {
                            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                        } else {
                            null
                        }

                        Surface(
                            onClick = { freeBudsManager.setSoundQualityPreference(pref) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            color = tileBg,
                            border = tileBorder
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (isSelected) MaterialTheme.colorScheme.primary else surfaceContainerHigh
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        painter = painterResource(
                                            id = if (pref == SoundQualityPreference.QUALITY) R.drawable.gs_spark_vd_theme_40 else R.drawable.gs_bluetooth_connected_vd_theme_24
                                        ),
                                        contentDescription = null,
                                        tint = if (isSelected) MaterialTheme.colorScheme.onPrimary else onSurfaceVariantColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.width(14.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pref.title,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                            fontSize = 15.sp,
                                            color = if (isSelected) primaryColor else onSurfaceColor
                                        )
                                    )
                                    Text(
                                        text = pref.subtitle,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontSize = 12.sp,
                                            color = onSurfaceVariantColor
                                        ),
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                }

                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = primaryColor,
                                        modifier = Modifier.size(22.dp)
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .border(1.5.dp, onSurfaceVariantColor.copy(alpha = 0.4f), CircleShape)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(48.dp))
        }
    }
}

/**
 * Screen 5: Dedicated About Device Screen
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutDeviceScreen(
    device: PairedBudDevice,
    freeBudsManager: FreeBudsManager,
    onBack: () -> Unit
) {
    val deviceInfo by freeBudsManager.deviceInfo.collectAsState()
    val deviceColor by freeBudsManager.deviceColor.collectAsState()
    val isDark = isSystemInDarkTheme()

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
                        text = "About device",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 22.sp,
                            color = onSurfaceColor
                        ),
                        modifier = Modifier.padding(start = 6.dp)
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = backgroundColor)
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
            Spacer(modifier = Modifier.height(10.dp))

            // Studio Render
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = deviceColor.caseRes),
                    contentDescription = null,
                    modifier = Modifier.size(112.dp),
                    contentScale = ContentScale.Fit
                )
            }

            Text(
                text = deviceInfo.modelName.ifBlank { device.displayName },
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 22.sp,
                    color = onSurfaceColor
                )
            )

            Text(
                text = "${deviceColor.colorName} Edition • Model ${deviceInfo.modelCode.ifBlank { "T0014" }}",
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    color = onSurfaceVariantColor
                ),
                modifier = Modifier.padding(top = 4.dp)
            )

            Spacer(modifier = Modifier.height(24.dp))

            // 1. Hardware section
            Text(
                text = "Hardware",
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
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = surfaceContainer),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    DeviceInfoProperty(
                        label = "Model name",
                        value = deviceInfo.modelName.ifBlank { "HUAWEI FreeBuds 5i" }
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f),
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                    DeviceInfoProperty(
                        label = "Model code",
                        value = deviceInfo.modelCode.ifBlank { "T0014" }
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f),
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                    DeviceInfoProperty(
                        label = "Submodel / Color ID",
                        value = "${deviceColor.colorName} (${deviceInfo.submodelCode.ifBlank { deviceColor.code }})"
                    )
                    if (deviceInfo.hardwareVersion.isNotBlank()) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f),
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                        DeviceInfoProperty(
                            label = "Hardware version",
                            value = deviceInfo.hardwareVersion
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 2. Software & Protocol section
            Text(
                text = "Software & Protocol",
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
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = surfaceContainer),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    DeviceInfoProperty(
                        label = "Firmware version",
                        value = deviceInfo.firmwareVersion.ifBlank { "1.0.0.188" }
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f),
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                    DeviceInfoProperty(
                        label = "Bluetooth profile",
                        value = "Huawei SPP RFCOMM (Channel 16)"
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f),
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                    DeviceInfoProperty(
                        label = "Protocol framing",
                        value = "Magic Header 0x5A 0x00 (SPP v2.0)"
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 3. Serial Numbers & Identifiers section
            Text(
                text = "Identifiers",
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
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = surfaceContainer),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    DeviceInfoProperty(
                        label = "Bluetooth MAC address",
                        value = deviceInfo.macAddress.ifBlank { device.device.address }
                    )
                    if (deviceInfo.serialNumber.isNotBlank()) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f),
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                        DeviceInfoProperty(
                            label = "Charging case Serial",
                            value = deviceInfo.serialNumber
                        )
                    }
                    if (deviceInfo.leftSerial.isNotBlank()) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f),
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                        DeviceInfoProperty(
                            label = "Left earbud Serial",
                            value = deviceInfo.leftSerial
                        )
                    }
                    if (deviceInfo.rightSerial.isNotBlank()) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f),
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                        DeviceInfoProperty(
                            label = "Right earbud Serial",
                            value = deviceInfo.rightSerial
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(48.dp))
        }
    }
}

fun formatMac(mac: String): String {
    val clean = mac.replace(":", "").replace("-", "")
    return if (clean.length == 12) {
        clean.chunked(2).joinToString(":")
    } else {
        mac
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
 * Hero Battery Showcase: Huge Centered Case + Gently Floating Left/Right Earbuds
 * with 3 Clean Bottom Progress Strips (Expressive wavy bar on charging)
 */
@Composable
fun BatteryHeroShowcase(
    leftRes: Int,
    caseRes: Int,
    rightRes: Int,
    leftLevel: Int?,
    caseLevel: Int?,
    rightLevel: Int?,
    leftCharging: Boolean,
    caseCharging: Boolean,
    rightCharging: Boolean
) {
    val infiniteTransition = rememberInfiniteTransition(label = "FloatingBudsTransition")
    val leftFloatY by infiniteTransition.animateFloat(
        initialValue = -5f,
        targetValue = 5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "LeftFloatY"
    )
    val rightFloatY by infiniteTransition.animateFloat(
        initialValue = 5f,
        targetValue = -5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "RightFloatY"
    )
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "WavePhase"
    )

    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceContainer = MaterialTheme.colorScheme.surfaceContainer

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(32.dp),
        colors = CardDefaults.cardColors(containerColor = surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    val center = Offset(size.width / 2f, size.height * 0.42f)
                    val radius = size.width * 0.65f
                    drawCircle(
                        brush = Brush.radialGradient(
                            0.0f to primaryColor.copy(alpha = 0.18f),
                            0.55f to primaryColor.copy(alpha = 0.06f),
                            1.0f to Color.Transparent,
                            center = center,
                            radius = radius
                        ),
                        radius = radius,
                        center = center
                    )
                }
                .padding(horizontal = 14.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Visual Stage: Large Case in center + Symmetrical Floating Earbuds on sides
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left floating earbud (identical weight to right)
                Image(
                    painter = painterResource(id = leftRes),
                    contentDescription = "Left Earbud",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .weight(1f)
                        .height(88.dp)
                        .graphicsLayer {
                            translationY = leftFloatY.dp.toPx()
                            rotationZ = -8f
                        }
                )

                // Large Case
                Image(
                    painter = painterResource(id = caseRes),
                    contentDescription = "Charging Case",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .weight(2.15f)
                        .height(176.dp)
                )

                // Right floating earbud (identical weight to left)
                Image(
                    painter = painterResource(id = rightRes),
                    contentDescription = "Right Earbud",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .weight(1f)
                        .height(88.dp)
                        .graphicsLayer {
                            translationY = rightFloatY.dp.toPx()
                            rotationZ = 8f
                        }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 3 Neat Battery Progress Strips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                BatteryStripItem(
                    modifier = Modifier.weight(1f),
                    title = "Left",
                    percentage = leftLevel,
                    isCharging = leftCharging,
                    wavePhase = wavePhase
                )
                BatteryStripItem(
                    modifier = Modifier.weight(1f),
                    title = "Case",
                    percentage = caseLevel,
                    isCharging = caseCharging,
                    wavePhase = wavePhase
                )
                BatteryStripItem(
                    modifier = Modifier.weight(1f),
                    title = "Right",
                    percentage = rightLevel,
                    isCharging = rightCharging,
                    wavePhase = wavePhase
                )
            }
        }
    }
}

@Composable
private fun BatteryStripItem(
    modifier: Modifier = Modifier,
    title: String,
    percentage: Int?,
    isCharging: Boolean,
    wavePhase: Float
) {
    val displayPercentage = percentage ?: 0
    val batteryColor = when {
        percentage == null -> MaterialTheme.colorScheme.outlineVariant
        percentage > 40 -> Color(0xFF34A853)
        percentage > 15 -> Color(0xFFFBBC04)
        else -> Color(0xFFEA4335)
    }
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.75f)

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.65f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (isCharging) {
                    Icon(
                        imageVector = Icons.Rounded.BatteryChargingFull,
                        contentDescription = "Charging",
                        tint = batteryColor,
                        modifier = Modifier.size(12.dp)
                    )
                }
                Text(
                    text = if (percentage != null) "$percentage%" else "--%",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
        ) {
            val strokeWidth = 4.dp.toPx()
            val cy = size.height / 2f
            val startX = strokeWidth / 2f
            val endX = size.width - strokeWidth / 2f
            val usableWidth = (endX - startX).coerceAtLeast(1f)

            drawLine(
                color = trackColor,
                start = Offset(startX, cy),
                end = Offset(endX, cy),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round
            )

            if (displayPercentage > 0) {
                val fillFraction = (displayPercentage / 100f).coerceIn(0f, 1f)
                val fillEndX = startX + usableWidth * fillFraction

                if (isCharging) {
                    val waveAmp = 1.6.dp.toPx()
                    val waveLen = 14.dp.toPx()
                    val steps = ((fillEndX - startX) / 2f).toInt().coerceAtLeast(12)
                    val path = Path()

                    for (i in 0..steps) {
                        val x = startX + (fillEndX - startX) * (i.toFloat() / steps)
                        val y = cy + sin((x / waveLen) * 2 * PI - wavePhase).toFloat() * waveAmp
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }

                    drawPath(
                        path = path,
                        color = batteryColor,
                        style = Stroke(
                            width = strokeWidth,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                } else {
                    drawLine(
                        color = batteryColor,
                        start = Offset(startX, cy),
                        end = Offset(fillEndX, cy),
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}

/**
 * Battery Tile with Large Photorealistic Earbud/Case Image, Percentage,
 * and Bottom Horizontal Progress Bar (Expressive wavy bar on charging)
 */
@Composable
fun StockPhotorealisticBatteryGauge(
    imageRes: Int,
    percentage: Int?,
    label: String,
    modifier: Modifier = Modifier,
    isCharging: Boolean = false,
    isCase: Boolean = false
) {
    val displayPercentage = percentage ?: 0
    val batteryColor = when {
        percentage == null -> MaterialTheme.colorScheme.outlineVariant
        percentage > 40 -> Color(0xFF34A853) // Google Green
        percentage > 15 -> Color(0xFFFBBC04) // Amber / Warning
        else -> Color(0xFFEA4335) // Red / Low
    }
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f)

    val infiniteTransition = rememberInfiniteTransition(label = "ChargingWaveTransition")
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "WavePhase"
    )

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 14.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(74.dp),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = imageRes),
                    contentDescription = label,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(if (isCase) 72.dp else 68.dp)
                )

                if (isCharging) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(batteryColor),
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
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Horizontal bottom progress strip (wavy when charging)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
                    .height(10.dp)
            ) {
                val strokeWidth = 4.5.dp.toPx()
                val cy = size.height / 2f
                val startX = strokeWidth / 2f
                val endX = size.width - strokeWidth / 2f
                val usableWidth = (endX - startX).coerceAtLeast(1f)

                // Track line
                drawLine(
                    color = trackColor,
                    start = Offset(startX, cy),
                    end = Offset(endX, cy),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round
                )

                if (displayPercentage > 0) {
                    val fillFraction = (displayPercentage / 100f).coerceIn(0f, 1f)
                    val fillEndX = startX + usableWidth * fillFraction

                    if (isCharging) {
                        val waveAmp = 2.0.dp.toPx()
                        val waveLen = 16.dp.toPx()
                        val steps = ((fillEndX - startX) / 2f).toInt().coerceAtLeast(12)
                        val path = Path()

                        for (i in 0..steps) {
                            val x = startX + (fillEndX - startX) * (i.toFloat() / steps)
                            val y = cy + sin((x / waveLen) * 2 * PI - wavePhase).toFloat() * waveAmp
                            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }

                        drawPath(
                            path = path,
                            color = batteryColor,
                            style = Stroke(
                                width = strokeWidth,
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                    } else {
                        drawLine(
                            color = batteryColor,
                            start = Offset(startX, cy),
                            end = Offset(fillEndX, cy),
                            strokeWidth = strokeWidth,
                            cap = StrokeCap.Round
                        )
                    }
                }
            }
        }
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
 * Row inside "More controls" card (Material 3 Expressive squircle icon badge)
 */
@Composable
fun StockMoreControlRow(
    drawableRes: Int,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    val isDark = isSystemInDarkTheme()
    val badgeBg = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(badgeBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(id = drawableRes),
                contentDescription = title,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
        }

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
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier.padding(top = 2.dp)
            )
        }

        if (trailing != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailing()
        }
    }
}

/**
 * Compact 2-column Expressive Quick Toggle Tile for instant features
 */
@Composable
fun QuickToggleTile(
    modifier: Modifier = Modifier,
    iconRes: Int,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val isDark = isSystemInDarkTheme()
    val containerColor = if (checked) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDark) 0.45f else 0.55f)
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    val borderColor = if (checked) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.25f else 0.45f)
    }

    Surface(
        onClick = { onCheckedChange(!checked) },
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(id = iconRes),
                        contentDescription = title,
                        tint = if (checked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Switch(
                    checked = checked,
                    onCheckedChange = onCheckedChange
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

@Preview(showBackground = true, name = "Light Theme - Quick Toggles & Gauges")
@Composable
fun PreviewLightComponents() {
    OpenFreebudsMobileTheme(darkTheme = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                BatteryHeroShowcase(
                    leftRes = R.drawable.freebuds_5i_blue_left,
                    caseRes = R.drawable.freebuds_5i_blue_case,
                    rightRes = R.drawable.freebuds_5i_blue_right,
                    leftLevel = 100,
                    caseLevel = 45,
                    rightLevel = 95,
                    leftCharging = false,
                    caseCharging = true,
                    rightCharging = false
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuickToggleTile(
                        modifier = Modifier.weight(1f),
                        iconRes = R.drawable.gs_hearing_vd_theme_24,
                        title = "In-ear detection",
                        subtitle = "Auto-pause",
                        checked = true,
                        onCheckedChange = {}
                    )
                    QuickToggleTile(
                        modifier = Modifier.weight(1f),
                        iconRes = R.drawable.gs_spark_vd_theme_40,
                        title = "Low-latency",
                        subtitle = "Session only",
                        checked = false,
                        onCheckedChange = {}
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true, name = "Dark Theme - Quick Toggles & Gauges")
@Composable
fun PreviewDarkComponents() {
    OpenFreebudsMobileTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuickToggleTile(
                        modifier = Modifier.weight(1f),
                        iconRes = R.drawable.gs_hearing_vd_theme_24,
                        title = "In-ear detection",
                        subtitle = "Auto-pause",
                        checked = true,
                        onCheckedChange = {}
                    )
                    QuickToggleTile(
                        modifier = Modifier.weight(1f),
                        iconRes = R.drawable.gs_spark_vd_theme_40,
                        title = "Low-latency",
                        subtitle = "Session only",
                        checked = false,
                        onCheckedChange = {}
                    )
                }
            }
        }
    }
}
