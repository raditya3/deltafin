package dev.jdtech.jellyfin.core

import dev.jdtech.jellyfin.core.presentation.downloader.DeleteDownloadsAction
import dev.jdtech.jellyfin.core.presentation.downloader.DeleteDownloadsState
import dev.jdtech.jellyfin.core.presentation.downloader.DeleteDownloadsViewModel
import dev.jdtech.jellyfin.download.DownloadTestStack
import dev.jdtech.jellyfin.download.FakeShowRepository
import dev.jdtech.jellyfin.download.FakeShowRepository.Companion.seasonId
import dev.jdtech.jellyfin.testing.MainDispatcherRule
import dev.jdtech.jellyfin.testing.TestEnvironment
import dev.jdtech.jellyfin.testing.TestItems
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The sheet that deletes the downloads of a show or season. */
@RunWith(RobolectricTestRunner::class)
class DeleteDownloadsViewModelTest {
    @get:Rule(order = 0) val mainDispatcher = MainDispatcherRule()
    @get:Rule(order = 1) val environment = TestEnvironment()

    private val repository = FakeShowRepository()
    private lateinit var stack: DownloadTestStack
    private lateinit var viewModel: DeleteDownloadsViewModel

    @Before
    fun setUp() {
        environment.logIn()
        stack = DownloadTestStack(environment)
        repository.addSeason(1, size = 3, watched = 1)
        viewModel = DeleteDownloadsViewModel(stack.storedDownloads)
    }

    private suspend fun download() {
        for (episode in repository.episodes.getValue(1)) {
            assertNull(stack.downloader.downloadItem(episode, episode.sources.first().id))
        }
    }

    private suspend fun open(): DeleteDownloadsState {
        viewModel.onAction(DeleteDownloadsAction.Open(seasonId(1), "Test show"))
        return withTimeout(10_000) { viewModel.state.first { it != null }!! }
    }

    private suspend fun awaitEvent() = withTimeout(10_000) { viewModel.events.first() }

    private val selected
        get() = viewModel.state.value!!.selected.map { it.episodeNumber }

    private suspend fun left() = stack.storedDownloads.load(seasonId(1)).map { it.episodeNumber }

    @Test
    fun `deletes everything with one more tap`() = runBlocking {
        download()
        assertTrue(open().isEverythingSelected)

        viewModel.onAction(DeleteDownloadsAction.Delete)

        assertTrue(awaitEvent().isEverything)
        assertNull(viewModel.state.value)
        assertTrue(left().isEmpty())
    }

    @Test
    fun `deletes only what was watched`() = runBlocking {
        download()
        assertTrue(open().canSelectWatched)

        viewModel.onAction(DeleteDownloadsAction.SelectWatched)
        assertEquals(listOf(1), selected)
        viewModel.onAction(DeleteDownloadsAction.Delete)

        assertFalse(awaitEvent().isEverything)
        assertEquals(listOf(2, 3), left())
    }

    @Test
    fun `lets the user choose single episodes`() = runBlocking {
        download()
        val downloads = open().downloads

        viewModel.onAction(DeleteDownloadsAction.Select(downloads[0].sourceId, false))
        assertEquals(listOf(2, 3), selected)
        viewModel.onAction(DeleteDownloadsAction.SelectAll(false))
        assertTrue(selected.isEmpty())
        viewModel.onAction(DeleteDownloadsAction.Select(downloads[1].sourceId, true))
        assertEquals(listOf(2), selected)
        viewModel.onAction(DeleteDownloadsAction.SelectAll(true))
        assertEquals(listOf(1, 2, 3), selected)
    }

    @Test
    fun `deletes nothing without a selection, or when it is closed`() = runBlocking {
        download()
        open()

        viewModel.onAction(DeleteDownloadsAction.SelectAll(false))
        viewModel.onAction(DeleteDownloadsAction.Delete)
        assertFalse(viewModel.state.value!!.isDeleting)
        viewModel.onAction(DeleteDownloadsAction.Close)

        assertNull(viewModel.state.value)
        assertEquals(listOf(1, 2, 3), left())
    }

    @Test
    fun `refreshes the screen when nothing is left to delete`() = runBlocking {
        viewModel.onAction(DeleteDownloadsAction.Open(TestItems.SHOW_ID, "Test show"))

        assertTrue(awaitEvent().isEverything)
        assertNull(viewModel.state.value)
    }
}
