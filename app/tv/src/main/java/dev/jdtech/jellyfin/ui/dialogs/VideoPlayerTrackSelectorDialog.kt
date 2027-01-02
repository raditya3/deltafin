package dev.jdtech.jellyfin.ui.dialogs

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ClickableSurfaceScale
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.RadioButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.player.core.domain.models.Track
import dev.jdtech.jellyfin.player.local.R as PlayerLocalR
import dev.jdtech.jellyfin.player.local.domain.NO_TRACK
import dev.jdtech.jellyfin.player.local.domain.getChoices
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings

/** Lets the user choose the audio or subtitles with the remote. Back closes it without a change. */
@Composable
fun VideoPlayerTrackSelectorDialog(
    player: Player,
    trackType: @C.TrackType Int,
    onSelect: (index: Int) -> Unit,
    onDismissRequest: () -> Unit,
) {
    // On a slow connection the tracks can become known while the dialog is open
    var tracks by remember(player) { mutableStateOf(player.currentTracks) }
    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                override fun onTracksChanged(newTracks: Tracks) {
                    tracks = newTracks
                }
            }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    Dialog(onDismissRequest = onDismissRequest) {
        VideoPlayerTrackSelector(
            trackType = trackType,
            tracks = tracks.getChoices(trackType),
            onSelect = onSelect,
        )
    }
}

@Composable
private fun VideoPlayerTrackSelector(
    trackType: @C.TrackType Int,
    tracks: List<Track>,
    onSelect: (index: Int) -> Unit,
) {
    val isAudio = trackType == C.TRACK_TYPE_AUDIO
    val title =
        if (isAudio) PlayerLocalR.string.select_audio_track
        else PlayerLocalR.string.select_subtitle_track
    val typeName = stringResource(if (isAudio) CoreR.string.audio else CoreR.string.subtitle)

    val selectedIndex = tracks.indexOfFirst { it.selected }.coerceAtLeast(0)
    val lazyListState = rememberLazyListState(initialFirstVisibleItemIndex = selectedIndex)
    val focusRequester = remember { FocusRequester() }
    // Only once, because the selected track is composed again when the user scrolls back to it
    var hasFocused by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(modifier = Modifier.padding(MaterialTheme.spacings.default)) {
            Text(
                text = stringResource(title),
                style = MaterialTheme.typography.headlineMedium,
            )
            Spacer(modifier = Modifier.height(MaterialTheme.spacings.medium))
            LazyColumn(
                state = lazyListState,
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.extraSmall),
                contentPadding = PaddingValues(vertical = MaterialTheme.spacings.extraSmall),
            ) {
                itemsIndexed(tracks) { index, track ->
                    if (index == selectedIndex && !hasFocused) {
                        LaunchedEffect(Unit) {
                            focusRequester.requestFocus()
                            hasFocused = true
                        }
                    }
                    Surface(
                        onClick = { onSelect(track.id) },
                        modifier =
                            Modifier.fillMaxWidth()
                                .then(
                                    if (index == selectedIndex) {
                                        Modifier.focusRequester(focusRequester)
                                    } else {
                                        Modifier
                                    },
                                ),
                        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(10.dp)),
                        colors =
                            ClickableSurfaceDefaults.colors(
                                containerColor = Color.Transparent,
                                focusedContainerColor = Color.Transparent,
                            ),
                        border =
                            ClickableSurfaceDefaults.border(
                                focusedBorder =
                                    Border(
                                        BorderStroke(4.dp, Color.White),
                                        shape = RoundedCornerShape(10.dp),
                                    ),
                            ),
                        scale = ClickableSurfaceScale.None,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(MaterialTheme.spacings.small),
                        ) {
                            RadioButton(selected = track.selected, onClick = null)
                            Spacer(modifier = Modifier.width(MaterialTheme.spacings.medium))
                            Text(
                                text =
                                    when {
                                        track.id == NO_TRACK ->
                                            stringResource(PlayerLocalR.string.none)
                                        // Without a name in the file, such as "Audio 2"
                                        else -> track.label ?: "$typeName ${track.id + 1}"
                                    },
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Preview
@Composable
private fun VideoPlayerTrackSelectorPreview() {
    FindroidTheme {
        VideoPlayerTrackSelector(
            trackType = C.TRACK_TYPE_AUDIO,
            tracks =
                listOf(
                    previewTrack(id = NO_TRACK, label = null),
                    previewTrack(id = 0, label = "English - flac", selected = true),
                    previewTrack(id = 1, label = "Japanese - flac"),
                    previewTrack(id = 2, label = null),
                ),
            onSelect = {},
        )
    }
}

private fun previewTrack(id: Int, label: String?, selected: Boolean = false) =
    Track(
        id = id,
        label = label,
        language = null,
        codec = null,
        selected = selected,
        supported = true,
    )
