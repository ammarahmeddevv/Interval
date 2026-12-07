package com.nuvio.tv.ui.screens.library

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.tv.material3.Border
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.LibraryEntry
import com.nuvio.tv.ui.components.LightweightCard
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.rememberArtTint
import com.nuvio.tv.ui.util.rememberLongPressKeyTracker
import com.nuvio.tv.ui.util.rememberReadableLogoFilter
import java.util.Date
import java.util.Locale

private val SpineShape = RoundedCornerShape(2.dp)
private val SpineHeight = 31.dp
private val OpenHeight = 186.dp

/**
 * Interval's library shelf (design board 3): each title is a spine in its artwork's colour with
 * its logo and the day it was added; the focused one opens out into its summary and a still.
 * OK opens the title, a long press its options, as the poster cards did.
 */
@Composable
internal fun LibrarySpine(
    item: LibraryEntry,
    focusRequester: FocusRequester?,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    watched: Boolean = false,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    var longPressTriggered by remember { mutableStateOf(false) }
    val longPressKeyTracker = rememberLongPressKeyTracker()
    val colour = spineShade(rememberArtTint(item.background ?: item.poster, NuvioTheme.colors.BackgroundCard))

    LightweightCard(
        onClick = { if (longPressTriggered) longPressTriggered = false else onClick() },
        shape = SpineShape,
        containerColor = colour,
        focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), inset = 4.dp, shape = SpineShape),
        modifier = modifier
            .fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.action == AndroidKeyEvent.ACTION_DOWN && native.keyCode == AndroidKeyEvent.KEYCODE_MENU) {
                    longPressTriggered = true
                    onLongPress()
                    return@onPreviewKeyEvent true
                }
                if (longPressKeyTracker.handle(native, ::isSelectKey) { longPressTriggered = true; onLongPress() }) {
                    if (native.action == AndroidKeyEvent.ACTION_UP) longPressTriggered = false
                    return@onPreviewKeyEvent true
                }
                false
            }
    ) {
        Box(Modifier.fillMaxWidth().animateContentSize(tween(220))) {
            if (focused) OpenSpine(item, colour, watched) else ClosedSpine(item, watched)
        }
    }
}

@Composable
private fun ClosedSpine(item: LibraryEntry, watched: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth().height(SpineHeight).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SpineTitle(item, logoHeight = 17.dp, textStyle = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.weight(1f))
        if (watched) WatchedMark(Modifier.padding(end = 16.dp))
        addedLabel(item)?.let {
            Text(it, style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.85f), maxLines = 1)
        }
    }
}

@Composable
private fun OpenSpine(item: LibraryEntry, colour: Color, watched: Boolean) {
    Row(Modifier.fillMaxWidth().height(OpenHeight)) {
        Column(
            modifier = Modifier.weight(0.47f).fillMaxHeight().background(colour).padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            SpineTitle(item, logoHeight = 42.dp, textStyle = MaterialTheme.typography.headlineSmall)
            val credit = listOfNotNull(item.releaseInfo?.takeIf { it.isNotBlank() }) + item.genres.take(2)
            if (credit.isNotEmpty()) {
                Text(credit.joinToString(", "), style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1)
            }
            item.description?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.9f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.weight(1f))
            if (watched) WatchedMark()
            addedLabel(item)?.let {
                Text(it, style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.75f))
            }
        }
        AsyncImage(
            model = item.background ?: item.landscapePoster ?: item.poster,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.weight(0.53f).fillMaxHeight()
        )
    }
}

/** "✓ Watched", so a finished title reads as one without opening it. */
@Composable
private fun WatchedMark(modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
        Text(stringResource(R.string.library_watched_filter_watched), style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1)
    }
}

/** The logo when there is one (painted white when it is too dark), else the name. */
@Composable
private fun SpineTitle(item: LibraryEntry, logoHeight: androidx.compose.ui.unit.Dp, textStyle: androidx.compose.ui.text.TextStyle) {
    if (!item.logo.isNullOrBlank()) {
        AsyncImage(
            model = item.logo,
            contentDescription = item.name,
            contentScale = ContentScale.Fit,
            alignment = Alignment.CenterStart,
            colorFilter = rememberReadableLogoFilter(item.logo),
            modifier = Modifier.heightIn(max = logoHeight).height(logoHeight).widthIn(max = 210.dp)
        )
    } else {
        Text(item.name, style = textStyle, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun addedLabel(item: LibraryEntry): String? {
    if (item.listedAt <= 0L) return null
    val pattern = remember { android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "dMMM") }
    val day = remember(item.listedAt) { android.text.format.DateFormat.format(pattern, Date(item.listedAt)).toString() }
    return stringResource(R.string.interval_added_on, day)
}

/** The art's deep page shade lifted to a mid tone, like the board's spines; white text keeps 4.5:1. */
private fun spineShade(tint: Color): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(tint.toArgb(), hsl)
    hsl[2] = 0.27f
    return Color(ColorUtils.HSLToColor(hsl))
}

private fun isSelectKey(keyCode: Int): Boolean =
    keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
        keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
        keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
