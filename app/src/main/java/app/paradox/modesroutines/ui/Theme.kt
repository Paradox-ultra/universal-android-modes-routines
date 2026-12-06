package app.paradox.modesroutines.ui

import android.provider.Settings
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.paradox.modesroutines.ThemePref

/*
 * Design direction: "soft paper".
 * Warm off-white (light) / deep graphite (dark) neutrals, one calm periwinkle accent,
 * generous radii, low-contrast tonal surfaces instead of borders, and spring motion.
 */

private val Light = lightColorScheme(
    primary = Color(0xFF4F5FD6), onPrimary = Color.White,
    primaryContainer = Color(0xFFE4E7FC), onPrimaryContainer = Color(0xFF1E2766),
    secondary = Color(0xFF5E5C58), onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDEBE6), onSecondaryContainer = Color(0xFF26251F),
    tertiary = Color(0xFF3F7D5C), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFDCEFE3), onTertiaryContainer = Color(0xFF113321),
    background = Color(0xFFF5F3EF), onBackground = Color(0xFF1C1B19),
    surface = Color(0xFFF5F3EF), onSurface = Color(0xFF1C1B19),
    surfaceVariant = Color(0xFFEAE7E1), onSurfaceVariant = Color(0xFF6A6761),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFFBFAF8),
    surfaceContainer = Color(0xFFFFFFFF), surfaceContainerHigh = Color(0xFFF0EEEA),
    surfaceContainerHighest = Color(0xFFE8E5DF),
    outline = Color(0xFFD3CFC7), outlineVariant = Color(0xFFE6E2DB),
    error = Color(0xFFC4473F), onError = Color.White,
    errorContainer = Color(0xFFFBE7E4), onErrorContainer = Color(0xFF5A1612),
    inverseSurface = Color(0xFF2B2A27), inverseOnSurface = Color(0xFFF3F1EC),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFAEB8FF), onPrimary = Color(0xFF16205A),
    primaryContainer = Color(0xFF2A3266), onPrimaryContainer = Color(0xFFE0E4FF),
    secondary = Color(0xFFC8C5BE), onSecondary = Color(0xFF2A2925),
    secondaryContainer = Color(0xFF2A2A2D), onSecondaryContainer = Color(0xFFE6E3DD),
    tertiary = Color(0xFF93D3AE), onTertiary = Color(0xFF0E3320),
    tertiaryContainer = Color(0xFF1D3A2A), onTertiaryContainer = Color(0xFFCDEED9),
    background = Color(0xFF0F1012), onBackground = Color(0xFFEDEBE7),
    surface = Color(0xFF0F1012), onSurface = Color(0xFFEDEBE7),
    surfaceVariant = Color(0xFF24252A), onSurfaceVariant = Color(0xFFA2A1A6),
    surfaceContainerLowest = Color(0xFF0B0C0E), surfaceContainerLow = Color(0xFF141518),
    surfaceContainer = Color(0xFF18191D), surfaceContainerHigh = Color(0xFF202126),
    surfaceContainerHighest = Color(0xFF2A2B31),
    outline = Color(0xFF3C3D43), outlineVariant = Color(0xFF2A2B30),
    error = Color(0xFFFF9F96), onError = Color(0xFF4A0F0B),
    errorContainer = Color(0xFF3D1A18), onErrorContainer = Color(0xFFFFDAD5),
    inverseSurface = Color(0xFFEDEBE7), inverseOnSurface = Color(0xFF1C1B19),
)

private val AppTypography = Typography().let { t ->
    t.copy(
        displaySmall = t.displaySmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.8).sp),
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.8).sp),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        titleSmall = t.titleSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        bodyLarge = t.bodyLarge.copy(lineHeight = 24.sp, letterSpacing = 0.1.sp),
        bodyMedium = t.bodyMedium.copy(lineHeight = 21.sp, letterSpacing = 0.1.sp),
        bodySmall = t.bodySmall.copy(fontSize = 13.sp, lineHeight = 19.sp, letterSpacing = 0.1.sp),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp),
        labelMedium = t.labelMedium.copy(fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp),
        labelSmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp),
    )
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(34.dp),
)

/** Extra design tokens Material's scheme doesn't cover. */
@Immutable
data class Tokens(
    val isDark: Boolean,
    val cardShadow: Boolean,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val neutral: Color,
)

val LocalTokens = staticCompositionLocalOf { Tokens(false, true, Color(0xFF3F9D6B), Color(0xFFD39A3C), Color(0xFFD25B52), Color(0xFF8E8C88)) }

/** True when the user turned animations off in system settings (accessibility: reduced motion). */
val LocalReducedMotion = staticCompositionLocalOf { false }

object Motion {
    @Composable @ReadOnlyComposable
    fun <T> soft(): FiniteAnimationSpec<T> =
        if (LocalReducedMotion.current) snap() else spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)

    @Composable @ReadOnlyComposable
    fun <T> bouncy(): FiniteAnimationSpec<T> =
        if (LocalReducedMotion.current) snap() else spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium)
}

@Composable
fun AppTheme(pref: ThemePref, content: @Composable () -> Unit) {
    val dark = when (pref) { ThemePref.SYSTEM -> isSystemInDarkTheme(); ThemePref.DARK -> true; ThemePref.LIGHT -> false }
    val ctx = LocalContext.current
    val reduced = remember {
        runCatching { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    }
    val tokens = if (dark) Tokens(true, false, Color(0xFF7CCFA0), Color(0xFFE8B866), Color(0xFFFF8A80), Color(0xFF7D7C82))
    else Tokens(false, true, Color(0xFF3F9D6B), Color(0xFFD39A3C), Color(0xFFD25B52), Color(0xFF9A9893))
    CompositionLocalProvider(LocalTokens provides tokens, LocalReducedMotion provides reduced) {
        MaterialTheme(colorScheme = if (dark) Dark else Light, typography = AppTypography, shapes = AppShapes, content = content)
    }
}

/** Back-compat accessors used by status dots. */
object StatusColors {
    val success @Composable get() = LocalTokens.current.success
    val failed @Composable get() = LocalTokens.current.danger
    val partial @Composable get() = LocalTokens.current.warning
    val neutral @Composable get() = LocalTokens.current.neutral
}

/** Soft pastel palette for modes; readable as tints in both themes. */
val ModePalette = listOf(0xFF7E8BEA, 0xFF5DB2A6, 0xFF9C9FA8, 0xFFE38C6A, 0xFF6AA6E6, 0xFF86BC73, 0xFFC08FDD, 0xFFE2B45E)
