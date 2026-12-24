package dev.jdtech.jellyfin.download

import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MediaIndexDownloaderTest {
    @get:Rule val folder = TemporaryFolder()

    private val server = MockWebServer()
    private val client =
        OkHttpClient.Builder()
            .readTimeout(5, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    private val downloader = MediaIndexDownloader(client, chunkSize = 10_000)

    private val indexStart = 300_024
    private val content =
        Random(1).nextBytes(400_000).also {
            val buffer = ByteBuffer.wrap(it)
            buffer.putInt(24).put("ftyp".toByteArray())
            buffer.position(24)
            buffer.putInt(indexStart - 24).put("mdat".toByteArray())
        }
    private val index = content.copyOfRange(indexStart, content.size)

    private var version = "\"1\""
    private var supportsRanges = true
    private var dropConnections = 0
    private var maxBytesPerConnection: Int? = null
    private val ranges = mutableListOf<String?>()
    private var found: TransferPosition? = null
    private var progress = 0

    private lateinit var video: File
    private lateinit var indexFile: File
    private val partialFile
        get() = File(indexFile.path + ".part")

    @Before
    fun setUp() {
        video = File(folder.root, "downloads/video.download")
        indexFile = File(folder.root, "downloads/video.index")
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = respond(request)
            }
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun respond(request: RecordedRequest): MockResponse {
        val range = request.headers["Range"]
        ranges.add(range)
        val ifRange = request.headers["If-Range"]
        val builder = MockResponse.Builder().addHeader("ETag", version)
        if (!supportsRanges || (ifRange != null && ifRange != version)) {
            return builder.body(Buffer().write(content)).build()
        }
        val (start, end) = range!!.removePrefix("bytes=").split("-")
        val from = start.toInt()
        val to = end.toIntOrNull() ?: (content.size - 1)
        builder
            .code(206)
            .addHeader("Content-Range", "bytes $from-$to/${content.size}")
            .body(Buffer().write(content, from, to - from + 1))
        if (from > 0 && dropConnections > 0) {
            dropConnections--
            builder.onResponseBody(SocketEffect.CloseSocket())
        }
        maxBytesPerConnection?.let { maxBytes ->
            if (from > 0 && content.size - from > maxBytes) {
                builder
                    .body(Buffer().write(content, from, maxBytes))
                    .setHeader("Content-Length", content.size - from)
                    .onResponseEnd(SocketEffect.CloseSocket())
            }
        }
        return builder.build()
    }

    private fun download(position: TransferPosition = TransferPosition()) = runBlocking {
        downloader.download(
            url = server.url("/video").toString(),
            videoFile = video,
            position = position,
            indexFile = indexFile,
            onVersionFound = { found = it },
            onProgress = { progress++ },
        )
    }

    @Test
    fun `downloads only the beginning and the index`() {
        assertEquals(TransferResult.Completed, download())

        assertArrayEquals(index, indexFile.readBytes())
        assertFalse(partialFile.exists())
        assertEquals(TransferPosition(0, content.size.toLong(), version), found)
        assertEquals(listOf<String?>("bytes=0-65535", "bytes=$indexStart-"), ranges)
        assertEquals(10, progress)

        assertEquals(TransferResult.Completed, download(found!!))
        assertEquals(2, ranges.size)
    }

    @Test
    fun `continues after a lost connection`() {
        dropConnections = 3
        var result = download()
        while (result is TransferResult.ConnectionLost) {
            val size = partialFile.length()
            result = download(found!!)
            assertTrue(indexFile.exists() || partialFile.length() >= size)
        }

        assertEquals(TransferResult.Completed, result)
        assertArrayEquals(index, indexFile.readBytes())
        assertTrue(ranges.last()!!.removeSuffix("-").removePrefix("bytes=").toInt() > indexStart)
    }

    @Test
    fun `makes progress when every connection is only good for one chunk`() {
        // Chunks are 10 000 bytes
        maxBytesPerConnection = 15_000
        var result = download()
        var attempts = 1
        while (result is TransferResult.ConnectionLost && attempts < 20) {
            result = download(found!!)
            attempts++
        }

        assertEquals(TransferResult.Completed, result)
        assertArrayEquals(index, indexFile.readBytes())
        assertEquals(
            listOf(0, 10_000, 20_000).map { "bytes=${indexStart + it}-" },
            ranges.filter { it != "bytes=0-65535" }.take(3),
        )
    }

    @Test
    fun `does not use the last chunk after a power loss`() {
        partialFile.parentFile!!.mkdirs()
        partialFile.writeBytes(index.copyOf(20_000) + ByteArray(10_000))

        assertEquals(TransferResult.Completed, download())

        assertEquals("bytes=${indexStart + 20_000}-", ranges.last())
        assertArrayEquals(index, indexFile.readBytes())
    }

    @Test
    fun `uses the beginning of a video that is already being downloaded`() {
        video.parentFile!!.mkdirs()
        video.writeBytes(content.copyOf(100_000))

        val position = TransferPosition(100_000, content.size.toLong(), version)
        assertEquals(TransferResult.Completed, download(position))

        assertEquals(listOf<String?>("bytes=$indexStart-"), ranges)
        assertArrayEquals(index, indexFile.readBytes())
    }

    @Test
    fun `skips the index when the download has already reached it`() {
        video.parentFile!!.mkdirs()
        video.writeBytes(content.copyOf(350_000))

        val position = TransferPosition(350_000, content.size.toLong(), version)
        assertEquals(TransferResult.Completed, download(position))

        assertTrue(ranges.isEmpty())
        assertFalse(indexFile.exists())
    }

    @Test
    fun `never combines different versions of a video`() {
        val position = TransferPosition(0, content.size.toLong(), "\"0\"")
        partialFile.parentFile!!.mkdirs()
        partialFile.writeBytes(ByteArray(30_000))
        assertEquals(TransferResult.Completed, download(position))
        assertFalse(indexFile.exists())

        // Changed after the beginning was read
        video.writeBytes(content.copyOf(100_000))
        assertEquals(TransferResult.Completed, download(position.copy(downloadedBytes = 100_000)))
        assertFalse(indexFile.exists())
        assertFalse(partialFile.exists())
    }

    @Test
    fun `is skipped when the server doesn't support it`() {
        supportsRanges = false
        assertEquals(TransferResult.Completed, download())
        assertFalse(indexFile.exists())
    }

    @Test
    fun `reports a missing connection`() {
        server.close()
        assertTrue(download() is TransferResult.ConnectionLost)
    }
}
