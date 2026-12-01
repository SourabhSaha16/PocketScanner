package com.example.pocketscanner.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

/** The "light table" palette (design doc section 8). */
object Palette {
    val Cobalt = Color(0xFF2F5BFF)
    val Table = Color(0xFF0F1012)
    val TableRaised = Color(0xFF1B1D21)
    val LightBg = Color(0xFFECEAE4)
    val DarkBg = Color(0xFF141518)
    val InkOnLight = Color(0xFF17181B)
    val InkOnDark = Color(0xFFEEEDE9)
}

private val LightScheme = lightColorScheme(
    primary = Palette.Cobalt,
    onPrimary = Color.White,
    background = Palette.LightBg,
    onBackground = Palette.InkOnLight,
    surface = Color.White,
    onSurface = Palette.InkOnLight,
    surfaceVariant = Color(0xFFDDDAD2),
    onSurfaceVariant = Color(0xFF4A4B50),
    secondaryContainer = Color(0xFFD9E1FF),
    onSecondaryContainer = Color(0xFF0B1F6B),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF7C9AFF),
    onPrimary = Color(0xFF00184F),
    background = Palette.DarkBg,
    onBackground = Palette.InkOnDark,
    surface = Color(0xFF1E2024),
    onSurface = Palette.InkOnDark,
    surfaceVariant = Color(0xFF2C2E33),
    onSurfaceVariant = Color(0xFFC6C5C0),
    secondaryContainer = Color(0xFF26346E),
    onSecondaryContainer = Color(0xFFDCE3FF),
)

/** Camera, Review and Editor are always dark so the paper glows. */
private val TableScheme = darkColorScheme(
    primary = Palette.Cobalt,
    onPrimary = Color.White,
    background = Palette.Table,
    onBackground = Palette.InkOnDark,
    surface = Palette.TableRaised,
    onSurface = Palette.InkOnDark,
    surfaceVariant = Color(0xFF2A2C31),
    onSurfaceVariant = Color(0xFFC6C5C0),
    secondaryContainer = Color(0xFF26346E),
    onSecondaryContainer = Color(0xFFDCE3FF),
)

/**
 * Sets the status/navigation bar icon style explicitly for the screen being shown. Each screen sets
 * its own value (rather than restoring the previous one on exit), so navigating between a light
 * screen and a dark one can never leave the wrong style behind.
 */
@Composable
private fun SystemBarIcons(darkIcons: Boolean) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        DisposableEffect(darkIcons) {
            val window = (view.context as? Activity)?.window
            window?.let {
                val controller = WindowCompat.getInsetsController(it, view)
                controller.isAppearanceLightStatusBars = darkIcons
                controller.isAppearanceLightNavigationBars = darkIcons
            }
            onDispose { }
        }
    }
}

@Composable
fun PocketScannerTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val scheme = if (dark) DarkScheme else LightScheme
    SystemBarIcons(darkIcons = !dark)
    MaterialTheme(colorScheme = scheme) {
        // Text and icons outside a Surface/Scaffold must still follow the theme (dark mode).
        CompositionLocalProvider(LocalContentColor provides scheme.onBackground, content = content)
    }
}

/** Camera, Review and Editor are dark in every system theme, so their bar icons are always light. */
@Composable
fun LightTableTheme(content: @Composable () -> Unit) {
    SystemBarIcons(darkIcons = false)
    MaterialTheme(colorScheme = TableScheme) {
        CompositionLocalProvider(LocalContentColor provides TableScheme.onBackground, content = content)
    }
}

/** Call at the top of the light (Library and Document) screens so returning from a dark screen restores dark icons. */
@Composable
fun FollowSystemBars() = SystemBarIcons(darkIcons = !isSystemInDarkTheme())
