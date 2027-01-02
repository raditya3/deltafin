package dev.jdtech.jellyfin.download

import dev.jdtech.jellyfin.download.FakeShowRepository.Companion.seasonId
import dev.jdtech.jellyfin.models.DownloadType
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.testing.TestEnvironment
import dev.jdtech.jellyfin.testing.TestItems
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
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

/** What is offered to be deleted, and what is left afterwards. */
@RunWith(RobolectricTestRunner::class)
class StoredDownloadsTest {
    @get:Rule val environment = TestEnvironment()

    private val database
        get() = environment.database

    private val repository = FakeShowRepository()
    private lateinit var stack: DownloadTestStack
    private lateinit var stored: StoredDownloads

    @Before
    fun setUp() {
        environment.logIn()
        stack = DownloadTestStack(environment)
        stored = stack.storedDownloads
        repository.addSeason(1, size = 3, watched = 1)
        repository.addSeason(2, size = 1)
    }

    private suspend fun queue(vararg episodes: FindroidEpisode) {
        for (episode in episodes) {
            assertNull(stack.downloader.downloadItem(episode, episode.sources.first().id))
        }
    }

    private suspend fun finish(episode: FindroidEpisode): File {
        val sourceId = episode.sources.first().id
        val file = File(stack.storage.videoDirectories.first(), "${episode.id}.$sourceId.mkv")
        file.parentFile!!.mkdirs()
        file.writeText("video")
        val download =
            database.getDownloadsBySourceId(sourceId).single { it.type == DownloadType.VIDEO }
        database.finishFileDownload(download, file.path)
        database.deleteDownloadsBySourceId(sourceId)
        return file
    }

    @Test
    fun `lists the episodes of a season or show with their size`() = runBlocking {
        val (first, second) = repository.episodes.getValue(1)
        queue(first, second, repository.episode(2, 1))
        finish(first)

        val season = stored.load(seasonId(1))

        assertEquals(listOf(1, 2), season.map { it.episodeNumber })
        assertEquals(listOf(true, false), season.map { it.isFinished })
        assertEquals(listOf(true, false), season.map { it.isWatched })
        assertEquals(listOf(5L, 0L), season.map { it.bytes })
        assertEquals(listOf(1, 1, 2), stored.load(TestItems.SHOW_ID).map { it.seasonNumber })
    }

    @Test
    fun `deletes only the chosen episodes`() = runBlocking {
        val (first, second, third) = repository.episodes.getValue(1)
        queue(first, second, third)
        val files = listOf(finish(first), finish(second))

        stored.delete(stored.load(seasonId(1)).filter { it.isWatched })

        assertEquals(listOf(false, true), files.map { it.exists() })
        assertEquals(listOf(2, 3), stored.load(seasonId(1)).map { it.episodeNumber })
    }

    @Test
    fun `deletes a whole show, also what is still in the queue`() = runBlocking {
        val (first, second) = repository.episodes.getValue(1)
        queue(first, second, repository.episode(2, 1))
        finish(first)

        stored.delete(stored.load(TestItems.SHOW_ID))

        assertTrue("${stack.files}", stack.files.isEmpty())
        assertTrue(database.getDownloads().isEmpty())
        assertFalse(database.isItemStored(TestItems.SHOW_ID))
        assertTrue(stored.load(TestItems.SHOW_ID).isEmpty())
    }

    @Test
    fun `deletes a movie`() = runBlocking {
        assertNull(stack.downloader.downloadItem(TestItems.movie(), TestItems.SOURCE_ID))

        val movie = stored.load(TestItems.MOVIE_ID)
        assertEquals("Test movie", movie.single().name)
        assertNull(movie.single().episodeNumber)
        stored.delete(movie)

        assertFalse(database.isItemStored(TestItems.MOVIE_ID))
    }

    @Test
    fun `keeps what was watched offline until the server knows it`() = runBlocking {
        val (first, second) = repository.episodes.getValue(1)
        queue(first, second)
        database.setUserDataToBeSynced(TestEnvironment.USER_ID, first.id, true)

        stored.delete(stored.load(seasonId(1)))

        assertNotNull(database.getUserData(first.id, TestEnvironment.USER_ID))
        assertNull(database.getUserData(second.id, TestEnvironment.USER_ID))
    }

    @Test
    fun `finds nothing for an item that isn't on the device`() = runBlocking {
        assertTrue(stored.load(UUID(9, 9)).isEmpty())
    }
}
