package dev.jdtech.jellyfin.download

import dev.jdtech.jellyfin.models.PieceList
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream

/** When the picture of a piece starts and ends, in steps of [PieceList.CLOCK_RATE]. */
internal data class VideoTimes(val start: Long, val end: Long)

/** Reads just enough of MPEG-TS to know which part of a video is in a piece. */
internal object TransportStream {
    private const val PACKET_SIZE = 188
    private const val SYNC_BYTE = 0x47
    private val VIDEO_STREAMS = 0xE0..0xEF

    /** Returns null if this is not MPEG-TS, or if there are no pictures in it. */
    fun readVideoTimes(input: InputStream): VideoTimes? {
        val stream = DataInputStream(input.buffered(PACKET_SIZE * 256))
        val data = ByteArray(PACKET_SIZE)
        var first = Long.MAX_VALUE
        var last = Long.MIN_VALUE
        var count = 0
        while (true) {
            try {
                stream.readFully(data)
            } catch (_: EOFException) {
                break
            }
            if (data.at(0) != SYNC_BYTE) return null
            // Only the first packet of a picture contains its time
            if (data.at(1) and 0x40 == 0) continue
            val hasAdaptationField = data.at(3) and 0x20 != 0
            val start = 4 + if (hasAdaptationField) 1 + data.at(4) else 0
            val time = readTime(data, start) ?: continue
            first = minOf(first, time)
            last = maxOf(last, time)
            count++
        }
        if (count == 0) return null
        // The last picture is shown as long as the others
        val duration = if (count > 1) (last - first) / (count - 1) else 0
        return VideoTimes(first, last + duration)
    }

    private fun readTime(data: ByteArray, start: Int): Long? {
        if (start + 14 > data.size) return null
        val isStartCode = data.at(start) == 0 && data.at(start + 1) == 0 && data.at(start + 2) == 1
        val hasTime = data.at(start + 7) and 0x80 != 0
        if (!isStartCode || data.at(start + 3) !in VIDEO_STREAMS || !hasTime) return null
        return (data.at(start + 9).toLong() shr 1 and 7 shl 30) or
            (data.at(start + 10).toLong() shl 22) or
            (data.at(start + 11).toLong() shr 1 shl 15) or
            (data.at(start + 12).toLong() shl 7) or
            (data.at(start + 13).toLong() shr 1)
    }

    private fun ByteArray.at(index: Int): Int = this[index].toInt() and 0xFF
}
