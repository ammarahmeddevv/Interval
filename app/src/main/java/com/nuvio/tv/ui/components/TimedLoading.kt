package com.nuvio.tv.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

/** Spec 5.3: no loading indicator outlives this; it turns into an error with Retry. */
const val LOADING_TIMEOUT_MS = 12_000L

/**
 * Shows [loading] while it is on screen, and after [LOADING_TIMEOUT_MS] an [ErrorState] with
 * [message] instead. Retry calls [onRetry] and shows [loading] again for another full window.
 */
@Composable
fun TimedLoading(
    message: String,
    onRetry: () -> Unit,
    loading: @Composable () -> Unit
) {
    var attempt by remember { mutableIntStateOf(0) }
    var timedOut by remember { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        timedOut = false
        delay(LOADING_TIMEOUT_MS)
        timedOut = true
    }
    if (timedOut) {
        ErrorState(
            message = message,
            onRetry = {
                attempt++
                onRetry()
            },
            focusRetry = true
        )
    } else {
        loading()
    }
}
