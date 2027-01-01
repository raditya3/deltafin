package dev.jdtech.jellyfin.player.local.data

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import dev.jdtech.jellyfin.models.Piece
import dev.jdtech.jellyfin.models.PieceList
import dev.jdtech.jellyfin.models.piecesFileOf
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Playing a smaller download, also while the rest of it is still missing. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class PiecesDataSourceTest {
    @get:Rule val folder = TemporaryFolder()

    private val video = Random(1).nextBytes(300)
    private val partialFile
        get() = File(folder.root, "video 1.download")

    private val uri
        get() = PiecesDataSource.createUri(partialFile.path)

    private val list =
        PieceList(
            version = "1",
            sessionId = "session",
            audioIndex = null,
            runtimeMicros = 20_200_000,
            pieceMicros = 6_000_000,
            pieces = listOf(Piece(100, 900_000, 1_440_000), Piece(300, 1_440_000, 1_980_000)),
        )

    private fun store(list: PieceList = this.list) {
        partialFile.writeBytes(video)
        list.write(piecesFileOf(partialFile.path))
        if (list.isComplete) PieceList.appendEnd(piecesFileOf(partialFile.path))
    }

    private fun read(uri: Uri, position: Long = 0, length: Long = C.LENGTH_UNSET.toLong()) =
        ByteArrayOutputStream()
            .also { output ->
                val source = PiecesDataSource.Factory(FileDataSource.Factory()).createDataSource()
                try {
                    source.open(
                        DataSpec.Builder()
                            .setUri(uri)
                            .setPosition(position)
                            .setLength(length)
                            .build(),
                    )
                    val buffer = ByteArray(64)
                    while (true) {
                        val count = source.read(buffer, 0, buffer.size)
                        if (count == C.RESULT_END_OF_INPUT) break
                        output.write(buffer, 0, count)
                    }
                } finally {
                    source.close()
                }
            }
            .toByteArray()

    private fun readPlaylist() =
        readOverview().mediaPlaylistUrls.single().let {
            HlsPlaylistParser().parse(it, read(it).inputStream()) as HlsMediaPlaylist
        }

    private fun readOverview() =
        HlsPlaylistParser().parse(uri, read(uri).inputStream()) as HlsMultivariantPlaylist

    private fun piece(index: Int) = Uri.parse(uri.toString().replace("overview.m3u8", "$index.ts"))

    @Test
    fun `doesn't offer captions that aren't there`() {
        store()

        // Null would mean that it isn't known
        assertEquals(emptyList<Format>(), readOverview().muxedCaptionFormats)
    }

    @Test
    fun `contains the whole video before all of it is downloaded`() {
        store()

        val playlist = readPlaylist()

        assertEquals(20_200_000, playlist.durationUs)
        assertTrue(playlist.hasEndTag)
        assertEquals(listOf("0.ts", "1.ts", "2.ts", "3.ts"), playlist.segments.map { it.url })
    }

    @Test
    fun `is as long as what is really there when it is complete`() {
        store(list.copy(isComplete = true))

        assertEquals(12_000_000, readPlaylist().durationUs)
    }

    @Test
    fun `reads the pieces from one file`() {
        store()

        assertArrayEquals(video.copyOfRange(0, 100), read(piece(0)))
        assertArrayEquals(video.copyOfRange(100, 300), read(piece(1)))
        assertArrayEquals(video.copyOfRange(150, 160), read(piece(1), position = 50, length = 10))
    }

    @Test
    fun `keeps its address when the download is finished`() {
        store()
        val address = piece(1)

        partialFile.renameTo(File(partialFile.path.removeSuffix(".download")))

        assertArrayEquals(video.copyOfRange(100, 300), read(address))
    }

    @Test
    fun `tells the player what is missing`() {
        assertThrows(NotDownloadedException::class.java) { read(uri) }
        store()
        assertThrows(NotDownloadedException::class.java) { read(piece(2)) }

        partialFile.delete()
        assertThrows(NotDownloadedException::class.java) { read(piece(0)) }
    }

    @Test
    fun `leaves everything else to the other source`() {
        val subtitle = folder.newFile("subtitle.srt").apply { writeText("Hello") }

        assertEquals("Hello", String(read(Uri.fromFile(subtitle))))
    }
}
