package com.auvra.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

val LocalDynamicThemePalette = staticCompositionLocalOf { DefaultDynamicPalette }

private val dark = darkColorScheme(
    background = Color.Black, onBackground = Color.White,
    primary = Color.White, onPrimary = Color.Black,
    surface = Color(0xFF0D0D0F), onSurface = Color.White,
    surfaceVariant = Color(0xFF1C1C1E), onSurfaceVariant = Color(0xFF99999E),
    primaryContainer = Color(0xFF303033), onPrimaryContainer = Color.White,
    secondaryContainer = Color(0xFF303033), onSecondaryContainer = Color.White,
    outline = Color(0xFF2C2C2E)
)

private val light = lightColorScheme(
    background = Color.White, onBackground = Color.Black,
    primary = Color.Black, onPrimary = Color.White,
    surface = Color(0xFFF7F7F9), onSurface = Color.Black,
    surfaceVariant = Color(0xFFF2F2F7), onSurfaceVariant = Color(0xFF6E6E73),
    primaryContainer = Color(0xFFE5E5EA), onPrimaryContainer = Color.Black,
    secondaryContainer = Color(0xFFE5E5EA), onSecondaryContainer = Color.Black,
    outline = Color(0xFFE5E5EA)
)

@Composable
fun SystemBarIcons(lightBackground: Boolean, hideStatusBar: Boolean = false) {
    val view = LocalView.current
    val window = (view.context as? Activity)?.window ?: return
    DisposableEffect(window, lightBackground, hideStatusBar) {
        val controller = WindowCompat.getInsetsController(window, view)
        val status = controller.isAppearanceLightStatusBars
        val navigation = controller.isAppearanceLightNavigationBars
        val behavior = controller.systemBarsBehavior
        controller.isAppearanceLightStatusBars = lightBackground
        controller.isAppearanceLightNavigationBars = lightBackground
        if (hideStatusBar) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.statusBars())
        }
        onDispose {
            if (hideStatusBar) {
                controller.show(WindowInsetsCompat.Type.statusBars())
                controller.systemBarsBehavior = behavior
            }
            controller.isAppearanceLightStatusBars = status
            controller.isAppearanceLightNavigationBars = navigation
        }
    }
}

@Composable
fun AuvraTheme(
    dynamicPalette: DynamicColorPalette = DefaultDynamicPalette,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    SystemBarIcons(!darkTheme)
    CompositionLocalProvider(LocalDynamicThemePalette provides dynamicPalette) {
        MaterialTheme(colorScheme = if (darkTheme) dark else light, typography = Typography, content = content)
    }
}
