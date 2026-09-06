package com.pokerlanka.radio_ceylon.ui.theme

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Derives the "Dynamic" accent colour from a station's logo image.
 *
 * This replaces the old hardcoded channel-id → colour table, which never looked at the logo at all
 * and left every custom station on the default green.
 */
object ChannelColorExtractor {

    /**
     * Downloads (or reads from Coil's cache) the logo and picks the most characteristic colour out
     * of it. The result is the raw swatch — theme-independent, so it can be cached once and then
     * run through [asReadableAccent] for whichever theme is active.
     *
     * Returns `null` when there is no logo, the download fails, or Palette finds nothing.
     */
    suspend fun extractRawAccent(context: Context, logoUrl: String?): Color? {
        if (logoUrl.isNullOrBlank()) return null

        return withContext(Dispatchers.IO) {
            try {
                val request = ImageRequest.Builder(context)
                    .data(logoUrl)
                    .size(128)
                    // Palette reads the pixels back on the CPU, which a hardware bitmap forbids.
                    .allowHardware(false)
                    .build()

                val bitmap = (context.imageLoader.execute(request) as? SuccessResult)
                    ?.drawable
                    ?.toBitmap()
                    ?: return@withContext null

                val palette = Palette.from(bitmap).maximumColorCount(16).generate()

                val swatch = palette.vibrantSwatch
                    ?: palette.lightVibrantSwatch
                    ?: palette.darkVibrantSwatch
                    ?: palette.mutedSwatch
                    ?: palette.dominantSwatch
                    ?: return@withContext null

                Color(swatch.rgb)
            } catch (_: Exception) {
                null
            }
        }
    }
}

/**
 * Pulls a raw logo colour into a range that stays legible as the app's primary colour.
 *
 * Station logos are frequently near-white or near-black; used verbatim those vanish against the
 * pure-black background (or the near-white one in light mode).
 */
fun Color.asReadableAccent(isDark: Boolean): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(toArgb(), hsl)

    hsl[1] = hsl[1].coerceAtLeast(0.45f)
    hsl[2] = if (isDark) hsl[2].coerceIn(0.55f, 0.72f) else hsl[2].coerceIn(0.28f, 0.45f)

    return Color(ColorUtils.HSLToColor(hsl))
}
