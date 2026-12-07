package com.nuvio.tv.ui.screens.journal

import android.content.Context
import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.core.qr.QrCodeGenerator
import com.nuvio.tv.core.server.DeviceIpAddress
import com.nuvio.tv.core.server.LetterboxdExportServer
import com.nuvio.tv.core.server.LetterboxdImportServer
import com.nuvio.tv.core.util.readAppLogoBytes
import com.nuvio.tv.data.local.FavouritesStore
import com.nuvio.tv.data.local.LocalRatingsStore
import com.nuvio.tv.data.local.WatchedItemsPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** The Letterboxd export dialog: a QR to the TV's own page, or why there isn't one. */
data class LetterboxdExportState(val qr: Bitmap? = null, val url: String? = null, @StringRes val error: Int? = null, val status: String? = null)

@HiltViewModel
class JournalViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    watchedItems: WatchedItemsPreferences,
    localRatings: LocalRatingsStore,
    private val importer: LetterboxdImporter,
    favouritesStore: FavouritesStore
) : ViewModel() {
    val favourites = favouritesStore.favourites

    /** Null until the first read, so the screen can tell loading from empty. */
    val journal: StateFlow<Journal?> = combine(watchedItems.allItems, localRatings.ratings) { watched, ratings ->
        buildJournal(watched, ratings.values)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val mutableExport = MutableStateFlow<LetterboxdExportState?>(null)
    val export: StateFlow<LetterboxdExportState?> = mutableExport.asStateFlow()
    private var server: LetterboxdExportServer? = null

    fun startExport() {
        stopServer()
        val ip = DeviceIpAddress.get(context)
            ?: return run { mutableExport.value = LetterboxdExportState(error = R.string.error_network_required) }
        val started = LetterboxdExportServer.startOnAvailablePort(csv = { letterboxdCsv(journal.value ?: Journal()) })
            ?: return run { mutableExport.value = LetterboxdExportState(error = R.string.error_server_ports_unavailable) }
        server = started
        val url = "http://$ip:${started.listeningPort}"
        mutableExport.value = LetterboxdExportState(qr = QrCodeGenerator.generate(url, 512), url = url)
    }

    fun stopExport() {
        stopServer()
        mutableExport.value = null
    }

    private fun stopServer() {
        server?.stop()
        server = null
    }

    private val mutableImport = MutableStateFlow<LetterboxdExportState?>(null)
    val import: StateFlow<LetterboxdExportState?> = mutableImport.asStateFlow()
    private var importServer: LetterboxdImportServer? = null
    private var importJob: Job? = null

    fun startImport() {
        stopImport()
        val ip = DeviceIpAddress.get(context)
            ?: return run { mutableImport.value = LetterboxdExportState(error = R.string.error_network_required) }
        val logo = context.readAppLogoBytes()
        val started = LetterboxdImportServer.startOnAvailablePort(context, onUpload = ::onUpload, logoProvider = { logo })
            ?: return run { mutableImport.value = LetterboxdExportState(error = R.string.error_server_ports_unavailable) }
        importServer = started
        val url = "http://$ip:${started.listeningPort}"
        mutableImport.value = LetterboxdExportState(qr = QrCodeGenerator.generate(url, 512), url = url)
    }

    /** Runs on the server's thread: accepts one export at a time and adds it in the background. */
    private fun onUpload(zip: ByteArray): Boolean {
        if (importJob?.isActive == true) return false
        val films = parseLetterboxdExport(zip)?.takeIf { it.isNotEmpty() } ?: return false
        importJob = viewModelScope.launch {
            val result = importer.import(films) { done, total ->
                setImportStatus(context.getString(R.string.interval_journal_import_matching, done, total))
            }
            setImportStatus(
                (if (result.unmatched == 0) context.getString(R.string.interval_journal_import_done, result.added)
                else context.getString(R.string.interval_journal_import_done_unmatched, result.added, result.unmatched)) +
                    (if (result.watchlisted > 0) " " + context.getString(R.string.interval_journal_import_watchlist, result.watchlisted) else "")
            )
        }
        return true
    }

    private fun setImportStatus(status: String) {
        mutableImport.value = mutableImport.value?.copy(status = status)
    }

    /** Closing the dialog mid-import stops it before anything is written. */
    fun stopImport() {
        importJob?.cancel()
        importJob = null
        importServer?.stop()
        importServer = null
        mutableImport.value = null
    }

    override fun onCleared() {
        stopServer()
        stopImport()
        super.onCleared()
    }
}
