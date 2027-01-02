package dev.jdtech.jellyfin.player.local.domain

import androidx.core.net.toUri
import dev.jdtech.jellyfin.models.DownloadQuality
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidSource
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.Piece
import dev.jdtech.jellyfin.models.PieceList
import dev.jdtech.jellyfin.models.piecesFileOf
import dev.jdtech.jellyfin.player.local.data.PiecesDataSource
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.repository.JellyfinRepositoryOfflineImpl
import dev.jdtech.jellyfin.repository.LocalFallback
import dev.jdtech.jellyfin.testing.TestEnvironment
import dev.jdtech.jellyfin.testing.TestItems
import dev.jdtech.jellyfin.testing.unused
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Which file is played, where it starts, and what comes next. */
@RunWith(RobolectricTestRunner::class)
class PlaylistManagerTest {
    @get:Rule val environment = TestEnvironment()
    @get:Rule val folder = TemporaryFolder()

    private val remote = TestItems.source(id = "remote", path = "http://server/video")
    private val local =
        TestItems.source(id = "local", type = FindroidSourceType.LOCAL, path = "/video.mkv")
    private val partial =
        TestItems.source(
            id = "partial",
            type = FindroidSourceType.LOCAL,
            path = "/video.mkv.download",
            partialDownloadSize = 1000,
        )

    private var sources = listOf(remote)
    private var nextUp: FindroidEpisode? = null
    private val episodes =
        (1..3).map {
            TestItems.episode(id = UUID(2, it.toLong()), indexNumber = it, missing = it == 3)
        }

    private val repository =
        object : JellyfinRepository by unused() {
            override suspend fun getMovie(itemId: UUID) =
                TestItems.movie(itemId, playbackPositionTicks = 50_000)

            override suspend fun getEpisode(itemId: UUID) = episodes.first { it.id == itemId }

            override suspend fun getSeason(itemId: UUID) = TestItems.season(itemId)

            override suspend fun getSeasons(seriesId: UUID, offline: Boolean) =
                listOf(TestItems.season())

            override suspend fun getNextUp(seriesId: UUID?) = listOfNotNull(nextUp)

            override suspend fun getEpisodes(
                seriesId: UUID,
                seasonId: UUID,
                fields: List<ItemFields>?,
                startItemId: UUID?,
                limit: Int?,
                offline: Boolean,
            ) = episodes

            override suspend fun getMediaSources(
                itemId: UUID,
                includePath: Boolean,
            ): List<FindroidSource> = sources
        }
    private lateinit var playlist: PlaylistManager

    @Before
    fun setUp() {
        val offlineRepository =
            JellyfinRepositoryOfflineImpl(
                environment.application,
                environment.createApi(),
                environment.database,
                environment.preferences,
            )
        playlist = PlaylistManager(LocalFallback(repository, offlineRepository))
    }

    private suspend fun playMovie(index: Int? = null, startFromBeginning: Boolean = false) =
        playlist.getInitialItem(
            TestItems.MOVIE_ID,
            BaseItemKind.MOVIE,
            index,
            startFromBeginning,
        )!!

    @Test
    fun `prefers a complete download, but not a partial one`() = runBlocking {
        sources = listOf(remote, local)
        assertEquals("local", playMovie().mediaSourceId)

        // Its key makes it possible to use the part that is already there
        sources = listOf(remote, partial)
        assertEquals("remote", playMovie().mediaSourceId)
        assertEquals(remote.size, playMovie().remoteSize)
    }

    @Test
    fun `plays a partial download when there is nothing else`() = runBlocking {
        sources = listOf(partial)

        val item = playMovie()

        assertTrue(item.isPartialDownload)
        assertEquals(1000, item.remoteSize)
    }

    /** @param seconds What is on the device of a video of one hour. */
    private fun smaller(seconds: Long, isComplete: Boolean = false): FindroidSource {
        val path = File(folder.root, "video.download").path
        val piece = Piece(1000, startTime = 0, endTime = seconds * PieceList.CLOCK_RATE)
        PieceList("1", "session", null, 3_600_000_000, 6_000_000, listOf(piece))
            .write(piecesFileOf(path))
        return partial.copy(
            path = if (isComplete) path.removeSuffix(".download") else path,
            quality = DownloadQuality.MEDIUM,
        )
    }

    @Test
    fun `plays a smaller download in pieces`() = runBlocking {
        sources = listOf(remote, smaller(3600, isComplete = true))

        val item = playMovie()

        assertEquals("partial", item.mediaSourceId)
        assertTrue(PiecesDataSource.isPieces(item.mediaSourceUri.toUri()))
        assertEquals("Can't be combined with the original", 0, item.remoteSize)
    }

    @Test
    fun `plays a smaller download before it is complete if there is enough of it`() = runBlocking {
        sources = listOf(remote, smaller(seconds = 306))
        assertEquals("partial", playMovie().mediaSourceId)

        sources = listOf(remote, smaller(seconds = 300))
        assertEquals("5 minutes from the last position", "remote", playMovie().mediaSourceId)

        sources = listOf(smaller(seconds = 12))
        assertEquals("There is nothing else", "partial", playMovie().mediaSourceId)
    }

    @Test
    fun `continues from the server after the last piece`() = runBlocking {
        sources = listOf(remote, smaller(seconds = 600))
        val item = playMovie()

        val alternative = playlist.getAlternative(item, positionMillis = 600_000)!!
        assertEquals("remote", alternative.mediaSourceId)
        assertEquals(600_000, alternative.playbackPosition)

        sources = listOf(smaller(seconds = 600))
        assertNull(playlist.getAlternative(item, positionMillis = 600_000))
    }

    @Test
    fun `plays the version that the user has chosen`() = runBlocking {
        sources = listOf(remote, local)
        assertEquals("remote", playMovie(index = 0).mediaSourceId)
    }

    @Test
    fun `continues where the user has stopped`() = runBlocking {
        assertEquals(5, playMovie().playbackPosition)
        assertEquals(0, playMovie(startFromBeginning = true).playbackPosition)
    }

    @Test
    fun `goes to the next and previous episode`() = runBlocking {
        val first = playlist.getInitialItem(episodes[0].id, BaseItemKind.EPISODE)
        assertEquals("Episode 1", first!!.name)
        assertNull(playlist.getPreviousPlayerItem())

        assertEquals("Episode 2", playlist.getNextPlayerItem()!!.name)
        playlist.setCurrentMediaItemIndex(episodes[1].id)

        assertNull("The third episode is missing", playlist.getNextPlayerItem())
    }

    @Test
    fun `plays several movies one after another`() = runBlocking {
        val ids = (1L..2L).map { UUID(3, it) }
        val first = playlist.getInitialItem(ids[0], BaseItemKind.MOVIE, movieIds = ids)
        assertEquals(ids[0], first!!.itemId)
        assertEquals("Continues the first one", 5, first.playbackPosition)
        assertNull(playlist.getPreviousPlayerItem())

        val second = playlist.getNextPlayerItem()
        assertEquals(ids[1], second!!.itemId)
        assertEquals(0, second.playbackPosition)
        assertNull("Already in the playlist", playlist.getNextPlayerItem())
        playlist.setCurrentMediaItemIndex(ids[1])
        assertNull(playlist.getNextPlayerItem())

        // A single movie that is played afterwards has nothing to do with them
        playMovie()
        assertNull(playlist.getNextPlayerItem())
    }

    @Test
    fun `starts a show with the next episode, and a season with the first`() = runBlocking {
        nextUp = episodes[1]
        val show = playlist.getInitialItem(TestItems.SHOW_ID, BaseItemKind.SERIES)
        assertEquals("Episode 2", show!!.name)

        val season = playlist.getInitialItem(TestItems.SEASON_ID, BaseItemKind.SEASON)
        assertEquals("Episode 1", season!!.name)
    }
}
