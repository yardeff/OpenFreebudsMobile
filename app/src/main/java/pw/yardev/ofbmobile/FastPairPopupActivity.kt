package pw.yardev.ofbmobile

import android.content.Intent
import android.os.Build
import android.os.Bundle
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt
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
                                animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing)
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
                            animationSpec = spring(
                                dampingRatio = 0.74f,
                                stiffness = 340f
                            )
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
                            progress = pillProgress.value,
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
    progress: Float,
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
    val p = progress.coerceIn(0f, 1.15f)
    val clampedP = progress.coerceIn(0f, 1f)

    val cutoutRect = remember(view) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            view.rootWindowInsets?.displayCutout?.boundingRects?.firstOrNull()
        } else null
    }

    val contentBlock: @Composable () -> Unit = {
        Column(
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp),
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

    SubcomposeLayout(modifier = Modifier.fillMaxSize()) { constraints ->
        val measurePlaceable = subcompose("measure", contentBlock).first()
            .measure(Constraints(maxWidth = constraints.maxWidth - with(density) { 48.dp.roundToPx() }))

        val targetW = measurePlaceable.width.toFloat()
        val targetH = measurePlaceable.height.toFloat()

        val fallbackSizePx = with(density) { 26.dp.toPx() }
        val startW = cutoutRect?.width()?.toFloat()?.coerceAtLeast(fallbackSizePx) ?: fallbackSizePx
        val startH = cutoutRect?.height()?.toFloat()?.coerceAtLeast(fallbackSizePx) ?: fallbackSizePx
        val startCenterX = cutoutRect?.exactCenterX() ?: (constraints.maxWidth / 2f)
        val startTopY = cutoutRect?.top?.toFloat() ?: with(density) { 12.dp.toPx() }
        val cutoutBottomY = cutoutRect?.bottom?.toFloat() ?: (startTopY + startH)

        val curW = lerp(startW, targetW, p).coerceAtLeast(1f)
        val curH = lerp(startH, targetH, p).coerceAtLeast(1f)
        val targetCenterX = constraints.maxWidth / 2f
        val curCenterX = lerp(startCenterX, targetCenterX, clampedP)
        val curX = (curCenterX - curW / 2f).roundToInt()

        val targetTopY = cutoutBottomY + with(density) { 8.dp.toPx() }
        val curY = lerp(startTopY, targetTopY, p).roundToInt()

        val startCornerPx = minOf(startW, startH) / 2f
        val targetCornerPx = with(density) { 24.dp.toPx() }
        val curCornerDp = with(density) { lerp(startCornerPx, targetCornerPx, clampedP).toDp() }

        val curBg = lerpColor(Color.Black, pillBg, (clampedP / 0.45f).coerceIn(0f, 1f))
        val borderAlpha = ((clampedP - 0.35f) / 0.65f).coerceIn(0f, 1f) * 0.25f
        val contentAlpha = ((clampedP - 0.30f) / 0.45f).coerceIn(0f, 1f)
        val contentScale = lerp(0.55f, 1f, ((clampedP - 0.20f) / 0.80f).coerceIn(0f, 1f))
        val outerAlpha = (clampedP / 0.12f).coerceIn(0f, 1f)

        val pillPlaceable = subcompose("pill") {
            Surface(
                modifier = Modifier
                    .graphicsLayer { alpha = outerAlpha }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick
                    ),
                shape = RoundedCornerShape(curCornerDp),
                color = curBg,
                border = if (borderAlpha > 0.01f) {
                    BorderStroke(1.dp, borderColor.copy(alpha = borderAlpha))
                } else null,
                shadowElevation = (10.dp * clampedP)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = contentAlpha
                            scaleX = contentScale
                            scaleY = contentScale
                        },
                    contentAlignment = Alignment.Center
                ) {
                    contentBlock()
                }
            }
        }.first().measure(
            Constraints.fixed(curW.roundToInt(), curH.roundToInt())
        )

        layout(constraints.maxWidth, constraints.maxHeight) {
            pillPlaceable.place(curX, curY)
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
