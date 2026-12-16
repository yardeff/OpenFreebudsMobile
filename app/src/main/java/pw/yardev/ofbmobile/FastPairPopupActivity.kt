package pw.yardev.ofbmobile

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pw.yardev.ofbmobile.bluetooth.ConnectionState
import pw.yardev.ofbmobile.ui.theme.OpenFreebudsMobileTheme

class FastPairPopupActivity : ComponentActivity() {

    companion object {
        const val EXTRA_OPEN_CONNECTED = "extra_open_connected"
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

        val manager = (application as OpenFreebudsApp).freeBudsManager

        setContent {
            OpenFreebudsMobileTheme {
                val connectionState by manager.connectionState.collectAsState()
                val batteryState by manager.batteryState.collectAsState()
                val deviceColor by manager.deviceColor.collectAsState()
                val deviceInfo by manager.deviceInfo.collectAsState()

                var visible by remember { mutableStateOf(false) }
                val scope = rememberCoroutineScope()

                fun dismissPopup() {
                    scope.launch {
                        visible = false
                        delay(240)
                        finish()
                        @Suppress("DEPRECATION")
                        overridePendingTransition(0, 0)
                    }
                }

                LaunchedEffect(Unit) {
                    visible = true
                    delay(4000)
                    dismissPopup()
                }

                LaunchedEffect(connectionState) {
                    if (connectionState is ConnectionState.Disconnected) {
                        dismissPopup()
                    }
                }

                val connectedName = (connectionState as? ConnectionState.Connected)?.deviceName
                val title = deviceInfo.modelName.ifBlank { connectedName ?: "HUAWEI FreeBuds" }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.32f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            dismissPopup()
                        },
                    contentAlignment = Alignment.BottomCenter
                ) {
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
                                    val launchIntent = Intent(this@FastPairPopupActivity, MainActivity::class.java).apply {
                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                        putExtra(EXTRA_OPEN_CONNECTED, true)
                                    }
                                    startActivity(launchIntent)
                                    finish()
                                    @Suppress("DEPRECATION")
                                    overridePendingTransition(0, 0)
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
                                        percentage = batteryState.leftLevel,
                                        isCharging = batteryState.leftCharging
                                    )
                                    FastPairBudColumn(
                                        modifier = Modifier.weight(1.35f),
                                        imageRes = deviceColor.caseRes,
                                        imageHeight = 104.dp,
                                        percentage = batteryState.caseLevel,
                                        isCharging = batteryState.caseCharging
                                    )
                                    FastPairBudColumn(
                                        modifier = Modifier.weight(1f),
                                        imageRes = deviceColor.rightRes,
                                        imageHeight = 82.dp,
                                        percentage = batteryState.rightLevel,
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
