package dev.jdtech.jellyfin.player.local.data

import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile

/**
 * A part of a file that is available on this device.
 *
 * @property availableBytes The position after the last byte that can be read from [file].
 * @property totalBytes The size of the file on the server.
 * @property startPosition The position of the first byte of [file].
 * @property isGrowing If the next bytes are being downloaded right now.
 */
data class LocalBytes(
    val file: File,
    val availableBytes: Long,
    val totalBytes: Long,
    val startPosition: Long = 0,
    val isGrowing: Boolean = false,
)

interface RemoteBytes {
    /** Returns the amount of bytes that can be read, or [LocalFirstReader.UNKNOWN_LENGTH]. */
    @Throws(IOException::class) fun open(position: Long, length: Long): Long

    /** Returns -1 at the end. */
    @Throws(IOException::class) fun read(buffer: ByteArray, offset: Int, length: Int): Int

    @Throws(IOException::class) fun close()
}

/**
 * Reads bytes that are already downloaded from this device, and all others from the server. A
 * download can continue in the meantime, so this can change in both directions while reading.
 *
 * @param findLocal Returns the part that contains a position, or ends there. Is called again when
 *   more bytes could be available, null when there are none.
 * @param checkIntervalBytes How much is read from the server before looking for local bytes again.
 * @param minLocalBytes Prevents opening a new connection for each small part that is downloaded.
 * @param maxWaitMillis How long to wait for the download after reading everything it has. Otherwise
 *   the same bytes would be transferred twice, and both would only get half of the speed. Has to be
 *   longer than the time between two updates of its progress.
 * @param onOriginChanged Is called when bytes come from this device (true) or the server (false),
 *   and were read from the other one before. Also for the first bytes.
 */
class LocalFirstReader(
    private val findLocal: (position: Long) -> LocalBytes?,
    private val remote: RemoteBytes,
    private val checkIntervalBytes: Long = 1024 * 1024,
    private val minLocalBytes: Long = 2L * 1024 * 1024,
    private val maxWaitMillis: Long = 8_000,
    private val sleep: (millis: Long) -> Unit = Thread::sleep,
    private val onOriginChanged: (isLocal: Boolean) -> Unit = {},
) {
    private var wasLocal: Boolean? = null
    private var position = 0L
    private var remaining = UNKNOWN_LENGTH
    private var localFile: RandomAccessFile? = null
    private var localEnd = 0L
    private var isRemoteOpen = false
    private var remoteBytesSinceCheck = 0L

    /** Returns the amount of bytes that can be read, or [UNKNOWN_LENGTH]. */
    @Throws(IOException::class)
    fun open(position: Long, length: Long): Long {
        this.position = position
        remaining = length

        val local = openLocal(minBytes = 1)
        if (local == null) {
            remaining = openRemote()
        } else if (length == UNKNOWN_LENGTH) {
            remaining = local.totalBytes - position
        }
        return remaining
    }

    /** Returns -1 at the end. */
    @Throws(IOException::class)
    fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return -1

        if (isRemoteOpen && remoteBytesSinceCheck >= checkIntervalBytes) {
            remoteBytesSinceCheck = 0
            if (openLocal(minLocalBytes) != null) closeRemote()
        }

        if (localFile != null) {
            val read = readLocal(buffer, offset, length)
            if (read > 0) return read
            closeLocal()
            waitForDownload()
            if (openLocal(minBytes = 1) != null) {
                val nextRead = readLocal(buffer, offset, length)
                if (nextRead > 0) return nextRead
                closeLocal()
            }
        }

        if (!isRemoteOpen) openRemote()
        val read = remote.read(buffer, offset, limit(length))
        if (read > 0) {
            remoteBytesSinceCheck += read
            advance(read, isLocal = false)
        }
        return read
    }

    @Throws(IOException::class)
    fun close() {
        closeLocal()
        closeRemote()
    }

    private fun openLocal(minBytes: Long): LocalBytes? {
        val local = findLocal(position) ?: return null
        val isComplete = local.availableBytes >= local.totalBytes
        val bytes = local.availableBytes - position
        if (bytes <= 0 || (bytes < minBytes && !isComplete)) return null

        return try {
            val file = RandomAccessFile(local.file, "r")
            localFile = file
            file.seek(position - local.startPosition)
            localEnd = local.availableBytes
            local
        } catch (_: IOException) {
            // It can be deleted or renamed at any time
            closeLocal()
            null
        }
    }

    /** Returns immediately if the download is not working on the next byte. */
    private fun waitForDownload() {
        var waitedMillis = 0L
        while (waitedMillis < maxWaitMillis) {
            val local = findLocal(position) ?: return
            if (!local.isGrowing || local.availableBytes != position) return
            try {
                sleep(WAIT_INTERVAL_MILLIS)
            } catch (_: InterruptedException) {
                // The player does not need these bytes anymore
                Thread.currentThread().interrupt()
                throw InterruptedIOException()
            }
            waitedMillis += WAIT_INTERVAL_MILLIS
        }
    }

    private fun readLocal(buffer: ByteArray, offset: Int, length: Int): Int {
        val available = localEnd - position
        if (available <= 0) return -1
        val read =
            try {
                localFile!!.read(buffer, offset, minOf(limit(length).toLong(), available).toInt())
            } catch (_: IOException) {
                // For example a removed SD card
                -1
            }
        if (read > 0) advance(read, isLocal = true)
        return read
    }

    private fun openRemote(): Long {
        remoteBytesSinceCheck = 0
        // Also has to be closed when it could not be opened
        isRemoteOpen = true
        return remote.open(position, remaining)
    }

    private fun limit(length: Int): Int =
        if (remaining == UNKNOWN_LENGTH) length else minOf(length.toLong(), remaining).toInt()

    private fun advance(read: Int, isLocal: Boolean) {
        position += read
        if (remaining != UNKNOWN_LENGTH) remaining -= read
        if (isLocal != wasLocal) {
            wasLocal = isLocal
            onOriginChanged(isLocal)
        }
    }

    private fun closeLocal() {
        try {
            localFile?.close()
        } catch (_: IOException) {
            // Nothing is written, so nothing can be lost
        }
        localFile = null
    }

    private fun closeRemote() {
        if (!isRemoteOpen) return
        isRemoteOpen = false
        remote.close()
    }

    companion object {
        /** The same value as [androidx.media3.common.C.LENGTH_UNSET]. */
        const val UNKNOWN_LENGTH = -1L
        private const val WAIT_INTERVAL_MILLIS = 250L
    }
}
