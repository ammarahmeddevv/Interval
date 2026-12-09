package com.nuvio.tv.ui.screens.journal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.tv.material3.Border
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.data.local.Favourite
import com.nuvio.tv.ui.components.LightweightCard
import com.nuvio.tv.ui.screens.addon.QrCodeOverlay
import com.nuvio.tv.ui.theme.NuvioTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private enum class JournalTab { Diary, Ratings, ToRate, Stats }

private val RowShape = RoundedCornerShape(10.dp)
private val monthFormat = DateTimeFormatter.ofPattern("LLLL yyyy")
private val dayFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

private fun Long.date() = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate()

/** 1..10 half-stars as "★ 4.5". */
private fun stars(value: Int) = "★ " + if (value % 2 == 0) "${value / 2}" else "${value / 2}.5"

/** Spec 4.10: the profile's diary, ratings and stats. */
@Composable
fun JournalScreen(
    viewModel: JournalViewModel = hiltViewModel(),
    onNavigateToDetail: (String, String, String?) -> Unit
) {
    val journal by viewModel.journal.collectAsState()
    val export by viewModel.export.collectAsState()
    val import by viewModel.import.collectAsState()
    val favourites by viewModel.favourites.collectAsState()
    var tab by rememberSaveable { mutableStateOf(JournalTab.Diary) }
    val tabFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    val rows = remember { RowFocus() }
    rows.opened = opened
    rows.onOpened = { opened = it }
    // Like Library: the page takes focus once it has loaded, which also closes the top bar. Back from
    // Details lands on the row that was opened; the list comes back scrolled, so the chips may be off screen.
    LaunchedEffect(journal != null) {
        if (journal == null) return@LaunchedEffect
        withFrameNanos { }
        if (rows.attached && runCatching { rows.requester.requestFocus() }.isSuccess) return@LaunchedEffect
        listState.scrollToItem(0)
        withFrameNanos { }
        runCatching { tabFocus.requestFocus() }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().background(NuvioTheme.colors.Background),
        contentPadding = PaddingValues(start = NuvioTheme.spacing.xxxl, end = NuvioTheme.spacing.xxxl, top = NuvioTheme.spacing.xl, bottom = NuvioTheme.spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth().padding(bottom = NuvioTheme.spacing.lg), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                JournalTab.entries.forEach { entry ->
                    com.nuvio.tv.BarPill(
                        label = stringResource(
                            when (entry) {
                                JournalTab.Diary -> R.string.interval_journal_diary
                                JournalTab.Ratings -> R.string.interval_journal_ratings
                                JournalTab.ToRate -> R.string.interval_journal_to_rate
                                JournalTab.Stats -> R.string.interval_journal_stats
                            }
                        ),
                        selected = entry == tab,
                        focusRequester = if (entry == tab) tabFocus else null,
                        onClick = { tab = entry }
                    )
                }
                Spacer(Modifier.weight(1f))
                com.nuvio.tv.BarPill(
                    label = stringResource(R.string.interval_journal_import),
                    selected = false,
                    focusRequester = null,
                    onClick = viewModel::startImport
                )
                com.nuvio.tv.BarPill(
                    label = stringResource(R.string.interval_journal_export),
                    selected = false,
                    focusRequester = null,
                    onClick = viewModel::startExport
                )
            }
        }
        val loaded = journal ?: return@LazyColumn
        when (tab) {
            JournalTab.Diary -> diary(loaded.diary, rows, onNavigateToDetail)
            JournalTab.Ratings -> ratings(loaded, rows, onNavigateToDetail)
            JournalTab.ToRate -> toRate(loaded.toRate, rows, onNavigateToDetail)
            JournalTab.Stats -> {
                favourites(favourites, rows, onNavigateToDetail)
                item { Stats(loaded.stats) }
            }
        }
    }
    export?.let { state ->
        Dialog(onDismissRequest = viewModel::stopExport, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            QrCodeOverlay(
                qrBitmap = state.qr,
                serverUrl = state.url,
                instruction = stringResource(state.error ?: R.string.interval_journal_export_qr),
                onClose = viewModel::stopExport
            )
        }
    }
    import?.let { state ->
        Dialog(onDismissRequest = viewModel::stopImport, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            QrCodeOverlay(
                qrBitmap = state.qr,
                serverUrl = state.url,
                instruction = stringResource(state.error ?: R.string.interval_journal_import_qr),
                status = state.status,
                onClose = viewModel::stopImport
            )
        }
    }
}

private fun LazyListScope.diary(diary: List<DiaryEntry>, rows: RowFocus, onOpen: (String, String, String?) -> Unit) {
    if (diary.isEmpty()) {
        item { Empty(stringResource(R.string.interval_journal_empty_diary)) }
        return
    }
    diary.groupBy { it.watchedAt.date().withDayOfMonth(1) }.forEach { (month, entries) ->
        item(key = "month:$month") {
            Text(
                text = month.format(monthFormat),
                style = MaterialTheme.typography.titleMedium,
                color = NuvioTheme.colors.TextSecondary,
                modifier = Modifier.padding(top = NuvioTheme.spacing.md, bottom = 4.dp)
            )
        }
        items(entries, key = { "${it.contentId}:${it.season}:${it.episode}:${it.watchedAt}" }) { entry ->
            JournalRow(
                rows = rows,
                rowKey = "${entry.contentId}:${entry.season}:${entry.episode}:${entry.watchedAt}",
                poster = entry.poster,
                title = entry.title,
                detail = listOfNotNull(
                    entry.episode?.let { stringResource(R.string.season_episode_format, entry.season ?: 0, it) },
                    entry.watchedAt.date().format(dayFormat)
                ).joinToString("   "),
                rating = entry.rating,
                onClick = { onOpen(entry.contentId, entry.contentType, null) }
            )
        }
    }
}

private fun LazyListScope.favourites(favourites: List<Favourite>, rows: RowFocus, onOpen: (String, String, String?) -> Unit) {
    if (favourites.isEmpty()) {
        // The stats follow straight after, so the hint needs room below it.
        item { androidx.compose.foundation.layout.Box(Modifier.padding(bottom = NuvioTheme.spacing.xl)) { Empty(stringResource(R.string.interval_journal_favourites_empty)) } }
        return
    }
    for ((isShow, group) in favourites.groupBy { it.isShow }.toSortedMap()) {
        item(key = "fav-heading:$isShow") {
            Heading(stringResource(if (isShow) R.string.interval_journal_favourite_shows else R.string.interval_journal_favourite_films))
        }
        items(group, key = { "fav:${it.contentId}" }) { favourite ->
            JournalRow(
                rows = rows,
                rowKey = "fav:${favourite.contentId}",
                poster = favourite.poster,
                title = favourite.title,
                detail = favourite.year.orEmpty(),
                rating = null,
                onClick = { onOpen(favourite.contentId, favourite.contentType, null) }
            )
        }
    }
}

private fun LazyListScope.toRate(films: List<DiaryEntry>, rows: RowFocus, onOpen: (String, String, String?) -> Unit) {
    if (films.isEmpty()) {
        item { Empty(stringResource(R.string.interval_journal_empty_to_rate)) }
        return
    }
    items(films, key = { "rate:${it.contentId}" }) { film ->
        JournalRow(
            rows = rows,
            rowKey = "rate:${film.contentId}",
            poster = film.poster,
            title = film.title,
            detail = film.watchedAt.date().format(dayFormat),
            rating = null,
            onClick = { onOpen(film.contentId, film.contentType, null) }
        )
    }
}

private fun LazyListScope.ratings(journal: Journal, rows: RowFocus, onOpen: (String, String, String?) -> Unit) {
    if (journal.ratings.isEmpty()) {
        item { Empty(stringResource(R.string.interval_journal_empty_ratings)) }
        return
    }
    items(journal.ratings, key = { "${it.contentId}:${it.season}:${it.episode}:${it.ratedAt}" }) { rating ->
        JournalRow(
            rows = rows,
            rowKey = "${rating.contentId}:${rating.season}:${rating.episode}:${rating.ratedAt}",
            poster = rating.posterUrl,
            title = rating.title.orEmpty(),
            detail = listOfNotNull(
                rating.episode?.let {
                    if (it == com.nuvio.tv.core.tracking.WHOLE_SEASON_EPISODE) stringResource(R.string.episodes_season, rating.season ?: 0)
                    else stringResource(R.string.season_episode_format, rating.season ?: 0, it)
                },
                rating.ratedAt.date().format(dayFormat),
                rating.contentId
                    ?.takeIf { rating.season == null && rating.episode == null }
                    ?.let { journal.episodeAverages[it] }
                    ?.let { stringResource(R.string.interval_journal_episode_average, stars(it)) }
            ).joinToString("   "),
            rating = rating.value,
            onClick = {
                val id = rating.contentId ?: return@JournalRow
                onOpen(id, rating.contentType ?: "movie", null)
            }
        )
    }
}

/** Which row was last opened, so Back from Details can put focus back on it. */
private class RowFocus {
    var opened: String? = null
    var onOpened: (String) -> Unit = {}
    var attached = false
    val requester = FocusRequester()
}

@Composable
private fun JournalRow(
    rows: RowFocus,
    rowKey: String,
    poster: String?,
    title: String,
    detail: String,
    rating: Int?,
    onClick: () -> Unit
) {
    if (rows.opened == rowKey) {
        DisposableEffect(rowKey) {
            rows.attached = true
            onDispose { rows.attached = false }
        }
    }
    LightweightCard(
        onClick = {
            rows.onOpened(rowKey)
            onClick()
        },
        shape = RowShape,
        containerColor = NuvioTheme.colors.BackgroundCard,
        focusedBorder = Border(border = NuvioTheme.focusRing.border(2.dp), shape = RowShape),
        modifier = Modifier.fillMaxWidth().then(
            if (rows.opened == rowKey) Modifier.focusRequester(rows.requester) else Modifier
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (poster != null) {
                AsyncImage(
                    model = poster,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(width = 36.dp, height = 54.dp)
                        .background(NuvioTheme.colors.SurfaceVariant, RoundedCornerShape(4.dp))
                )
                Spacer(Modifier.width(16.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = NuvioTheme.colors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(text = detail, style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary)
            }
            if (rating != null) {
                Text(text = stars(rating), style = MaterialTheme.typography.titleMedium, color = NuvioTheme.colors.Rating)
            }
        }
    }
}

@Composable
private fun Empty(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        color = NuvioTheme.colors.TextSecondary,
        modifier = Modifier.padding(top = NuvioTheme.spacing.lg)
    )
}

@Composable
private fun Stats(stats: JournalStats) {
    Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xl)) {
        Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxxl)) {
            Counts(stringResource(R.string.interval_journal_this_year), stats.thisYear)
            Counts(stringResource(R.string.interval_journal_all_time), stats.allTime)
        }
        stats.topShow?.let { (show, episodes) ->
            Column {
                Heading(stringResource(R.string.interval_journal_top_show))
                Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xl), verticalAlignment = Alignment.Bottom) {
                    Text(text = show, style = MaterialTheme.typography.headlineSmall, color = NuvioTheme.colors.TextPrimary)
                    Count(episodes, stringResource(R.string.interval_journal_episodes))
                }
            }
        }
        if (stats.ratingSpread.any { it > 0 }) {
            Column {
                Heading(stringResource(R.string.interval_journal_rating_spread))
                Spread(stats.ratingSpread)
            }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = NuvioTheme.colors.TextSecondary,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}

@Composable
private fun Counts(heading: String, counts: JournalCounts) {
    Column {
        Heading(heading)
        Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xl)) {
            Count(counts.films, stringResource(R.string.interval_journal_films))
            Count(counts.episodes, stringResource(R.string.interval_journal_episodes))
            Count(counts.shows, stringResource(R.string.interval_journal_shows))
        }
    }
}

@Composable
private fun Count(value: Int, label: String) {
    Column {
        Text(text = "$value", style = MaterialTheme.typography.displaySmall, color = NuvioTheme.colors.TextPrimary, fontWeight = FontWeight.SemiBold)
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary)
    }
}

/** Ten bars, half a star to five stars. */
@Composable
private fun Spread(spread: List<Int>) {
    val most = spread.max().coerceAtLeast(1)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
        spread.forEachIndexed { index, count ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(text = if (count > 0) "$count" else "", style = MaterialTheme.typography.labelSmall, color = NuvioTheme.colors.TextSecondary)
                Box(
                    Modifier
                        .width(28.dp)
                        .height((4 + 76 * count / most).dp)
                        .background(
                            if (count > 0) NuvioTheme.colors.Rating else NuvioTheme.colors.SurfaceVariant,
                            RoundedCornerShape(3.dp)
                        )
                )
                Text(
                    text = stars(index + 1).removePrefix("★ "),
                    style = MaterialTheme.typography.labelSmall,
                    color = NuvioTheme.colors.TextSecondary,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}
