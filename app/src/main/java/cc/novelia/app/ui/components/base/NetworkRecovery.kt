package cc.novelia.app.ui.components.base

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.network.NetworkStatus
import cc.novelia.app.data.network.isRecoverableNetworkFailure
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

internal val LocalNetworkStatus = staticCompositionLocalOf<StateFlow<NetworkStatus>?> { null }

@Composable private fun networkStatus() = LocalNetworkStatus.current
    ?: (LocalContext.current.applicationContext as? NoveliaApplication)?.ech?.networkStatus

/** One retry per failed visible load and later network generation. Leaving the page cancels the observer. */
@Composable internal fun NetworkRecoveryEffect(error: Throwable?, onRetry: () -> Unit) {
    val network = networkStatus() ?: return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val retry by rememberUpdatedState(onRetry)
    val failedState = remember(error, network) { network.value }
    LaunchedEffect(error, lifecycle, network) {
        if (!error.isRecoverableNetworkFailure()) return@LaunchedEffect
        var retried = false
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (!retried) {
                network.first { it.ready && (it.generation > failedState.generation || !failedState.ready) }
                retried = true
                retry()
            }
        }
    }
}

@Composable internal fun networkReconnecting(): Boolean {
    val network = networkStatus() ?: return false
    val state by network.collectAsStateWithLifecycle()
    return state.recovering > 0
}
