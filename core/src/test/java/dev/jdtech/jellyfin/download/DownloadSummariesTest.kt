package dev.jdtech.jellyfin.download

import dev.jdtech.jellyfin.models.DownloadState
import dev.jdtech.jellyfin.models.DownloadType
import dev.jdtech.jellyfin.testing.TestEnvironment
import dev.jdtech.jellyfin.testing.TestItems
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What the list of downloads says about a movie or show. */
@RunWith(RobolectricTestRunner::class)
class DownloadSummariesTest {
    @get:Rule(order = 0) val environment = TestEnvironment()
    @get:Rule(order = 1) val folder = TemporaryFolder()

    private val database
        get() = environment.database

    private val repository = FakeShowRepository()
    private lateinit var stack: DownloadTestStack

    @Before
    fun setUp() {
        environment.logIn()
        stack = DownloadTestStack(environment)
    }

    private suspend fun summaries() = DownloadSummaries(database).observe().first()

    /** Like at the end of a download, when its file gets another name. */
    private suspend fun finish(sourceId: String, size: Int) {
        val file = File(folder.root, sourceId).apply { writeBytes(ByteArray(size)) }
        val source = database.getSource(sourceId)!!
        database.deleteDownloadsBySourceId(sourceId)
        database.insertSource(source.copy(path = file.path))
    }

    @Test
    fun `says how much of a movie is downloaded`() = runBlocking {
        val movie = TestItems.movie()
        assertNull(stack.downloader.downloadItem(movie, TestItems.SOURCE_ID))
        stack.downloader.pauseDownload(TestItems.SOURCE_ID)
        val video =
            database.getDownloadsBySourceId(TestItems.SOURCE_ID).single {
                it.type == DownloadType.VIDEO
            }
        database.setDownloadProgress(video.id, 250, 1000, null)

        val started = summaries().getValue(movie.id)

        assertEquals(DownloadState.PAUSED, started.state)
        assertEquals(25, started.percent)
        assertEquals(250, started.bytes)

        finish(TestItems.SOURCE_ID, size = 1000)

        val finished = summaries().getValue(movie.id)
        assertNull(finished.state)
        assertEquals(1000, finished.bytes)
    }

    @Test
    fun `counts the finished episodes of a show`() = runBlocking {
        repository.addSeason(1, size = 3)
        val episodes = (1..3).map { repository.episode(1, it) }
        for (episode in episodes) {
            val sourceId = episode.sources.first().id
            assertNull(stack.downloader.downloadItem(episode, sourceId))
            stack.downloader.pauseDownload(sourceId)
        }
        finish(episodes.first().sources.first().id, size = 500)

        val summary = summaries().getValue(episodes.first().seriesId)

        assertTrue(summary.isShow)
        assertEquals(1, summary.finished)
        assertEquals(3, summary.total)
        assertEquals(DownloadState.PAUSED, summary.state)
        assertEquals(500, summary.bytes)
    }

    @Test
    fun `a file that nobody continues has failed`() = runBlocking {
        val movie = TestItems.movie()
        assertNull(stack.downloader.downloadItem(movie, TestItems.SOURCE_ID))
        database.deleteDownloadsBySourceId(TestItems.SOURCE_ID)

        assertEquals(DownloadState.FAILED, summaries().getValue(movie.id).state)
    }
}
