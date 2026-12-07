package com.nuvio.tv.ui.screens.stream

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme

/** The link a stream plays from: its URL, external URL, or a magnet for a torrent. Null for YouTube. */
internal fun streamLink(stream: Stream): String? =
    stream.url?.takeIf { it.isNotBlank() }
        ?: stream.externalUrl?.takeIf { it.isNotBlank() }
        ?: stream.infoHash?.takeIf { it.isNotBlank() }?.let { "magnet:?xt=urn:btih:$it" }

/** Spec 4.7: long-press on a source shows its full release name and offers Copy link. */
@Composable
internal fun StreamDetailsDialog(stream: Stream, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val link = remember(stream) { streamLink(stream) }
    val firstButton = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstButton.requestFocus() } }
    val buttonColors = ButtonDefaults.colors(
        containerColor = NuvioTheme.colors.BackgroundCard,
        contentColor = NuvioTheme.colors.TextPrimary
    )
    NuvioDialog(
        onDismiss = onDismiss,
        title = stream.getDisplayNameOrNull() ?: stringResource(R.string.stream_unknown),
        width = 720.dp
    ) {
        stream.getDisplayDescription()?.takeIf { it.isNotBlank() }?.let {
            Text(text = it, style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
            if (link != null) {
                Button(
                    onClick = {
                        context.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText("link", link))
                        Toast.makeText(context, R.string.interval_stream_link_copied, Toast.LENGTH_SHORT).show()
                        onDismiss()
                    },
                    modifier = Modifier.focusRequester(firstButton),
                    colors = buttonColors
                ) { Text(stringResource(R.string.interval_stream_copy_link)) }
            }
            Button(
                onClick = onDismiss,
                modifier = if (link == null) Modifier.focusRequester(firstButton) else Modifier,
                colors = buttonColors
            ) { Text(stringResource(R.string.action_close)) }
        }
    }
}
