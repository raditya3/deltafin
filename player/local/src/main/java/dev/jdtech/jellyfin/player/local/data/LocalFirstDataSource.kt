package dev.jdtech.jellyfin.player.local.data

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.models.DownloadState
import dev.jdtech.jellyfin.models.DownloadType
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.PARTIAL_DOWNLOAD_SUFFIX
import dev.jdtech.jellyfin.models.indexFileOf
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import kotlinx.coroutines.runBlocking
import timber.log.Timber

/** The player needs a part that is not downloaded yet, and the server is not available. */
class NotDownloadedException(cause: IOException? = null) : IOException(cause)

/**
 * Sits between the player and the server, see [LocalFirstReader]. Only used for media items that
 * have a key made with [createKey], everything else goes directly to [upstream].
 */
@OptIn(UnstableApi::class)
class LocalFirstDataSource
private constructor(
    private val upstream: DataSource,
    private val database: ServerDatabaseDao,
    private val onOriginChanged: (sourceId: String, isLocal: Boolean) -> Unit,
) : DataSource {
    /** @param onOriginChanged Is called on the thread that is loading the media. */
    class Factory(
        private val upstreamFactory: DataSource.Factory,
        private val database: ServerDatabaseDao,
        private val onOriginChanged: (sourceId: String, isLocal: Boolean) -> Unit,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            LocalFirstDataSource(upstreamFactory.createDataSource(), database, onOriginChanged)
    }

    private var reader: LocalFirstReader? = null
    private var uri: Uri? = null

    override fun addTransferListener(transferListener: TransferListener) {
        // Reading a file says nothing about the speed of the connection
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        val media = dataSpec.key?.let(::parseKey) ?: return upstream.open(dataSpec)

        val remote =
            object : RemoteBytes {
                override fun open(position: Long, length: Long): Long {
                    if (dataSpec.uri.isLocalPath()) throw NotDownloadedException()
                    Timber.d("Reading ${media.sourceId} from the server at $position")
                    return try {
                        upstream.open(dataSpec.subrange(position - dataSpec.position, length))
                    } catch (e: HttpDataSource.InvalidResponseCodeException) {
                        throw e
                    } catch (e: IOException) {
                        throw if (findLocal(media, position) != null) NotDownloadedException(e)
                        else e
                    }
                }

                override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                    upstream.read(buffer, offset, length)

                override fun close() = upstream.close()
            }
        val reader =
            LocalFirstReader(
                findLocal = { findLocal(media, it) },
                remote = remote,
                onOriginChanged = { isLocal -> onOriginChanged(media.sourceId, isLocal) },
            )
        this.reader = reader
        return reader.open(dataSpec.position, dataSpec.length)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        reader?.read(buffer, offset, length) ?: upstream.read(buffer, offset, length)

    override fun getUri(): Uri? = upstream.uri ?: uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        val reader = reader
        this.reader = null
        uri = null
        if (reader != null) reader.close() else upstream.close()
    }

    /** There is no server in offline mode, the partial file is used to identify the video then. */
    private fun Uri.isLocalPath() = scheme == null

    private fun findLocal(media: Media, position: Long): LocalBytes? =
        try {
            runBlocking { queryLocal(media, position) }
        } catch (e: InterruptedException) {
            // The player interrupts this thread when it doesn't need the data anymore
            Thread.currentThread().interrupt()
            throw InterruptedIOException(e.message)
        }

    private suspend fun queryLocal(media: Media, position: Long): LocalBytes? {
        val download =
            database.getDownloadsBySourceId(media.sourceId).firstOrNull {
                it.type == DownloadType.VIDEO
            }
        val local =
            if (download != null) {
                val file = File(download.path ?: return null)
                // More can be written already, but that is not guaranteed to be correct
                LocalBytes(
                    file = file,
                    availableBytes = minOf(download.downloadedBytes, file.length()),
                    totalBytes = download.totalBytes,
                    isGrowing = download.state == DownloadState.RUNNING,
                )
            } else {
                val source = database.getSource(media.sourceId) ?: return null
                if (
                    source.type != FindroidSourceType.LOCAL ||
                        source.path.endsWith(PARTIAL_DOWNLOAD_SUFFIX)
                ) {
                    return null
                }
                val file = File(source.path)
                LocalBytes(file, availableBytes = file.length(), totalBytes = file.length())
            }
        // Parts of different versions of a file can't be combined
        if (local.totalBytes != media.size) return null
        if (position < local.availableBytes || download?.path == null) return local
        return findIndex(download.path!!, media).takeIf { position >= it.startPosition } ?: local
    }

    private fun findIndex(videoPath: String, media: Media): LocalBytes {
        val file = indexFileOf(videoPath)
        return LocalBytes(
            file = file,
            availableBytes = media.size,
            totalBytes = media.size,
            // The size is 0 if it doesn't exist
            startPosition = media.size - file.length(),
        )
    }

    private data class Media(val sourceId: String, val size: Long)

    companion object {
        /** Returns null when [size] is unknown, a changed file could not be recognized then. */
        fun createKey(sourceId: String, size: Long): String? =
            if (size > 0) "$size/$sourceId" else null

        private fun parseKey(key: String): Media? {
            val size = key.substringBefore('/').toLongOrNull() ?: return null
            return Media(sourceId = key.substringAfter('/'), size = size)
        }
    }
}
