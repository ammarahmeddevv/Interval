package com.nuvio.tv.ui.screens.journal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.data.local.LocalRatingsStore
import com.nuvio.tv.data.local.WatchedItemsPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class JournalViewModel @Inject constructor(
    watchedItems: WatchedItemsPreferences,
    localRatings: LocalRatingsStore
) : ViewModel() {
    /** Null until the first read, so the screen can tell loading from empty. */
    val journal: StateFlow<Journal?> = combine(watchedItems.allItems, localRatings.ratings) { watched, ratings ->
        buildJournal(watched, ratings.values)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
