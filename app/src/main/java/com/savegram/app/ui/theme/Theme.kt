package com.savegram.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.activity.compose.LocalActivity
import androidx.core.view.WindowCompat
import com.savegram.app.domain.model.ThemeMode

private val Light = lightColorScheme(
    primary = Color(0xFF7B2FF2), onPrimary = Color.White,
    primaryContainer = Color(0xFFECDCFF), onPrimaryContainer = Color(0xFF280056),
    secondary = Color(0xFFB4236F), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFD9E5), onSecondaryContainer = Color(0xFF3E0021),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFD5BAFF), onPrimary = Color(0xFF42008A),
    primaryContainer = Color(0xFF5E13C2), onPrimaryContainer = Color(0xFFECDCFF),
    secondary = Color(0xFFFFB0CC), onSecondary = Color(0xFF640039),
    secondaryContainer = Color(0xFF8D0553), onSecondaryContainer = Color(0xFFFFD9E5),
)

@Composable
fun SaveGramTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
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
    MaterialTheme(colorScheme = colors, motionScheme = MotionScheme.expressive(), content = content)
}
