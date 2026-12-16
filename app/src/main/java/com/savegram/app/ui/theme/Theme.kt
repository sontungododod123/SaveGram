package com.savegram.app.ui.theme

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.ThemeMode

private val Light = lightColorScheme(
    primary = Color(0xFF6C2BD9),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEDE4FF),
    onPrimaryContainer = Color(0xFF23005C),
    secondary = Color(0xFFD62872),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE0EC),
    onSecondaryContainer = Color(0xFF3E001F),
    tertiary = Color(0xFF059669),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD1FAE5),
    onTertiaryContainer = Color(0xFF022C22),
    error = Color(0xFFDC2626),
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF450A0A),
    background = Color(0xFFF7F6FB),
    onBackground = Color(0xFF171520),
    surface = Color(0xFFF7F6FB),
    onSurface = Color(0xFF171520),
    surfaceVariant = Color(0xFFE7E2F3),
    onSurfaceVariant = Color(0xFF565169),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF2EFFA),
    surfaceContainer = Color(0xFFEBE7F5),
    surfaceContainerHigh = Color(0xFFE3DEF0),
    surfaceContainerHighest = Color(0xFFDAD4EA),
    outline = Color(0xFF837D99),
    outlineVariant = Color(0xFFD5CFE6),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFC8A8FF),
    onPrimary = Color(0xFF37008F),
    primaryContainer = Color(0xFF4E1AB8),
    onPrimaryContainer = Color(0xFFEDE4FF),
    secondary = Color(0xFFFF8AB5),
    onSecondary = Color(0xFF5D002E),
    secondaryContainer = Color(0xFF880E4F),
    onSecondaryContainer = Color(0xFFFFE0EC),
    tertiary = Color(0xFF34D399),
    onTertiary = Color(0xFF003826),
    tertiaryContainer = Color(0xFF065F46),
    onTertiaryContainer = Color(0xFFD1FAE5),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2),
    background = Color(0xFF0E0D14),
    onBackground = Color(0xFFF1EEF8),
    surface = Color(0xFF0E0D14),
    onSurface = Color(0xFFF1EEF8),
    surfaceVariant = Color(0xFF2B273C),
    onSurfaceVariant = Color(0xFFB4AEC8),
    surfaceContainerLowest = Color(0xFF09080E),
    surfaceContainerLow = Color(0xFF161421),
    surfaceContainer = Color(0xFF1D1A2B),
    surfaceContainerHigh = Color(0xFF252236),
    surfaceContainerHighest = Color(0xFF2E2A42),
    outline = Color(0xFF7A7391),
    outlineVariant = Color(0xFF332E47),
)

val SaveGramTypography = Typography(
    headlineMedium = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium),
)

val SaveGramShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

object Brand {
    val gradientColors = listOf(Color(0xFF7C3AED), Color(0xFFDB2777))
    val gradient = Brush.linearGradient(gradientColors)

    fun platformColor(platform: Platform, dark: Boolean): Color = when (platform) {
        Platform.TIKTOK -> if (dark) Color(0xFFFF4D6D) else Color(0xFF161823)
        Platform.INSTAGRAM -> if (dark) Color(0xFFFF6B9D) else Color(0xFFE1306C)
        Platform.FACEBOOK -> if (dark) Color(0xFF60A5FA) else Color(0xFF1877F2)
    }

    fun successColor(dark: Boolean): Color = if (dark) Color(0xFF34D399) else Color(0xFF059669)
    fun warningColor(dark: Boolean): Color = if (dark) Color(0xFFFBBF24) else Color(0xFFD97706)
}

val ColorScheme.isDark: Boolean
    get() = surface.luminance() < 0.5f

@Composable
fun SaveGramTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colors = if (dark) Dark else Light
    val activity = LocalActivity.current
    val view = LocalView.current
    SideEffect {
        // The app theme may differ from the system's, so the bar icons have to follow the app.
        activity?.window?.let {
            WindowCompat.getInsetsController(it, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(
        colorScheme = colors,
        typography = SaveGramTypography,
        shapes = SaveGramShapes,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}
