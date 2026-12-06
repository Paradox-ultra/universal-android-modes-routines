package app.paradox.modesroutines.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.paradox.modesroutines.ThemePref

private val Accent = Color(0xFF9DB4FF)
private val AccentDark = Color(0xFF3D5AB8)

private val Dark = darkColorScheme(
    primary = Accent, onPrimary = Color(0xFF0B0B0C), primaryContainer = Color(0xFF232838), onPrimaryContainer = Color(0xFFDCE3FF),
    secondary = Color(0xFFB9B9BE), onSecondary = Color(0xFF0B0B0C), secondaryContainer = Color(0xFF26262A), onSecondaryContainer = Color(0xFFE6E6E9),
    background = Color(0xFF0B0B0C), onBackground = Color(0xFFF2F2F0),
    surface = Color(0xFF0B0B0C), onSurface = Color(0xFFF2F2F0),
    surfaceVariant = Color(0xFF1A1A1D), onSurfaceVariant = Color(0xFFA9A9AF),
    surfaceContainerLowest = Color(0xFF080809), surfaceContainerLow = Color(0xFF131315), surfaceContainer = Color(0xFF161618),
    surfaceContainerHigh = Color(0xFF1C1C1F), surfaceContainerHighest = Color(0xFF242428),
    outline = Color(0xFF3A3A3F), outlineVariant = Color(0xFF26262A),
    error = Color(0xFFFF8A80), errorContainer = Color(0xFF3B1715), onErrorContainer = Color(0xFFFFDAD6),
    tertiary = Color(0xFF9FD3A8), tertiaryContainer = Color(0xFF1C2B1F), onTertiaryContainer = Color(0xFFCDEFD2),
)

private val Light = lightColorScheme(
    primary = AccentDark, onPrimary = Color.White, primaryContainer = Color(0xFFE3E8FB), onPrimaryContainer = Color(0xFF1B2A63),
    secondary = Color(0xFF55555B), secondaryContainer = Color(0xFFEDEDEB), onSecondaryContainer = Color(0xFF1B1B1D),
    background = Color(0xFFF7F7F5), onBackground = Color(0xFF111113),
    surface = Color(0xFFF7F7F5), onSurface = Color(0xFF111113),
    surfaceVariant = Color(0xFFEDEDEA), onSurfaceVariant = Color(0xFF5E5E64),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFFFFFF), surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF1F1EF), surfaceContainerHighest = Color(0xFFEAEAE7),
    outline = Color(0xFFCFCFCB), outlineVariant = Color(0xFFE3E3E0),
    error = Color(0xFFB3261E), errorContainer = Color(0xFFFBE4E1), onErrorContainer = Color(0xFF410E0B),
    tertiary = Color(0xFF2F6B3A), tertiaryContainer = Color(0xFFDDF0DF), onTertiaryContainer = Color(0xFF0D2712),
)

private val AppTypography = Typography().let { t ->
    t.copy(
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.Medium),
        labelSmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.8.sp),
    )
}

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(26.dp),
)

@Composable
fun AppTheme(pref: ThemePref, content: @Composable () -> Unit) {
    val dark = when (pref) { ThemePref.SYSTEM -> isSystemInDarkTheme(); ThemePref.DARK -> true; ThemePref.LIGHT -> false }
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = AppTypography, shapes = AppShapes, content = content)
}

object StatusColors {
    val success = Color(0xFF5FB97A)
    val failed = Color(0xFFE5675E)
    val partial = Color(0xFFE0A74F)
    val neutral = Color(0xFF8E8E93)
}
