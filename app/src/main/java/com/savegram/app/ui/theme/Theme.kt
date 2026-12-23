package com.savegram.app.ui.theme

import android.content.Context
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.savegram.app.domain.model.Accent
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.ThemeMode

/** White and black behind the pictures, so that nothing tints them. Colour is kept for what was found and for the one next step. */
private val Light = lightColorScheme(
    primary = Color(0xFF5B2BE0),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE9E2FF),
    onPrimaryContainer = Color(0xFF1E0061),
    inversePrimary = Color(0xFFBCA5FF),
    secondary = Color(0xFF14121B),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEFEDF3),
    onSecondaryContainer = Color(0xFF14121B),
    tertiary = Color(0xFFB93F0A),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFF7A45),
    onTertiaryContainer = Color(0xFF2B0D00),
    error = Color(0xFFC4201C),
    onError = Color.White,
    errorContainer = Color(0xFFFFE5E2),
    onErrorContainer = Color(0xFF450A0A),
    background = Color.White,
    onBackground = Color(0xFF14121B),
    surface = Color.White,
    onSurface = Color(0xFF14121B),
    surfaceVariant = Color(0xFFEFEDF3),
    onSurfaceVariant = Color(0xFF5F5A6C),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF7F6F9),
    surfaceContainer = Color(0xFFF2F0F5),
    surfaceContainerHigh = Color(0xFFEBE8F0),
    surfaceContainerHighest = Color(0xFFE1DDE8),
    inverseSurface = Color(0xFF14121B),
    inverseOnSurface = Color.White,
    outline = Color(0xFF7C768B),
    outlineVariant = Color(0xFFE1DDE8),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFBCA5FF),
    onPrimary = Color(0xFF22006B),
    primaryContainer = Color(0xFF3B1A9E),
    onPrimaryContainer = Color(0xFFEAE3FF),
    inversePrimary = Color(0xFF5B2BE0),
    secondary = Color(0xFFF4F1FA),
    onSecondary = Color(0xFF14121B),
    secondaryContainer = Color(0xFF25232C),
    onSecondaryContainer = Color(0xFFF4F1FA),
    tertiary = Color(0xFFFF9A70),
    onTertiary = Color(0xFF2B0D00),
    tertiaryContainer = Color(0xFFFF7A45),
    onTertiaryContainer = Color(0xFF2B0D00),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF4A1512),
    onErrorContainer = Color(0xFFFFE5E2),
    background = Color.Black,
    onBackground = Color(0xFFF4F1FA),
    surface = Color.Black,
    onSurface = Color(0xFFF4F1FA),
    surfaceVariant = Color(0xFF25232C),
    onSurfaceVariant = Color(0xFFB0AABF),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF131217),
    surfaceContainer = Color(0xFF1A191F),
    surfaceContainerHigh = Color(0xFF25232C),
    surfaceContainerHighest = Color(0xFF312F3A),
    inverseSurface = Color(0xFFF4F1FA),
    inverseOnSurface = Color(0xFF14121B),
    outline = Color(0xFF7F798E),
    outlineVariant = Color(0xFF312F3A),
)

/** Lines are high enough for stacked Vietnamese accents. */
val SaveGramTypography = Typography(
    displaySmall = TextStyle(fontSize = 34.sp, lineHeight = 42.sp, fontWeight = FontWeight.Black, letterSpacing = (-1).sp),
    headlineMedium = TextStyle(fontSize = 30.sp, lineHeight = 38.sp, fontWeight = FontWeight.Black, letterSpacing = (-0.8).sp),
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 31.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium),
)

/** Pictures are cut almost square like prints, whatever can be pressed is round, sheets lie in between. */
val SaveGramShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** A coloured block with white text. The two other colours show at the edges of the mark on it. */
data class Field(val base: Color, val first: Color, val second: Color) {
    /** For what lies on the block and can be used. Darker, as white words on a lighter colour could not be read; on black there is only lighter. */
    val quiet: Color get() = (if (base.luminance() < 0.02f) Color.White else Color.Black).copy(alpha = 0.2f).compositeOver(base)
}

/** What an accent changes in the colours of the app. */
private class Tones(val primary: Color, val onPrimary: Color, val container: Color, val onContainer: Color) {
    fun on(scheme: ColorScheme, other: Tones) = scheme.copy(
        primary = primary, onPrimary = onPrimary, primaryContainer = container, onPrimaryContainer = onContainer, inversePrimary = other.primary,
    )
}

private class Look(val field: Field, val light: Tones, val dark: Tones) {
    constructor(base: Long, first: Long, second: Long, soft: Long, onSoft: Long, bright: Long, onBright: Long, deep: Long, onDeep: Long) : this(
        Field(Color(base), Color(first), Color(second)), Tones(Color(base), Color.White, Color(soft), Color(onSoft)),
        Tones(Color(bright), Color(onBright), Color(deep), Color(onDeep)),
    )
}

/** Every pair of colours that carries words was checked for a contrast of at least 4.5, see ThemeTest. */
private val LOOKS = mapOf(
    Accent.VIOLET to Look(0xFF5B2BE0, 0xFFFF4D8D, 0xFFFF7A45, 0xFFE9E2FF, 0xFF1E0061, 0xFFBCA5FF, 0xFF22006B, 0xFF3B1A9E, 0xFFEAE3FF),
    Accent.LAGOON to Look(0xFF006C72, 0xFFFFC53D, 0xFFFF6B5E, 0xFFC9F3F2, 0xFF002022, 0xFF5FD8DC, 0xFF00373A, 0xFF00494D, 0xFFCFF6F6),
    Accent.FOREST to Look(0xFF1A7035, 0xFFFFD23F, 0xFF5CE1E6, 0xFFD3F5D6, 0xFF00210B, 0xFF83DA93, 0xFF00391A, 0xFF0B5127, 0xFFD7F7DA),
    Accent.EMBER to Look(0xFFB3400B, 0xFFFFD23F, 0xFF8FE3FF, 0xFFFFE0D2, 0xFF380D00, 0xFFFFB596, 0xFF561F00, 0xFF7A2C06, 0xFFFFE3D8),
    Accent.PLUM to Look(0xFF8E1F86, 0xFFFFA23F, 0xFF4DD7FF, 0xFFFFD9F7, 0xFF37003A, 0xFFFFABF1, 0xFF560054, 0xFF731A6E, 0xFFFFDCF8),
    Accent.NIGHT to Look(0xFF26307F, 0xFF4DD7FF, 0xFFFF5C8A, 0xFFDEE1FF, 0xFF00105B, 0xFFBAC3FF, 0xFF0D1A68, 0xFF2C3585, 0xFFE0E3FF),
)

/** The app's own block in the chosen colour. */
val LocalOwnField = staticCompositionLocalOf { LOOKS.getValue(Accent.VIOLET).field }

/** The colours of [platform], or the app's own while it is not known or there are several. */
@Composable
fun fieldOf(platform: Platform?): Field = if (platform == null) LocalOwnField.current else Brand.field(platform, MaterialTheme.colorScheme.isDark)

/** For the choice in the settings. [context] is asked for the colours of the wallpaper. */
fun Accent.field(context: Context): Field = look(context).field

val Accent.available: Boolean get() = this != Accent.PHONE || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

private fun Accent.look(context: Context): Look {
    if (this != Accent.PHONE || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return LOOKS[this] ?: LOOKS.getValue(Accent.VIOLET)
    val light = dynamicLightColorScheme(context)
    val dark = dynamicDarkColorScheme(context)
    fun ColorScheme.tones() = Tones(primary, onPrimary, primaryContainer, onPrimaryContainer)
    return Look(Field(light.primary, dark.tertiary, dark.primary), light.tones(), dark.tones())
}

object Brand {
    /** The block of the app's icon, whatever colour the app has. */
    val icon = LOOKS.getValue(Accent.VIOLET).field

    fun field(platform: Platform, dark: Boolean): Field = when (platform) {
        // On a black screen a black block would not be seen.
        Platform.TIKTOK -> Field(if (dark) Color(0xFF1C1B22) else Color.Black, Color(0xFF25F4EE), Color(0xFFFE2C55))
        Platform.INSTAGRAM -> Field(Color(0xFFD0216B), Color(0xFFFFB03A), Color(0xFF7B2FF2))
        Platform.FACEBOOK -> Field(Color(0xFF0B5FE0), Color(0xFF8CCBFF), Color(0xFF06277D))
    }

    /** Somebody is logged in; shown on a coloured block. */
    val online = Color(0xFF4ADE80)
    val expired = Color(0xFFFFB03A)

    /** On a liked picture, on black. */
    val heart = Color(0xFFFF4D8D)
    val failure = Field(Color(0xFFA31A17), Color(0xFFFF7A45), Color(0xFF5E0907))

    fun platformColor(platform: Platform, dark: Boolean): Color = when (platform) {
        Platform.TIKTOK -> if (dark) Color(0xFFF4F1FA) else Color.Black
        Platform.INSTAGRAM -> if (dark) Color(0xFFFF6B9D) else Color(0xFFD0216B)
        Platform.FACEBOOK -> if (dark) Color(0xFF6AA8FF) else Color(0xFF0B5FE0)
    }

    /** Parts of the used storage. Checked to be told apart by colour-blind people, on white and on black. */
    fun typeColor(type: MediaType, dark: Boolean): Color = when (type) {
        MediaType.IMAGE -> if (dark) Color(0xFF8F6BFF) else Color(0xFF5B2BE0)
        MediaType.VIDEO -> if (dark) Color(0xFFE0661F) else Color(0xFFE8590C)
        MediaType.AUDIO -> if (dark) Color(0xFF17A290) else Color(0xFF0E9F8E)
    }

    fun successColor(dark: Boolean): Color = if (dark) Color(0xFF34D399) else Color(0xFF047857)
    fun warningColor(dark: Boolean): Color = if (dark) Color(0xFFFBBF24) else Color(0xFFB45309)
}

val ColorScheme.isDark: Boolean
    get() = surface.luminance() < 0.5f

@Composable
fun SaveGramTheme(mode: ThemeMode, accent: Accent = Accent.VIOLET, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    // The wallpaper can change while the app is open; Android then makes the activity anew.
    val look = remember(accent, context) { accent.look(context) }
    val colors = remember(look, dark) { if (dark) look.dark.on(Dark, look.light) else look.light.on(Light, look.dark) }
    val activity = LocalActivity.current
    val view = LocalView.current
    // The app theme may differ from the system's, so the bar icons have to follow the app. Screens that are coloured at the
    // top change them again (see AppNavigation), which has to come after this.
    DisposableEffect(dark) {
        activity?.window?.let {
            WindowCompat.getInsetsController(it, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
        onDispose { }
    }
    MaterialTheme(
        colorScheme = colors,
        typography = SaveGramTypography,
        shapes = SaveGramShapes,
        motionScheme = MotionScheme.expressive(),
    ) { CompositionLocalProvider(LocalOwnField provides look.field, content = content) }
}
