package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.downloader.DeleteDownloadsAction
import dev.jdtech.jellyfin.core.presentation.downloader.DeleteDownloadsState
import dev.jdtech.jellyfin.download.StoredDownload
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import java.util.UUID

/** Opens [DeleteDownloads] for a movie, show or season. */
@Composable
fun DeleteDownloadsButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    FilledTonalIconButton(onClick = onClick, modifier = modifier) {
        Icon(
            painter = painterResource(CoreR.drawable.ic_trash),
            contentDescription = stringResource(CoreR.string.delete_downloads),
        )
    }
}

/** Asks before anything is deleted, and lets the user choose if there are several episodes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeleteDownloads(state: DeleteDownloadsState?, onAction: (DeleteDownloadsAction) -> Unit) {
    if (state == null) return
    if (state.downloads.size == 1) {
        DeleteDialog(state, state.downloads.single(), onAction)
        return
    }
    ModalBottomSheet(
        onDismissRequest = { onAction(DeleteDownloadsAction.Close) },
        sheetState =
            rememberBottomSheetState(
                initialValue = SheetValue.Hidden,
                enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
            ),
    ) {
        SheetContent(state, onAction)
    }
}

@Composable
private fun DeleteDialog(
    state: DeleteDownloadsState,
    download: StoredDownload,
    onAction: (DeleteDownloadsAction) -> Unit,
) {
    val name = episodeName(download)
    DeleteDownloadDialog(
        name = if (download.seasonNumber == null) name else "${state.title}, $name",
        details = details(download),
        onDelete = { onAction(DeleteDownloadsAction.Delete) },
        onDismiss = { onAction(DeleteDownloadsAction.Close) },
        isEnabled = !state.isDeleting,
    )
}

@Composable
private fun SheetContent(
    state: DeleteDownloadsState,
    onAction: (DeleteDownloadsAction) -> Unit,
) {
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .padding(
                    start = MaterialTheme.spacings.default,
                    end = MaterialTheme.spacings.default,
                    bottom = MaterialTheme.spacings.medium,
                ),
    ) {
        Text(
            text = stringResource(CoreR.string.delete_downloads),
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            text = state.title,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
        )
        SelectionRow(state, onAction)
        HorizontalDivider()
        // The button stays visible below, also in landscape and with large texts
        LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
            items(items = state.downloads, key = { it.sourceId }) { download ->
                DownloadRow(
                    download = download,
                    isSelected = download.sourceId in state.selectedIds,
                    onSelect = {
                        onAction(DeleteDownloadsAction.Select(download.sourceId, it))
                    },
                )
            }
        }
        val count = state.selected.size
        Button(
            onClick = { onAction(DeleteDownloadsAction.Delete) },
            modifier =
                Modifier.fillMaxWidth()
                    .padding(top = MaterialTheme.spacings.small)
                    .heightIn(min = 48.dp),
            enabled = count > 0 && !state.isDeleting,
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
        ) {
            Text(
                text =
                    if (count == 0) stringResource(CoreR.string.delete_downloads)
                    else
                        stringResource(
                            CoreR.string.episode_downloads_with_size,
                            pluralStringResource(
                                CoreR.plurals.delete_downloads_episodes,
                                count,
                                count,
                            ),
                            formatSize(state.selectedBytes),
                        ),
            )
        }
    }
}

@Composable
private fun SelectionRow(
    state: DeleteDownloadsState,
    onAction: (DeleteDownloadsAction) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val toggleState =
            when {
                state.isEverythingSelected -> ToggleableState.On
                state.selected.isEmpty() -> ToggleableState.Off
                else -> ToggleableState.Indeterminate
            }
        Row(
            modifier =
                Modifier.weight(1f)
                    .triStateToggleable(state = toggleState, role = Role.Checkbox) {
                        onAction(DeleteDownloadsAction.SelectAll(!state.isEverythingSelected))
                    }
                    .heightIn(min = 56.dp),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TriStateCheckbox(state = toggleState, onClick = null)
            Text(text = stringResource(CoreR.string.delete_downloads_all))
        }
        if (state.canSelectWatched) {
            TextButton(onClick = { onAction(DeleteDownloadsAction.SelectWatched) }) {
                Text(text = stringResource(CoreR.string.delete_downloads_only_watched))
            }
        }
    }
}

@Composable
private fun DownloadRow(
    download: StoredDownload,
    isSelected: Boolean,
    onSelect: (Boolean) -> Unit,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .toggleable(value = isSelected, role = Role.Checkbox, onValueChange = onSelect)
                .heightIn(min = 56.dp),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = isSelected, onCheckedChange = null)
        Column {
            Text(
                text = episodeName(download),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = details(download),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** Only the name of a movie. */
@Composable
private fun episodeName(download: StoredDownload): String {
    val season = download.seasonNumber ?: return download.name
    val episode = download.episodeNumber ?: return download.name
    return episodeName(season, episode, download.name)
}

/** For example "S1:E4 · Pilot". */
@Composable
internal fun episodeName(season: Int, episode: Int, name: String): String =
    "${stringResource(CoreR.string.episode_downloads_position, season, episode)} · $name"

@Composable
private fun details(download: StoredDownload): String =
    listOfNotNull(
            formatSize(download.bytes),
            stringResource(CoreR.string.delete_downloads_watched).takeIf { download.isWatched },
            stringResource(CoreR.string.delete_downloads_unfinished).takeIf {
                !download.isFinished
            },
        )
        .joinToString(" · ")

@PreviewLightDark
@Composable
private fun DeleteDownloadsPreview() {
    FindroidTheme {
        Surface {
            SheetContent(
                state =
                    DeleteDownloadsState(
                        title = "Test show",
                        downloads =
                            List(5) {
                                StoredDownload(
                                    itemId = UUID(0, it.toLong()),
                                    sourceId = "$it",
                                    name = "Episode ${it + 1}",
                                    seasonNumber = 1,
                                    episodeNumber = it + 1,
                                    bytes = 260_000_000,
                                    isFinished = it < 4,
                                    isWatched = it < 2,
                                )
                            },
                        selectedIds = setOf("0", "1"),
                    ),
                onAction = {},
            )
        }
    }
}
