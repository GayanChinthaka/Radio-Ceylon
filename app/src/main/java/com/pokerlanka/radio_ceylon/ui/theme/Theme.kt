package com.pokerlanka.radio_ceylon.ui.theme

import android.app.Activity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.pokerlanka.radio_ceylon.data.repository.ThemeMode

@Composable
fun RadioCeylonTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    themeAccent: ThemeAccent = ThemeAccent.GREEN,
    dynamicAccentColor: Color? = null,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    val isDynamicMode = themeAccent == ThemeAccent.DYNAMIC

    // Dynamic mode is "colour of the station logo", never the system wallpaper colour. Until a
    // logo has been sampled we sit on the default accent rather than borrowing Material You,
    // which is what used to make the accent look random while nothing was playing.
    val targetPrimary = when {
        isDynamicMode && dynamicAccentColor != null -> dynamicAccentColor
        isDynamicMode && darkTheme -> ThemeAccent.GREEN.primaryDark
        isDynamicMode -> ThemeAccent.GREEN.primaryLight
        darkTheme -> themeAccent.primaryDark
        else -> themeAccent.primaryLight
    }

    val targetSecondary = if (isDynamicMode) targetPrimary else themeAccent.secondary

    // Cross-fade so switching stations slides the accent over instead of snapping.
    val primaryColor by animateColorAsState(
        targetValue = targetPrimary,
        animationSpec = tween(durationMillis = 400),
        label = "accent_primary"
    )
    val secondaryColor by animateColorAsState(
        targetValue = targetSecondary,
        animationSpec = tween(durationMillis = 400),
        label = "accent_secondary"
    )

    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = primaryColor,
            onPrimary = DarkBackground,
            secondary = secondaryColor,
            onSecondary = DarkBackground,
            tertiary = secondaryColor,
            background = DarkBackground,
            onBackground = DarkOnBackground,
            surface = DarkSurface,
            onSurface = DarkOnSurface,
            surfaceVariant = DarkSurfaceVariant,
            onSurfaceVariant = DarkOnSurfaceVariant
        )
    } else {
        lightColorScheme(
            primary = primaryColor,
            onPrimary = LightSurface,
            secondary = secondaryColor,
            onSecondary = LightSurface,
            tertiary = primaryColor,
            background = LightBackground,
            onBackground = LightOnBackground,
            surface = LightSurface,
            onSurface = LightOnSurface,
            surfaceVariant = LightSurfaceVariant,
            onSurfaceVariant = LightOnSurfaceVariant
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            @Suppress("DEPRECATION")
            window.statusBarColor = colorScheme.background.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = colorScheme.background.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
