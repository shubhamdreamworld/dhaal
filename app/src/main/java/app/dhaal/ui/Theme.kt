package app.dhaal.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.dhaal.data.ThemeMode

/** Brand: deep teal + shield gold (from the icon). */
private val Teal = Color(0xFF0E7C66)
private val Gold = Color(0xFFF5C451)

private val DarkBrand = darkColorScheme(
    primary = Color(0xFF6FD9BD), onPrimary = Color(0xFF00382D), primaryContainer = Color(0xFF0B5143), onPrimaryContainer = Color(0xFFA2F2D8),
    secondary = Gold, onSecondary = Color(0xFF3F2E00), tertiary = Color(0xFFFFB4A8),
    background = Color(0xFF0F1115), surface = Color(0xFF0F1115),
    surfaceContainerLow = Color(0xFF15181D), surfaceContainer = Color(0xFF1A1E24), surfaceContainerHigh = Color(0xFF22272E), surfaceContainerHighest = Color(0xFF2B3139),
)

private val LightBrand = lightColorScheme(
    primary = Teal, primaryContainer = Color(0xFFA2F2D8), onPrimaryContainer = Color(0xFF002019),
    secondary = Color(0xFF7A5900), tertiary = Color(0xFFB3261E),
)

/** Private tabs: a dark violet look so it's always obvious you're private. */
private val PrivateScheme = darkColorScheme(
    primary = Color(0xFFD0BCFF), onPrimary = Color(0xFF381E72), primaryContainer = Color(0xFF4F378B), onPrimaryContainer = Color(0xFFEADDFF),
    secondary = Color(0xFFCCC2DC), background = Color(0xFF1B1430), surface = Color(0xFF1B1430),
    surfaceContainerLow = Color(0xFF211839), surfaceContainer = Color(0xFF261C42), surfaceContainerHigh = Color(0xFF2E2350), surfaceContainerHighest = Color(0xFF382B5E),
    onSurface = Color(0xFFEDE5FF), onSurfaceVariant = Color(0xFFCBC0E6),
)

private val DhaalType = Typography().run {
    copy(
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun DhaalTheme(mode: ThemeMode, private: Boolean, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val ctx = LocalContext.current
    val scheme: ColorScheme = when {
        private -> PrivateScheme
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> DarkBrand
        else -> LightBrand
    }
    MaterialTheme(colorScheme = scheme, typography = DhaalType, content = content)
}
