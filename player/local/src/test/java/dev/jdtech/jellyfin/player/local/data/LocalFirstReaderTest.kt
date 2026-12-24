package dev.jdtech.jellyfin.player.local.data

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalFirstReaderTest {
    @get:Rule val folder = TemporaryFolder()

    private val content = Random(1).nextBytes(10_000)
    private val file by lazy { folder.newFile() }
    private var local: LocalBytes? = null
    private var index: LocalBytes? = null
    private val remote = FakeRemote()
    private var onSleep: () -> Unit = {}
    private var sleptMillis = 0L
    private val origins = mutableListOf<Boolean>()

    private inner class FakeRemote : RemoteBytes {
        val opened = mutableListOf<Pair<Long, Long>>()
        var openCount = 0
        var isOffline = false
        var onRead: () -> Unit = {}
        private var position = 0
        private var end = 0

        override fun open(position: Long, length: Long): Long {
            opened.add(position to length)
            openCount++
            if (isOffline) throw IOException("offline")
            this.position = position.toInt()
            end = if (length == -1L) content.size else (position + length).toInt()
            return (end - position)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            onRead()
            if (position == end) return -1
            val count = minOf(length, end - position)
            content.copyInto(buffer, offset, position, position + count)
            position += count
            return count
        }

        override fun close() {
            openCount--
        }
    }

    private fun setDownloaded(bytes: Int, file: File = this.file, isGrowing: Boolean = false) {
        // Bytes after the last safe position must never be used
        file.writeBytes(content.copyOf(bytes) + ByteArray(50) { 0 })
        local = LocalBytes(file, bytes.toLong(), content.size.toLong(), isGrowing = isGrowing)
    }

    private fun createReader() =
        LocalFirstReader(
            findLocal = { position ->
                index?.takeIf {
                    position >= it.startPosition && position >= (local?.availableBytes ?: 0)
                } ?: local
            },
            remote = remote,
            checkIntervalBytes = 1_000,
            minLocalBytes = 2_000,
            maxWaitMillis = 5_000,
            onOriginChanged = { isLocal -> origins.add(isLocal) },
            sleep = {
                sleptMillis += it
                onSleep()
            },
        )

    private fun LocalFirstReader.readAll(): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(300)
        while (true) {
            val read = read(buffer, 0, buffer.size)
            if (read == -1) return output.toByteArray()
            output.write(buffer, 0, read)
        }
    }

    @Test
    fun `reads everything from the server without a download`() {
        val reader = createReader()
        assertEquals(10_000, reader.open(0, -1))
        assertArrayEquals(content, reader.readAll())
        assertEquals(listOf(0L to -1L), remote.opened)
    }

    @Test
    fun `does not use the server for a complete download`() {
        setDownloaded(10_000)
        val reader = createReader()
        assertEquals(10_000, reader.open(0, -1))
        assertArrayEquals(content, reader.readAll())
        assertEquals(emptyList<Any>(), remote.opened)
    }

    @Test
    fun `continues on the server at the first missing byte`() {
        setDownloaded(4_321)
        val reader = createReader()
        assertEquals(10_000, reader.open(0, -1))
        assertArrayEquals(content, reader.readAll())
        assertEquals(listOf(4_321L to 5_679L), remote.opened)
    }

    @Test
    fun `reports where the bytes come from`() {
        setDownloaded(4_000)
        setIndex(7_000)
        val reader = createReader()
        reader.open(0, -1)
        reader.readAll()

        assertEquals(listOf(true, false, true), origins)
    }

    @Test
    fun `does not report the server when it can not be reached`() {
        setDownloaded(4_000)
        remote.isOffline = true
        val reader = createReader()
        reader.open(0, -1)
        assertThrows(IOException::class.java) { reader.readAll() }

        assertEquals(listOf(true), origins)
    }

    @Test
    fun `seeking after the downloaded part only uses the server`() {
        setDownloaded(4_000)
        val reader = createReader()
        assertEquals(3_000, reader.open(7_000, -1))
        assertArrayEquals(content.copyOfRange(7_000, 10_000), reader.readAll())
        assertEquals(listOf(7_000L to -1L), remote.opened)
    }

    @Test
    fun `a limited range stays within the downloaded part`() {
        setDownloaded(4_000)
        val reader = createReader()
        assertEquals(500, reader.open(1_000, 500))
        assertArrayEquals(content.copyOfRange(1_000, 1_500), reader.readAll())
        assertEquals(emptyList<Any>(), remote.opened)
    }

    @Test
    fun `a limited range can use both`() {
        setDownloaded(4_000)
        val reader = createReader()
        reader.open(3_500, 1_000)
        assertArrayEquals(content.copyOfRange(3_500, 4_500), reader.readAll())
        assertEquals(listOf(4_000L to 500L), remote.opened)
    }

    @Test
    fun `uses bytes that are downloaded while reading the file`() {
        setDownloaded(3_000)
        val reader = createReader()
        reader.open(0, -1)
        setDownloaded(10_000)
        assertArrayEquals(content, reader.readAll())
        assertEquals(emptyList<Any>(), remote.opened)
    }

    @Test
    fun `switches back when the download has passed the position`() {
        val reader = createReader()
        reader.open(0, -1)
        remote.onRead = { setDownloaded(8_000) }
        assertArrayEquals(content, reader.readAll())
        // The first part, and the part after the download
        assertEquals(listOf(0L, 8_000L), remote.opened.map { it.first })
        reader.close()
        assertEquals(0, remote.openCount)
    }

    @Test
    fun `does not switch back for a few bytes`() {
        val reader = createReader()
        reader.open(0, -1)
        remote.onRead = { setDownloaded(2_500) }
        assertArrayEquals(content, reader.readAll())
        assertEquals(1, remote.opened.size)
    }

    @Test
    fun `finishing the download while reading does not interrupt it`() {
        setDownloaded(3_000)
        val reader = createReader()
        reader.open(0, -1)
        reader.read(ByteArray(100), 0, 100)
        val finished = folder.newFile()
        setDownloaded(10_000, finished)
        assertArrayEquals(content.copyOfRange(100, 10_000), reader.readAll())
        assertEquals(emptyList<Any>(), remote.opened)
    }

    @Test
    fun `uses the server when the download is removed or started over`() {
        setDownloaded(5_000)
        val reader = createReader()
        reader.open(0, -1)
        reader.read(ByteArray(100), 0, 100)
        file.writeBytes(ByteArray(0))
        local = null
        assertArrayEquals(content.copyOfRange(100, 10_000), reader.readAll())
        assertEquals(listOf(100L to 9_900L), remote.opened)
    }

    @Test
    fun `uses the server when the file is missing`() {
        local = LocalBytes(File(folder.root, "missing"), 5_000, 10_000)
        val reader = createReader()
        reader.open(0, -1)
        assertArrayEquals(content, reader.readAll())
    }

    @Test
    fun `waits for a running download instead of transferring the same bytes`() {
        var downloaded = 3_000
        setDownloaded(downloaded, isGrowing = true)
        onSleep = {
            downloaded = minOf(downloaded + 700, content.size)
            setDownloaded(downloaded, isGrowing = downloaded < content.size)
        }
        val reader = createReader()
        reader.open(0, -1)
        assertArrayEquals(content, reader.readAll())
        assertEquals(emptyList<Any>(), remote.opened)
    }

    @Test
    fun `uses the server when a running download does not get any further`() {
        setDownloaded(3_000, isGrowing = true)
        val reader = createReader()
        reader.open(0, -1)
        assertArrayEquals(content, reader.readAll())
        assertEquals(listOf(3_000L to 7_000L), remote.opened)
        assertEquals(5_000L, sleptMillis)
    }

    @Test
    fun `does not wait for a paused download or after seeking ahead`() {
        setDownloaded(3_000)
        createReader().apply { open(0, -1) }.readAll()
        setDownloaded(3_000, isGrowing = true)
        createReader().apply { open(6_000, -1) }.readAll()
        assertEquals(0L, sleptMillis)
    }

    @Test
    fun `stops waiting when the player is closed`() {
        setDownloaded(3_000, isGrowing = true)
        onSleep = { throw InterruptedException() }
        val reader = createReader()
        reader.open(0, -1)
        assertThrows(IOException::class.java) { reader.readAll() }
        // Also clears the flag for the other tests
        assertTrue(Thread.interrupted())
        assertEquals(emptyList<Any>(), remote.opened)
    }

    @Test
    fun `can be opened again after the connection is lost`() {
        setDownloaded(4_000)
        remote.isOffline = true
        val reader = createReader()
        reader.open(0, -1)
        assertThrows(IOException::class.java) { reader.readAll() }
        reader.close()
        assertEquals(0, remote.openCount)

        remote.isOffline = false
        reader.open(4_000, -1)
        assertArrayEquals(content.copyOfRange(4_000, 10_000), reader.readAll())
    }

    private fun setIndex(start: Int) {
        val file = folder.newFile()
        file.writeBytes(content.copyOfRange(start, content.size))
        val size = content.size.toLong()
        index = LocalBytes(file, size, size, startPosition = start.toLong())
    }

    @Test
    fun `reads the end of the file without the server`() {
        setDownloaded(4_000)
        setIndex(9_000)
        remote.isOffline = true

        val reader = createReader()
        assertEquals(500, reader.open(9_500, -1))
        assertArrayEquals(content.copyOfRange(9_500, 10_000), reader.readAll())
        reader.close()

        assertEquals(1_000, reader.open(9_000, 1_000))
        assertArrayEquals(content.copyOfRange(9_000, 10_000), reader.readAll())
        assertTrue(remote.opened.isEmpty())
    }

    @Test
    fun `only reads the missing middle from the server`() {
        setDownloaded(4_000)
        setIndex(7_000)

        val reader = createReader()
        reader.open(0, -1)
        assertArrayEquals(content, reader.readAll())
        reader.close()

        assertEquals(listOf(4_000L to 6_000L), remote.opened)
        assertEquals(0, remote.openCount)
    }

    @Test
    fun `plays everything offline when the download has reached the end part`() {
        setDownloaded(7_500)
        setIndex(7_000)
        remote.isOffline = true

        val reader = createReader()
        reader.open(0, -1)
        assertArrayEquals(content, reader.readAll())
    }

    @Test
    fun `fails in the missing middle without the server`() {
        setDownloaded(4_000)
        setIndex(9_000)
        remote.isOffline = true

        assertThrows(IOException::class.java) { createReader().open(5_000, -1) }
    }
}
