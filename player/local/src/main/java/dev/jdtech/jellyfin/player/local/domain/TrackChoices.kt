package dev.jdtech.jellyfin.player.local.domain

import androidx.media3.common.C
import androidx.media3.common.Tracks
import dev.jdtech.jellyfin.player.core.domain.models.Track

/** The id of the choice that turns the audio or subtitles off. */
const val NO_TRACK = -1

/**
 * What the user can choose from: first "None", then every track that the device can play. The ids
 * are the indexes that `PlayerViewModel.switchToTrack` expects.
 */
fun Tracks.getChoices(trackType: @C.TrackType Int): List<Track> {
    val supportedGroups = groups.filter { it.type == trackType && it.isSupported }
    val names = supportedGroups.getTrackNames()
    val choices = supportedGroups.mapIndexed { index, group ->
        Track(
            id = index,
            label = names[index].ifBlank { null },
            language = null,
            codec = null,
            selected = group.isSelected,
            supported = true,
        )
    }
    val none =
        Track(
            id = NO_TRACK,
            label = null,
            language = null,
            codec = null,
            selected = choices.none { it.selected },
            supported = true,
        )
    return listOf(none) + choices
}
