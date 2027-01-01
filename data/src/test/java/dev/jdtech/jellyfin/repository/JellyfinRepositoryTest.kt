package dev.jdtech.jellyfin.repository

import dev.jdtech.jellyfin.models.FindroidSourceDto
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.toFindroidEpisodeDto
import dev.jdtech.jellyfin.models.toFindroidMovieDto
import dev.jdtech.jellyfin.models.toPlaceholderSeasonDto
import dev.jdtech.jellyfin.models.toPlaceholderShowDto
import dev.jdtech.jellyfin.testing.ServerItems
import dev.jdtech.jellyfin.testing.TestEnvironment
import dev.jdtech.jellyfin.testing.TestItems
import dev.jdtech.jellyfin.testing.TestServer
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The same data with and without a connection to the server. */
@RunWith(RobolectricTestRunner::class)
class JellyfinRepositoryTest {
    @get:Rule val environment = TestEnvironment()

    private val database
        get() = environment.database

    private val server
        get() = environment.server

    private lateinit var online: JellyfinRepositoryImpl
    private lateinit var offline: JellyfinRepositoryOfflineImpl

    @Before
    fun setUp() {
        environment.logIn()
        val api = environment.createApi()
        online =
            JellyfinRepositoryImpl(environment.application, api, database, environment.preferences)
        offline =
            JellyfinRepositoryOfflineImpl(
                environment.application,
                api,
                database,
                environment.preferences,
            )
    }

    private suspend fun storeMovie() {
        database.insertMovie(TestItems.movie().toFindroidMovieDto(TestServer.ID))
        storeSource(TestItems.MOVIE_ID, "local")
    }

    private suspend fun storeSource(itemId: UUID, id: String) =
        database.insertSource(
            FindroidSourceDto(id, itemId, "Local", FindroidSourceType.LOCAL, "/$id.mkv"),
        )

    private suspend fun storeEpisodes(count: Int) {
        for (index in 1..count) {
            val episode = TestItems.episode(id = UUID(2, index.toLong()), indexNumber = index)
            database.insertShow(episode.toPlaceholderShowDto(TestServer.ID))
            database.insertSeason(episode.toPlaceholderSeasonDto())
            database.insertEpisode(episode.toFindroidEpisodeDto(TestServer.ID))
        }
    }

    private suspend fun userData() =
        database.getUserData(TestItems.MOVIE_ID, TestEnvironment.USER_ID)!!

    @Test
    fun `shows the download next to the sources of the server`() = runBlocking {
        server.items[TestItems.MOVIE_ID] = ServerItems.movie()
        storeMovie()

        val movie = online.getMovie(TestItems.MOVIE_ID)

        assertEquals("Test movie", movie.name)
        assertEquals(
            listOf(FindroidSourceType.REMOTE, FindroidSourceType.LOCAL),
            movie.sources.map { it.type },
        )
    }

    @Test
    fun `plays the original file without the token in the address`() = runBlocking {
        server.items[TestItems.MOVIE_ID] = ServerItems.movie()

        val source = online.getMediaSources(TestItems.MOVIE_ID, includePath = true).single()

        assertTrue(source.path, source.path.startsWith("${server.address}/Videos/"))
        assertTrue(source.path, "static=true" in source.path)
        assertFalse(source.path, TestServer.TOKEN in source.path)
    }

    @Test
    fun `lists and searches the downloads in offline mode`() = runBlocking {
        storeMovie()
        storeEpisodes(1)
        server.close()

        assertEquals(
            listOf("Test movie", "Test show"),
            offline.getDownloads().map { it.name },
        )
        assertEquals(listOf("Test movie"), offline.getSearchItems("mov").map { it.name })
        assertEquals("Test movie", offline.getMovie(TestItems.MOVIE_ID).name)
    }

    @Test
    fun `finds the next episode in offline mode`() = runBlocking {
        storeEpisodes(3)
        assertEquals("Episode 1", offline.getNextUp().single().name)

        database.getUserDataOrCreateNew(UUID(2, 1), TestEnvironment.USER_ID)
        offline.markAsPlayed(UUID(2, 1))

        assertEquals("Episode 2", offline.getNextUp().single().name)
    }

    @Test
    fun `remembers what still has to be sent to the server`() = runBlocking {
        storeMovie()
        offline.getMovie(TestItems.MOVIE_ID)

        offline.postPlaybackProgress(TestItems.MOVIE_ID, positionTicks = 500, isPaused = false)
        assertEquals(500, userData().playbackPositionTicks)
        assertTrue(userData().toBeSynced)
        assertEquals(listOf("Test movie"), offline.getResumeItems().map { it.name })

        offline.markAsFavorite(TestItems.MOVIE_ID)
        assertTrue(userData().favorite)
        offline.unmarkAsFavorite(TestItems.MOVIE_ID)
        assertFalse(userData().favorite)
    }

    @Test
    fun `counts a video as watched near the end`() = runBlocking {
        storeMovie()
        for (repository in listOf(online, offline)) {
            repository.let { offline.getMovie(TestItems.MOVIE_ID) }

            repository.postPlaybackStop(TestItems.MOVIE_ID, 500, playedPercentage = 50)
            assertEquals(500, userData().playbackPositionTicks)
            assertFalse(userData().played)

            repository.postPlaybackStop(TestItems.MOVIE_ID, 950, playedPercentage = 95)
            assertEquals(0, userData().playbackPositionTicks)
            assertTrue(userData().played)

            repository.postPlaybackStop(TestItems.MOVIE_ID, 50, playedPercentage = 5)
            assertFalse(userData().played)
        }
    }

    @Test
    fun `keeps the position from the same percentage as the server`() = runBlocking {
        storeMovie()
        offline.getMovie(TestItems.MOVIE_ID)
        for (repository in listOf(online, offline)) {
            repository.postPlaybackStop(TestItems.MOVIE_ID, 50, playedPercentage = 5)
            assertEquals(50, userData().playbackPositionTicks)
            assertEquals(listOf("Test movie"), offline.getResumeItems().map { it.name })

            repository.postPlaybackStop(TestItems.MOVIE_ID, 49, playedPercentage = 4)
            assertEquals(0, userData().playbackPositionTicks)
            assertTrue(offline.getResumeItems().isEmpty())
        }
    }

    @Test
    fun `sends every position to the server, which decides what to continue`() = runBlocking {
        storeMovie()
        offline.getMovie(TestItems.MOVIE_ID)

        online.postPlaybackProgress(TestItems.MOVIE_ID, positionTicks = 10, isPaused = false)
        online.postPlaybackStop(TestItems.MOVIE_ID, 20, playedPercentage = 2)

        val (progress, stop) = server.requests.map { it.url.encodedPath to it.body!!.utf8() }
        assertEquals("/Sessions/Playing/Progress", progress.first)
        assertTrue(progress.second, "\"PositionTicks\":10," in "${progress.second},")
        assertEquals("/Sessions/Playing/Stopped", stop.first)
        assertTrue(stop.second, "\"PositionTicks\":20," in stop.second.replace('}', ','))
        assertFalse(userData().toBeSynced)
    }

    @Test
    fun `continues with what the server lists when there is a connection`() = runBlocking {
        storeEpisodes(1)
        offline.getEpisode(UUID(2, 1))
        offline.postPlaybackProgress(UUID(2, 1), positionTicks = 500, isPaused = false)
        server.overrides["/resume"] = { server.items(ServerItems.movie()) }

        assertEquals(listOf("Test movie"), online.getResumeItems().map { it.name })
    }

    @Test
    fun `continues with a download that was stopped while the server can't be reached`() =
        runBlocking {
            storeMovie()
            storeEpisodes(2)
            offline.getResumeItems()
            server.close()

            online.postPlaybackStop(TestItems.MOVIE_ID, 500, playedPercentage = 50)
            online.postPlaybackStop(UUID(2, 1), 500, playedPercentage = 50)

            assertEquals(
                listOf("Test movie", "Episode 1"),
                offline.getResumeItems().map { it.name },
            )
            assertEquals(500, userData().playbackPositionTicks)
            assertTrue(userData().toBeSynced)

            online.postPlaybackStop(TestItems.MOVIE_ID, 20, playedPercentage = 2)
            online.postPlaybackStop(UUID(2, 1), 950, playedPercentage = 95)

            assertTrue(offline.getResumeItems().isEmpty())
        }

    @Test
    fun `sends changes right away when there is a connection`() = runBlocking {
        storeMovie()
        offline.getMovie(TestItems.MOVIE_ID)

        online.markAsFavorite(TestItems.MOVIE_ID)
        online.markAsPlayed(TestItems.MOVIE_ID)

        assertTrue(userData().favorite && userData().played)
        assertFalse(userData().toBeSynced)
        assertEquals(2, server.requests.size)
    }

    @Test
    fun `keeps changes when the server can't be reached`() = runBlocking {
        storeMovie()
        offline.getMovie(TestItems.MOVIE_ID)
        server.close()

        online.markAsFavorite(TestItems.MOVIE_ID)
        online.postPlaybackProgress(TestItems.MOVIE_ID, positionTicks = 700, isPaused = true)

        assertTrue(userData().favorite && userData().toBeSynced)
        assertEquals(700, userData().playbackPositionTicks)
    }

    @Test
    fun `can start a video while the server can't be reached`() = runBlocking {
        server.close()
        online.postPlaybackStart(TestItems.MOVIE_ID)
    }

    @Test
    fun `reads the preview images of a download from the device`() = runBlocking {
        val directory =
            File(environment.application.filesDir, "trickplay/${TestItems.MOVIE_ID}/source")
        directory.mkdirs()
        File(directory, "0").writeBytes(TestServer.IMAGE)

        for (repository in listOf(online, offline)) {
            assertArrayEquals(
                TestServer.IMAGE,
                repository.getTrickplayData(TestItems.MOVIE_ID, 320, 0),
            )
        }
        assertTrue(server.requests.isEmpty())
        assertNull(offline.getTrickplayData(TestItems.EPISODE_ID, 320, 0))
        assertNotNull(online.getTrickplayData(TestItems.EPISODE_ID, 320, 0))
    }

    @Test
    fun `falls back to the download without a connection`() = runBlocking {
        storeMovie()
        server.close()

        val movie = LocalFallback(online, offline).load { it.getMovie(TestItems.MOVIE_ID) }

        assertEquals(listOf("local"), movie.sources.map { it.id })
    }

    @Test
    fun `shows the original error when there is no download`() {
        server.close()

        assertThrows(ApiClientException::class.java) {
            runBlocking {
                LocalFallback(online, offline).load { it.getMovie(TestItems.MOVIE_ID) }
            }
        }
    }

    @Test
    fun `does not hide that the user is logged out`() {
        runBlocking { storeMovie() }
        server.failWith("/", 401)

        assertThrows(ApiClientException::class.java) {
            runBlocking {
                LocalFallback(online, offline).load { it.getMovie(TestItems.MOVIE_ID) }
            }
        }
    }
}
