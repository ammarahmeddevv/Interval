package com.nuvio.tv.ui.util

import android.content.Context
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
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
    private val darkLogos = LruCache<String, Boolean>(192)

    fun cachedDarkLogo(url: String): Boolean? = darkLogos.get(url)

    fun cached(url: String): Color? = cache.get(url)?.let { Color(it) }

    /** True when a title logo is too dark to read on Interval's dark pages (e.g. a navy logo). */
    suspend fun isDarkLogo(context: Context, url: String): Boolean {
        darkLogos.get(url)?.let { return it }
        val result = context.imageLoader.execute(
            ImageRequest.Builder(context).data(url).size(64, 64).allowHardware(false).build()
        ) as? SuccessResult ?: return false
        val dark = withContext(Dispatchers.Default) {
            val bitmap = result.image.toBitmap()
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            var sum = 0.0; var count = 0
            for (p in pixels) {
                if ((p ushr 24) < 128) continue // only the drawn letters, not the transparent box
                sum += ColorUtils.calculateLuminance(p or 0xFF000000.toInt()); count++
            }
            count > 0 && sum / count < 0.22
        }
        darkLogos.put(url, dark)
        return dark
    }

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

/** The page colour for [url]: [fallback] until it is known, at once when Home already worked it out. */
@Composable
fun rememberArtTint(url: String?, fallback: Color): Color {
    val context = LocalContext.current
    var tint by remember(url, fallback) { mutableStateOf(url?.let(ArtTint::cached) ?: fallback) }
    LaunchedEffect(url) {
        if (!url.isNullOrBlank()) ArtTint.of(context, url)?.let { tint = it }
    }
    return tint
}

private val WhiteLogo = ColorFilter.tint(Color.White, BlendMode.SrcIn)

/** Paints a dark title logo white, the way the design boards do; null leaves the logo as made. */
@Composable
fun rememberReadableLogoFilter(url: String?): ColorFilter? {
    val context = LocalContext.current
    var dark by remember(url) { mutableStateOf(url?.let(ArtTint::cachedDarkLogo) ?: false) }
    LaunchedEffect(url) {
        if (!url.isNullOrBlank()) dark = ArtTint.isDarkLogo(context, url)
    }
    return if (dark) WhiteLogo else null
}

/**
 * The colour the screen on show has taken from its artwork, for chrome drawn outside that screen
 * (the side menu). The screen sets it while it is composed and clears it when it leaves.
 */
object PageTint {
    var source by mutableStateOf<(() -> Color)?>(null)
}
