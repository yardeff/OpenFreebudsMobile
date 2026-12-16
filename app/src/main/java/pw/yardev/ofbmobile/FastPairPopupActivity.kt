package pw.yardev.ofbmobile

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pw.yardev.ofbmobile.bluetooth.ConnectionState
import pw.yardev.ofbmobile.bluetooth.PopupStyle
import pw.yardev.ofbmobile.ui.theme.OpenFreebudsMobileTheme

class FastPairPopupActivity : ComponentActivity() {

    companion object {
        const val EXTRA_OPEN_CONNECTED = "extra_open_connected"
        const val EXTRA_IS_PREVIEW = "extra_is_preview"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        @Suppress("DEPRECATION")
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }

        val manager = (application as OpenFreebudsApp).freeBudsManager
        val isPreview = intent?.getBooleanExtra(EXTRA_IS_PREVIEW, false) == true

        setContent {
            OpenFreebudsMobileTheme {
                val connectionState by manager.connectionState.collectAsState()
                val batteryState by manager.batteryState.collectAsState()
                val deviceColor by manager.deviceColor.collectAsState()
                val deviceInfo by manager.deviceInfo.collectAsState()
                val popupStyle by manager.popupStyle.collectAsState()
                val bottomDurationSec by manager.bottomCardDurationSec.collectAsState()
                val pillDurationSec by manager.topPillDurationSec.collectAsState()

                var visible by remember { mutableStateOf(false) }
                var isDismissing by remember { mutableStateOf(false) }
                val pillProgress = remember { Animatable(0f) }
                val scope = rememberCoroutineScope()
                val isTopPill = popupStyle == PopupStyle.TOP_PILL

                fun dismissPopup() {
                    if (isDismissing) return
                    isDismissing = true
                    scope.launch {
                        if (isTopPill) {
                            pillProgress.animateTo(
                                targetValue = 0f,
                                animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing)
                            )
                        } else {
                            visible = false
                            delay(240)
                        }
                        finish()
                        @Suppress("DEPRECATION")
                        overridePendingTransition(0, 0)
                    }
                }

                LaunchedEffect(popupStyle, bottomDurationSec, pillDurationSec) {
                    if (isTopPill) {
                        pillProgress.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(durationMillis = 560, easing = FastOutSlowInEasing)
                        )
                        delay((pillDurationSec * 1000L).toLong())
                        dismissPopup()
                    } else {
                        visible = true
                        delay((bottomDurationSec * 1000L).toLong())
                        dismissPopup()
                    }
                }

                LaunchedEffect(connectionState, isPreview) {
                    if (!isPreview && connectionState is ConnectionState.Disconnected) {
                        dismissPopup()
                    }
                }

                val connectedName = (connectionState as? ConnectionState.Connected)?.deviceName
                val title = deviceInfo.modelName.ifBlank { connectedName ?: "HUAWEI FreeBuds" }

                val openApp: () -> Unit = {
                    val launchIntent = Intent(this@FastPairPopupActivity, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra(EXTRA_OPEN_CONNECTED, true)
                    }
                    startActivity(launchIntent)
                    finish()
                    @Suppress("DEPRECATION")
                    overridePendingTransition(0, 0)
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(if (isTopPill) Color.Transparent else Color.Black.copy(alpha = 0.32f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            dismissPopup()
                        },
                    contentAlignment = if (isTopPill) Alignment.TopCenter else Alignment.BottomCenter
                ) {
                    if (isTopPill) {
                        TopPillPopup(
                            progressProvider = { pillProgress.value },
                            title = title,
                            leftLevel = batteryState.leftLevel ?: if (isPreview) 100 else null,
                            rightLevel = batteryState.rightLevel ?: if (isPreview) 100 else null,
                            caseLevel = batteryState.caseLevel ?: if (isPreview) 40 else null,
                            leftCharging = batteryState.leftCharging,
                            rightCharging = batteryState.rightCharging,
                            caseCharging = batteryState.caseCharging,
                            onClick = openApp
                        )
                    } else {
                        AnimatedVisibility(
                            visible = visible,
                            enter = slideInVertically(
                                initialOffsetY = { it },
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioLowBouncy,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            ) + fadeIn(animationSpec = tween(200)),
                            exit = slideOutVertically(
                                targetOffsetY = { it },
                                animationSpec = tween(220, easing = FastOutSlowInEasing)
                            ) + fadeOut(animationSpec = tween(180))
                        ) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(horizontal = 14.dp, vertical = 14.dp)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        openApp()
                                    },
                                shape = RoundedCornerShape(32.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shadowElevation = 12.dp
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 22.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 18.sp,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    )

                                    Spacer(modifier = Modifier.height(18.dp))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.Bottom
                                    ) {
                                        FastPairBudColumn(
                                            modifier = Modifier.weight(1f),
                                            imageRes = deviceColor.leftRes,
                                            imageHeight = 82.dp,
                                            percentage = batteryState.leftLevel ?: if (isPreview) 100 else null,
                                            isCharging = batteryState.leftCharging
                                        )
                                        FastPairBudColumn(
                                            modifier = Modifier.weight(1.35f),
                                            imageRes = deviceColor.caseRes,
                                            imageHeight = 104.dp,
                                            percentage = batteryState.caseLevel ?: if (isPreview) 40 else null,
                                            isCharging = batteryState.caseCharging
                                        )
                                        FastPairBudColumn(
                                            modifier = Modifier.weight(1f),
                                            imageRes = deviceColor.rightRes,
                                            imageHeight = 82.dp,
                                            percentage = batteryState.rightLevel ?: if (isPreview) 100 else null,
                                            isCharging = batteryState.rightCharging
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
}

@Composable
private fun TopPillPopup(
    progressProvider: () -> Float,
    title: String,
    leftLevel: Int?,
    rightLevel: Int?,
    caseLevel: Int?,
    leftCharging: Boolean,
    rightCharging: Boolean,
    caseCharging: Boolean,
    onClick: () -> Unit
) {
    val pillBg = MaterialTheme.colorScheme.surfaceContainerHigh
    val pillContent = MaterialTheme.colorScheme.onSurface
    val badgeBg = pillContent
    val badgeText = pillBg
    val borderColor = MaterialTheme.colorScheme.outlineVariant

    val view = LocalView.current
    val density = LocalDensity.current
    var cutoutRect by remember { mutableStateOf<android.graphics.Rect?>(null) }
    var pillSize by remember { mutableStateOf(IntSize.Zero) }

    DisposableEffect(view) {
        fun readCutout() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                view.rootWindowInsets?.displayCutout?.boundingRects?.firstOrNull()?.let {
                    cutoutRect = it
                }
            }
        }
        readCutout()
        val listener = View.OnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                insets.displayCutout?.boundingRects?.firstOrNull()?.let {
                    cutoutRect = it
                }
            }
            insets
        }
        view.setOnApplyWindowInsetsListener(listener)
        view.requestApplyInsets()
        onDispose { view.setOnApplyWindowInsetsListener(null) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 120fps GPU Canvas drawing the liquid teardrop morph from the camera cutout
        Canvas(modifier = Modifier.fillMaxSize()) {
            val rawP = progressProvider()
            val p = rawP.coerceIn(0f, 1.05f)
            val clampedP = rawP.coerceIn(0f, 1f)
            if (clampedP <= 0.005f || pillSize == IntSize.Zero) return@Canvas

            val fallbackCamSize = with(density) { 19.dp.toPx() }
            val camW = cutoutRect?.width()?.toFloat() ?: fallbackCamSize
            val rCam = (camW / 2f) * 0.92f
            val cx = cutoutRect?.exactCenterX() ?: (size.width / 2f)
            val cutoutBottom = cutoutRect?.bottom?.toFloat() ?: with(density) { 34.dp.toPx() }
            val cyCam = cutoutBottom - (camW / 2f)

            val targetW = pillSize.width.toFloat()
            val targetH = pillSize.height.toFloat()
            val targetTop = cutoutBottom + with(density) { 8.dp.toPx() }
            val targetCy = targetTop + targetH / 2f

            fun smoothstep(t: Float): Float {
                val x = t.coerceIn(0f, 1f)
                return x * x * (3f - 2f * x)
            }

            // Phase 1 (0.00 -> 0.62): Drop moves down from camera as a round droplet
            val moveP = smoothstep(clampedP / 0.62f)
            // Phase 2 (0.20 -> 0.82): Height grows into pill height
            val heightP = smoothstep((clampedP - 0.18f) / 0.64f)
            // Phase 3 (0.48 -> 1.00): Width blooms horizontally into full pill AFTER drop lands
            val widenP = smoothstep((clampedP - 0.48f) / 0.52f)

            val dropBaseSize = maxOf(rCam * 2f, with(density) { 36.dp.toPx() })
            val curW = lerp(rCam * 2f, dropBaseSize, smoothstep(clampedP / 0.45f))
                .let { lerp(it, targetW, widenP) }
            val curH = lerp(rCam * 2f, targetH, heightP)
            val curCy = lerp(cyCam, targetCy, moveP)
            val curLeft = cx - curW / 2f
            val curTop = curCy - curH / 2f
            val curCorner = lerp(rCam, with(density) { 24.dp.toPx() }, widenP)

            val topColor = lerpColor(Color.Black, pillBg, smoothstep((clampedP - 0.55f) / 0.40f))
            val liquidBrush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to topColor,
                    0.45f to lerpColor(Color.Black, pillBg, smoothstep(clampedP / 0.72f)),
                    1.0f to pillBg
                ),
                startY = cyCam - rCam,
                endY = curTop + curH
            )

            // Continuous liquid neck from camera center (cyCam) to droplet center (curCy)
            // Active for p in 0.01..0.68 -> guaranteed zero gap because endpoints are at both centers!
            val neckLife = ((clampedP - 0.01f) / 0.67f).coerceIn(0f, 1f)
            if (clampedP in 0.01f..0.68f && curCy > cyCam + 1f) {
                val pinch = 1f - smoothstep((neckLife - 0.45f) / 0.55f)
                val topAnchorX = rCam * 0.90f * (0.4f + 0.6f * pinch)
                val botAnchorX = minOf(curW * 0.42f, with(density) { 18.dp.toPx() }) * (0.35f + 0.65f * pinch)
                val midY = (cyCam + curCy) / 2f
                val waistHalfW = lerp(rCam * 0.80f, 0.5f, smoothstep(neckLife)) * pinch

                if (waistHalfW > 0.5f) {
                    val neckPath = Path().apply {
                        moveTo(cx - topAnchorX, cyCam)
                        cubicTo(
                            cx - topAnchorX, midY - (midY - cyCam) * 0.25f,
                            cx - waistHalfW, midY - (curCy - midY) * 0.25f,
                            cx - waistHalfW, midY
                        )
                        cubicTo(
                            cx - waistHalfW, midY + (curCy - midY) * 0.25f,
                            cx - botAnchorX, curCy - (curCy - midY) * 0.25f,
                            cx - botAnchorX, curCy
                        )
                        lineTo(cx + botAnchorX, curCy)
                        cubicTo(
                            cx + botAnchorX, curCy - (curCy - midY) * 0.25f,
                            cx + waistHalfW, midY + (curCy - midY) * 0.25f,
                            cx + waistHalfW, midY
                        )
                        cubicTo(
                            cx + waistHalfW, midY - (curCy - midY) * 0.25f,
                            cx + topAnchorX, midY - (midY - cyCam) * 0.25f,
                            cx + topAnchorX, cyCam
                        )
                        close()
                    }
                    drawPath(path = neckPath, brush = liquidBrush)

                    val camCircleRadius = rCam * (0.35f + 0.65f * pinch)
                    drawCircle(
                        color = Color.Black,
                        radius = camCircleRadius,
                        center = Offset(cx, cyCam)
                    )
                }
            }

            // Main morphing droplet / pill body
            drawRoundRect(
                brush = liquidBrush,
                topLeft = Offset(curLeft, curTop),
                size = Size(curW, curH),
                cornerRadius = CornerRadius(curCorner, curCorner)
            )

            // Crisp subtle border once formed
            val borderAlpha = ((clampedP - 0.65f) / 0.35f).coerceIn(0f, 1f) * 0.25f
            if (borderAlpha > 0.01f) {
                drawRoundRect(
                    color = borderColor.copy(alpha = borderAlpha),
                    topLeft = Offset(curLeft, curTop),
                    size = Size(curW, curH),
                    cornerRadius = CornerRadius(curCorner, curCorner),
                    style = Stroke(width = with(density) { 1.dp.toPx() })
                )
            }
        }

        // Content overlay positioned at final pill coordinates, fading in after droplet forms
        val fallbackCamSizePx = with(density) { 26.dp.roundToPx() }
        val cutoutBottomPx = cutoutRect?.bottom ?: with(density) { 24.dp.roundToPx() + fallbackCamSizePx / 2 }
        val targetTopPx = cutoutBottomPx + with(density) { 8.dp.roundToPx() }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(0, targetTopPx) },
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .onSizeChanged { pillSize = it }
                    .clip(RoundedCornerShape(24.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick
                    )
                    .padding(horizontal = 22.dp, vertical = 12.dp)
                    .graphicsLayer {
                        val cP = progressProvider().coerceIn(0f, 1f)
                        alpha = ((cP - 0.55f) / 0.35f).coerceIn(0f, 1f)
                        val s = lerp(0.86f, 1f, ((cP - 0.50f) / 0.50f).coerceIn(0f, 1f))
                        scaleX = s
                        scaleY = s
                    },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp,
                        color = pillContent
                    )
                )

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (leftLevel != null) {
                        TopPillBudItem(
                            label = "L",
                            percentage = leftLevel,
                            isCharging = leftCharging,
                            badgeBg = badgeBg,
                            badgeText = badgeText,
                            contentColor = pillContent
                        )
                    }
                    if (rightLevel != null) {
                        TopPillBudItem(
                            label = "R",
                            percentage = rightLevel,
                            isCharging = rightCharging,
                            badgeBg = badgeBg,
                            badgeText = badgeText,
                            contentColor = pillContent
                        )
                    }
                    if (caseLevel != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.gs_tws_case_vd_theme_24),
                                contentDescription = null,
                                tint = pillContent.copy(alpha = 0.9f),
                                modifier = Modifier.size(16.dp)
                            )
                            if (caseCharging) {
                                Icon(
                                    imageVector = Icons.Rounded.BatteryChargingFull,
                                    contentDescription = null,
                                    tint = Color(0xFF34A853),
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                            Text(
                                text = "$caseLevel%",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 13.sp,
                                    color = pillContent
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopPillBudItem(
    label: String,
    percentage: Int,
    isCharging: Boolean,
    badgeBg: Color,
    badgeText: Color,
    contentColor: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(17.dp)
                .clip(CircleShape)
                .background(badgeBg),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    color = badgeText,
                    lineHeight = 10.sp
                )
            )
        }
        if (isCharging) {
            Icon(
                imageVector = Icons.Rounded.BatteryChargingFull,
                contentDescription = null,
                tint = Color(0xFF34A853),
                modifier = Modifier.size(13.dp)
            )
        }
        Text(
            text = "$percentage%",
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
                color = contentColor
            )
        )
    }
}

@Composable
private fun FastPairBudColumn(
    modifier: Modifier = Modifier,
    imageRes: Int,
    imageHeight: androidx.compose.ui.unit.Dp,
    percentage: Int?,
    isCharging: Boolean
) {
    val displayPct = percentage ?: 0
    val batteryColor = when {
        percentage == null -> MaterialTheme.colorScheme.outlineVariant
        percentage > 40 -> Color(0xFF34A853)
        percentage > 15 -> Color(0xFFFBBC04)
        else -> Color(0xFFEA4335)
    }
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f)

    Column(
        modifier = modifier.padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(108.dp),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = imageRes),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.height(imageHeight)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (isCharging) {
                Icon(
                    imageVector = Icons.Rounded.BatteryChargingFull,
                    contentDescription = null,
                    tint = batteryColor,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = if (percentage != null) "$percentage%" else "--%",
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth(0.75f)
                .height(6.dp)
        ) {
            val sw = 4.dp.toPx()
            val cy = size.height / 2f
            val sx = sw / 2f
            val ex = size.width - sw / 2f
            drawLine(
                color = trackColor,
                start = Offset(sx, cy),
                end = Offset(ex, cy),
                strokeWidth = sw,
                cap = StrokeCap.Round
            )
            if (displayPct > 0) {
                val fillEnd = sx + (ex - sx) * (displayPct / 100f).coerceIn(0f, 1f)
                drawLine(
                    color = batteryColor,
                    start = Offset(sx, cy),
                    end = Offset(fillEnd, cy),
                    strokeWidth = sw,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}
