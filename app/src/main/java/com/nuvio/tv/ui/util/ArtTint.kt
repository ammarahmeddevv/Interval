package com.nuvio.tv.ui.util

import android.content.Context
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.ColorUtils
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Interval's page colour: a deep, quiet shade of the artwork's own colour, so the whole screen
 * takes on the film it shows (spec 5.1). Computed once per URL from a 48x27 copy of the image.
 */
object ArtTint {
    private val cache = LruCache<String, Int>(96)

    suspend fun of(context: Context, url: String): Color? {
        cache.get(url)?.let { return Color(it) }
        val result = context.imageLoader.execute(
            ImageRequest.Builder(context).data(url).size(48, 27).allowHardware(false).build()
        ) as? SuccessResult ?: return null
        val argb = withContext(Dispatchers.Default) { deepShade(result.image.toBitmap()) }
        cache.put(url, argb)
        return Color(argb)
    }

    private fun deepShade(bitmap: android.graphics.Bitmap): Int {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        // Weight each pixel by its saturation so a coloured sky beats grey concrete.
        var r = 0.0; var g = 0.0; var b = 0.0; var total = 0.0
        val hsl = FloatArray(3)
        for (p in pixels) {
            ColorUtils.colorToHSL(p, hsl)
            val weight = 0.15 + hsl[1] * (1f - kotlin.math.abs(hsl[2] - 0.5f) * 2f)
            r += (p shr 16 and 0xFF) * weight
            g += (p shr 8 and 0xFF) * weight
            b += (p and 0xFF) * weight
            total += weight
        }
        if (total == 0.0) return 0xFF0D0D0D.toInt()
        val avg = android.graphics.Color.rgb((r / total).toInt(), (g / total).toInt(), (b / total).toInt())
        ColorUtils.colorToHSL(avg, hsl)
        hsl[1] = hsl[1].coerceAtMost(0.42f)
        hsl[2] = 0.095f // dark enough that white text keeps well over 4.5:1
        return ColorUtils.HSLToColor(hsl)
    }
}
