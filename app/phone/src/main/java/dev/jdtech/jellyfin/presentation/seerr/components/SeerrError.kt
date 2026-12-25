package dev.jdtech.jellyfin.presentation.seerr.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.seerr.R as SeerrR

/** Shown instead of the content when there is nothing else to show. */
@Composable
fun SeerrError(
    error: UiText,
    onRetryClick: () -> Unit,
    modifier: Modifier = Modifier,
    onConnectClick: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.padding(MaterialTheme.spacings.default),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = error.asString(), textAlign = TextAlign.Center)
        Button(onClick = onRetryClick) { Text(text = stringResource(CoreR.string.retry)) }
        if (onConnectClick != null) {
            OutlinedButton(onClick = onConnectClick) {
                Text(text = stringResource(SeerrR.string.seerr_connection))
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun SeerrErrorPreview() {
    FindroidTheme {
        SeerrError(
            error = UiText.StringResource(SeerrR.string.seerr_error_unreachable),
            onRetryClick = {},
            onConnectClick = {},
        )
    }
}
