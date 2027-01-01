package dev.jdtech.jellyfin.models

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * A part of a converted video. The times are those in the video itself, see [PieceList.CLOCK_RATE].
 *
 * @property endByte Its first byte is the [endByte] of the piece before it.
 */
data class Piece(val endByte: Long, val startTime: Long, val endTime: Long)

/**
 * What is on the device of a video that the server converts while it is downloaded. The pieces are
 * in one file, and this list is stored next to it. It is needed to continue the download and to
 * play the video, also after the download is finished.
 *
 * @property version Identifies the original on the server. Pieces of two versions can't be mixed.
 * @property sessionId The server keeps the conversion under this name.
 * @property audioIndex The language must not change in the middle of the video.
 * @property runtimeMicros Of the original.
 * @property pieceMicros How long a piece should be, the real ones differ a bit.
 */
data class PieceList(
    val version: String,
    val sessionId: String,
    val audioIndex: Int?,
    val runtimeMicros: Long,
    val pieceMicros: Long,
    val pieces: List<Piece> = emptyList(),
    val isComplete: Boolean = false,
) {
    val bytes: Long
        get() = pieces.lastOrNull()?.endByte ?: 0

    /** How much of the video can be played. */
    val availableMicros: Long
        get() = if (pieces.isEmpty()) 0 else toMicros(pieces.last().endTime)

    /** From the start of the video. */
    fun toMicros(time: Long): Long = (time - pieces.first().startTime) * 1_000_000 / CLOCK_RATE

    /**
     * Includes the gap to the next piece, so that all of them together are as long as the video.
     */
    fun durationMicros(index: Int): Long {
        val piece = pieces[index]
        val end = pieces.getOrNull(index + 1)?.startTime ?: piece.endTime
        return (end - piece.startTime) * 1_000_000 / CLOCK_RATE
    }

    /** Replaces the file at once, so it is never incomplete. */
    @Throws(IOException::class)
    fun write(file: File) {
        val temporaryFile = File(file.path + ".new")
        FileOutputStream(temporaryFile).use { output ->
            output.write(
                (listOf(header()) + pieces.map(::line)).joinToString("") { "$it\n" }.toByteArray(),
            )
            output.fd.sync()
        }
        Files.move(temporaryFile.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    private fun header() =
        listOf(FORMAT, sessionId, audioIndex ?: NO_AUDIO, runtimeMicros, pieceMicros, version)
            .joinToString(" ")

    companion object {
        /** The times in MPEG-TS are counted in this many steps per second. */
        const val CLOCK_RATE = 90_000L
        private const val FORMAT = 1
        private const val NO_AUDIO = -1
        private const val END = "end"

        /** Returns null if the file doesn't exist or can't be used. */
        fun read(file: File): PieceList? {
            val text =
                try {
                    file.readText()
                } catch (_: IOException) {
                    return null
                }
            // A line without an end was being written when the device lost its power
            val lines = text.substringBeforeLast('\n', "").split('\n')
            val header = lines.first().split(' ', limit = 6)
            if (header.size < 6 || header[0] != "$FORMAT") return null
            val pieces = lines.drop(1).map(::parsePiece).takeWhile { it != null }.filterNotNull()
            return PieceList(
                version = header[5],
                sessionId = header[1],
                audioIndex = header[2].toIntOrNull()?.takeIf { it != NO_AUDIO },
                runtimeMicros = header[3].toLongOrNull() ?: return null,
                pieceMicros = header[4].toLongOrNull()?.takeIf { it > 0 } ?: return null,
                pieces = pieces,
                isComplete = lines.last() == END && pieces.size == lines.size - 2,
            )
        }

        /** The bytes of [piece] have to be on the disk before this is called. */
        @Throws(IOException::class) fun append(file: File, piece: Piece) = append(file, line(piece))

        @Throws(IOException::class) fun appendEnd(file: File) = append(file, END)

        private fun append(file: File, line: String) =
            FileOutputStream(file, true).use { output ->
                output.write("$line\n".toByteArray())
                output.fd.sync()
            }

        private fun line(piece: Piece) = "${piece.endByte} ${piece.startTime} ${piece.endTime}"

        private fun parsePiece(line: String): Piece? {
            val values = line.split(' ').map { it.toLongOrNull() ?: return null }
            if (values.size != 3) return null
            return Piece(values[0], values[1], values[2])
        }
    }
}

/** Only exists for converted videos, and as long as the video itself. */
fun piecesFileOf(videoPath: String): File =
    File(videoPath.removeSuffix(PARTIAL_DOWNLOAD_SUFFIX) + ".pieces")
