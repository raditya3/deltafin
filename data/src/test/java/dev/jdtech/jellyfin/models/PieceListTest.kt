package dev.jdtech.jellyfin.models

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What is known about a converted video, also after the device has lost its power. */
class PieceListTest {
    @get:Rule val folder = TemporaryFolder()

    private val file
        get() = File(folder.root, "video.pieces")

    private val list =
        PieceList(
            version = "1000-etag",
            sessionId = "session",
            audioIndex = 2,
            runtimeMicros = 20_000_000,
            pieceMicros = 6_000_000,
        )
    private val first = Piece(endByte = 100, startTime = 900_000, endTime = 1_440_000)
    private val second = Piece(endByte = 250, startTime = 1_443_600, endTime = 1_980_000)

    @Test
    fun `is read as it was written`() {
        list.write(file)
        assertEquals(list, PieceList.read(file))

        PieceList.append(file, first)
        PieceList.append(file, second)
        assertEquals(list.copy(pieces = listOf(first, second)), PieceList.read(file))

        PieceList.appendEnd(file)
        assertTrue(PieceList.read(file)!!.isComplete)
    }

    @Test
    fun `ignores what was being written when the power was lost`() {
        list.write(file)
        PieceList.append(file, first)
        file.appendText("250 1443600 19")

        assertEquals(listOf(first), PieceList.read(file)!!.pieces)

        list.write(file)
        PieceList.append(file, first)
        // Some file systems fill up what is missing
        file.appendText("\u0000\u0000\u0000\nend\n")

        val damaged = PieceList.read(file)!!
        assertEquals(listOf(first), damaged.pieces)
        assertFalse("A piece is missing", damaged.isComplete)
    }

    @Test
    fun `is missing when the file can't be used`() {
        assertNull(PieceList.read(file))

        for (content in listOf("", "1 session", "9 session 2 20000000 6000000 etag\n")) {
            file.writeText(content)
            assertNull(content, PieceList.read(file))
        }
    }

    @Test
    fun `knows how much can be played`() {
        assertEquals(0, list.availableMicros)

        val started = list.copy(pieces = listOf(first, second))

        assertEquals(250, started.bytes)
        assertEquals(12_000_000, started.availableMicros)
        // Together they are as long as the video, although there is a gap between them
        assertEquals(6_040_000, started.durationMicros(0))
        assertEquals(5_960_000, started.durationMicros(1))
    }

    @Test
    fun `has the same name for a partial and a finished video`() {
        assertEquals("video.pieces", piecesFileOf("video.download").path)
        assertEquals("video.pieces", piecesFileOf("video").path)
    }
}
