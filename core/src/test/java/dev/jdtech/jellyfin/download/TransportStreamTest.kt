package dev.jdtech.jellyfin.download

import dev.jdtech.jellyfin.testing.TestConversion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which part of a video is in a piece of it. */
class TransportStreamTest {
    private fun read(data: ByteArray) = TransportStream.readVideoTimes(data.inputStream())

    @Test
    fun `finds the start and end of the pictures`() {
        // The times start at 10 seconds, and the last picture is shown for 40 ms
        assertEquals(VideoTimes(900_000, 1_440_000), read(TestConversion.createPiece(0.0, 6.0)))
        assertEquals(VideoTimes(1_440_000, 1_710_000), read(TestConversion.createPiece(6.0, 3.0)))
    }

    @Test
    fun `ignores a packet that was cut off`() {
        val piece = TestConversion.createPiece(0.0, 6.0)

        assertEquals(read(piece), read(piece + piece.copyOf(100)))
    }

    @Test
    fun `finds nothing in other files`() {
        assertNull(read(ByteArray(0)))
        assertNull(read("<html>".repeat(100).toByteArray()))
        assertNull("No pictures", read(ByteArray(188) { if (it == 0) 0x47 else 0 }))
    }
}
