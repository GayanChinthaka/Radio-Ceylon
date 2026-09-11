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
        primaryDark = Color(0xFF00E676), // Flutter exact vibrant sleek green
        primaryLight = Color(0xFF008A4B), // Flutter exact emerald green
        secondary = Color(0xFF1DE9B6)    // Flutter exact secondary
    ),
    DYNAMIC(
        title = "Dynamic",
        primaryDark = Color(0xFF00E676),
        primaryLight = Color(0xFF008A4B),
        secondary = Color(0xFF1DE9B6)
    ),
    CYAN(
        title = "Cyan",
        primaryDark = Color(0xFF38BDF8),
        primaryLight = Color(0xFF0097A7),
        secondary = Color(0xFF7DD3FC)
    ),
    BLUE(
        title = "Blue",
        primaryDark = Color(0xFF60A5FA),
        primaryLight = Color(0xFF1976D2),
        secondary = Color(0xFF93C5FD)
    ),
    PURPLE(
        title = "Purple",
        primaryDark = Color(0xFFC084FC),
        primaryLight = Color(0xFF7B1FA2),
        secondary = Color(0xFFE9D5FF)
    ),
    ORANGE(
        title = "Orange",
        primaryDark = Color(0xFFFB923C),
        primaryLight = Color(0xFFE65100),
        secondary = Color(0xFFFDBA74)
    ),
    RED(
        title = "Red",
        primaryDark = Color(0xFFF87171),
        primaryLight = Color(0xFFD50000),
        secondary = Color(0xFFFCA5A5)
    ),
    AMBER(
        title = "Amber",
        primaryDark = Color(0xFFFBBF24),
        primaryLight = Color(0xFFFFAB00),
        secondary = Color(0xFFFDE68A)
    )
}

// Dark Palette - Matches original Flutter 1:1 (Pure OLED black background, 0xFF1E1E1E cards)
val DarkBackground = Color(0xFF000000)
val DarkSurface = Color(0xFF1E1E1E)
val DarkSurfaceVariant = Color(0xFF262626)
val DarkCard = Color(0xFF1E1E1E)
val DarkOnBackground = Color(0xFFFFFFFF)
val DarkOnSurface = Color(0xFFFFFFFF)
val DarkOnSurfaceVariant = Color(0xFFB0B0B0)

// Light Palette - Matches original Flutter 1:1
val LightBackground = Color(0xFFF5F5F7)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFFFFFFF)
val LightCard = Color(0xFFFFFFFF)
val LightOnBackground = Color(0xFF18181B)
val LightOnSurface = Color(0xFF27272A)
val LightOnSurfaceVariant = Color(0xFF71717A)
