package com.nuvio.tv.ui.screens.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.screens.collection.trapHorizontalFocus

/** Height of the hero's button row; the title block sits this much (plus a gap) higher. */
internal val HeroActionsHeight = 30.dp

/**
 * Board 1: Play, Trailer and the watchlist ✓ under the hero, acting on the title the hero shows.
 * Kept apart from the title block, which blanks while the art loads, so a focused button never vanishes.
 */
@Composable
internal fun IntervalHeroActions(
    item: ModernCarouselItem?,
    inLibrary: Boolean,
    libraryPending: Boolean,
    /** The catalog title already has progress, so its Play (which goes through Details) resumes. */
    hasProgress: Boolean,
    onPlay: (ModernCarouselItem) -> Unit,
    onTrailer: (ModernCarouselItem) -> Unit,
    onToggleLibrary: (ModernCarouselItem) -> Unit,
    rowsFocusRequester: FocusRequester,
    /** Play's focus handle, so Up from the rows can land on it directly. */
    playRequester: FocusRequester,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val payload = item?.payload
    val placeholder = payload is ModernPayload.Catalog && payload.focusKey.startsWith("placeholder_")
    Row(
        modifier = modifier
            .height(HeroActionsHeight)
            // Coming up from the rows always lands on Play, not whichever button is nearest.
            .focusProperties { onEnter = { playRequester.requestFocus() } }
            .trapHorizontalFocus()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || event.key != Key.DirectionDown) return@onKeyEvent false
                // Back to the card the hero is showing, not whichever card happens to sit below.
                if (runCatching { rowsFocusRequester.requestFocus() }.isFailure) focusManager.moveFocus(FocusDirection.Down)
                true
            },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (item == null || placeholder) return@Row
        val playLabel = when (payload) {
            is ModernPayload.ContinueWatching -> when (val cw = payload.item) {
                is ContinueWatchingItem.InProgress -> stringResource(R.string.cw_resume)
                // Not out yet: there is nothing to play, so the button opens the title instead.
                is ContinueWatchingItem.NextUp if !cw.info.hasAired -> stringResource(R.string.tmdb_details_title)
                is ContinueWatchingItem.NextUp -> {
                    val season = cw.info.season
                    val episode = cw.info.episode
                    if (season != null && episode != null) stringResource(R.string.hero_play_episode, season, episode)
                    else stringResource(R.string.hero_play)
                }
            }
            is ModernPayload.Catalog -> stringResource(if (hasProgress) R.string.cw_resume else R.string.hero_play)
            else -> return@Row // collection folders open, they don't play
        }
        HeroButton(label = playLabel, primary = true, onClick = { onPlay(item) }, modifier = Modifier.focusRequester(playRequester))
        HeroButton(label = stringResource(R.string.detail_tab_trailer), primary = false, onClick = { onTrailer(item) })
        if (payload is ModernPayload.Catalog && item.metaPreview != null) {
            val description = stringResource(
                if (inLibrary) R.string.hero_remove_from_library else R.string.hero_add_to_library
            )
            HeroButton(
                label = null,
                primary = false,
                description = description,
                onClick = { if (!libraryPending) onToggleLibrary(item) }
            ) {
                Icon(
                    imageVector = if (inLibrary) Icons.Rounded.Check else Icons.Rounded.Add,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
internal fun HeroButton(
    label: String?,
    primary: Boolean,
    onClick: () -> Unit,
    description: String? = null,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "heroButtonScale")
    val shape: Shape = if (label == null) CircleShape else RoundedCornerShape(50)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .onFocusChanged { focused = it.isFocused }
            // Board 1: focus is a white ring a little outside the button, so Play can stay white.
            .drawBehind {
                if (!focused) return@drawBehind
                val gap = 3.dp.toPx()
                val stroke = 2.dp.toPx()
                val inset = gap + stroke / 2
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(-inset, -inset),
                    size = Size(size.width + inset * 2, size.height + inset * 2),
                    cornerRadius = CornerRadius(size.height / 2 + inset),
                    style = Stroke(stroke)
                )
            }
            .background(if (primary) Color.White else Color.White.copy(alpha = 0.16f), shape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .semantics {
                role = Role.Button
                description?.let { contentDescription = it }
            }
            .then(if (label == null) Modifier.size(HeroActionsHeight) else Modifier.height(HeroActionsHeight).padding(horizontal = if (primary) 24.dp else 18.dp))
    ) {
        if (label != null) {
            Text(
                text = label,
                color = if (primary) Color(0xFF111111) else Color.White,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        } else {
            icon?.invoke()
        }
    }
}
