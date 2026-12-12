package com.nuvio.tv.ui.screens.detail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.core.tracking.RatingPromptRequests
import com.nuvio.tv.core.tracking.TrackingMediaReference

/** Asks for a rating of what just finished playing, on whatever screen the player returned to. */
@Composable
internal fun PostPlayRatingPrompt(media: TrackingMediaReference) {
    val state by rememberRatingState(media)
    if (!state.isAvailable || state.rating != null) {
        LaunchedEffect(media) { RatingPromptRequests.drop() }
        return
    }
    val episode = media.episode
    RatingDialog(
        media = media,
        title = episode?.title?.takeIf { it.isNotBlank() } ?: media.title.orEmpty(),
        subtitle = episode?.let { stringResource(R.string.season_episode_format, it.season ?: 0, it.number) },
        state = state,
        onDismiss = RatingPromptRequests::drop
    )
}
