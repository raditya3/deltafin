package dev.jdtech.jellyfin.player.local.data

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import dev.jdtech.jellyfin.models.PARTIAL_DOWNLOAD_SUFFIX
import dev.jdtech.jellyfin.models.PieceList
import dev.jdtech.jellyfin.models.piecesFileOf
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale

/**
 * Lets the player read a converted video in pieces, as if it was streamed. That way it knows how
 * long the video is and where everything starts, also while the rest is still being downloaded.
 *
 * Every other address, for example of subtitles, is read by [upstream].
 */
@OptIn(UnstableApi::class)
class PiecesDataSource private constructor(private val upstream: DataSource) : DataSource {
    class Factory(private val upstreamFactory: DataSource.Factory) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            PiecesDataSource(upstreamFactory.createDataSource())
    }

    private var uri: Uri? = null
    private var input: InputStream? = null
    private var remaining = 0L

    override fun addTransferListener(transferListener: TransferListener) =
        upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        if (!isPieces(dataSpec.uri)) return upstream.open(dataSpec)
        uri = dataSpec.uri
        val piecesFile = File(dataSpec.uri.pathSegments[0])
        val name = dataSpec.uri.pathSegments[1]
        // It can be deleted at any time
        val list = PieceList.read(piecesFile) ?: throw NotDownloadedException()

        val available =
            when (name) {
                OVERVIEW_NAME -> openText(OVERVIEW, dataSpec.position)
                PLAYLIST_NAME -> openText(createPlaylist(list), dataSpec.position)
                else -> {
                    val index = name.substringBefore('.').toInt()
                    openPiece(piecesFile, list, index, dataSpec.position)
                }
            }
        if (available < 0) throw IOException("Nothing at ${dataSpec.position}")
        remaining =
            if (dataSpec.length == C.LENGTH_UNSET.toLong()) available
            else minOf(dataSpec.length, available)
        return remaining
    }

    private fun openText(text: String, position: Long): Long {
        val content = text.toByteArray()
        input = ByteArrayInputStream(content).apply { skip(position) }
        return content.size - position
    }

    private fun openPiece(piecesFile: File, list: PieceList, index: Int, position: Long): Long {
        val piece = list.pieces.getOrNull(index) ?: throw NotDownloadedException()
        val start = list.pieces.getOrNull(index - 1)?.endByte ?: 0
        val file =
            try {
                openVideo(piecesFile)
            } catch (e: IOException) {
                throw NotDownloadedException(e)
            }
        input = file
        file.channel.position(start + position)
        return piece.endByte - start - position
    }

    /** The download can be finished while it is watched, which changes the name of the file. */
    private fun openVideo(piecesFile: File): FileInputStream {
        val file = File(piecesFile.path.removeSuffix(PIECES_SUFFIX))
        return try {
            FileInputStream(file)
        } catch (_: IOException) {
            FileInputStream(file.path + PARTIAL_DOWNLOAD_SUFFIX)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val input = input ?: return upstream.read(buffer, offset, length)
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val read = input.read(buffer, offset, minOf(length.toLong(), remaining).toInt())
        if (read == -1) throw IOException("Unexpected end of file")
        remaining -= read
        return read
    }

    override fun getUri(): Uri? = uri ?: upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        if (uri == null) upstream.responseHeaders else emptyMap()

    override fun close() {
        if (uri == null) return upstream.close()
        uri = null
        val input = input
        this.input = null
        input?.close()
    }

    companion object {
        private const val SCHEME = "pieces"
        private const val PIECES_SUFFIX = ".pieces"
        private const val OVERVIEW_NAME = "overview.m3u8"
        private const val PLAYLIST_NAME = "video.m3u8"

        /** Without it the player offers captions that aren't there, as a choice without a name. */
        private const val OVERVIEW =
            "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1,CLOSED-CAPTIONS=NONE\n$PLAYLIST_NAME\n"

        fun isPieces(uri: Uri?): Boolean = uri?.scheme == SCHEME

        /** Stays the same when the download is finished. */
        fun createUri(videoPath: String): Uri =
            Uri.Builder()
                .scheme(SCHEME)
                .authority("download")
                .appendPath(piecesFileOf(videoPath).path)
                .appendPath(OVERVIEW_NAME)
                .build()

        /** Contains the whole video, the pieces that are missing are as long as they should be. */
        internal fun createPlaylist(list: PieceList): String {
            val durations = list.pieces.indices.map(list::durationMicros).toMutableList()
            var missing = if (list.isComplete) 0 else list.runtimeMicros - list.availableMicros
            while (missing > MIN_PIECE_MICROS) {
                durations += minOf(missing, list.pieceMicros)
                missing -= list.pieceMicros
            }
            val longest = (durations.maxOrNull() ?: 0) / 1_000_000 + 1
            return buildString {
                append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-PLAYLIST-TYPE:VOD\n")
                append("#EXT-X-TARGETDURATION:$longest\n#EXT-X-MEDIA-SEQUENCE:0\n")
                durations.forEachIndexed { index, duration ->
                    val seconds = String.format(Locale.ROOT, "%.6f", duration / 1_000_000.0)
                    append("#EXTINF:$seconds,\n$index.ts\n")
                }
                append("#EXT-X-ENDLIST\n")
            }
        }

        private const val MIN_PIECE_MICROS = 500_000L
    }
}
