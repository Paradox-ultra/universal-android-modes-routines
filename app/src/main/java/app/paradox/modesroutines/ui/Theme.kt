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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.paradox.modesroutines.ThemePref

/*
 * Visual system: calm grouped lists on a plain background, one blue accent, no shadows or gradients.
 * Dark is true black for OLED; depth comes only from #101010 / #171717 surfaces and #292929 dividers.
 */

private val Light = lightColorScheme(
    primary = Color(0xFF1A5FC4), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE8FB), onPrimaryContainer = Color(0xFF0B3574),
    secondary = Color(0xFF55585E), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE4E6EA), onSecondaryContainer = Color(0xFF1C1D20),
    tertiary = Color(0xFF1A5FC4), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFDCE8FB), onTertiaryContainer = Color(0xFF0B3574),
    background = Color(0xFFF3F4F6), onBackground = Color(0xFF111214),
    surface = Color(0xFFF3F4F6), onSurface = Color(0xFF111214),
    surfaceVariant = Color(0xFFE4E6EA), onSurfaceVariant = Color(0xFF575B62),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFE8EAED),
    surfaceTint = Color(0xFF1A5FC4),
    outline = Color(0xFF8A8E95), outlineVariant = Color(0xFFDDDFE3),
    error = Color(0xFFB3302A), onError = Color.White, errorContainer = Color(0xFFFBE5E3), onErrorContainer = Color(0xFF5A1612),
    inverseSurface = Color(0xFF2A2C30), inverseOnSurface = Color(0xFFF3F4F6),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF78ABF5), onPrimary = Color(0xFF00224F),
    primaryContainer = Color(0xFF16305A), onPrimaryContainer = Color(0xFFD5E4FC),
    secondary = Color(0xFFB5B5B5), onSecondary = Color.Black,
    secondaryContainer = Color(0xFF292929), onSecondaryContainer = Color.White,
    tertiary = Color(0xFF78ABF5), onTertiary = Color(0xFF00224F),
    tertiaryContainer = Color(0xFF16305A), onTertiaryContainer = Color(0xFFD5E4FC),
    background = Color.Black, onBackground = Color.White,
    surface = Color.Black, onSurface = Color.White,
    surfaceVariant = Color(0xFF171717), onSurfaceVariant = Color(0xFFB5B5B5),
    surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF101010), surfaceContainer = Color(0xFF101010),
    surfaceContainerHigh = Color(0xFF171717), surfaceContainerHighest = Color(0xFF292929),
    surfaceTint = Color(0xFF78ABF5),
    outline = Color(0xFF777777), outlineVariant = Color(0xFF292929),
    error = Color(0xFFF28B82), onError = Color(0xFF4A0F0B), errorContainer = Color(0xFF3A1614), onErrorContainer = Color(0xFFFFDAD5),
    inverseSurface = Color(0xFF292929), inverseOnSurface = Color.White, inversePrimary = Color(0xFF78ABF5),
)

private val AppTypography = Typography().let { t ->
    t.copy(
        headlineMedium = t.headlineMedium.copy(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Medium),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Medium),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Medium),
        titleMedium = t.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
        titleSmall = t.titleSmall.copy(fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
        bodyLarge = t.bodyLarge.copy(letterSpacing = 0.sp),
        bodyMedium = t.bodyMedium.copy(letterSpacing = 0.sp),
        bodySmall = t.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.sp),
        labelSmall = t.labelSmall.copy(fontSize = 12.sp, letterSpacing = 0.sp),
    )
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(24.dp),
)

/** Semantic colours Material's scheme doesn't cover. Always paired with text or an icon. */
@Immutable
data class Tokens(val isDark: Boolean, val success: Color, val warning: Color, val danger: Color, val neutral: Color)

private val LightTokens = Tokens(false, Color(0xFF2B7A4B), Color(0xFF8F5B00), Color(0xFFB3302A), Color(0xFF63676E))
private val DarkTokens = Tokens(true, Color(0xFF7CC79B), Color(0xFFE0B263), Color(0xFFF28B82), Color(0xFFB5B5B5))

val LocalTokens = staticCompositionLocalOf { LightTokens }

/** True when the user turned animations off in system settings (accessibility: reduced motion). */
val LocalReducedMotion = staticCompositionLocalOf { false }

object Motion {
    @Composable @ReadOnlyComposable
    fun <T> soft(): FiniteAnimationSpec<T> =
        if (LocalReducedMotion.current) snap() else spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow)
}

@Composable
fun AppTheme(pref: ThemePref, content: @Composable () -> Unit) {
    val dark = when (pref) { ThemePref.SYSTEM -> isSystemInDarkTheme(); ThemePref.DARK -> true; ThemePref.LIGHT -> false }
    val ctx = LocalContext.current
    val reduced = remember {
        runCatching { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    }
    CompositionLocalProvider(LocalTokens provides if (dark) DarkTokens else LightTokens, LocalReducedMotion provides reduced) {
        MaterialTheme(colorScheme = if (dark) Dark else Light, typography = AppTypography, shapes = AppShapes, content = content)
    }
}

/** Muted mode colours. Modes created earlier keep the colour they were saved with. */
val ModePalette = listOf(0xFF4A80D9, 0xFF3F958A, 0xFF7C828C, 0xFFB96A47, 0xFF3E8BC2, 0xFF5F9450, 0xFFB05F75, 0xFFA87F2E)
