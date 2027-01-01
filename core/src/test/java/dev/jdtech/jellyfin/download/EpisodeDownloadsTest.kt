package dev.jdtech.jellyfin.download

import dev.jdtech.jellyfin.download.FakeShowRepository.Companion.local
import dev.jdtech.jellyfin.download.FakeShowRepository.Companion.seasonId
import dev.jdtech.jellyfin.models.DownloadError
import dev.jdtech.jellyfin.models.DownloadQuality
import dev.jdtech.jellyfin.models.DownloadType
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.testing.TestEnvironment
import dev.jdtech.jellyfin.testing.TestItems
import java.io.File
import kotlinx.coroutines.flow.first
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

/** Which episodes are offered, and what happens to them in the queue. */
@RunWith(RobolectricTestRunner::class)
class EpisodeDownloadsTest {
    @get:Rule val environment = TestEnvironment()

    private val database
        get() = environment.database

    private val repository = FakeShowRepository()
    private lateinit var stack: DownloadTestStack
    private lateinit var downloads: EpisodeDownloads

    @Before
    fun setUp() {
        environment.logIn()
        stack = DownloadTestStack(environment)
        downloads = stack.createEpisodeDownloads(repository)
    }

    private suspend fun loadSeason(number: Int = 1) =
        downloads.loadChoices(TestItems.SHOW_ID, seasonId(number))

    private suspend fun loadShow() = downloads.loadChoices(TestItems.SHOW_ID, seasonId = null)

    private val List<EpisodeDownload>.numbers
        get() = map { "${it.episode.parentIndexNumber}x${it.episode.indexNumber}" }

    private suspend fun queue(vararg episodes: FindroidEpisode) =
        assertNull(
            downloads.download(
                episodes.map { EpisodeDownload(it, it.sources.first().id, 1000) },
                storageIndex = 0,
            ),
        )

    private suspend fun videoOf(episode: FindroidEpisode) =
        database.getDownloadsBySourceId(episode.sources.first().id).single {
            it.type == DownloadType.VIDEO
        }

    private suspend fun progress() = downloads.observe(seasonId(1)).first()

    @Test
    fun `offers the next five episodes and the whole season`() = runBlocking {
        repository.addSeason(1, size = 9, watched = 2)

        val choices = loadSeason()

        assertEquals(listOf("1x3", "1x4", "1x5", "1x6", "1x7"), choices.next.numbers)
        assertEquals(9, choices.season.size)
        assertEquals(1000, choices.next.first().bytes)
        assertTrue(choices.isAllowed)
    }

    @Test
    fun `skips what is on the device, in the queue or missing`() = runBlocking {
        repository.addSeason(1, size = 9)
        repository.replace(1, 1) {
            it.copy(sources = it.sources + local(it.sources.first(), "/1.mkv"))
        }
        repository.replace(1, 4) { it.copy(missing = true) }
        queue(repository.episode(1, 2))
        stack.downloader.pauseDownload(repository.episode(1, 2).sources.first().id)

        val choices = loadSeason()

        assertEquals(listOf("1x3", "1x5", "1x6", "1x7", "1x8"), choices.next.numbers)
        assertEquals(listOf("1x3", "1x5", "1x6", "1x7", "1x8", "1x9"), choices.season.numbers)
    }

    /** One hour with 16 Mbit/s. */
    private fun makeLarge(season: Int, number: Int) =
        repository.replace(season, number) { episode ->
            episode.copy(
                sources =
                    episode.sources.map {
                        it.copy(size = 7_200_000_000, runtimeTicks = 36_000_000_000)
                    },
            )
        }

    @Test
    fun `offers smaller files`() = runBlocking {
        repository.addSeason(1, size = 2)
        makeLarge(1, 1)

        val choices = loadSeason()

        val (large, small) = choices.next
        assertEquals(7_200_000_000, large.bytes)
        assertEquals(DownloadQuality.ORIGINAL, large.quality)
        assertEquals(900_000_000, large.asSmaller().bytes)
        assertEquals(DownloadQuality.MEDIUM, large.asSmaller().quality)
        assertNull(small.smaller)
        assertEquals("Not worth it", small, small.asSmaller())

        assertNull(downloads.download(choices.next.map { it.asSmaller() }, storageIndex = 0))
        val qualities = choices.next.map { database.getSource(it.sourceId)!!.quality }
        assertEquals(listOf(DownloadQuality.MEDIUM, DownloadQuality.ORIGINAL), qualities)
        assertEquals(900_001_000, storedFreeBytes() - downloads.getVolumes().first().freeBytes)
    }

    private fun storedFreeBytes() =
        stack.storage.getAvailableBytes(stack.storage.getVolumes().first().value) -
            RESERVED_STORAGE_BYTES

    @Test
    fun `continues a failed episode in the quality in which it was started`() = runBlocking {
        repository.addSeason(1, size = 1)
        makeLarge(1, 1)
        val episode = loadSeason().next.single().asSmaller()
        assertNull(downloads.download(listOf(episode), storageIndex = 0))
        val video = videoOf(episode.episode)
        database.setDownloadProgress(video.id, 100, 800_000_000, null)
        database.failDownloads(video.sourceId, DownloadError.CONVERSION_FAILED)
        val source = database.getSource(video.sourceId)!!
        repository.replace(1, 1) {
            val local = local(it.sources.first(), source.path).copy(quality = source.quality)
            it.copy(sources = it.sources + local)
        }

        val failed = loadSeason().next.single()

        assertEquals(DownloadQuality.MEDIUM, failed.quality)
        assertEquals(799_999_900, failed.bytes)
        assertNull(failed.smaller)
    }

    @Test
    fun `offers a failed episode again, without what is already downloaded`() = runBlocking {
        repository.addSeason(1, size = 2)
        val episode = repository.episode(1, 1)
        queue(episode)
        database.setDownloadProgress(videoOf(episode).id, 400, 1000, null)
        database.failDownloads(videoOf(episode).sourceId, DownloadError.SERVER_REJECTED)
        val path = database.getSource(videoOf(episode).sourceId)!!.path
        repository.replace(1, 1) {
            it.copy(sources = it.sources + local(it.sources.first(), path))
        }

        val choices = loadSeason()

        assertEquals(listOf("1x1", "1x2"), choices.next.numbers)
        assertEquals(600, choices.next.first().bytes)
        assertEquals(1, progress().failed)

        assertNull(downloads.download(choices.next, storageIndex = 0))

        assertEquals(0, progress().failed)
        assertEquals(2, progress().remaining)
        assertEquals(400, videoOf(episode).downloadedBytes)
    }

    @Test
    fun `continues a show in the next season`() = runBlocking {
        repository.addSeason(0, size = 3)
        repository.addSeason(1, size = 4)
        repository.addSeason(2, size = 4, watched = 2)
        repository.addSeason(3, size = 8)
        repository.addSeason(4, size = 8)
        repository.nextUp = repository.episode(2, 3)

        val choices = loadShow()

        assertEquals(listOf("2x3", "2x4", "3x1", "3x2", "3x3"), choices.next.numbers)
        assertEquals("Season 2", choices.seasonName)
        assertEquals(4, choices.season.size)
        assertEquals("Only what is needed", listOf(2, 3), repository.loadedSeasons)
    }

    @Test
    fun `starts a show with the episode that is being watched`() = runBlocking {
        repository.addSeason(1, size = 4)
        repository.addSeason(2, size = 4)
        repository.resumable = listOf(TestItems.movie(), repository.episode(2, 2))

        assertEquals(listOf("2x2", "2x3", "2x4"), loadShow().next.numbers)
    }

    @Test
    fun `starts a show with the first unwatched season`() = runBlocking {
        repository.addSeason(0, size = 1)
        repository.addSeason(1, size = 2, watched = 2)
        repository.addSeason(2, size = 2)

        val choices = loadShow()

        assertEquals(listOf("2x1", "2x2"), choices.next.numbers)
        assertEquals("Season 2", choices.seasonName)
    }

    @Test
    fun `offers watched episodes only as a whole season`() = runBlocking {
        repository.addSeason(1, size = 2, watched = 2)
        repository.addSeason(2, size = 3, watched = 3)

        for (choices in listOf(loadSeason(1), loadShow())) {
            assertTrue(choices.next.isEmpty())
            assertTrue(choices.isEverythingWatched)
            assertEquals(listOf("1x1", "1x2"), choices.season.numbers)
        }
        assertEquals("Season 1", loadShow().seasonName)
    }

    @Test
    fun `tells watched and downloaded episodes apart`() = runBlocking {
        repository.addSeason(1, size = 3, watched = 1)
        queue(repository.episode(1, 2), repository.episode(1, 3))

        val choices = loadSeason()

        assertTrue(choices.next.isEmpty())
        assertFalse(choices.isEverythingWatched)
        assertEquals(listOf("1x1"), choices.season.numbers)
    }

    @Test
    fun `tells how much storage and data is needed`() = runBlocking {
        repository.addSeason(1, size = 7)
        repository.replace(1, 7) { episode ->
            episode.copy(sources = episode.sources.map { it.copy(size = 2500) })
        }

        val choices = loadSeason()

        assertEquals(5000, choices.next.totalBytes)
        assertEquals(8500, choices.season.totalBytes)
    }

    @Test
    fun `tells when the account isn't allowed to download`() = runBlocking {
        repository.addSeason(1, size = 1)
        repository.replace(1, 1) { it.copy(canDownload = false) }

        val choices = loadSeason()

        assertFalse(choices.isAllowed)
        assertTrue(choices.next.isEmpty() && choices.season.isEmpty())
    }

    @Test
    fun `counts the queue when looking for free storage`() = runBlocking {
        repository.addSeason(1, size = 3)
        val before = downloads.getVolumes().first().freeBytes
        queue(repository.episode(1, 1), repository.episode(1, 2), repository.episode(1, 3))
        assertEquals(before - 3000, downloads.getVolumes().first().freeBytes)

        // The size that the server has sent counts, without what is already stored
        database.setDownloadProgress(videoOf(repository.episode(1, 1)).id, 500, 1200, null)
        database.failDownloads(videoOf(repository.episode(1, 2)).sourceId, DownloadError.UNKNOWN)

        assertEquals(before - 1700, downloads.getVolumes().first().freeBytes)
    }

    @Test
    fun `waits for Wi-Fi when mobile data isn't allowed`() = runBlocking {
        val preferences = environment.preferences
        stack.network.status.value = NetworkStatus(isConnected = true, isMetered = true)
        preferences.setValue(preferences.downloadOverMobileData, true)
        assertFalse(downloads.isWaitingForWifi())

        preferences.setValue(preferences.downloadOverMobileData, false)
        assertTrue(downloads.isWaitingForWifi())
    }

    @Test
    fun `tells what is left and what can be watched`() = runBlocking {
        repository.addSeason(1, size = 3)
        val (first, second, third) = repository.episodes.getValue(1)
        queue(first, second, third)
        assertEquals(3, progress().remaining)
        assertNull(progress().waitText)

        stack.network.status.value = NetworkStatus(isConnected = false)
        assertNotNull(progress().waitText)

        database.finishFileDownload(videoOf(first), "/first.mkv")

        assertEquals(2, progress().remaining)
        assertEquals(setOf(first.id), progress().downloadedIds)
        assertEquals(2, downloads.observe(TestItems.SHOW_ID).first().remaining)
    }

    @Test
    fun `cancels everything that isn't finished`() = runBlocking {
        repository.addSeason(1, size = 3)
        repository.addSeason(2, size = 1)
        val (first, second, third) = repository.episodes.getValue(1)
        val otherSeason = repository.episode(2, 1)
        queue(first, second, third, otherSeason)
        val file = File(stack.storage.videoDirectories.first(), "first.mkv")
        file.parentFile!!.mkdirs()
        file.writeText("video")
        database.finishFileDownload(videoOf(first), file.path)

        downloads.cancelAll(seasonId(1))

        assertEquals(0, progress().remaining)
        assertEquals(setOf(first.id), progress().downloadedIds)
        assertTrue(file.exists())
        assertNull(database.findEpisode(second.id))
        assertNotNull(videoOf(otherSeason))
    }
}
