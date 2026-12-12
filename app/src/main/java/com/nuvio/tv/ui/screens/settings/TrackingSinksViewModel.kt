package com.nuvio.tv.ui.screens.settings

import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.core.qr.QrCodeGenerator
import com.nuvio.tv.core.server.DeviceIpAddress
import com.nuvio.tv.core.server.TrackingLoginServer
import com.nuvio.tv.core.tracking.TrackingProviderId
import com.nuvio.tv.core.tracking.sink.TrackingSinkAccount
import com.nuvio.tv.core.tracking.sink.TrackingSinkSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.SecureRandom
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SinkRowUi(
    val providerId: TrackingProviderId,
    val name: String,
    val summary: String,
    val isConnected: Boolean,
    val username: String?,
    val pending: Int,
    val paused: Boolean,
    val attentionCount: Int,
    /** The outcome of the last write, in words, so a stuck queue explains itself. */
    val lastResult: String? = null,
    val autoLog: Boolean,
    /** Earlier watches and ratings not sent yet; offered right after signing in. */
    val pastToSend: Int = 0
)

data class SinkConnectUi(
    val providerId: TrackingProviderId? = null,
    val url: String? = null,
    val qr: Bitmap? = null,
    val error: String? = null
)

@HiltViewModel
class TrackingSinksViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    accounts: Set<@JvmSuppressWildcards TrackingSinkAccount>,
    private val settings: TrackingSinkSettings,
    private val diary: com.nuvio.tv.core.tracking.sink.DiaryService
) : ViewModel() {
    private val accounts = accounts.sortedBy { it.providerId.ordinal }

    val rows: StateFlow<List<SinkRowUi>> = combine(this.accounts.map(::rowFlow)) { it.toList() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _connect = MutableStateFlow(SinkConnectUi())
    val connect: StateFlow<SinkConnectUi> = _connect.asStateFlow()

    private var server: TrackingLoginServer? = null
    private var expiry: Job? = null

    private fun rowFlow(account: TrackingSinkAccount) = combine(
        account.account, account.queue, settings.autoMark(account.providerId)
    ) { state, queue, autoLog ->
        SinkRowUi(
            providerId = account.providerId,
            name = account.displayName,
            summary = account.summary,
            isConnected = state.isConnected,
            username = state.username,
            pending = queue.pending,
            paused = queue.paused,
            attentionCount = queue.attentionCount,
            lastResult = queue.lastResult,
            autoLog = autoLog,
            // Recounted whenever the queue moves, so it drops to 0 once they are queued.
            pastToSend = if (state.isConnected) runCatching { diary.pendingBackfillCount(account.providerId) }.getOrDefault(0) else 0
        )
    }

    /** Starts the one-time phone sign-in page and shows its QR code. */
    fun startConnect(providerId: TrackingProviderId) {
        val account = accounts.firstOrNull { it.providerId == providerId } ?: return
        stopServer()
        val ip = DeviceIpAddress.get(context)
        if (ip == null) {
            _connect.value = SinkConnectUi(providerId, error = context.getString(R.string.tracking_sink_no_network))
            return
        }
        val secret = randomSecret()
        val loginServer = TrackingLoginServer(
            siteName = account.displayName,
            identifierLabel = account.identifierLabel,
            secret = secret,
            login = { identifier, password -> account.connect(identifier, password) },
            onConnected = {
                viewModelScope.launch(Dispatchers.Default) {
                    delay(CLOSE_DELAY_MS) // let the "connected" page reach the phone first
                    stopConnect()
                }
            }
        )
        val started = runCatching {
            loginServer.start(fi.iki.elonen.NanoHTTPD.SOCKET_READ_TIMEOUT, false)
        }.isSuccess
        if (!started) {
            _connect.value = SinkConnectUi(providerId, error = context.getString(R.string.error_server_ports_unavailable))
            return
        }
        server = loginServer
        val url = "http://$ip:${loginServer.listeningPort}/$secret"
        _connect.value = SinkConnectUi(providerId, url = url, qr = QrCodeGenerator.generate(url, 512))
        expiry = viewModelScope.launch {
            delay(LOGIN_WINDOW_MS)
            stopConnect()
        }
    }

    fun stopConnect() {
        stopServer()
        _connect.update { SinkConnectUi() }
    }

    fun disconnect(providerId: TrackingProviderId) {
        val account = accounts.firstOrNull { it.providerId == providerId } ?: return
        viewModelScope.launch { account.disconnect() }
    }

    fun retryNow(providerId: TrackingProviderId) {
        val account = accounts.firstOrNull { it.providerId == providerId } ?: return
        viewModelScope.launch { account.retryNow() }
    }

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun clearMessage() { _message.value = null }

    /** Queues everything already watched (with original dates) for the connected sites. */
    fun sendHistory() {
        viewModelScope.launch {
            _message.value = context.getString(R.string.tracking_sink_sending)
            val n = runCatching { diary.backfill() }.getOrDefault(-1)
            _message.value = when {
                n < 0 -> context.getString(R.string.tracking_sink_history_unreadable)
                n == 0 -> context.getString(R.string.tracking_sink_nothing_new)
                else -> context.getString(R.string.tracking_sink_queued, n)
            }
        }
    }

    fun setAutoLog(providerId: TrackingProviderId, enabled: Boolean) {
        settings.setAutoMark(providerId, enabled)
    }

    private fun stopServer() {
        expiry?.cancel()
        expiry = null
        server?.stop()
        server = null
    }

    override fun onCleared() {
        stopServer()
        super.onCleared()
    }

    private fun randomSecret(): String {
        val alphabet = "abcdefghijkmnpqrstuvwxyz23456789"
        val random = SecureRandom()
        return buildString { repeat(SECRET_LENGTH) { append(alphabet[random.nextInt(alphabet.length)]) } }
    }

    private companion object {
        const val SECRET_LENGTH = 20
        const val LOGIN_WINDOW_MS = 5 * 60_000L
        const val CLOSE_DELAY_MS = 1_500L
    }
}
