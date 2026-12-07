package com.nuvio.tv.ui.screens.detail

import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.data.local.Favourite
import com.nuvio.tv.data.local.FavouriteToggle
import com.nuvio.tv.data.local.FavouritesStore
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.isSeriesLikeType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class FavouriteViewModel @Inject constructor(private val store: FavouritesStore) : ViewModel() {
    val favourites = store.favourites

    fun toggle(favourite: Favourite, onResult: (FavouriteToggle) -> Unit) {
        viewModelScope.launch { onResult(store.toggle(favourite)) }
    }
}

/** Spec 4.10: the hero's ♥, which adds the title to the profile's four favourite films or shows. */
@Composable
internal fun FavouriteButton(meta: Meta, onFocused: () -> Unit, viewModel: FavouriteViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val favourites by viewModel.favourites.collectAsStateWithLifecycle()
    val isFavourite = favourites.any { it.contentId == meta.id }
    val isShow = isSeriesLikeType(meta.apiType)
    val favourite = remember(meta) {
        Favourite(meta.id, meta.apiType, meta.name, meta.poster, meta.releaseInfo?.take(4), isShow)
    }
    ActionIconButton(
        icon = if (isFavourite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
        contentDescription = stringResource(if (isFavourite) R.string.interval_favourite_remove else R.string.interval_favourite_add),
        onClick = {
            viewModel.toggle(favourite) { result ->
                val message = when (result) {
                    FavouriteToggle.ADDED -> R.string.interval_favourite_added
                    FavouriteToggle.REMOVED -> R.string.interval_favourite_removed
                    FavouriteToggle.FULL -> if (isShow) R.string.interval_favourite_full_shows else R.string.interval_favourite_full_films
                }
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            }
        },
        selected = isFavourite,
        toggleable = true,
        selectedContainerColor = Color.White,
        selectedContentColor = Color.Black,
        onFocused = onFocused
    )
}
