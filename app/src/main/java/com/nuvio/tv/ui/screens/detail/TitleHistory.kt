package com.nuvio.tv.ui.screens.detail

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.WatchedItem
import com.nuvio.tv.domain.repository.WatchProgressRepository
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject

@HiltViewModel
class TitleHistoryViewModel @Inject constructor(repository: WatchProgressRepository) : ViewModel() {
    val watched = repository.watchedItems.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}

internal data class TitleHistory(val episodes: Int, val lastWatchedAt: Long)

/** The profile's history with one title: episodes watched (0 for a film) and the latest watch. */
internal fun titleHistory(items: List<WatchedItem>, ids: Set<String>): TitleHistory? {
    val mine = items.filter { it.contentId in ids }
    val last = mine.maxOfOrNull { it.watchedAt } ?: return null
    return TitleHistory(mine.count { it.episode != null }, last)
}

/** Spec 4.6's "Your history with this title", as one quiet line under the hero's facts. */
@Composable
internal fun TitleHistoryLine(meta: Meta, viewModel: TitleHistoryViewModel = hiltViewModel()) {
    val items by viewModel.watched.collectAsStateWithLifecycle()
    val history = remember(items, meta.id, meta.imdbId) {
        titleHistory(items, setOfNotNull(meta.id, meta.imdbId))
    } ?: return
    val date = Instant.ofEpochMilli(history.lastWatchedAt).atZone(ZoneId.systemDefault()).toLocalDate()
        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    Text(
        text = if (history.episodes > 0) {
            stringResource(R.string.interval_history_episodes, history.episodes, date)
        } else {
            stringResource(R.string.interval_history_watched, date)
        },
        style = MaterialTheme.typography.labelLarge,
        color = NuvioTheme.colors.TextSecondary,
        maxLines = 1,
        modifier = Modifier.padding(top = NuvioTheme.spacing.sm)
    )
}
