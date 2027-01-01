package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.downloader.EpisodeDownloadAction
import dev.jdtech.jellyfin.core.presentation.downloader.EpisodeDownloadState
import dev.jdtech.jellyfin.download.EpisodeDownloadProgress
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings

@Composable
fun DownloadEpisodesButton(onClick: () -> Unit) {
    FilledTonalIconButton(onClick = onClick) {
        Icon(
            painter = painterResource(CoreR.drawable.ic_download),
            contentDescription = stringResource(CoreR.string.episode_downloads_title),
        )
    }
}

/** What is left to download of a show or season, and the sheet to download more of it. */
@Composable
fun EpisodeDownloadSection(
    state: EpisodeDownloadState,
    onAction: (EpisodeDownloadAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    var isCancelDialogOpen by rememberSaveable { mutableStateOf(false) }

    if (state.progress.remaining > 0 || state.progress.failed > 0) {
        ProgressRow(
            progress = state.progress,
            onCancelClick = { isCancelDialogOpen = true },
            modifier = modifier,
        )
    }
    state.sheet?.let { EpisodeDownloadSheet(state = it, onAction = onAction) }
    if (isCancelDialogOpen) {
        CancelDialog(
            onCancel = {
                isCancelDialogOpen = false
                onAction(EpisodeDownloadAction.CancelAll)
            },
            onDismiss = { isCancelDialogOpen = false },
        )
    }
}

@Composable
private fun ProgressRow(
    progress: EpisodeDownloadProgress,
    onCancelClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(top = MaterialTheme.spacings.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            if (progress.remaining > 0) {
                Text(
                    text =
                        pluralStringResource(
                            CoreR.plurals.episode_downloads_remaining,
                            progress.remaining,
                            progress.remaining,
                        ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            progress.waitText?.let {
                Text(
                    text = it.asString(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (progress.failed > 0) {
                Text(
                    text =
                        pluralStringResource(
                            CoreR.plurals.episode_downloads_failed,
                            progress.failed,
                            progress.failed,
                        ),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        TextButton(onClick = onCancelClick) {
            Text(text = stringResource(CoreR.string.episode_downloads_cancel))
        }
    }
}

@Composable
private fun CancelDialog(onCancel: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        title = { Text(text = stringResource(CoreR.string.episode_downloads_cancel_title)) },
        text = { Text(text = stringResource(CoreR.string.episode_downloads_cancel_message)) },
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onCancel) {
                Text(text = stringResource(CoreR.string.episode_downloads_cancel))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(CoreR.string.episode_downloads_keep))
            }
        },
    )
}

@PreviewLightDark
@Composable
private fun EpisodeDownloadSectionPreview() {
    FindroidTheme {
        EpisodeDownloadSection(
            state =
                EpisodeDownloadState(
                    progress =
                        EpisodeDownloadProgress(
                            remaining = 4,
                            failed = 1,
                            waitText = UiText.StringResource(CoreR.string.download_wait_network),
                        ),
                ),
            onAction = {},
        )
    }
}
