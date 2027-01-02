package com.dpsmpx.dpcall.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF8DE1D1), onPrimary = Color(0xFF003731),
    primaryContainer = Color(0xFF154C4A), onPrimaryContainer = Color(0xFFB7F5E9),
    secondary = Color(0xFFB7D1DC), onSecondary = Color(0xFF20333F),
    secondaryContainer = Color(0xFF263D48), onSecondaryContainer = Color(0xFFDAEDF6),
    background = Color(0xFF10181E), onBackground = Color(0xFFE7EFF3),
    surface = Color(0xFF10181E), onSurface = Color(0xFFE7EFF3),
    surfaceContainerLowest = Color(0xFF0B1217), surfaceContainerLow = Color(0xFF172127),
    surfaceContainer = Color(0xFF1C2830), surfaceContainerHigh = Color(0xFF23333D),
    surfaceContainerHighest = Color(0xFF293942), surfaceVariant = Color(0xFF2C3B43),
    onSurfaceVariant = Color(0xFFB2C4CD), outlineVariant = Color(0xFF3B4D55),
    outline = Color(0xFF879CA5), surfaceTint = Color(0xFF8DE1D1)
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF00685F), onPrimary = Color.White,
    primaryContainer = Color(0xFFC5F3E9), onPrimaryContainer = Color(0xFF003932),
    secondary = Color(0xFF425F70), onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCEBF0), onSecondaryContainer = Color(0xFF143743),
    background = Color(0xFFF5F8F9), onBackground = Color(0xFF14232D),
    surface = Color(0xFFF5F8F9), onSurface = Color(0xFF14232D),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFECF2F4), surfaceContainerHigh = Color(0xFFF0F5F6),
    surfaceContainerHighest = Color(0xFFE6EFF1), surfaceVariant = Color(0xFFE3EBEE),
    onSurfaceVariant = Color(0xFF4A6069), outline = Color(0xFF687E86),
    outlineVariant = Color(0xFFC7D4D9), surfaceTint = Color(0xFF00685F)
)

@Composable
fun DPCallTheme(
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
        shapes = Shapes(
            extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(14.dp), large = RoundedCornerShape(18.dp),
            extraLarge = RoundedCornerShape(24.dp)
        ),
        content = content
    )
}
