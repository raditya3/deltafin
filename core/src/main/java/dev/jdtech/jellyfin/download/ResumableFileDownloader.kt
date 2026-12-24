package dev.jdtech.jellyfin.download

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * The position from which a transfer can be continued.
 *
 * @property downloadedBytes The amount of bytes which are guaranteed to be on disk.
 * @property totalBytes 0 when unknown.
 * @property validator Identifies the version of the file on the server.
 */
data class TransferPosition(
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
    val validator: String? = null,
)

sealed interface TransferResult {
    data object Completed : TransferResult

    /** The connection was lost, or could not be made. */
    data class ConnectionLost(val cause: IOException) : TransferResult

    /** The server is reachable but can't provide the file right now. */
    data class ServerError(val code: Int) : TransferResult

    /** The server will not provide this file, trying again is not useful. */
    data class Rejected(val code: Int) : TransferResult

    data class StorageError(val cause: IOException) : TransferResult
}

/**
 * Downloads a file in a way that survives lost connections, killed processes and empty batteries.
 *
 * Data is flushed to disk before its position is reported, so continuing from the last reported
 * position never results in a corrupt file.
 */
class ResumableFileDownloader(
    private val client: OkHttpClient,
    private val checkpointBytes: Long = 4L * 1024 * 1024,
    private val checkpointIntervalMillis: Long = 5_000L,
    private val minCheckpointIntervalMillis: Long = 1_000L,
    private val getFreeBytes: (File) -> Long = File::getUsableSpace,
) {
    /**
     * Continues the download of [url] to [file] from [position].
     *
     * Can be cancelled at any time, the position is reported one last time in that case.
     */
    suspend fun download(
        url: String,
        file: File,
        position: TransferPosition,
        onCheckpoint: (TransferPosition) -> Unit,
    ): TransferResult {
        var start = position.copy(downloadedBytes = minOf(position.downloadedBytes, file.length()))

        if (start.totalBytes > 0 && start.downloadedBytes == start.totalBytes) {
            return TransferResult.Completed
        }

        // The first attempt can find out that the file has to be downloaded from the beginning
        repeat(2) {
            when (val attempt = attempt(url, file, start, onCheckpoint)) {
                is Attempt.Finished -> return attempt.result
                is Attempt.StartOver -> {
                    start = TransferPosition()
                    onCheckpoint(start)
                }
            }
        }
        return TransferResult.ServerError(HTTP_RANGE_NOT_SATISFIABLE)
    }

    private sealed interface Attempt {
        data class Finished(val result: TransferResult) : Attempt

        data object StartOver : Attempt
    }

    private suspend fun attempt(
        url: String,
        file: File,
        start: TransferPosition,
        onCheckpoint: (TransferPosition) -> Unit,
    ): Attempt {
        val request =
            Request.Builder()
                .url(url)
                // Ranges and sizes are only meaningful for the unmodified file
                .header("Accept-Encoding", "identity")
                .apply {
                    if (start.downloadedBytes > 0) {
                        header("Range", "bytes=${start.downloadedBytes}-")
                        // Makes the server send the whole file if it changed in the meantime
                        start.validator?.let { header("If-Range", it) }
                    }
                }
                .build()

        return try {
            client.newCall(request).executeCancellable { response ->
                handleResponse(response, file, start, onCheckpoint)
            }
        } catch (e: StorageException) {
            Attempt.Finished(TransferResult.StorageError(e.storageCause))
        } catch (e: IOException) {
            // A cancelled call fails with an IOException as well
            currentCoroutineContext().ensureActive()
            Attempt.Finished(TransferResult.ConnectionLost(e))
        }
    }

    private fun handleResponse(
        response: Response,
        file: File,
        start: TransferPosition,
        onCheckpoint: (TransferPosition) -> Unit,
    ): Attempt {
        // Login pages of public networks and error pages of proxies, these are never media
        val isWebPage = response.body.contentType()?.subtype == "html"

        when {
            response.code == HttpURLConnection.HTTP_OK && !isWebPage -> {
                val total = response.body.contentLength().coerceAtLeast(0)
                return write(
                    response,
                    file,
                    TransferPosition(totalBytes = total, validator = response.validator()),
                    onCheckpoint,
                )
            }
            response.code == HttpURLConnection.HTTP_PARTIAL && !isWebPage -> {
                val range = ContentRange.parse(response.header("Content-Range"))
                if (range == null || range.start != start.downloadedBytes) {
                    return Attempt.StartOver
                }
                if (start.totalBytes > 0 && range.total > 0 && start.totalBytes != range.total) {
                    return Attempt.StartOver
                }
                return write(
                    response,
                    file,
                    start.copy(
                        totalBytes = maxOf(start.totalBytes, range.total),
                        validator = start.validator ?: response.validator(),
                    ),
                    onCheckpoint,
                )
            }
            response.code == HTTP_RANGE_NOT_SATISFIABLE && start.downloadedBytes > 0 ->
                return Attempt.StartOver
            response.code in 400..499 && response.code !in TEMPORARY_CLIENT_ERRORS ->
                return Attempt.Finished(TransferResult.Rejected(response.code))
            else -> return Attempt.Finished(TransferResult.ServerError(response.code))
        }
    }

    private fun write(
        response: Response,
        file: File,
        start: TransferPosition,
        onCheckpoint: (TransferPosition) -> Unit,
    ): Attempt {
        val output = storage {
            file.parentFile?.mkdirs()
            RandomAccessFile(file, "rw")
        }

        output.use {
            storage {
                // Drops data which was written after the last checkpoint
                output.setLength(start.downloadedBytes)
                output.seek(start.downloadedBytes)
            }

            var checkpoint = start
            var checkpointTime = System.nanoTime()
            var written = start.downloadedBytes

            fun saveCheckpoint() {
                if (written != checkpoint.downloadedBytes) {
                    storage { output.fd.sync() }
                }
                checkpoint = checkpoint.copy(downloadedBytes = written)
                checkpointTime = System.nanoTime()
                onCheckpoint(checkpoint)
            }

            // Stores the size and validator, these are needed to continue
            saveCheckpoint()
            // Known before anything is transferred, so no data and battery is wasted
            checkFreeBytes(file, needed = checkpoint.totalBytes - written)

            try {
                val input = response.body.byteStream()
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    storage { output.write(buffer, 0, read) }
                    written += read

                    val elapsedMillis = (System.nanoTime() - checkpointTime) / 1_000_000
                    val isCheckpointFull = written - checkpoint.downloadedBytes >= checkpointBytes
                    if (
                        elapsedMillis >= checkpointIntervalMillis ||
                            (isCheckpointFull && elapsedMillis >= minCheckpointIntervalMillis)
                    ) {
                        saveCheckpoint()
                        checkFreeBytes(file)
                    }
                }
            } catch (e: StorageException) {
                throw e
            } catch (e: IOException) {
                saveCheckpoint()
                throw e
            }

            if (checkpoint.totalBytes in 1..<written) {
                return Attempt.StartOver
            }
            saveCheckpoint()
            if (written < checkpoint.totalBytes) {
                return Attempt.Finished(
                    TransferResult.ConnectionLost(IOException("Unexpected end of file")),
                )
            }
            return Attempt.Finished(TransferResult.Completed)
        }
    }

    private fun checkFreeBytes(file: File, needed: Long = 0) {
        if (getFreeBytes(file) - needed.coerceAtLeast(0) < RESERVED_STORAGE_BYTES) {
            throw StorageException(StorageFullException())
        }
    }

    private companion object {
        const val BUFFER_SIZE = 64 * 1024
        const val HTTP_RANGE_NOT_SATISFIABLE = 416
        // Request timeout, too early and too many requests
        val TEMPORARY_CLIENT_ERRORS = setOf(408, 425, 429)
    }
}

internal fun Response.validator(): String? {
    // Weak ETags are not allowed in If-Range
    return header("ETag")?.takeUnless { it.startsWith("W/") } ?: header("Last-Modified")
}

/** Makes it possible to distinguish problems with the storage from those with the connection. */
internal class StorageException(val storageCause: IOException) : IOException(storageCause)

/**
 * Always stays available. Without any free storage the database can't be changed, so the app would
 * not even be able to delete a download.
 */
const val RESERVED_STORAGE_BYTES = 200L * 1024 * 1024

internal class StorageFullException : IOException("Not enough free storage")

internal inline fun <T> storage(block: () -> T): T {
    return try {
        block()
    } catch (e: IOException) {
        throw StorageException(e)
    }
}

internal data class ContentRange(val start: Long, val total: Long) {
    companion object {
        private val regex = Regex("""bytes (\d+)-\d+/(\d+|\*)""")

        /** Returns null when invalid, [total] is 0 when the server doesn't know it. */
        fun parse(value: String?): ContentRange? {
            val match = value?.let { regex.matchEntire(it.trim()) } ?: return null
            val start = match.groupValues[1].toLongOrNull() ?: return null
            return ContentRange(start = start, total = match.groupValues[2].toLongOrNull() ?: 0)
        }
    }
}

/** Runs the call on the IO dispatcher and closes its connection when the coroutine is cancelled. */
internal suspend fun <T> Call.executeCancellable(block: (Response) -> T): T = coroutineScope {
    val call = this@executeCancellable
    val canceller =
        launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                call.cancel()
            }
        }
    try {
        withContext(Dispatchers.IO) { call.execute().use(block) }
    } finally {
        canceller.cancel()
    }
}
