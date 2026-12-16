package pw.yardev.ofbmobile.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = OfbAzureDark,
    onPrimary = OfbOnAzureDark,
    primaryContainer = OfbAzureContainerDark,
    onPrimaryContainer = OfbOnAzureContainerDark,
    secondary = Color(0xFF9BB1CC),
    onSecondary = Color(0xFF102033),
    secondaryContainer = Color(0xFF232D3B),
    onSecondaryContainer = Color(0xFFD6E3F4),
    tertiary = Color(0xFF34D399),
    background = OfbBgDark,
    onBackground = OfbOnSurfaceDark,
    surface = OfbBgDark,
    onSurface = OfbOnSurfaceDark,
    surfaceVariant = OfbSurfaceHighDark,
    onSurfaceVariant = OfbOnSurfaceVariantDark,
    surfaceContainerLowest = OfbBgDark,
    surfaceContainerLow = OfbSurfaceLowDark,
    surfaceContainer = OfbSurfaceDark,
    surfaceContainerHigh = OfbSurfaceHighDark,
    surfaceContainerHighest = OfbSurfaceHighestDark,
    outlineVariant = OfbOutlineVariantDark
)

private val LightColorScheme = lightColorScheme(
    primary = OfbAzureLight,
    onPrimary = Color.White,
    primaryContainer = OfbAzureContainerLight,
    onPrimaryContainer = OfbOnAzureContainerLight,
    secondary = Color(0xFF3B5370),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDFE8F4),
    onSecondaryContainer = Color(0xFF18283B),
    tertiary = Color(0xFF10B981),
    background = OfbBgLight,
    onBackground = OfbOnSurfaceLight,
    surface = OfbBgLight,
    onSurface = OfbOnSurfaceLight,
    surfaceVariant = OfbSurfaceHighLight,
    onSurfaceVariant = OfbOnSurfaceVariantLight,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = OfbSurfaceLowLight,
    surfaceContainer = OfbSurfaceLight,
    surfaceContainerHigh = OfbSurfaceHighLight,
    surfaceContainerHighest = OfbSurfaceHighestLight,
    outlineVariant = OfbOutlineVariantLight
)

@Composable
fun OpenFreebudsMobileTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
