@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.tracking.TrackingProviderId
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme

/** The "Film & TV diaries" card: one row per write-only site (Letterboxd, Serializd). */
@Composable
internal fun TrackingSinksGroupCard(
    rows: List<SinkRowUi>,
    onClick: (TrackingProviderId) -> Unit
) {
    if (rows.isEmpty()) return
    SettingsGroupCard(
        title = stringResource(R.string.tracking_sinks_title),
        subtitle = stringResource(R.string.tracking_sinks_subtitle)
    ) {
        rows.forEach { row ->
            val needsReconnect = row.isConnected && row.paused
            SettingsActionRow(
                title = row.name,
                subtitle = when {
                    needsReconnect -> stringResource(R.string.tracking_sink_queue_paused)
                    row.isConnected && !row.autoLog -> stringResource(R.string.tracking_sink_auto_log_paused, row.username.orEmpty())
                    row.isConnected -> stringResource(R.string.tracking_sink_connected_as, row.username.orEmpty())
                    else -> row.summary
                },
                value = when {
                    needsReconnect -> stringResource(R.string.tracking_sink_needs_reconnect)
                    row.isConnected && row.pending > 0 -> stringResource(R.string.tracking_sink_queue_pending, row.pending)
                    row.isConnected -> stringResource(R.string.tracking_sink_up_to_date)
                    else -> stringResource(R.string.tracking_status_disconnected)
                },
                valueColor = when {
                    needsReconnect -> NuvioTheme.colors.Warning
                    else -> NuvioTheme.colors.TextSecondary
                },
                onClick = { onClick(row.providerId) }
            )
        }
    }
}

@Composable
internal fun TrackingSinkDialog(
    row: SinkRowUi,
    connect: SinkConnectUi,
    onStartConnect: () -> Unit,
    onStopConnect: () -> Unit,
    onAutoLogChanged: (Boolean) -> Unit,
    onRetry: () -> Unit,
    onDisconnect: () -> Unit,
    onDismiss: () -> Unit,
    onSendHistory: () -> Unit = {},
    message: String? = null
) {
    val showSignIn = !row.isConnected || row.paused

    LaunchedEffect(row.providerId, showSignIn) {
        if (showSignIn && connect.providerId != row.providerId) onStartConnect()
    }

    NuvioDialog(
        onDismiss = {
            onStopConnect()
            onDismiss()
        },
        title = row.name,
        subtitle = if (row.isConnected && !row.paused) stringResource(R.string.tracking_sink_connected_as, row.username.orEmpty()) else null,
        width = 760.dp,
        suppressFirstKeyUp = false
    ) {
        if (showSignIn) {
            SignInContent(row, connect, onStartConnect, onDisconnect)
        } else {
            ConnectedContent(row, onAutoLogChanged, onRetry, onDisconnect, onSendHistory, message)
        }
    }
}

@Composable
private fun SignInContent(
    row: SinkRowUi,
    connect: SinkConnectUi,
    onStartConnect: () -> Unit,
    onDisconnect: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
    ) {
        Text(
            text = stringResource(R.string.tracking_sink_connect_instruction, row.name),
            style = MaterialTheme.typography.bodyMedium,
            color = NuvioTheme.colors.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        when {
            connect.error != null -> {
                Text(
                    text = connect.error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.colors.Error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                SettingsDialogActionRow(horizontalAlignment = Alignment.CenterHorizontally) {
                    SettingsDialogActionButton(
                        text = stringResource(R.string.action_retry),
                        onClick = onStartConnect,
                        primary = true
                    )
                }
            }
            connect.qr != null && connect.providerId == row.providerId -> {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Image(
                        bitmap = connect.qr.asImageBitmap(),
                        contentDescription = stringResource(R.string.tracking_sink_connect_waiting),
                        modifier = Modifier.size(180.dp),
                        contentScale = ContentScale.Fit
                    )
                }
                Text(
                    text = connect.url.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = NuvioTheme.colors.TextTertiary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = stringResource(R.string.tracking_sink_connect_waiting),
                    style = MaterialTheme.typography.bodySmall,
                    color = NuvioTheme.colors.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        Text(
            text = stringResource(R.string.tracking_sink_privacy),
            style = MaterialTheme.typography.bodySmall,
            color = NuvioTheme.colors.TextTertiary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        if (row.isConnected) {
            SettingsDialogActionRow(horizontalAlignment = Alignment.CenterHorizontally) {
                SettingsDialogActionButton(
                    text = stringResource(R.string.tracking_sink_disconnect),
                    onClick = onDisconnect
                )
            }
        }
    }
}

@Composable
private fun ConnectedContent(
    row: SinkRowUi,
    onAutoLogChanged: (Boolean) -> Unit,
    onRetry: () -> Unit,
    onDisconnect: () -> Unit,
    onSendHistory: () -> Unit,
    message: String?
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
    ) {
        Text(
            text = row.summary,
            style = MaterialTheme.typography.bodyMedium,
            color = NuvioTheme.colors.TextSecondary
        )
        Text(
            text = when {
                row.attentionCount > 0 -> stringResource(R.string.tracking_sink_queue_attention, row.attentionCount)
                row.pending > 0 -> stringResource(R.string.tracking_sink_queue_pending, row.pending)
                else -> stringResource(R.string.tracking_sink_queue_idle)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (row.attentionCount > 0) NuvioTheme.colors.Warning else NuvioTheme.colors.TextPrimary
        )
        row.lastResult?.let {
            Text(
                text = stringResource(R.string.tracking_sink_last_write, it),
                style = MaterialTheme.typography.bodySmall,
                color = NuvioTheme.colors.TextSecondary
            )
        }
        SettingsDialogActionRow(horizontalAlignment = Alignment.Start) {
            SettingsDialogActionButton(
                text = stringResource(
                    R.string.tracking_sink_auto_log
                ) + ": " + stringResource(
                    if (row.autoLog) R.string.tracking_sink_auto_log_on else R.string.tracking_sink_auto_log_off
                ),
                onClick = { onAutoLogChanged(!row.autoLog) },
                primary = true
            )
            if (row.pending > 0) {
                SettingsDialogActionButton(
                    text = stringResource(R.string.tracking_sink_retry),
                    onClick = onRetry
                )
            }
            SettingsDialogActionButton(
                text = stringResource(R.string.tracking_sink_disconnect),
                onClick = onDisconnect
            )
        }
        if (row.pastToSend > 0) {
            Text(
                text = stringResource(R.string.tracking_sink_past_waiting, row.pastToSend, row.name),
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextPrimary
            )
            Text(
                text = stringResource(R.string.tracking_sink_past_note),
                style = MaterialTheme.typography.bodySmall,
                color = NuvioTheme.colors.TextSecondary
            )
            SettingsDialogActionRow(horizontalAlignment = Alignment.Start) {
                SettingsDialogActionButton(text = stringResource(R.string.tracking_sink_send_past, row.pastToSend), onClick = onSendHistory, primary = true)
            }
        }
        if (message != null) {
            Text(message, style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary)
        }

    }
}
