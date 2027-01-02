package dev.jdtech.jellyfin.download

import dev.jdtech.jellyfin.models.DownloadError
import dev.jdtech.jellyfin.models.DownloadQuality
import dev.jdtech.jellyfin.models.DownloadState
import dev.jdtech.jellyfin.models.DownloadType
import dev.jdtech.jellyfin.models.PieceList
import dev.jdtech.jellyfin.models.piecesFileOf
import dev.jdtech.jellyfin.testing.ServerItems
import dev.jdtech.jellyfin.testing.TestConversion
import dev.jdtech.jellyfin.testing.TestEnvironment
import dev.jdtech.jellyfin.testing.TestItems
import dev.jdtech.jellyfin.testing.TestServer
import dev.jdtech.jellyfin.utils.DownloadRequest
import java.io.File
import java.time.Duration
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.SocketEffect
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowSystemClock

/** Downloads that the server makes smaller, from the server to the files. */
@RunWith(RobolectricTestRunner::class)
class ConversionFlowTest {
    @get:Rule val environment = TestEnvironment()

    private val database
        get() = environment.database

    private val server
        get() = environment.server

    private val conversion
        get() = server.conversion

    private lateinit var stack: DownloadTestStack

    private val movie =
        TestItems.movie(
            sources = listOf(TestItems.source(size = ORIGINAL_BYTES, runtimeSeconds = 20)),
        )
    private val request =
        DownloadRequest(
            movie,
            DownloadPlan(TestItems.SOURCE_ID, DownloadQuality.MEDIUM, 5_000_000),
        )

    @Before
    fun setUp() {
        environment.logIn()
        stack = DownloadTestStack(environment)
        server.items[TestItems.MOVIE_ID] =
            ServerItems.movie(size = ORIGINAL_BYTES, runtimeSeconds = 20)
    }

    private val wholeVideo
        get() =
            generateSequence(0) { it + 1 }
                .map(conversion::piece)
                .takeWhile { it != null }
                .fold(ByteArray(0)) { video, piece -> video + piece!! }

    private suspend fun queue() = assertNull(stack.downloader.downloadItems(listOf(request)))

    private suspend fun source() = database.getSource(TestItems.SOURCE_ID)

    private suspend fun videoDownload() =
        database.getDownloadsBySourceId(TestItems.SOURCE_ID).single {
            it.type == DownloadType.VIDEO
        }

    private suspend fun assertFinished() {
        val path = source()!!.path
        assertFalse(path, path.endsWith(".download"))
        assertArrayEquals(wholeVideo, File(path).readBytes())
        val list = PieceList.read(piecesFileOf(path))!!
        assertTrue(list.isComplete)
        assertEquals(wholeVideo.size.toLong(), list.bytes)
        assertTrue(database.getDownloadsBySourceId(TestItems.SOURCE_ID).isEmpty())
        assertFalse(File(piecesFileOf(path).path + ".part").exists())
    }

    private val pieceRequests
        get() = server.requestsTo(".ts").map { it.url }

    private fun List<okhttp3.HttpUrl>.numbers() = map {
        it.pathSegments.last().substringBefore('.').toInt()
    }

    /** The first time only, the piece is fine afterwards. */
    private fun replaceOnce(index: Int, response: MockResponse) = replaceOnce(index) { response }

    private fun replaceOnce(index: Int, respond: () -> MockResponse) {
        conversion.replacedPieces[index] = {
            conversion.replacedPieces.remove(index)
            respond()
        }
    }

    private fun dropped(content: ByteArray) =
        MockResponse.Builder()
            .addHeader("Last-Modified", "Thu, 24 Dec 2026 10:00:00 GMT")
            .body(Buffer().write(content))
            .onResponseBody(SocketEffect.CloseSocket())
            .build()

    /** The server is told in the background, nobody waits for that. */
    private fun awaitNoSessions() {
        repeat(100) {
            if (conversion.sessions.isEmpty()) return
            Thread.sleep(50)
        }
        assertEquals(emptySet<String>(), conversion.sessions)
    }

    @Test
    fun `joins the pieces to one video`() = runBlocking {
        queue()
        assertEquals(DownloadQuality.MEDIUM, source()!!.quality)

        assertEquals(DownloadQueue.Outcome.FINISHED, stack.runner.run(false))

        assertFinished()
        // The end is known from the short last piece
        assertEquals(listOf(0, 1, 2, 3), pieceRequests.numbers())
        val starts = pieceRequests.map { it.queryParameter("runtimeTicks") }
        assertEquals(listOf("0", "60000000", "120000000", "180000000"), starts)
        assertTrue("The original isn't needed", server.requestsTo("/stream").isEmpty())
        awaitNoSessions()
    }

    @Test
    fun `remembers how fast the server was`() = runBlocking {
        for (index in 1..2) {
            replaceOnce(index) {
                ShadowSystemClock.advanceBy(Duration.ofSeconds(12))
                TestConversion.bytes(conversion.piece(index)!!)
            }
        }
        val plan = DownloadPlan(TestItems.SOURCE_ID, DownloadQuality.MEDIUM, 5_000_000)
        assertNull(stack.speeds.observe().first().millis(movie, plan))
        queue()

        stack.runner.run(false)

        assertFinished()
        // 6 seconds of the video needed 12 seconds
        assertEquals(40_000L, stack.speeds.observe().first().millis(movie, plan))
        val original = plan.copy(quality = DownloadQuality.ORIGINAL)
        assertNull(stack.speeds.observe().first().millis(movie, original))
    }

    @Test
    fun `never puts the login into an address`() = runBlocking {
        server.items[TestItems.MOVIE_ID] = withEmbeddedSubtitle()
        queue()

        stack.runner.run(false)

        assertFinished()
        for (url in server.requests.map { it.url }) {
            assertFalse("$url", TestServer.TOKEN in url.toString())
        }
    }

    @Test
    fun `doesn't let the server draw subtitles into the picture`() = runBlocking {
        server.items[TestItems.MOVIE_ID] = withEmbeddedSubtitle()
        queue()

        stack.runner.run(false)

        assertFinished()
        assertEquals(setOf(null), pieceRequests.map { it.queryParameter("SubtitleMethod") }.toSet())
    }

    private fun withEmbeddedSubtitle() =
        ServerItems.movie(size = ORIGINAL_BYTES, runtimeSeconds = 20, hasSubtitle = true).let {
            movie ->
            movie.copy(
                mediaSources =
                    movie.mediaSources!!.map { source ->
                        source.copy(
                            mediaStreams =
                                source.mediaStreams!!.map { stream ->
                                    stream.copy(
                                        isExternal = false,
                                        codec = stream.codec?.replace("subrip", "mov_text"),
                                        deliveryUrl =
                                            stream.deliveryUrl?.plus("?ApiKey=${TestServer.TOKEN}"),
                                    )
                                },
                        )
                    },
            )
        }

    @Test
    fun `also downloads the subtitles that are inside of the original`() = runBlocking {
        server.items[TestItems.MOVIE_ID] = withEmbeddedSubtitle()
        queue()

        assertEquals(DownloadQueue.Outcome.FINISHED, stack.runner.run(false))

        val subtitle = database.getMediaStreamsBySourceId(TestItems.SOURCE_ID).single()
        assertTrue(subtitle.isExternal)
        assertEquals("subrip", subtitle.codec)
        assertArrayEquals(TestServer.SUBTITLE, File(subtitle.path).readBytes())
        // The server would hardly get to the video otherwise
        val paths = server.requests.map { it.url.encodedPath }
        val lastPiece = paths.indexOfLast { it.endsWith(".ts") }
        assertTrue(paths.indexOfFirst { it.endsWith(".srt") } > lastPiece)
    }

    @Test
    fun `continues within a piece after a lost connection`() = runBlocking {
        queue()
        replaceOnce(1, dropped(conversion.piece(1)!!))

        assertEquals(DownloadQueue.Outcome.INTERRUPTED_WITH_PROGRESS, stack.runner.run(false))
        val interrupted = videoDownload()
        assertEquals(DownloadState.WAITING, interrupted.state)
        assertTrue(interrupted.downloadedBytes > conversion.piece(0)!!.size)
        val partialFile = File(interrupted.path!!)
        assertEquals(1, PieceList.read(piecesFileOf(partialFile.path))!!.pieces.size)

        assertEquals(DownloadQueue.Outcome.FINISHED, stack.runner.run(true))

        assertFinished()
        assertEquals("Nothing twice", listOf(0, 1, 1, 2, 3), pieceRequests.numbers())
        val sessions = pieceRequests.map { it.queryParameter("PlaySessionId") }
        assertEquals("The same conversion", 1, sessions.distinct().size)
    }

    @Test
    fun `drops what was written without being listed`() = runBlocking {
        queue()
        replaceOnce(2, MockResponse.Builder().code(503).build())
        stack.runner.run(false)
        // The device has lost its power while a piece was added
        File(videoDownload().path!!).appendBytes(ByteArray(1000))

        assertEquals(DownloadQueue.Outcome.FINISHED, stack.runner.run(true))

        assertFinished()
    }

    @Test
    fun `finishes after the process was killed at the end`() = runBlocking {
        queue()
        stack.runner.run(false)
        val finished = File(source()!!.path)
        val partial = File(finished.path + ".download")
        for (isRenamed in listOf(true, false)) {
            if (!isRenamed) finished.renameTo(partial)
            database.insertSource(source()!!.copy(path = partial.path))
            database.insertDownload(
                dev.jdtech.jellyfin.models.DownloadDto(
                    sourceId = TestItems.SOURCE_ID,
                    itemId = TestItems.MOVIE_ID,
                    serverId = TestServer.ID,
                    userId = TestEnvironment.USER_ID,
                    type = DownloadType.VIDEO,
                    path = partial.path,
                    queuedAt = 1,
                ),
            )

            assertEquals(DownloadQueue.Outcome.FINISHED, stack.runner.run(true))

            assertFinished()
        }
        assertEquals(4, pieceRequests.size)
    }

    @Test
    fun `starts over when the video has changed on the server`() = runBlocking {
        queue()
        replaceOnce(2, MockResponse.Builder().code(503).build())
        stack.runner.run(false)
        val before = PieceList.read(piecesFileOf(videoDownload().path!!))!!
        server.items[TestItems.MOVIE_ID] =
            ServerItems.movie(size = ORIGINAL_BYTES + 1, runtimeSeconds = 20)

        assertEquals(DownloadQueue.Outcome.FINISHED, stack.runner.run(true))

        assertFinished()
        assertEquals(listOf(0, 1, 2, 0, 1, 2, 3), pieceRequests.numbers())
        val after = PieceList.read(piecesFileOf(source()!!.path))!!
        assertNotEquals(before.sessionId, after.sessionId)
    }

    @Test
    fun `ends when the video is shorter than the server says`() = runBlocking {
        // Exactly three pieces, so none of them is shorter than the others
        conversion.seconds = 18.0
        queue()

        assertEquals(DownloadQueue.Outcome.FINISHED, stack.runner.run(false))

        assertFinished()
        assertEquals("The server has no more", listOf(0, 1, 2, 3, 3), pieceRequests.numbers())
    }

    @Test
    fun `doesn't lose the end when the server has lost the conversion`() = runBlocking {
        queue()
        replaceOnce(3, MockResponse.Builder().code(500).build())

        assertEquals(DownloadQueue.Outcome.FINISHED, stack.runner.run(false))

        assertFinished()
    }

    @Test
    fun `loads a piece again that was cut off`() = runBlocking {
        server.items[TestItems.MOVIE_ID] =
            ServerItems.movie(size = ORIGINAL_BYTES, runtimeSeconds = 600)
        conversion.seconds = 599.0
        queue()
        for (index in listOf(0, 3)) {
            replaceOnce(index, TestConversion.bytes(conversion.piece(index)!!.copyOf(188 * 50)))
        }

        assertEquals(DownloadQueue.Outcome.FINISHED, stack.runner.run(false))

        assertFinished()
        assertEquals(listOf(0, 0, 1, 2, 3, 3, 4), pieceRequests.numbers().take(7))
        assertEquals(3, server.requestsTo("ActiveEncodings").size.coerceAtMost(3))
    }

    @Test
    fun `fails when the server doesn't convert videos`() = runBlocking {
        conversion.isAllowed = false
        queue()

        stack.runner.run(false)

        assertFailed()
        assertTrue("Never the original instead", server.requestsTo("/stream").isEmpty())
    }

    @Test
    fun `fails when the pieces can't be used`() = runBlocking {
        conversion.replacedPieces[1] = { TestConversion.bytes(ByteArray(188 * 10)) }
        queue()

        stack.runner.run(false)

        assertFailed()
    }

    @Test
    fun `gives up after several errors of the server`() = runBlocking {
        conversion.replacedPieces[0] = { MockResponse.Builder().code(500).build() }
        queue()

        repeat(MAX_DOWNLOAD_ATTEMPTS - 1) {
            stack.runner.run(true)
            assertEquals(DownloadState.WAITING, videoDownload().state)
        }
        stack.runner.run(true)

        assertFailed()
    }

    private suspend fun assertFailed() {
        assertEquals(DownloadState.FAILED, videoDownload().state)
        assertEquals(DownloadError.CONVERSION_FAILED, videoDownload().error)
    }

    @Test
    fun `is replaced by the original on the same storage`() = runBlocking {
        server.video = ByteArray(ORIGINAL_BYTES.toInt()) { it.toByte() }
        queue()
        replaceOnce(2, MockResponse.Builder().code(503).build())
        stack.runner.run(false)
        val queuedAt = videoDownload().queuedAt
        val original = DownloadRequest(movie, TestItems.SOURCE_ID)

        assertNull(stack.downloader.replaceDownload(TestItems.SOURCE_ID, original))

        assertEquals("Keeps its place in the queue", queuedAt, videoDownload().queuedAt)
        assertEquals(DownloadQuality.ORIGINAL, source()!!.quality)
        assertEquals(emptyList<File>(), videoFiles())

        assertEquals(DownloadQueue.Outcome.FINISHED, stack.runner.run(true))
        assertArrayEquals(server.video, File(source()!!.path).readBytes())
    }

    private fun videoFiles() =
        stack.storage.videoDirectories.flatMap { it.listFiles().orEmpty().toList() }

    @Test
    fun `keeps the download when there isn't enough storage for the other one`() = runBlocking {
        queue()
        val tooLarge = DownloadRequest(movie, TestItems.SOURCE_ID, bytes = Long.MAX_VALUE / 2)

        assertNotNull(stack.downloader.replaceDownload(TestItems.SOURCE_ID, tooLarge))

        assertEquals(DownloadQuality.MEDIUM, source()!!.quality)
        assertEquals(DownloadState.QUEUED, videoDownload().state)
    }

    @Test
    fun `removes everything with the download`() = runBlocking {
        queue()
        stack.runner.run(false)
        assertEquals(2, videoFiles().size)

        stack.downloader.cancelDownload(movie, TestItems.SOURCE_ID)

        assertEquals(emptyList<File>(), videoFiles())
    }

    @Test
    fun `shows the quality and size while downloading`() = runBlocking {
        queue()
        replaceOnce(2, MockResponse.Builder().code(503).build())
        stack.runner.run(false)

        val progress = stack.downloader.observeDownload(TestItems.SOURCE_ID).first()

        assertEquals(DownloadQuality.MEDIUM, progress.quality)
        val twoPieces = conversion.piece(0)!!.size * 2L
        assertEquals(twoPieces, progress.downloadedBytes)
        // An upper limit as long as too little is known about the real size
        assertEquals(DownloadQuality.MEDIUM.maxBytes(200_000_000), progress.totalBytes)
    }

    private companion object {
        const val ORIGINAL_BYTES = 1_000_000L
    }
}
