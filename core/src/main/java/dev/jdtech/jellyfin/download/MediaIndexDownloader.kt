package dev.jdtech.jellyfin.download

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Downloads the [MediaIndex] of a video to a separate file, before the video itself. Makes it
 * possible to play the part of the video that is already downloaded without the server.
 */
class MediaIndexDownloader(
    private val client: OkHttpClient,
    private val chunkSize: Int = 256 * 1024,
) {
    /**
     * Continues where it was stopped, the size of the partial file is enough to know the position.
     *
     * Only fails for a lost connection or a problem with the storage. In all other cases the video
     * can still be downloaded, and [indexFile] won't exist.
     *
     * @param videoFile The partial video.
     * @param position Of the video, not of the index.
     * @param onVersionFound Is called when [position] did not contain the size of the video yet.
     * @param onProgress Is called when a part of the index is stored.
     */
    suspend fun download(
        url: String,
        videoFile: File,
        position: TransferPosition,
        indexFile: File,
        onVersionFound: (TransferPosition) -> Unit,
        onProgress: () -> Unit,
    ): TransferResult {
        if (indexFile.exists()) return TransferResult.Completed
        val partialFile = partialFileOf(indexFile)

        return try {
            var version = position
            val head =
                readHead(videoFile, position)
                    ?: execute(url, "bytes=0-${MediaIndex.HEAD_SIZE - 1}", position) { response ->
                        val range = response.getRange(0) ?: return@execute null
                        if (position.totalBytes > 0 && position.totalBytes != range.total) {
                            return@execute null
                        }
                        if (position.totalBytes == 0L) {
                            version =
                                position.copy(
                                    totalBytes = range.total,
                                    validator = response.validator(),
                                )
                        }
                        val size = minOf(range.total, MediaIndex.HEAD_SIZE.toLong())
                        response.body.source().readByteArray(size)
                    }
                    ?: return TransferResult.Completed
            if (version != position) onVersionFound(version)

            val start = MediaIndex.findStart(head, version.totalBytes)
            if (start == null || start <= position.downloadedBytes) {
                return TransferResult.Completed
            }

            val size = version.totalBytes - start
            // Every chunk is flushed before anything is written after it, so only the last one
            // could
            // be damaged when the device has lost its power
            val chunks = (partialFile.length() + chunkSize - 1) / chunkSize
            val downloaded = minOf((chunks - 1).coerceAtLeast(0) * chunkSize, size)
            val isDownloaded =
                execute(url, "bytes=${start + downloaded}-", version) { response ->
                    val range = response.getRange(start + downloaded)
                    if (range?.total != version.totalBytes) return@execute null
                    write(response, partialFile, downloaded, size, onProgress)
                }
            if (isDownloaded == null) {
                // The video has been changed, or the server doesn't support this
                partialFile.delete()
                return TransferResult.Completed
            }
            storage {
                if (!partialFile.renameTo(indexFile)) throw IOException("Failed to rename index")
            }
            TransferResult.Completed
        } catch (e: StorageException) {
            TransferResult.StorageError(e.storageCause)
        } catch (e: IOException) {
            // A cancelled call fails with an IOException as well
            currentCoroutineContext().ensureActive()
            TransferResult.ConnectionLost(e)
        }
    }

    private suspend fun <T> execute(
        url: String,
        range: String,
        version: TransferPosition,
        block: (Response) -> T?,
    ): T? {
        val request =
            Request.Builder()
                .url(url)
                .header("Accept-Encoding", "identity")
                .header("Range", range)
                // The server ignores the range if the file has been changed
                .apply { version.validator?.let { header("If-Range", it) } }
                .build()
        return client.newCall(request).executeCancellable(block)
    }

    private fun Response.getRange(start: Long): ContentRange? {
        if (code != HttpURLConnection.HTTP_PARTIAL || body.contentType()?.subtype == "html") {
            return null
        }
        return ContentRange.parse(header("Content-Range"))?.takeIf {
            it.start == start && it.total > 0
        }
    }

    private fun readHead(videoFile: File, position: TransferPosition): ByteArray? {
        if (position.totalBytes == 0L || position.downloadedBytes < MediaIndex.HEAD_SIZE) {
            return null
        }
        return try {
            RandomAccessFile(videoFile, "r").use { file ->
                ByteArray(MediaIndex.HEAD_SIZE).also { file.readFully(it) }
            }
        } catch (_: IOException) {
            null
        }
    }

    private fun write(
        response: Response,
        file: File,
        start: Long,
        size: Long,
        onProgress: () -> Unit,
    ) {
        val output = storage {
            file.parentFile?.mkdirs()
            RandomAccessFile(file, "rw")
        }
        output.use {
            storage {
                output.setLength(start)
                output.seek(start)
            }
            val source = response.body.source()
            var remaining = size - start
            while (remaining > 0) {
                val chunk = source.readByteArray(minOf(remaining, chunkSize.toLong()))
                storage {
                    output.write(chunk)
                    output.fd.sync()
                    if (chunk.size < remaining) {
                        // Marks the chunk as flushed, and is replaced by the next one
                        output.write(0)
                        output.seek(output.filePointer - 1)
                    }
                }
                remaining -= chunk.size
                onProgress()
            }
        }
    }

    companion object {
        /** Has to be called when the video is finished, removed, or changed on the server. */
        fun delete(indexFile: File) {
            partialFileOf(indexFile).delete()
            indexFile.delete()
        }

        private fun partialFileOf(indexFile: File) = File(indexFile.path + ".part")
    }
}
