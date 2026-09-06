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

                val palette = Palette.from(bitmap).maximumColorCount(24).generate()

                // Examine all clusters from the logo. Logos frequently have multiple brand colors
                // (e.g. Shaa FM has deep blue background and yellow text).
                // Android Palette's hardcoded targets often miss deep blues due to strict saturation
                // thresholds and pick harsh yellow text instead.
                val colorfulSwatches = palette.swatches.filter { swatch ->
                    val hsl = swatch.hsl
                    // Ignore near-white, near-black, and unsaturated/grayscale backgrounds
                    hsl[2] in 0.08f..0.92f && hsl[1] >= 0.18f
                }

                val bestSwatch = if (colorfulSwatches.isNotEmpty()) {
                    val maxPop = colorfulSwatches.maxOf { it.population }
                    colorfulSwatches.maxByOrNull { swatch ->
                        val hsl = swatch.hsl
                        val hue = hsl[0]
                        val sat = hsl[1]
                        val popRatio = swatch.population.toFloat() / maxPop.coerceAtLeast(1)

                        // Base score combines population weight and saturation
                        var score = (popRatio * 1.5f) + (sat * 1.0f)

                        // Restful eye-comfort tuning for dark themes:
                        // Blue, Cyan, Teal, Purple, Magenta get a strong bonus over high-glare yellow
                        if (hue in 170f..285f) {
                            score += 1.4f
                        } else if (hue in 35f..85f) {
                            // Yellow / Lime glare penalty: only selected if it's the sole colorful element
                            score -= 1.2f
                        } else if (hue in 285f..355f || hue in 0f..25f) {
                            // Violet, crimson, red
                            score += 0.5f
                        }
                        score
                    }
                } else {
                    palette.vibrantSwatch
                        ?: palette.darkVibrantSwatch
                        ?: palette.mutedSwatch
                        ?: palette.dominantSwatch
                } ?: return@withContext null

                android.util.Log.d(
                    "RadioCeylonAccent",
                    "Extracted accent for $logoUrl: #${Integer.toHexString(bestSwatch.rgb)} (H:${bestSwatch.hsl[0]}, S:${bestSwatch.hsl[1]}, L:${bestSwatch.hsl[2]})"
                )

                Color(bestSwatch.rgb)
            } catch (_: Exception) {
                null
            }
        }
    }
}

/**
 * Pulls a raw logo colour into a range that stays legible, calm, and comfortable as the app's primary colour.
 *
 * In Dark Mode:
 * - Softens saturation (Matte / Pastel softening) into 0.48..0.68 to eliminate visual vibration against dark surfaces.
 * - Hue-aware lightness balancing:
 *     - Yellow / Lime (Hue 35°..85°): High perceived luminance, toned down to rich golden amber (0.44..0.52).
 *     - Cool colors (Blues/Purples): Lower perceived luminance, kept crisp and readable (0.58..0.66).
 *     - Reds/Oranges/Greens: Balanced warm matte (0.50..0.60).
 *
 * In Light Mode:
 * - Keeps high saturation and darker tones (0.28..0.45) for sharp legibility against light backgrounds.
 */
fun Color.asReadableAccent(isDark: Boolean): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(toArgb(), hsl)

    val hue = hsl[0] // 0f..360f

    if (isDark) {
        // Soften saturation to create an elegant, eye-friendly pastel/matte finish (no neon glare)
        hsl[1] = hsl[1].coerceIn(0.48f, 0.68f)

        if (hue in 35f..85f) {
            // Yellow / Lime / Chartreuse: tone down to comfortable golden amber
            hsl[2] = hsl[2].coerceIn(0.44f, 0.52f)
        } else if (hue in 180f..300f) {
            // Blues, Purples, Violets: gentle yet legible luminance
            hsl[2] = hsl[2].coerceIn(0.58f, 0.66f)
        } else {
            // Reds, Oranges, Greens
            hsl[2] = hsl[2].coerceIn(0.50f, 0.60f)
        }
    } else {
        // Light mode
        hsl[1] = hsl[1].coerceAtLeast(0.50f)
        hsl[2] = hsl[2].coerceIn(0.28f, 0.45f)
    }

    return Color(ColorUtils.HSLToColor(hsl))
}

