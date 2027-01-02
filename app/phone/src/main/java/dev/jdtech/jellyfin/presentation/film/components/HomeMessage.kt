package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.R as FilmR
import dev.jdtech.jellyfin.film.presentation.home.HomeAction
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import kotlinx.coroutines.delay

/** Says why the home screen is empty, and leads to what can be watched without the server. */
@Composable
fun HomeMessage(
    isLoading: Boolean,
    hasError: Boolean,
    onAction: (HomeAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    // On a fast connection it would only flash
    var isSlow by remember { mutableStateOf(false) }
    LaunchedEffect(isLoading) {
        isSlow = false
        if (isLoading) {
            delay(SLOW_MILLIS)
            isSlow = true
        }
    }
    // An error is already known while the other parts are still loading
    if (!hasError && !isSlow) return

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
    ) {
        Text(
            text =
                stringResource(
                    if (hasError) FilmR.string.home_error else FilmR.string.home_loading,
                ),
            style = MaterialTheme.typography.bodyLarge,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
            Button(onClick = { onAction(HomeAction.OnDownloadsClick) }) {
                Text(text = stringResource(FilmR.string.home_open_downloads))
            }
            if (hasError && !isLoading) {
                OutlinedButton(onClick = { onAction(HomeAction.OnRetryClick) }) {
                    Text(text = stringResource(CoreR.string.retry))
                }
            }
        }
    }
}

private const val SLOW_MILLIS = 1500L

@Preview(showBackground = true)
@Composable
private fun HomeMessagePreview() {
    FindroidTheme { HomeMessage(isLoading = false, hasError = true, onAction = {}) }
}
