package app.illuc.android.ui.theme

import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.illuc.android.data.model.ThemePreference

// Shared design tokens from docs/design.md
object IllucPalette {
    val LightCanvas = Color(0xFFF5F7F6)
    val LightSurface = Color(0xFFFFFFFF)
    val LightPrimaryText = Color(0xFF132F30)
    val LightSecondaryText = Color(0xFF516769)
    val LightDivider = Color(0xFFDCE6E4)
    val LightAction = Color(0xFF006D65)
    val LightOnAction = Color(0xFFFFFFFF)
    val LightSelected = Color(0xFFD7F3ED)
    val LightSunset = Color(0xFFF9A765)
    val LightError = Color(0xFFB42332)
    val LightErrorContainer = Color(0xFFFDECEF)

    val DarkCanvas = Color(0xFF101B1B)
    val DarkSurface = Color(0xFF192827)
    val DarkPrimaryText = Color(0xFFEFF8F6)
    val DarkSecondaryText = Color(0xFFABC0BE)
    val DarkDivider = Color(0xFF324745)
    val DarkAction = Color(0xFF81E5D5)
    val DarkOnAction = Color(0xFF092F2D)
    val DarkSelected = Color(0xFF1F4945)
    val DarkSunset = Color(0xFFFFB47A)
    val DarkError = Color(0xFFFFB4B9)
    val DarkErrorContainer = Color(0xFF4B1820)
}

@Immutable
data class IllucExtendedColors(
    val canvas: Color,
    val surface: Color,
    val primaryText: Color,
    val secondaryText: Color,
    val divider: Color,
    val action: Color,
    val onAction: Color,
    val selected: Color,
    val sunsetAccent: Color,
    val error: Color,
    val errorContainer: Color,
    val glassSurface: Color,
    val glassBorder: Color,
    val isDark: Boolean,
)

private val LightExtendedColors = IllucExtendedColors(
    canvas = IllucPalette.LightCanvas,
    surface = IllucPalette.LightSurface,
    primaryText = IllucPalette.LightPrimaryText,
    secondaryText = IllucPalette.LightSecondaryText,
    divider = IllucPalette.LightDivider,
    action = IllucPalette.LightAction,
    onAction = IllucPalette.LightOnAction,
    selected = IllucPalette.LightSelected,
    sunsetAccent = IllucPalette.LightSunset,
    error = IllucPalette.LightError,
    errorContainer = IllucPalette.LightErrorContainer,
    glassSurface = IllucPalette.LightSurface.copy(alpha = 0.85f),
    glassBorder = Color.White.copy(alpha = 0.72f),
    isDark = false,
)

private val DarkExtendedColors = IllucExtendedColors(
    canvas = IllucPalette.DarkCanvas,
    surface = IllucPalette.DarkSurface,
    primaryText = IllucPalette.DarkPrimaryText,
    secondaryText = IllucPalette.DarkSecondaryText,
    divider = IllucPalette.DarkDivider,
    action = IllucPalette.DarkAction,
    onAction = IllucPalette.DarkOnAction,
    selected = IllucPalette.DarkSelected,
    sunsetAccent = IllucPalette.DarkSunset,
    error = IllucPalette.DarkError,
    errorContainer = IllucPalette.DarkErrorContainer,
    glassSurface = IllucPalette.DarkSurface.copy(alpha = 0.85f),
    glassBorder = Color.White.copy(alpha = 0.16f),
    isDark = true,
)

private val IllucLightColorScheme = lightColorScheme(
    primary = IllucPalette.LightAction,
    onPrimary = IllucPalette.LightOnAction,
    primaryContainer = IllucPalette.LightSelected,
    onPrimaryContainer = IllucPalette.LightPrimaryText,
    secondary = IllucPalette.LightSecondaryText,
    onSecondary = Color.White,
    secondaryContainer = IllucPalette.LightSelected,
    onSecondaryContainer = IllucPalette.LightPrimaryText,
    tertiary = IllucPalette.LightSunset,
    onTertiary = IllucPalette.LightPrimaryText,
    background = IllucPalette.LightCanvas,
    onBackground = IllucPalette.LightPrimaryText,
    surface = IllucPalette.LightSurface,
    onSurface = IllucPalette.LightPrimaryText,
    surfaceVariant = IllucPalette.LightCanvas,
    onSurfaceVariant = IllucPalette.LightSecondaryText,
    surfaceContainerLowest = IllucPalette.LightSurface,
    surfaceContainerLow = IllucPalette.LightSurface,
    surfaceContainer = IllucPalette.LightSurface,
    surfaceContainerHigh = Color(0xFFEBF1EF),
    surfaceContainerHighest = Color(0xFFE3ECEA),
    outline = IllucPalette.LightSecondaryText,
    outlineVariant = IllucPalette.LightDivider,
    error = IllucPalette.LightError,
    onError = Color.White,
    errorContainer = IllucPalette.LightErrorContainer,
    onErrorContainer = IllucPalette.LightError,
)

private val IllucDarkColorScheme = darkColorScheme(
    primary = IllucPalette.DarkAction,
    onPrimary = IllucPalette.DarkOnAction,
    primaryContainer = IllucPalette.DarkSelected,
    onPrimaryContainer = IllucPalette.DarkPrimaryText,
    secondary = IllucPalette.DarkSecondaryText,
    onSecondary = IllucPalette.DarkCanvas,
    secondaryContainer = IllucPalette.DarkSelected,
    onSecondaryContainer = IllucPalette.DarkPrimaryText,
    tertiary = IllucPalette.DarkSunset,
    onTertiary = IllucPalette.DarkCanvas,
    background = IllucPalette.DarkCanvas,
    onBackground = IllucPalette.DarkPrimaryText,
    surface = IllucPalette.DarkSurface,
    onSurface = IllucPalette.DarkPrimaryText,
    surfaceVariant = IllucPalette.DarkCanvas,
    onSurfaceVariant = IllucPalette.DarkSecondaryText,
    surfaceContainerLowest = IllucPalette.DarkCanvas,
    surfaceContainerLow = IllucPalette.DarkSurface,
    surfaceContainer = IllucPalette.DarkSurface,
    surfaceContainerHigh = Color(0xFF213433),
    surfaceContainerHighest = Color(0xFF29403E),
    outline = IllucPalette.DarkSecondaryText,
    outlineVariant = IllucPalette.DarkDivider,
    error = IllucPalette.DarkError,
    onError = IllucPalette.DarkCanvas,
    errorContainer = IllucPalette.DarkErrorContainer,
    onErrorContainer = IllucPalette.DarkError,
)

val IllucTypography = Typography(
    // 32/38 Bold for page titles
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.5).sp,
    ),
    // 22/28 SemiBold for sections
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
    ),
    // 16/24 for body
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    // 14/20 Medium for controls
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    // 13/18 for metadata
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
)

val TabularTimeStyle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = FontWeight.SemiBold,
    fontSize = 14.sp,
    lineHeight = 20.sp,
    fontFeatureSettings = "tnum",
)

val IllucShapes = Shapes(
    small = RoundedCornerShape(12.dp), // Fields
    medium = RoundedCornerShape(16.dp), // Buttons
    large = RoundedCornerShape(24.dp), // Large surfaces
    extraLarge = RoundedCornerShape(28.dp),
)

val LocalIllucColors = staticCompositionLocalOf { LightExtendedColors }
val LocalReduceTransparency = staticCompositionLocalOf { false }
val LocalReducedMotion = staticCompositionLocalOf { false }

@Composable
fun IllucTheme(
    themePreference: ThemePreference = ThemePreference.SYSTEM,
    reduceTransparency: Boolean = false,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themePreference) {
        ThemePreference.SYSTEM -> systemDark
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }

    val context = LocalContext.current
    val reducedMotion = remember(context) {
        try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        } catch (_: Exception) {
            false
        }
    }

    val extended = if (useDark) DarkExtendedColors else LightExtendedColors
    val scheme = if (useDark) IllucDarkColorScheme else IllucLightColorScheme

    CompositionLocalProvider(
        LocalIllucColors provides extended,
        LocalReduceTransparency provides reduceTransparency,
        LocalReducedMotion provides reducedMotion,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = IllucTypography,
            shapes = IllucShapes,
            content = content,
        )
    }
}
