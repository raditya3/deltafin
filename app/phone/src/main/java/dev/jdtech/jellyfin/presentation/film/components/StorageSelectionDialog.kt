package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderState
import dev.jdtech.jellyfin.presentation.components.BaseDialog
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings

@Composable
fun StorageSelectionDialog(
    storageLocations: List<String>,
    onSelect: (storageIndex: Int) -> Unit,
    onDismiss: () -> Unit,
    state: DownloaderState = DownloaderState(),
    onSwitchQualityClick: () -> Unit = {},
) {
    BaseDialog(
        title = stringResource(CoreR.string.download_button_description),
        onDismiss = onDismiss,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = MaterialTheme.spacings.default),
        ) {
            state.plan?.let { plan ->
                Row(
                    modifier =
                        Modifier.fillMaxWidth()
                            .padding(horizontal = MaterialTheme.spacings.default),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = describe(plan),
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    SwitchQualityButton(state, onSwitchQualityClick)
                }
            }
            Text(
                text = stringResource(CoreR.string.download_save_to),
                modifier =
                    Modifier.padding(
                        start = MaterialTheme.spacings.default,
                        top = MaterialTheme.spacings.medium,
                        end = MaterialTheme.spacings.default,
                    ),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleSmall,
            )
            storageLocations.forEachIndexed { i, storageLocation ->
                Row(
                    modifier =
                        Modifier.fillMaxWidth()
                            .height(48.dp)
                            .clickable { onSelect(i) }
                            .padding(horizontal = MaterialTheme.spacings.default),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text = storageLocation, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

@Composable
@Preview
private fun StorageSelectionDialogPreview() {
    FindroidTheme {
        StorageSelectionDialog(
            storageLocations = listOf("Internal", "External"),
            onSelect = {},
            onDismiss = {},
        )
    }
}
