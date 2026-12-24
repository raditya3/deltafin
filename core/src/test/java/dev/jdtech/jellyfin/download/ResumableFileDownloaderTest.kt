package dev.jdtech.jellyfin.download

import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ResumableFileDownloaderTest {
    @get:Rule val folder = TemporaryFolder()

    private val server = MockWebServer()
    private val client =
        OkHttpClient.Builder()
            .readTimeout(5, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    private val downloader = ResumableFileDownloader(client)

    private val content = Random(1).nextBytes(2 * 1024 * 1024)
    private val checkpoints = mutableListOf<TransferPosition>()
    private lateinit var file: File

    @Before
    fun setUp() {
        file = File(folder.root, "downloads/video.download")
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `downloads a complete file`() = runBlocking {
        server.dispatcher = FileDispatcher()

        assertEquals(TransferResult.Completed, download())

        assertArrayEquals(content, file.readBytes())
        assertEquals(
            TransferPosition(content.size.toLong(), content.size.toLong(), LAST_MODIFIED),
            checkpoints.last(),
        )
        assertNull(server.takeRequest().headers["Range"])
    }

    @Test
    fun `continues where the connection was lost without an ETag`() = runBlocking {
        server.dispatcher = FileDispatcher(dropConnections = 3)

        var result = download()
        var attempts = 1
        while (result is TransferResult.ConnectionLost) {
            result = download(checkpoints.last())
            attempts++
        }

        assertEquals(TransferResult.Completed, result)
        assertEquals(4, attempts)
        assertArrayEquals(content, file.readBytes())

        server.takeRequest()
        val second = server.takeRequest()
        val offset = second.headers["Range"]!!.removePrefix("bytes=").removeSuffix("-").toLong()
        assertTrue("Nothing was kept", offset > 0)
        assertEquals(LAST_MODIFIED, second.headers["If-Range"])
    }

    @Test
    fun `drops data that was written after the last checkpoint`() = runBlocking {
        server.dispatcher = FileDispatcher()
        file.parentFile!!.mkdirs()
        file.writeBytes(content.copyOf(1000) + ByteArray(500) { 0 })

        val result = download(TransferPosition(1000, content.size.toLong(), LAST_MODIFIED))

        assertEquals(TransferResult.Completed, result)
        assertArrayEquals(content, file.readBytes())
        assertEquals("bytes=1000-", server.takeRequest().headers["Range"])
    }

    @Test
    fun `starts from the beginning when the partial file is gone`() = runBlocking {
        server.dispatcher = FileDispatcher()

        val result = download(TransferPosition(1000, content.size.toLong(), LAST_MODIFIED))

        assertEquals(TransferResult.Completed, result)
        assertArrayEquals(content, file.readBytes())
        assertNull(server.takeRequest().headers["Range"])
    }

    @Test
    fun `starts over when the file on the server changed`() = runBlocking {
        server.dispatcher = FileDispatcher()
        file.parentFile!!.mkdirs()
        file.writeBytes(ByteArray(1000) { 1 })

        val result =
            download(TransferPosition(1000, content.size.toLong(), "Wed, 01 Jan 2020 00:00:00 GMT"))

        assertEquals(TransferResult.Completed, result)
        assertArrayEquals(content, file.readBytes())
    }

    @Test
    fun `starts over when the size changed and there is no validator`() = runBlocking {
        server.dispatcher = FileDispatcher()
        file.parentFile!!.mkdirs()
        file.writeBytes(ByteArray(1000) { 1 })

        assertEquals(TransferResult.Completed, download(TransferPosition(1000, 5000, null)))

        assertArrayEquals(content, file.readBytes())
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `starts over when the partial file is larger than the file on the server`() = runBlocking {
        server.dispatcher = FileDispatcher()
        file.parentFile!!.mkdirs()
        file.writeBytes(ByteArray(content.size + 10))

        assertEquals(
            TransferResult.Completed,
            download(TransferPosition(content.size + 10L, 0, null)),
        )

        assertArrayEquals(content, file.readBytes())
    }

    @Test
    fun `does not contact the server when everything is already there`() = runBlocking {
        file.parentFile!!.mkdirs()
        file.writeBytes(content)

        val size = content.size.toLong()
        assertEquals(TransferResult.Completed, download(TransferPosition(size, size, null)))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `keeps the partial file when a login page is returned`() = runBlocking {
        val partial = content.copyOf(1000)
        file.parentFile!!.mkdirs()
        file.writeBytes(partial)
        server.enqueue(
            MockResponse.Builder()
                .setHeader("Content-Type", "text/html; charset=utf-8")
                .body("<html>Log in to continue</html>")
                .build(),
        )

        val result = download(TransferPosition(1000, content.size.toLong(), LAST_MODIFIED))

        assertEquals(TransferResult.ServerError(200), result)
        assertArrayEquals(partial, file.readBytes())
        assertTrue(checkpoints.isEmpty())
    }

    @Test
    fun `tells temporary and permanent errors apart`() = runBlocking {
        for (code in listOf(503, 500, 429)) {
            server.enqueue(MockResponse(code = code))
            assertEquals(TransferResult.ServerError(code), download())
        }
        for (code in listOf(404, 403)) {
            server.enqueue(MockResponse(code = code))
            assertEquals(TransferResult.Rejected(code), download())
        }
    }

    @Test
    fun `reports a storage error when the file can not be written`() = runBlocking {
        server.dispatcher = FileDispatcher()
        // A file in the place of the directory
        File(folder.root, "downloads").writeText("")

        assertTrue(download() is TransferResult.StorageError)
    }

    @Test
    fun `does not transfer anything when the storage would become full`() = runBlocking {
        server.dispatcher = FileDispatcher()
        var freeBytes = RESERVED_STORAGE_BYTES + content.size - 1
        val downloader = ResumableFileDownloader(client, getFreeBytes = { freeBytes })

        val result = downloader.download(url(), file, TransferPosition()) { checkpoints.add(it) }

        assertTrue((result as TransferResult.StorageError).cause is StorageFullException)
        assertEquals(0L, file.length())

        freeBytes++
        assertEquals(
            TransferResult.Completed,
            downloader.download(url(), file, checkpoints.last()) {},
        )
        assertArrayEquals(content, file.readBytes())
    }

    @Test
    fun `stops when something else fills the storage`() = runBlocking {
        server.dispatcher = FileDispatcher()
        var checks = 0
        val downloader =
            ResumableFileDownloader(
                client,
                checkpointBytes = 1,
                minCheckpointIntervalMillis = 0,
                getFreeBytes = { if (checks++ < 3) Long.MAX_VALUE else 0 },
            )

        val result = downloader.download(url(), file, TransferPosition()) { checkpoints.add(it) }

        assertTrue(result is TransferResult.StorageError)
        val position = checkpoints.last()
        assertTrue(position.downloadedBytes in 1..<content.size.toLong())
        assertEquals(TransferResult.Completed, download(position))
        assertArrayEquals(content, file.readBytes())
    }

    @Test
    fun `saves its position when it is cancelled`() = runBlocking {
        server.dispatcher = FileDispatcher(bytesPerSecond = 512 * 1024)
        val fastCheckpoints =
            ResumableFileDownloader(
                client,
                checkpointBytes = 1,
                checkpointIntervalMillis = 1,
                minCheckpointIntervalMillis = 0,
            )

        val job =
            launch(Dispatchers.Default) {
                fastCheckpoints.download(url(), file, TransferPosition()) {
                    synchronized(checkpoints) { checkpoints.add(it) }
                }
            }
        withTimeout(5_000) {
            while (synchronized(checkpoints) { checkpoints.none { it.downloadedBytes > 0 } }) {
                kotlinx.coroutines.delay(10)
            }
            // Should not wait for the rest of the file, or for the read timeout
            job.cancelAndJoin()
        }

        val position = checkpoints.last()
        assertTrue(position.downloadedBytes in 1..<content.size.toLong())

        server.dispatcher = FileDispatcher()
        assertEquals(TransferResult.Completed, download(position))
        assertArrayEquals(content, file.readBytes())
    }

    @Test
    fun `parses content ranges`() {
        assertEquals(ContentRange(10, 100), ContentRange.parse("bytes 10-99/100"))
        assertEquals(ContentRange(10, 0), ContentRange.parse("bytes 10-99/*"))
        assertNull(ContentRange.parse("bytes */100"))
        assertNull(ContentRange.parse(null))
    }

    private fun url() = server.url("/Videos/1/stream?static=true").toString()

    private suspend fun download(position: TransferPosition = TransferPosition()) =
        downloader.download(url(), file, position) { checkpoints.add(it) }

    /** Behaves like Jellyfin: supports ranges and sends Last-Modified, but no ETag. */
    private inner class FileDispatcher(
        private var dropConnections: Int = 0,
        private val bytesPerSecond: Long? = null,
    ) : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val ifRange = request.headers["If-Range"]
            val offset =
                request.headers["Range"]
                    ?.takeIf { ifRange == null || ifRange == LAST_MODIFIED }
                    ?.removePrefix("bytes=")
                    ?.removeSuffix("-")
                    ?.toInt() ?: 0

            if (offset >= content.size) {
                return MockResponse.Builder()
                    .code(416)
                    .setHeader("Content-Range", "bytes */${content.size}")
                    .build()
            }

            val body = Buffer().write(content, offset, content.size - offset)
            return MockResponse.Builder()
                .setHeader("Content-Type", "video/x-matroska")
                .setHeader("Last-Modified", LAST_MODIFIED)
                .body(body)
                .apply {
                    if (offset > 0) {
                        code(206)
                        setHeader(
                            "Content-Range",
                            "bytes $offset-${content.size - 1}/${content.size}",
                        )
                    }
                    if (bytesPerSecond != null) {
                        throttleBody(bytesPerSecond / 10, 100, TimeUnit.MILLISECONDS)
                    }
                    if (dropConnections > 0) {
                        dropConnections--
                        onResponseBody(SocketEffect.ShutdownConnection)
                    }
                }
                .build()
        }
    }

    private companion object {
        const val LAST_MODIFIED = "Thu, 24 Dec 2026 10:00:00 GMT"
    }
}
