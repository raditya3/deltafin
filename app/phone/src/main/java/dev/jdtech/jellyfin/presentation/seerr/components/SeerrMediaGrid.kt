package dev.jdtech.jellyfin.presentation.seerr.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.GridCellsAdaptiveWithMinColumns
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia

/** What was found, which continues at the end. The [header] is above it, and scrolls with it. */
@Composable
fun SeerrMediaGrid(
    items: List<SeerrMedia>,
    isLoading: Boolean,
    hasMore: Boolean,
    error: UiText?,
    emptyText: String?,
    contentPadding: PaddingValues,
    onMediaClick: (SeerrMedia) -> Unit,
    onConnectClick: () -> Unit,
    onRetryClick: () -> Unit,
    onEndReached: () -> Unit,
    header: (@Composable () -> Unit)? = null,
) {
    if (items.isEmpty() && header == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            when {
                isLoading -> CircularProgressIndicator()
                error != null ->
                    SeerrError(
                        error = error,
                        onRetryClick = onRetryClick,
                        onConnectClick = onConnectClick,
                    )
                emptyText != null -> Text(text = emptyText)
            }
        }
        return
    }
    LazyVerticalGrid(
        columns = GridCellsAdaptiveWithMinColumns(minSize = 104.dp, minColumns = 2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
    ) {
        if (header != null) {
            item(key = "header", span = { GridItemSpan(maxLineSpan) }) { header() }
        }
        items(items, key = { "${it.type}-${it.id}" }) { media ->
            SeerrSearchCard(media = media, onClick = { onMediaClick(media) })
        }
        if (hasMore) {
            item(key = "more", span = { GridItemSpan(maxLineSpan) }) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (error != null) {
                        SeerrError(error = error, onRetryClick = onEndReached)
                    } else {
                        // Starts again after every page, for as long as the end is visible
                        LaunchedEffect(items.size) { onEndReached() }
                        CircularProgressIndicator()
                    }
                }
            }
        }
    }
}
