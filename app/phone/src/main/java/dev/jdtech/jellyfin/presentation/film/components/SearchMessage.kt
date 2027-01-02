package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.R as FilmR
import dev.jdtech.jellyfin.film.presentation.search.SearchState
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings

/**
 * Shown instead of the results when the search has failed or found nothing.
 *
 * @param onSearchInDiscover - searches the same text in Discover, null if there is no Discover.
 */
@Composable
fun SearchMessage(
    state: SearchState,
    onRetryClick: () -> Unit,
    onSearchInDiscover: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    // At the top, because the keyboard is usually open
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(
                    horizontal = MaterialTheme.spacings.default,
                    vertical = MaterialTheme.spacings.large,
                ),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.default),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (state.error != null) {
            Message(stringResource(FilmR.string.search_error))
            Button(onClick = onRetryClick) { Text(text = stringResource(CoreR.string.retry)) }
            return@Column
        }
        Message(stringResource(FilmR.string.search_no_results, state.query.trim()))
        if (onSearchInDiscover != null) {
            Button(onClick = { onSearchInDiscover(state.query) }) {
                Text(text = stringResource(FilmR.string.search_in_discover))
            }
        } else {
            Text(
                text = stringResource(FilmR.string.search_no_results_hint),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun Message(text: String) {
    Text(
        text = text,
        modifier = Modifier.widthIn(max = 320.dp),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyLarge,
    )
}

@PreviewLightDark
@Composable
private fun SearchMessagePreview() {
    FindroidTheme {
        Surface {
            Column {
                SearchMessage(SearchState(query = "Pioneer"), {}, {})
                SearchMessage(SearchState(query = "Pioneer"), {}, null)
                SearchMessage(SearchState(query = "Pioneer", error = Exception()), {}, null)
            }
        }
    }
}
