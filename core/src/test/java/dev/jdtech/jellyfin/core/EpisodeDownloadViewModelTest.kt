package dev.jdtech.jellyfin.core

import dev.jdtech.jellyfin.core.presentation.downloader.EpisodeDownloadAction
import dev.jdtech.jellyfin.core.presentation.downloader.EpisodeDownloadState
import dev.jdtech.jellyfin.core.presentation.downloader.EpisodeDownloadViewModel
import dev.jdtech.jellyfin.download.DownloadEstimates
import dev.jdtech.jellyfin.download.DownloadTestStack
import dev.jdtech.jellyfin.download.FakeShowRepository
import dev.jdtech.jellyfin.download.FakeShowRepository.Companion.seasonId
import dev.jdtech.jellyfin.download.MeasuredSpeed
import dev.jdtech.jellyfin.download.RESERVED_STORAGE_BYTES
import dev.jdtech.jellyfin.models.DownloadQuality
import dev.jdtech.jellyfin.testing.MainDispatcherRule
import dev.jdtech.jellyfin.testing.TestEnvironment
import dev.jdtech.jellyfin.testing.TestItems
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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

/** The sheet that downloads several episodes, and the line that shows what is left. */
@RunWith(RobolectricTestRunner::class)
class EpisodeDownloadViewModelTest {
    @get:Rule(order = 0) val mainDispatcher = MainDispatcherRule()
    @get:Rule(order = 1) val environment = TestEnvironment()

    private val repository = FakeShowRepository()
    private lateinit var stack: DownloadTestStack
    private lateinit var viewModel: EpisodeDownloadViewModel

    @Before
    fun setUp() {
        environment.logIn()
        stack = DownloadTestStack(environment)
        repository.addSeason(1, size = 7)
        viewModel = EpisodeDownloadViewModel(stack.createEpisodeDownloads(repository), stack.speeds)
        viewModel.observe(seasonId(1))
    }

    private suspend fun await(condition: (EpisodeDownloadState) -> Boolean) =
        withTimeout(10_000) { viewModel.state.first(condition) }

    /** The episodes are added one by one, so the number can be lower for a moment. */
    private suspend fun awaitQueued(episodes: Int) = await {
        it.sheet == null && it.progress.remaining == episodes
    }

    private suspend fun openSheet() {
        viewModel.onAction(EpisodeDownloadAction.Open(TestItems.SHOW_ID, seasonId(1)))
        await { it.sheet?.isLoading == false }
    }

    private val sheet
        get() = viewModel.state.value.sheet!!

    @Test
    fun `downloads the next episodes with one more tap`() = runBlocking {
        openSheet()
        assertEquals(5, sheet.fitting.size)

        viewModel.onAction(EpisodeDownloadAction.Download)

        awaitQueued(5)

        // The same again continues with the ones after that
        openSheet()
        assertEquals(listOf(6, 7), sheet.fitting.map { it.episode.indexNumber })
    }

    @Test
    fun `downloads the whole season`() = runBlocking {
        openSheet()
        viewModel.onAction(EpisodeDownloadAction.SelectWholeSeason(true))
        viewModel.onAction(EpisodeDownloadAction.Download)

        awaitQueued(7)

        viewModel.onAction(EpisodeDownloadAction.CancelAll)

        await { it.progress.remaining == 0 }
        assertTrue(environment.database.getDownloads().isEmpty())
    }

    @Test
    fun `downloads smaller files, and remembers that`() = runBlocking {
        openSheet()
        assertFalse("They are small already", sheet.canBeSmaller)
        for (number in 1..7) {
            repository.replace(1, number) { episode ->
                episode.copy(
                    sources =
                        episode.sources.map {
                            it.copy(size = 7_200_000_000, runtimeTicks = 36_000_000_000)
                        },
                )
            }
        }
        openSheet()
        assertTrue(sheet.canBeSmaller)
        assertFalse(sheet.isSmaller)
        assertEquals("10 GB are free", 1, sheet.fitting.size)

        viewModel.onAction(EpisodeDownloadAction.SelectSmaller(true))
        assertEquals(5, sheet.fitting.size)
        viewModel.onAction(EpisodeDownloadAction.Download)
        awaitQueued(5)

        openSheet()
        assertTrue(sheet.isSmaller)
        assertEquals(900_000_000, sheet.season.first().bytes)
    }

    @Test
    fun `compares the time of both sizes for the same episodes`() = runBlocking {
        for (number in 1..7) {
            repository.replace(1, number) { episode ->
                episode.copy(
                    sources =
                        episode.sources.map {
                            it.copy(size = 1_200_000_000, runtimeTicks = 12_000_000_000)
                        },
                )
            }
        }
        openSheet()
        assertEquals(5, sheet.fitting.size)
        assertNull("Nothing was downloaded yet", sheet.originalMillis)

        val original = "server|false|${DownloadQuality.ORIGINAL}|false"
        val smaller = "server|false|${DownloadQuality.MEDIUM}|false"
        val speeds = mapOf(original to MeasuredSpeed(10_000_000.0, 1.0))
        val onlyOriginal = sheet.copy(estimates = DownloadEstimates("server", false, speeds))
        assertEquals(5 * 120_000L, onlyOriginal.originalMillis)
        assertNull(onlyOriginal.smallerMillis)

        val both =
            sheet.copy(
                estimates =
                    DownloadEstimates(
                        "server",
                        false,
                        speeds + (smaller to MeasuredSpeed(2.0, 1.0)),
                    ),
            )
        assertEquals(5 * 600_000L, both.smallerMillis)
        assertEquals(both.originalMillis, both.copy(isSmaller = true).originalMillis)
    }

    @Test
    fun `offers as many episodes as fit`() = runBlocking {
        for (number in 1..7) {
            repository.replace(1, number) { episode ->
                episode.copy(sources = episode.sources.map { it.copy(size = 10L * 1024 * 1024) })
            }
        }
        stack.setFreeBytes(RESERVED_STORAGE_BYTES + 35L * 1024 * 1024)
        openSheet()
        assertEquals(5, sheet.selected.size)
        assertEquals(3, sheet.fitting.size)
        assertEquals(0, sheet.missingBytes)

        stack.setFreeBytes(RESERVED_STORAGE_BYTES + 4L * 1024 * 1024)
        openSheet()
        assertEquals(6L * 1024 * 1024, sheet.missingBytes)
        viewModel.onAction(EpisodeDownloadAction.Download)

        assertFalse(sheet.isAdding)
        assertTrue(environment.database.getDownloads().isEmpty())
    }

    @Test
    fun `can be tried again when the server isn't reached`() = runBlocking {
        repository.error = IOException()
        openSheet()
        assertNotNull(sheet.errorText)
        assertNull(sheet.choices)

        repository.error = null
        viewModel.onAction(EpisodeDownloadAction.Retry)

        assertNull(await { it.sheet?.isLoading == false }.sheet!!.errorText)
        assertEquals(5, sheet.fitting.size)
    }

    @Test
    fun `stays open when the episodes can't be added`() = runBlocking {
        openSheet()
        // Something else has used the storage in the meantime
        stack.setFreeBytes(0)

        viewModel.onAction(EpisodeDownloadAction.Download)

        assertNotNull(await { it.sheet?.errorText != null }.sheet)
        assertFalse(sheet.isAdding)
        viewModel.onAction(EpisodeDownloadAction.Close)
        assertNull(viewModel.state.value.sheet)
    }
}
