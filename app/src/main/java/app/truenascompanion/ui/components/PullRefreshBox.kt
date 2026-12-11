package app.truenascompanion.ui.components

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.truenascompanion.ui.launch.RefreshOnReturn

/**
 * Material pull-to-refresh that also reloads (1.13.0) when the app comes back after about 30 seconds in the
 * background, so every screen with pull-to-refresh shows fresh data on return.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PullRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    RefreshOnReturn(onRefresh = onRefresh)
    PullToRefreshBox(isRefreshing = isRefreshing, onRefresh = onRefresh, modifier = modifier, content = content)
}
