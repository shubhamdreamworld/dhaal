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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf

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

/**
 * One type scale for every screen (Material 3 sizes): tight, heavy display and headline
 * styles for the few big moments, semibold titles, regular body, medium labels.
 */
private val DhaalType = Typography().run {
    copy(
        displaySmall = displaySmall.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp),
        headlineLarge = headlineLarge.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.75).sp),
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.25).sp),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = titleSmall.copy(fontWeight = FontWeight.SemiBold),
        bodyLarge = bodyLarge.copy(lineHeight = 24.sp),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold),
        labelMedium = labelMedium.copy(fontWeight = FontWeight.Medium),
    )
}

/** AMOLED black: the same look with pure-black backgrounds (Settings → Appearance). */
private fun ColorScheme.amoled() = copy(
    background = Color.Black, surface = Color.Black,
    surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF07080B),
    surfaceContainer = Color(0xFF0D0F14), surfaceContainerHigh = Color(0xFF14171E), surfaceContainerHighest = Color(0xFF1C2029),
)

// ---- Nova: the default look. Clean dark, one glowing accent (Brave-like calm, futuristic light) ----

object Nova {
    /** The one accent: electric violet. */
    val Accent = Color(0xFF8B7CFF)
    val AccentSoft = Color(0xFFB6ADFF)
    val Bg = Color(0xFF0B0D12)
    val Green = Color(0xFF3DDC97)
}

private val NovaScheme = darkColorScheme(
    primary = Nova.Accent, onPrimary = Color(0xFF14102E), primaryContainer = Color(0xFF2A2456), onPrimaryContainer = Color(0xFFE2DDFF),
    secondary = Nova.AccentSoft, onSecondary = Color(0xFF1C1640), secondaryContainer = Color(0xFF262236), onSecondaryContainer = Color(0xFFE2DDFF),
    tertiary = Color(0xFF6FD3FF), onTertiary = Color(0xFF00283A),
    background = Nova.Bg, onBackground = Color(0xFFE9EBF1),
    surface = Nova.Bg, onSurface = Color(0xFFE9EBF1), onSurfaceVariant = Color(0xFF9AA2B1),
    surfaceContainerLowest = Color(0xFF07080C), surfaceContainerLow = Color(0xFF101319), surfaceContainer = Color(0xFF13161D),
    surfaceContainerHigh = Color(0xFF1A1E27), surfaceContainerHighest = Color(0xFF222733),
    outline = Color(0xFF3A4152), outlineVariant = Color(0xFF242A36), error = Color(0xFFFF6B7A),
)

/** True while the Nova look is on, so screens can use its layout. */
val LocalNova = staticCompositionLocalOf { false }

@Composable
fun DhaalTheme(mode: ThemeMode, private: Boolean, amoled: Boolean = false, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.Future, ThemeMode.Dark -> true
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
    }
    val ctx = LocalContext.current
    val future = mode == ThemeMode.Future
    val base: ColorScheme = when {
        private -> PrivateScheme
        future -> NovaScheme
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> DarkBrand
        else -> LightBrand
    }
    val scheme = if (amoled && dark && !private) base.amoled() else base
    CompositionLocalProvider(LocalNova provides (future && !private)) {
        MaterialTheme(colorScheme = scheme, typography = DhaalType, content = content)
    }
}
