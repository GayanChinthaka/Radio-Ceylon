package com.pokerlanka.radio_ceylon.ui.theme

import androidx.compose.ui.graphics.Color

enum class ThemeAccent(
    val title: String,
    val primaryDark: Color,
    val primaryLight: Color,
    val secondary: Color
) {
    GREEN(
        title = "Neon Green",
        primaryDark = Color(0xFF00E676),
        primaryLight = Color(0xFF008A4B),
        secondary = Color(0xFF1DE9B6)
    ),
    DYNAMIC(
        title = "Dynamic",
        primaryDark = Color(0xFF00E676),
        primaryLight = Color(0xFF008A4B),
        secondary = Color(0xFF1DE9B6)
    ),
    CYAN(
        title = "Cyan",
        primaryDark = Color(0xFF00E5FF),
        primaryLight = Color(0xFF0097A7),
        secondary = Color(0xFF18FFFF)
    ),
    BLUE(
        title = "Blue",
        primaryDark = Color(0xFF448AFF),
        primaryLight = Color(0xFF1976D2),
        secondary = Color(0xFF82B1FF)
    ),
    PURPLE(
        title = "Purple",
        primaryDark = Color(0xFFE040FB),
        primaryLight = Color(0xFF7B1FA2),
        secondary = Color(0xFFEA80FC)
    ),
    ORANGE(
        title = "Orange",
        primaryDark = Color(0xFFFF6D00),
        primaryLight = Color(0xFFE65100),
        secondary = Color(0xFFFF9E80)
    ),
    RED(
        title = "Red",
        primaryDark = Color(0xFFFF1744),
        primaryLight = Color(0xFFD50000),
        secondary = Color(0xFFFF5252)
    ),
    AMBER(
        title = "Amber",
        primaryDark = Color(0xFFFFD600),
        primaryLight = Color(0xFFFFAB00),
        secondary = Color(0xFFFFE57F)
    )
}

// Pure Black Dark Palette (matches original Flutter app 1:1)
val DarkBackground = Color(0xFF000000)
val DarkSurface = Color(0xFF1E1E1E)
val DarkSurfaceVariant = Color(0xFF1E1E1E)
val DarkCard = Color(0xFF1E1E1E)
val DarkOnBackground = Color(0xFFFFFFFF)
val DarkOnSurface = Color(0xFFFFFFFF)
val DarkOnSurfaceVariant = Color(0xFF9E9EA8)

// Light Palette (matches original Flutter app 1:1)
val LightBackground = Color(0xFFF5F5F7)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFFFFFFF)
val LightCard = Color(0xFFFFFFFF)
val LightOnBackground = Color(0xFF18181B)
val LightOnSurface = Color(0xFF27272A)
val LightOnSurfaceVariant = Color(0xFF71717A)
