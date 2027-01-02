package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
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
    val hasError = state.error != null
    val text =
        if (hasError) stringResource(FilmR.string.search_error)
        else stringResource(FilmR.string.search_no_results, state.query.trim())
    val hint =
        stringResource(FilmR.string.search_no_results_hint).takeIf {
            !hasError && onSearchInDiscover == null
        }
    val button: @Composable () -> Unit = {
        if (hasError) {
            Button(onClick = onRetryClick) { Text(text = stringResource(CoreR.string.retry)) }
        } else if (onSearchInDiscover != null) {
            Button(onClick = { onSearchInDiscover(state.query) }) {
                Text(text = stringResource(FilmR.string.search_in_discover))
            }
        }
    }

    val isLow =
        !currentWindowAdaptiveInfo()
            .windowSizeClass
            .isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND)
    val scrollModifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState())
    if (isLow) {
        // In landscape the keyboard leaves only room for a single row
        Row(
            modifier =
                scrollModifier.padding(
                    horizontal = MaterialTheme.spacings.default,
                    vertical = MaterialTheme.spacings.small,
                ),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.default),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Message(text, hint, TextAlign.Start, Modifier.weight(1f))
            button()
        }
    } else {
        // At the top, because the keyboard is usually open
        Column(
            modifier =
                scrollModifier.padding(
                    horizontal = MaterialTheme.spacings.default,
                    vertical = MaterialTheme.spacings.large,
                ),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.default),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Message(text, hint, TextAlign.Center, Modifier.widthIn(max = 320.dp))
            button()
        }
    }
}

@Composable
private fun Message(text: String, hint: String?, textAlign: TextAlign, modifier: Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.extraSmall),
    ) {
        Text(
            text = text,
            modifier = Modifier.fillMaxWidth(),
            textAlign = textAlign,
            style = MaterialTheme.typography.bodyLarge,
        )
        if (hint != null) {
            Text(
                text = hint,
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = textAlign,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@PreviewLightDark
@Preview(widthDp = 800, heightDp = 360)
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
