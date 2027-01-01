package dev.jdtech.jellyfin.presentation.seerr.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia

/** Posters from edge to edge, or wide pictures with a title, where the status is what matters. */
@Composable
fun SeerrRow(
    title: String,
    items: List<SeerrMedia>,
    padding: PaddingValues,
    onMediaClick: (SeerrMedia) -> Unit,
    isWide: Boolean = false,
) {
    SeerrRow(title, items, { "${it.type}-${it.id}" }, padding) { media ->
        if (isWide) {
            SeerrWideCard(media, onClick = { onMediaClick(media) }, Modifier.width(260.dp))
        } else {
            SeerrPosterCard(media, onClick = { onMediaClick(media) }, Modifier.width(128.dp))
        }
    }
}

@Composable
fun <T> SeerrRow(
    title: String,
    items: List<T>,
    itemKey: (T) -> Any,
    padding: PaddingValues,
    itemContent: @Composable (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
        Text(
            text = title,
            modifier = Modifier.padding(padding),
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleLarge,
        )
        LazyRow(
            // Starts over when there is a new first one, which would be hidden otherwise
            state = key(items.firstOrNull()?.let(itemKey)) { rememberLazyListState() },
            contentPadding = padding,
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        ) {
            items(items, key = itemKey) { itemContent(it) }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun SeerrRowPreview() {
    FindroidTheme {
        SeerrRow(
            title = "My requests",
            items = List(3) { dummySeerrMedia.copy(id = it) },
            padding = PaddingValues(horizontal = 24.dp),
            onMediaClick = {},
            isWide = true,
        )
    }
}
