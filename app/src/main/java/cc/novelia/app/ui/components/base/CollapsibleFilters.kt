package cc.novelia.app.ui.components.base

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

@Composable internal fun rememberCloudFilterCollapse(enabled: Boolean, expanded: Boolean, collapse: () -> Unit): NestedScrollConnection {
    val threshold = with(LocalDensity.current) { 32.dp.toPx() }
    val latestCollapse by rememberUpdatedState(collapse)
    return remember(enabled, expanded, threshold) {
        object : NestedScrollConnection {
            var downward = 0f
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (enabled && expanded && source == NestedScrollSource.UserInput) {
                    downward = if (available.y < 0) downward - available.y else 0f
                    if (downward >= threshold) { downward = 0f; latestCollapse() }
                }
                return Offset.Zero
            }
        }
    }
}
