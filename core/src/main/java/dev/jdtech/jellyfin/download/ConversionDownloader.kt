package dev.jdtech.jellyfin.download

import dev.jdtech.jellyfin.models.Piece
import dev.jdtech.jellyfin.models.PieceList
import dev.jdtech.jellyfin.models.piecesFileOf
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import kotlin.math.abs
import timber.log.Timber

/**
 * @property validator The position within the piece that is being downloaded.
 * @property availableMicros How much of the video is complete.
 */
internal data class ConversionProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val validator: String?,
    val availableMicros: Long,
)

internal sealed interface ConversionResult {
    data object Completed : ConversionResult

    /** The server sends something that can't be used. */
    data object Unusable : ConversionResult

    data class Interrupted(val result: TransferResult) : ConversionResult
}

/**
 * Downloads a video while the server converts it, in pieces of a few seconds. After an interruption
 * it continues with the same piece, even if the server has to start the conversion again there.
 */
internal class ConversionDownloader(
    private val server: ConversionClient,
    private val downloader: ResumableFileDownloader = ResumableFileDownloader(server.client),
) {
    /**
     * @param videoFile The partial file, all pieces are added to it.
     * @param position The last one that was reported to [onProgress].
     * @param estimatedBytes Of the whole video, until the real pieces show it better.
     */
    suspend fun download(
        conversion: ServerConversion,
        videoFile: File,
        position: String?,
        estimatedBytes: Long,
        onProgress: (ConversionProgress) -> Unit,
    ): ConversionResult =
        try {
            Transfer(conversion, videoFile, estimatedBytes, onProgress).run(position)
        } catch (e: StorageException) {
            ConversionResult.Interrupted(TransferResult.StorageError(e.storageCause))
        }

    /** The file of the current piece, which is added to the video when it is complete. */
    private inner class Transfer(
        private val conversion: ServerConversion,
        private val videoFile: File,
        private val estimatedBytes: Long,
        private val onProgress: (ConversionProgress) -> Unit,
    ) {
        private val listFile = piecesFileOf(videoFile.path)
        private val pieceFile = File(listFile.path + ".part")
        private var list = openList()

        suspend fun run(position: String?): ConversionResult {
            val addresses =
                when (
                    val found =
                        server.findPieces(conversion.withSession(list.sessionId, list.audioIndex))
                ) {
                    is PieceAddressesResult.Found -> found.addresses
                    is PieceAddressesResult.Unavailable ->
                        return ConversionResult.Interrupted(found.result)
                }
            if (list.pieces.isEmpty()) {
                list = list.copy(pieceMicros = addresses.pieceMicros)
                storage { list.write(listFile) }
            }

            var piecePosition = PiecePosition.parse(position, list.pieces.size)
            var canTryAgain = true
            while (!list.isComplete) {
                val result =
                    downloader.download(
                        url = addresses.get(list.pieces.size, list.availableMicros).toString(),
                        file = pieceFile,
                        position = piecePosition,
                        onCheckpoint = ::report,
                    )
                if (result != TransferResult.Completed) {
                    if (!result.isAfterEnd()) return ConversionResult.Interrupted(result)
                    if (canTryAgain) {
                        // The server could also have lost the conversion
                        canTryAgain = false
                        server.end(list.sessionId)
                        continue
                    }
                    finish()
                    report(TransferPosition())
                    break
                }
                piecePosition = TransferPosition()

                val times = storage { pieceFile.inputStream().use(TransportStream::readVideoTimes) }
                if (times == null || !isNext(times)) {
                    // The conversion could have been stopped in the middle of a piece
                    storage { pieceFile.delete() }
                    if (!canTryAgain) return ConversionResult.Unusable
                    canTryAgain = false
                    Timber.w("Piece ${list.pieces.size} can't be used: $times")
                    server.end(list.sessionId)
                    continue
                }
                canTryAgain = true
                add(times)
                // Only the last piece is shorter than the others
                if (times.isShort() || missingMicros < END_TOLERANCE_MICROS) finish()
                report(TransferPosition())
            }
            return ConversionResult.Completed
        }

        /** Continues the list on the device if it belongs to the same video. */
        private fun openList(): PieceList {
            val stored = PieceList.read(listFile)
            if (
                stored != null &&
                    stored.version == conversion.version &&
                    videoFile.length() >= stored.bytes
            ) {
                storage {
                    // Drops what was written when the device lost its power
                    stored.write(listFile)
                    if (videoFile.exists()) {
                        RandomAccessFile(videoFile, "rw").use { it.setLength(stored.bytes) }
                    }
                }
                return stored
            }
            if (stored != null) Timber.i("The video has changed on the server")
            deleteFiles(videoFile.path)
            videoFile.delete()
            videoFile.parentFile?.mkdirs()
            return PieceList(
                version = conversion.version,
                sessionId = UUID.randomUUID().toString().replace("-", ""),
                audioIndex = conversion.audioIndex,
                runtimeMicros = conversion.runtimeMicros,
                pieceMicros = 1,
            )
        }

        private val missingMicros: Long
            get() = list.runtimeMicros - list.availableMicros

        /** The video can be a bit shorter than the server says. */
        private fun TransferResult.isAfterEnd(): Boolean =
            (this == TransferResult.Rejected(404) || this == TransferResult.ServerError(500)) &&
                list.pieces.isNotEmpty() &&
                missingMicros < 2 * list.pieceMicros

        private fun VideoTimes.isShort(): Boolean =
            (end - start) * 1_000_000 / PieceList.CLOCK_RATE < list.pieceMicros - 500_000

        private fun isNext(times: VideoTimes): Boolean {
            val last = list.pieces.lastOrNull()
            if (last != null) {
                val gap = abs(times.start - last.endTime) * 1_000_000 / PieceList.CLOCK_RATE
                if (gap > list.pieceMicros / 2) return false
            }
            val start = list.pieces.firstOrNull()?.startTime ?: times.start
            val endMicros = (times.end - start) * 1_000_000 / PieceList.CLOCK_RATE
            // Nothing is loaded after a short piece, which would be missing in the video
            return !times.isShort() || list.runtimeMicros - endMicros < MAX_MISSING_MICROS
        }

        private fun add(times: VideoTimes) = storage {
            val endByte = list.bytes + pieceFile.length()
            RandomAccessFile(videoFile, "rw").use { output ->
                output.seek(list.bytes)
                pieceFile.inputStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    generateSequence { input.read(buffer).takeIf { it > 0 } }
                        .forEach { output.write(buffer, 0, it) }
                }
                output.fd.sync()
            }
            val piece = Piece(endByte, times.start, times.end)
            PieceList.append(listFile, piece)
            list = list.copy(pieces = list.pieces + piece)
            pieceFile.delete()
        }

        private fun finish() {
            storage { PieceList.appendEnd(listFile) }
            list = list.copy(isComplete = true)
        }

        private fun report(piece: TransferPosition) {
            val bytes = list.bytes + piece.downloadedBytes
            onProgress(
                ConversionProgress(
                    downloadedBytes = bytes,
                    totalBytes = if (list.isComplete) bytes else maxOf(estimateBytes(), bytes + 1),
                    validator = PiecePosition.format(list.pieces.size, piece),
                    availableMicros = list.availableMicros,
                ),
            )
        }

        /** The size of a converted video is not known before its end. */
        private fun estimateBytes(): Long {
            val available = list.availableMicros
            if (available < MIN_ESTIMATE_MICROS) return estimatedBytes
            return (list.bytes.toDouble() * list.runtimeMicros / available).toLong()
        }
    }

    companion object {
        private const val MIN_ESTIMATE_MICROS = 60_000_000L
        private const val MAX_MISSING_MICROS = 60_000_000L
        private const val END_TOLERANCE_MICROS = 500_000L

        /** Has to be called when the video is removed. */
        fun deleteFiles(videoPath: String) {
            val listFile = piecesFileOf(videoPath)
            for (suffix in listOf("", ".part", ".new")) File(listFile.path + suffix).delete()
        }
    }
}

/** Is stored as text, together with the number of the piece. */
internal object PiecePosition {
    fun format(index: Int, position: TransferPosition): String =
        listOf(index, position.downloadedBytes, position.totalBytes, position.validator.orEmpty())
            .joinToString("|")

    /** Starts from the beginning if this is about another piece than [index]. */
    fun parse(text: String?, index: Int): TransferPosition {
        val parts = text.orEmpty().split('|', limit = 4)
        if (parts.size < 4 || parts[0] != "$index") return TransferPosition()
        return TransferPosition(
            downloadedBytes = parts[1].toLongOrNull() ?: 0,
            totalBytes = parts[2].toLongOrNull() ?: 0,
            validator = parts[3].ifEmpty { null },
        )
    }
}
