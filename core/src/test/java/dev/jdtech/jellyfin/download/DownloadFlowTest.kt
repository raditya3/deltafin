package dev.jdtech.jellyfin.download

import android.app.DownloadManager
import dev.jdtech.jellyfin.models.DownloadError
import dev.jdtech.jellyfin.models.DownloadState
import dev.jdtech.jellyfin.models.DownloadType
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.FindroidTrickplayInfo
import dev.jdtech.jellyfin.models.toFindroidSource
import dev.jdtech.jellyfin.testing.ServerItems
import dev.jdtech.jellyfin.testing.TestEnvironment
import dev.jdtech.jellyfin.testing.TestItems
import dev.jdtech.jellyfin.testing.TestServer
import dev.jdtech.jellyfin.utils.DownloadProgress
import dev.jdtech.jellyfin.utils.DownloadRequest
import java.io.File
import java.util.UUID
import kotlin.random.Random
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Downloads from a server to files, and only replaces the battery and the network. */
@RunWith(RobolectricTestRunner::class)
class DownloadFlowTest {
    @get:Rule val environment = TestEnvironment()

    private val database
        get() = environment.database

    private val server
        get() = environment.server

    private lateinit var stack: DownloadTestStack

    private val video = Random(1).nextBytes(3 * 1024 * 1024)
    private val movie =
        TestItems.movie(sources = listOf(TestItems.source(size = video.size.toLong())))

    @Before
    fun setUp() {
        environment.logIn()
        stack = DownloadTestStack(environment)
        server.video = video
        server.items[TestItems.MOVIE_ID] = serverMovie()
    }

    private fun serverMovie(hasSubtitle: Boolean = false, hasTrickplay: Boolean = false) =
        ServerItems.movie(
            size = video.size.toLong(),
            hasSubtitle = hasSubtitle,
            hasTrickplay = hasTrickplay,
        )

    private suspend fun queueMovie() =
        assertNull(stack.downloader.downloadItem(movie, TestItems.SOURCE_ID))

    private suspend fun source() = database.getSource(TestItems.SOURCE_ID)

    private suspend fun videoDownload() =
        database.getDownloadsBySourceId(TestItems.SOURCE_ID).single {
            it.type == DownloadType.VIDEO
        }

    private suspend fun status() = stack.downloader.observeDownload(TestItems.SOURCE_ID).first()

    @Test
    fun `downloads a movie with everything that belongs to it`() = runBlocking {
        server.items[TestItems.MOVIE_ID] = serverMovie(hasSubtitle = true, hasTrickplay = true)
        val withTrickplay =
            movie.copy(
                trickplayInfo =
                    mapOf(
                        TestItems.SOURCE_ID to
                            FindroidTrickplayInfo(
                                320,
                                180,
                                10,
                                10,
                                250,
                                1,
                                1,
                            ),
                    ),
            )
        assertNull(stack.downloader.downloadItem(withTrickplay, TestItems.SOURCE_ID))

        assertEquals(DownloadQueue.Outcome.FINISHED, stack.runner.run(false))

        val path = source()!!.path
        assertFalse(path.endsWith(".download"))
        assertArrayEquals(video, File(path).readBytes())
        val subtitle = database.getMediaStreamsBySourceId(TestItems.SOURCE_ID).single()
        assertArrayEquals(TestServer.SUBTITLE, File(subtitle.path).readBytes())
        val images = stack.storage.imagesDirectory(TestItems.MOVIE_ID).list()!!.toSet()
        assertEquals(setOf("primary", "backdrop"), images)
        for (request in server.requestsTo("/images/")) {
            assertEquals("1920", request.url.queryParameter("maxWidth"))
            assertEquals("1080", request.url.queryParameter("maxHeight"))
        }
        val tiles = stack.storage.trickplayDirectory(TestItems.MOVIE_ID, TestItems.SOURCE_ID)
        assertEquals(setOf("0", "1", "2"), tiles.list()!!.toSet())
        assertTrue(database.getDownloadsBySourceId(TestItems.SOURCE_ID).isEmpty())
        assertEquals(DownloadManager.STATUS_SUCCESSFUL, status().status)
    }

    @Test
    fun `stores the show and season of an episode`() = runBlocking {
        addEpisode()
        assertNull(
            stack.downloader.downloadItem(
                TestItems.episode(sources = movie.sources),
                TestItems.SOURCE_ID,
            ),
        )

        assertEquals(DownloadQueue.Outcome.FINISHED, stack.runner.run(false))

        assertEquals("Test show", database.getShow(TestItems.SHOW_ID).name)
        assertEquals("Season 1", database.getSeason(TestItems.SEASON_ID).name)
        for (id in listOf(TestItems.EPISODE_ID, TestItems.SEASON_ID, TestItems.SHOW_ID)) {
            assertTrue(stack.storage.imagesDirectory(id).isDirectory)
        }
    }

    @Test
    fun `downloads several episodes in order, also after a lost connection`() = runBlocking {
        addEpisode()
        // The server chooses the ids, so their order says nothing about the episodes
        val sourceIds = listOf("c", "a", "b")
        val requests = sourceIds.mapIndexed { index, sourceId ->
            val id = UUID(5, index.toLong())
            val size = video.size.toLong()
            server.items[id] = ServerItems.episode(id, sourceId, size, indexNumber = index + 1)
            DownloadRequest(
                TestItems.episode(
                    id = id,
                    indexNumber = index + 1,
                    sources = listOf(TestItems.source(id = sourceId, size = size)),
                ),
                sourceId,
            )
        }
        assertNull(stack.downloader.downloadItems(requests))
        server.connectionsToDrop = 3

        assertEquals(DownloadQueue.Outcome.INTERRUPTED_WITH_PROGRESS, stack.runner.run(false))
        val outcomes = generateSequence { runBlocking { stack.runner.run(true) } }
        assertTrue(outcomes.take(3).contains(DownloadQueue.Outcome.FINISHED))

        for (sourceId in sourceIds) {
            assertArrayEquals(video, File(database.getSource(sourceId)!!.path).readBytes())
        }
        val downloaded = server.requestsTo("/stream").map { it.url.encodedPath.lowercase() }
        val ids =
            downloaded.distinct().map { path -> requests.indexOfFirst { "${it.item.id}" in path } }
        assertEquals(listOf(0, 1, 2), ids)
    }

    @Test
    fun `adds the episodes before one that doesn't fit`() = runBlocking {
        val sizes = listOf(1000L, Long.MAX_VALUE / 2, 1000L)
        val requests = sizes.mapIndexed { index, size ->
            val source = TestItems.source(id = "source$index", size = size)
            val id = UUID(5, index.toLong())
            DownloadRequest(TestItems.episode(id, sources = listOf(source)), source.id)
        }

        assertNotNull(stack.downloader.downloadItems(requests))

        val queued = database.getUnfinishedDownloads().map { it.sourceId }.distinct()
        assertEquals(listOf("source0"), queued)
    }

    private fun addEpisode() {
        server.items[TestItems.EPISODE_ID] = ServerItems.episode(size = video.size.toLong())
        server.items[TestItems.SEASON_ID] = ServerItems.season()
        server.items[TestItems.SHOW_ID] = ServerItems.show()
    }

    @Test
    fun `continues where the connection was lost`() = runBlocking {
        queueMovie()
        // The end of the video is requested first, it could contain the index
        server.connectionsToDrop = 3

        assertEquals(DownloadQueue.Outcome.INTERRUPTED_WITH_PROGRESS, stack.runner.run(false))
        assertEquals(DownloadState.WAITING, videoDownload().state)

        val outcomes = generateSequence { runBlocking { stack.runner.run(true) } }.take(3).toList()

        assertEquals(DownloadQueue.Outcome.FINISHED, outcomes.last())
        assertArrayEquals(video, File(source()!!.path).readBytes())
    }

    @Test
    fun `waits when the server can't be reached`() = runBlocking {
        queueMovie()
        server.close()

        assertEquals(DownloadQueue.Outcome.INTERRUPTED, stack.runner.run(false))

        assertEquals(DownloadState.QUEUED, videoDownload().state)
        assertNull(videoDownload().error)
    }

    @Test
    fun `does not download anything while it is paused`() = runBlocking {
        queueMovie()
        stack.downloader.pauseDownload(TestItems.SOURCE_ID)

        assertEquals(DownloadQueue.Outcome.FINISHED, stack.runner.run(false))
        assertTrue(server.requests.isEmpty())
        assertTrue(status().canResume)

        stack.downloader.resumeDownload(TestItems.SOURCE_ID)

        assertEquals(DownloadQueue.Outcome.FINISHED, stack.runner.run(false))
        assertArrayEquals(video, File(source()!!.path).readBytes())
    }

    @Test
    fun `removes everything when a download is cancelled`() = runBlocking {
        queueMovie()
        server.connectionsToDrop = 2
        stack.runner.run(false)
        assertTrue(stack.files.isNotEmpty())

        stack.downloader.cancelDownload(movie, TestItems.SOURCE_ID)

        assertTrue("${stack.files}", stack.files.isEmpty())
        assertNull(source())
        assertFalse(database.isItemStored(TestItems.MOVIE_ID))
        assertEquals(DownloadProgress().status, status().status)
    }

    @Test
    fun `removes the show with the last episode`() = runBlocking {
        addEpisode()
        val episode = TestItems.episode(sources = movie.sources)
        stack.downloader.downloadItem(episode, TestItems.SOURCE_ID)
        stack.runner.run(false)

        stack.downloader.deleteItem(episode, source()!!.toFindroidSource(database))

        assertTrue("${stack.files}", stack.files.isEmpty())
        for (id in listOf(TestItems.EPISODE_ID, TestItems.SEASON_ID, TestItems.SHOW_ID)) {
            assertFalse(database.isItemStored(id))
        }
    }

    @Test
    fun `finishes without a subtitle that the server does not have`() = runBlocking {
        server.items[TestItems.MOVIE_ID] = serverMovie(hasSubtitle = true)
        server.failWith(".srt", 404)
        queueMovie()

        assertEquals(DownloadQueue.Outcome.FINISHED, stack.runner.run(false))

        assertFalse(source()!!.path.endsWith(".download"))
        assertTrue(database.getMediaStreamsBySourceId(TestItems.SOURCE_ID).isEmpty())
    }

    @Test
    fun `fails when the server refuses the video, and can be retried`() = runBlocking {
        queueMovie()
        server.failWith("/stream", 403)

        assertEquals(DownloadQueue.Outcome.FINISHED, stack.runner.run(false))
        assertEquals(DownloadError.SERVER_REJECTED, videoDownload().error)
        assertEquals(DownloadManager.STATUS_FAILED, status().status)
        assertNotNull(status().errorText)

        server.overrides.clear()
        queueMovie()

        assertEquals(DownloadQueue.Outcome.FINISHED, stack.runner.run(false))
        assertArrayEquals(video, File(source()!!.path).readBytes())
    }

    @Test
    fun `fails when the user is logged out`() = runBlocking {
        queueMovie()
        database.deleteUser(TestEnvironment.USER_ID)

        assertEquals(DownloadQueue.Outcome.FINISHED, stack.runner.run(false))
        assertEquals(DownloadState.FAILED, videoDownload().state)
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun `does not start when there is not enough space`() = runBlocking {
        stack.setFreeBytes(video.size.toLong())

        assertNotNull(stack.downloader.downloadItem(movie, TestItems.SOURCE_ID))
        assertNull(source())
    }

    @Test
    fun `rejects an id that would leave the download directory`() = runBlocking {
        val id = "../../databases/servers"
        val item = TestItems.movie(sources = listOf(TestItems.source(id = id)))

        assertNotNull(stack.downloader.downloadItem(item, id))
        assertFalse(database.isItemStored(TestItems.MOVIE_ID))
    }

    @Test
    fun `does not start with a low battery, except when the user wants to`() = runBlocking {
        queueMovie()
        stack.battery.status.value = FakeBatteryMonitor.LOW

        assertEquals(DownloadQueue.Outcome.LOW_BATTERY, stack.runner.run(false))
        assertTrue(status().canStartNow)
        assertTrue(server.requests.isEmpty())

        stack.downloader.startNow()

        assertEquals(DownloadQueue.Outcome.FINISHED, stack.runner.run(false))
        // Only valid for the downloads that were waiting
        assertFalse(stack.conditions.batteryRule.canStart(FakeBatteryMonitor.LOW))
    }

    @Test
    fun `uses the address and token of the server it was started on`() = runBlocking {
        queueMovie()
        environment.preferences.setValue(environment.preferences.currentServer, "other")

        assertEquals(DownloadQueue.Outcome.FINISHED, stack.runner.run(false))

        val authorization = server.requestsTo("/PlaybackInfo").first().headers["Authorization"]
        assertTrue(TestServer.TOKEN in authorization.orEmpty())
        // The videos and images are public, so there is no reason to send the token
        assertNull(server.requestsTo("/stream").first().headers["Authorization"])
    }

    @Test
    fun `can be played from the file afterwards`() = runBlocking {
        queueMovie()
        stack.runner.run(false)

        val local = source()!!.toFindroidSource(database)
        assertEquals(FindroidSourceType.LOCAL, local.type)
        assertTrue(local.canPlay)
        assertFalse(local.isPartialDownload)
    }

    @Test
    fun `removes files that don't belong to a download`() = runBlocking {
        queueMovie()
        stack.runner.run(false)
        val path = source()!!.path
        val leftover = File(File(path).parentFile, "${UUID(9, 9)}.bbbb.download")
        leftover.writeText("x")
        val images = stack.storage.imagesDirectory(UUID(9, 9))
        images.mkdirs()

        stack.cleaner.start()
        stack.cleaner.awaitFinished()

        assertFalse(leftover.exists())
        assertFalse(images.exists())
        assertTrue(File(path).exists())
    }
}
