package dev.jdtech.jellyfin.player.local.domain

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TrackChoicesTest {
    private fun group(
        mimeType: String,
        label: String?,
        selected: Boolean = false,
        supported: Boolean = true,
    ) =
        Tracks.Group(
            TrackGroup(Format.Builder().setSampleMimeType(mimeType).setLabel(label).build()),
            false,
            intArrayOf(if (supported) C.FORMAT_HANDLED else C.FORMAT_UNSUPPORTED_SUBTYPE),
            booleanArrayOf(selected),
        )

    private fun audio(label: String?, selected: Boolean = false, supported: Boolean = true) =
        group(MimeTypes.AUDIO_AAC, label, selected, supported)

    private fun subtitle(label: String?, selected: Boolean = false) =
        group(MimeTypes.APPLICATION_SUBRIP, label, selected)

    @Test
    fun `lists none first and then only the tracks of the type`() {
        val tracks = Tracks(listOf(audio("Stereo", selected = true), subtitle("English")))

        val choices = tracks.getChoices(C.TRACK_TYPE_TEXT)

        assertEquals(listOf(null, "English"), choices.map { it.label })
        assertEquals(listOf(NO_TRACK, 0), choices.map { it.id })
    }

    @Test
    fun `marks the track that is playing`() {
        val tracks = Tracks(listOf(subtitle("English"), subtitle("German", selected = true)))

        val choices = tracks.getChoices(C.TRACK_TYPE_TEXT)

        assertEquals(listOf(false, false, true), choices.map { it.selected })
    }

    @Test
    fun `marks none when subtitles are off`() {
        val tracks = Tracks(listOf(subtitle("English"), subtitle("German")))

        val choices = tracks.getChoices(C.TRACK_TYPE_TEXT)

        assertEquals(listOf(true, false, false), choices.map { it.selected })
    }

    @Test
    fun `leaves out what the device can't play without a gap in the ids`() {
        val tracks =
            Tracks(
                listOf(
                    audio("Stereo", selected = true),
                    audio("TrueHD", supported = false),
                    audio("Commentary"),
                ),
            )

        val choices = tracks.getChoices(C.TRACK_TYPE_AUDIO)

        assertEquals(listOf(null, "Stereo", "Commentary"), choices.map { it.label })
        assertEquals(listOf(NO_TRACK, 0, 1), choices.map { it.id })
    }

    @Test
    fun `a track without a name is not mistaken for none`() {
        val choices = Tracks(listOf(subtitle(null, selected = true))).getChoices(C.TRACK_TYPE_TEXT)

        assertEquals(listOf(NO_TRACK, 0), choices.map { it.id })
        assertEquals(listOf(false, true), choices.map { it.selected })
    }

    @Test
    fun `offers only none before the video is loaded`() {
        val choices = Tracks.EMPTY.getChoices(C.TRACK_TYPE_AUDIO)

        assertEquals(listOf(NO_TRACK), choices.map { it.id })
    }
}
