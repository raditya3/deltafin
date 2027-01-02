package dev.jdtech.jellyfin.presentation.film.components

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.downloader.EpisodeDownloadAction
import dev.jdtech.jellyfin.core.presentation.downloader.EpisodeDownloadSheetState
import dev.jdtech.jellyfin.core.presentation.dummy.dummyEpisode
import dev.jdtech.jellyfin.download.DownloadPlan
import dev.jdtech.jellyfin.download.DownloadVolume
import dev.jdtech.jellyfin.download.EpisodeChoices
import dev.jdtech.jellyfin.download.EpisodeDownload
import dev.jdtech.jellyfin.download.totalBytes
import dev.jdtech.jellyfin.models.DownloadQuality
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings

/** Lets the user download the next episodes or a whole season. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpisodeDownloadSheet(
    state: EpisodeDownloadSheetState,
    onAction: (EpisodeDownloadAction) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = { onAction(EpisodeDownloadAction.Close) },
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
private fun SheetContent(
    state: EpisodeDownloadSheetState,
    onAction: (EpisodeDownloadAction) -> Unit,
) {
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .padding(
                    start = MaterialTheme.spacings.default,
                    end = MaterialTheme.spacings.default,
                    bottom = MaterialTheme.spacings.medium,
                ),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
    ) {
        Text(
            text = stringResource(CoreR.string.episode_downloads_title),
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleLarge,
        )
        val choices = state.choices
        when {
            state.isLoading ->
                CircularProgressIndicator(
                    modifier =
                        Modifier.align(Alignment.CenterHorizontally)
                            .padding(MaterialTheme.spacings.medium),
                )
            choices == null -> {
                state.errorText?.let { Note(text = it.asString(), isError = true) }
                SheetButton(
                    text = stringResource(CoreR.string.retry),
                    onClick = { onAction(EpisodeDownloadAction.Retry) },
                )
            }
            !choices.isAllowed ->
                Note(stringResource(CoreR.string.episode_downloads_not_allowed), isError = true)
            else -> Choices(state, choices, onAction)
        }
    }
}

@Composable
private fun Choices(
    state: EpisodeDownloadSheetState,
    choices: EpisodeChoices,
    onAction: (EpisodeDownloadAction) -> Unit,
) {
    val activity = LocalActivity.current

    // The button stays visible below, also with large texts
    Column(modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
        Column(modifier = Modifier.selectableGroup()) {
            Choice(
                title =
                    choices.next.size.coerceAtLeast(1).let {
                        pluralStringResource(CoreR.plurals.episode_downloads_next, it, it)
                    },
                details = nextDetails(choices, state.next),
                isSelected = !state.isWholeSeason,
                isEnabled = choices.next.isNotEmpty(),
                onClick = { onAction(EpisodeDownloadAction.SelectWholeSeason(false)) },
            )
            Choice(
                title = stringResource(CoreR.string.episode_downloads_season),
                details = seasonDetails(choices, state.season),
                isSelected = state.isWholeSeason,
                isEnabled = choices.season.isNotEmpty(),
                onClick = { onAction(EpisodeDownloadAction.SelectWholeSeason(true)) },
            )
        }
        if (state.canBeSmaller) {
            HorizontalDivider()
            SmallerSwitch(
                message = smallerMessage(state.smallerMillis, state.originalMillis),
                isChecked = state.isSmaller,
                onCheckedChange = { onAction(EpisodeDownloadAction.SelectSmaller(it)) },
            )
        }
        if (state.volumes.size > 1) {
            HorizontalDivider()
            Column(modifier = Modifier.selectableGroup()) {
                for (volume in state.volumes) {
                    Choice(
                        title = volumeName(volume),
                        isSelected = volume.index == state.storageIndex,
                        onClick = { onAction(EpisodeDownloadAction.SelectStorage(volume.index)) },
                    )
                }
            }
        }
    }

    state.errorText?.let { Note(text = it.asString(), isError = true) }
    if (state.fitting.size < state.selected.size) {
        Note(
            text =
                if (state.fitting.isEmpty())
                    stringResource(
                        CoreR.string.episode_downloads_none_fit,
                        formatSize(state.missingBytes),
                    )
                else
                    stringResource(
                        CoreR.string.episode_downloads_some_fit,
                        state.fitting.size,
                        state.selected.size,
                    ),
            isError = true,
        )
    }
    if (state.isWaitingForWifi) Note(stringResource(CoreR.string.episode_downloads_wifi))

    val count = state.fitting.size
    SheetButton(
        text =
            if (count == 0) stringResource(CoreR.string.download_button_description)
            else
                withSize(
                    pluralStringResource(CoreR.plurals.episode_downloads_start, count, count),
                    state.fitting,
                ),
        onClick = {
            activity?.requestNotificationPermission()
            onAction(EpisodeDownloadAction.Download)
        },
        enabled = count > 0 && !state.isAdding,
    )
}

@Composable
private fun Choice(
    title: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    details: String? = null,
    isEnabled: Boolean = true,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .selectable(
                    selected = isSelected,
                    enabled = isEnabled,
                    role = Role.RadioButton,
                    onClick = onClick,
                )
                .heightIn(min = 56.dp)
                .alpha(if (isEnabled) 1f else 0.5f),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = isSelected, onClick = null, enabled = isEnabled)
        Column {
            Text(text = title)
            details?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun SmallerSwitch(
    message: String,
    isChecked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .toggleable(
                    value = isChecked,
                    role = Role.Switch,
                    onValueChange = onCheckedChange,
                )
                .padding(vertical = MaterialTheme.spacings.small),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = stringResource(CoreR.string.episode_downloads_smaller))
            Text(
                text = message,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Switch(checked = isChecked, onCheckedChange = null)
    }
}

/** Compares both sizes, or warns as long as the time of one of them isn't known. */
@Composable
private fun smallerMessage(smallerMillis: Long?, originalMillis: Long?): String =
    listOfNotNull(
            stringResource(CoreR.string.episode_downloads_smaller_message).takeIf {
                smallerMillis == null || originalMillis == null
            },
            smallerMillis?.let {
                stringResource(CoreR.string.download_smaller, formatEstimatedTime(it))
            },
            originalMillis?.let {
                stringResource(CoreR.string.download_original, formatEstimatedTime(it))
            },
        )
        .joinToString("\n")

@Composable
private fun Note(text: String, isError: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Text(
        text = text,
        color = if (isError) colors.error else colors.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun SheetButton(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        enabled = enabled,
    ) {
        Text(text = text)
    }
}

@Composable
private fun nextDetails(choices: EpisodeChoices, episodes: List<EpisodeDownload>): String {
    if (choices.isEverythingWatched) return stringResource(CoreR.string.episode_downloads_watched)
    if (episodes.isEmpty()) return stringResource(CoreR.string.episode_downloads_nothing)
    val first = position(episodes.first())
    if (episodes.size == 1) return withSize(first, episodes)
    val range =
        stringResource(CoreR.string.episode_downloads_range, first, position(episodes.last()))
    return withSize(range, episodes)
}

@Composable
private fun seasonDetails(choices: EpisodeChoices, episodes: List<EpisodeDownload>): String {
    val details =
        if (episodes.isEmpty()) stringResource(CoreR.string.episode_downloads_nothing)
        else
            withSize(
                pluralStringResource(
                    CoreR.plurals.episode_downloads_count,
                    episodes.size,
                    episodes.size,
                ),
                episodes,
            )
    return listOfNotNull(choices.seasonName, details).joinToString(" · ")
}

@Composable
private fun position(download: EpisodeDownload): String =
    stringResource(
        CoreR.string.episode_downloads_position,
        download.episode.parentIndexNumber,
        download.episode.indexNumber,
    )

/** Only the text if the server doesn't tell the size. */
@Composable
private fun withSize(text: String, episodes: List<EpisodeDownload>): String {
    val bytes = episodes.totalBytes
    if (bytes == 0L) return text
    val isLimit = episodes.any { it.quality != DownloadQuality.ORIGINAL }
    return stringResource(
        CoreR.string.episode_downloads_with_size,
        text,
        formatSize(bytes, isLimit),
    )
}

@Composable
private fun volumeName(volume: DownloadVolume): String =
    stringResource(
        CoreR.string.episode_downloads_storage,
        stringResource(if (volume.isRemovable) CoreR.string.external else CoreR.string.internal),
        formatSize(volume.freeBytes.coerceAtLeast(0)),
    )

@PreviewLightDark
@Composable
private fun EpisodeDownloadSheetPreview() {
    val episodes =
        List(5) {
            EpisodeDownload(
                episode = dummyEpisode.copy(indexNumber = it + 4),
                sourceId = "source",
                bytes = 650_000_000,
                smaller = DownloadPlan("source", DownloadQuality.MEDIUM, 300_000_000),
            )
        }
    FindroidTheme {
        Surface {
            SheetContent(
                state =
                    EpisodeDownloadSheetState(
                        choices =
                            EpisodeChoices(
                                next = episodes,
                                season = episodes,
                                seasonName = "Season 1",
                                isEverythingWatched = false,
                                isAllowed = true,
                            ),
                        volumes =
                            listOf(
                                DownloadVolume(0, isRemovable = false, freeBytes = 2_000_000_000),
                                DownloadVolume(1, isRemovable = true, freeBytes = 64_000_000_000),
                            ),
                        isWaitingForWifi = true,
                    ),
                onAction = {},
            )
        }
    }
}
