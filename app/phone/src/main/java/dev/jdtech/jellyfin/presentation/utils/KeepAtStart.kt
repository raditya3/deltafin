package dev.jdtech.jellyfin.presentation.utils

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect

/**
 * Keeps a list at its start when something is added before the first item. Without this, the list
 * stays on the item that was first until then, and the new ones are out of sight. Nothing moves
 * once the user has scrolled.
 */
@Composable
fun KeepAtStart(listState: LazyListState) {
    SideEffect {
        if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) {
            listState.requestScrollToItem(0)
        }
    }
}
