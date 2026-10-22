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
import app.dhaal.R
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation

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

// ---- Future: the 26th-century look (deep space, neon, glass) --------------------------------

object Neon {
    val Cyan = Color(0xFF00F0FF)
    val Violet = Color(0xFFB14BFF)
    val Magenta = Color(0xFFFF3DCB)
    val Amber = Color(0xFFFFC857)
    val Space = Color(0xFF05060F)
    val Glass = Color(0xFF0D1230)
}

private val FutureScheme = darkColorScheme(
    primary = Neon.Cyan, onPrimary = Color(0xFF00181C), primaryContainer = Color(0xFF00363D), onPrimaryContainer = Color(0xFF9DF7FF),
    secondary = Neon.Violet, onSecondary = Color(0xFF1E0033), secondaryContainer = Color(0xFF3A1460), onSecondaryContainer = Color(0xFFEBD4FF),
    tertiary = Neon.Magenta, onTertiary = Color(0xFF2E0020), tertiaryContainer = Color(0xFF5C0F45), onTertiaryContainer = Color(0xFFFFD6EF),
    background = Neon.Space, onBackground = Color(0xFFE6F1FF),
    surface = Neon.Space, onSurface = Color(0xFFE6F1FF), onSurfaceVariant = Color(0xFF8EA3C7),
    surfaceContainerLowest = Color(0xFF03040A), surfaceContainerLow = Color(0xFF080B1A), surfaceContainer = Color(0xFF0B0F24),
    surfaceContainerHigh = Color(0xFF111735), surfaceContainerHighest = Color(0xFF171F45),
    outline = Color(0xFF2A3A6B), outlineVariant = Color(0xFF1C2850), error = Color(0xFFFF5370),
)

private val Orbitron = FontFamily(
    Font(R.font.orbitron, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.orbitron, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
    Font(R.font.orbitron, FontWeight.Black, variationSettings = FontVariation.Settings(FontVariation.weight(900))),
)
private val Exo = FontFamily(
    Font(R.font.exo2, FontWeight.Light, variationSettings = FontVariation.Settings(FontVariation.weight(300))),
    Font(R.font.exo2, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.exo2, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.exo2, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.exo2, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

/** Orbitron for headings and labels, Exo 2 for reading. */
private val FutureType = Typography().run {
    fun TextStyle.display(w: FontWeight = FontWeight.Bold, ls: Float = 0.06f) = copy(fontFamily = Orbitron, fontWeight = w, letterSpacing = (ls * fontSize.value).sp)
    fun TextStyle.body() = copy(fontFamily = Exo)
    copy(
        displayLarge = displayLarge.display(FontWeight.Black), displayMedium = displayMedium.display(FontWeight.Black), displaySmall = displaySmall.display(FontWeight.Black, 0.02f),
        headlineLarge = headlineLarge.display(), headlineMedium = headlineMedium.display(), headlineSmall = headlineSmall.display(),
        titleLarge = titleLarge.display(), titleMedium = titleMedium.display(FontWeight.Medium, 0.04f), titleSmall = titleSmall.display(FontWeight.Medium, 0.08f),
        labelLarge = labelLarge.display(FontWeight.Medium, 0.08f), labelMedium = labelMedium.display(FontWeight.Medium, 0.1f), labelSmall = labelSmall.display(FontWeight.Medium, 0.12f),
        bodyLarge = bodyLarge.body(), bodyMedium = bodyMedium.body(), bodySmall = bodySmall.body(),
    )
}

/** True while the Future look is on, so screens can add their neon extras. */
val LocalFuture = staticCompositionLocalOf { false }

@Composable
fun DhaalTheme(mode: ThemeMode, private: Boolean, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.Future, ThemeMode.Dark -> true
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
    }
    val ctx = LocalContext.current
    val future = mode == ThemeMode.Future
    val scheme: ColorScheme = when {
        private -> PrivateScheme
        future -> FutureScheme
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> DarkBrand
        else -> LightBrand
    }
    CompositionLocalProvider(LocalFuture provides (future && !private)) {
        MaterialTheme(colorScheme = scheme, typography = if (future) FutureType else DhaalType, content = content)
    }
}
