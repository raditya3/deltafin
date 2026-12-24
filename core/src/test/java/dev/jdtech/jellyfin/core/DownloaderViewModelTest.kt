package dev.jdtech.jellyfin.core

import android.app.DownloadManager
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderAction
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderEvent
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderViewModel
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidSource
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.testing.MainDispatcherRule
import dev.jdtech.jellyfin.testing.TestItems
import dev.jdtech.jellyfin.testing.unused
import dev.jdtech.jellyfin.utils.DownloadProgress
import dev.jdtech.jellyfin.utils.Downloader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The download buttons of a movie or episode. */
class DownloaderViewModelTest {
    @get:Rule val mainDispatcher = MainDispatcherRule()

    private val calls = mutableListOf<String>()
    private val progress = MutableStateFlow(DownloadProgress(DownloadManager.STATUS_PENDING))
    private var error: UiText? = null

    private val downloader =
        object : Downloader by unused() {
            override suspend fun downloadItem(
                item: FindroidItem,
                sourceId: String,
                storageIndex: Int,
            ): UiText? {
                calls += "download $storageIndex"
                return error
            }

            override suspend fun pauseDownload(sourceId: String) {
                calls += "pause"
            }

            override suspend fun resumeDownload(sourceId: String) {
                calls += "resume"
            }

            override fun startNow() {
                calls += "start now"
            }

            override suspend fun cancelDownload(item: FindroidItem, sourceId: String) {
                calls += "cancel"
            }

            override suspend fun deleteItem(item: FindroidItem, source: FindroidSource) {
                calls += "delete"
            }

            override fun observeDownload(sourceId: String) = progress
        }
    private val viewModel = DownloaderViewModel(downloader)
    private val state
        get() = viewModel.state.value

    @Test
    fun `follows the download until it is finished`() = runBlocking {
        viewModel.onAction(DownloaderAction.Download(TestItems.movie(), storageIndex = 1))
        progress.value = DownloadProgress(DownloadManager.STATUS_RUNNING, 0.5f, canPause = true)

        assertEquals(DownloadManager.STATUS_RUNNING, state.status)
        assertEquals(0.5f, state.progress)
        assertTrue(state.canPause)

        progress.value = DownloadProgress(DownloadManager.STATUS_SUCCESSFUL, 1f)

        assertEquals(DownloaderEvent.Successful, viewModel.events.first())
        assertEquals(listOf("download 1"), calls)
    }

    @Test
    fun `shows why an item can't be downloaded`() {
        error = UiText.DynamicString("full")

        viewModel.onAction(DownloaderAction.Download(TestItems.movie()))

        assertEquals(DownloadManager.STATUS_FAILED, state.status)
        assertEquals(error, state.errorText)
    }

    @Test
    fun `passes the buttons on for the download that is shown`() {
        viewModel.onAction(DownloaderAction.PauseDownload)
        assertTrue("There is no download yet", calls.isEmpty())

        val source = TestItems.source(type = FindroidSourceType.LOCAL, path = "/video.download")
        val movie = TestItems.movie(sources = listOf(source))
        viewModel.update(movie)
        viewModel.onAction(DownloaderAction.PauseDownload)
        viewModel.onAction(DownloaderAction.ResumeDownload)
        viewModel.onAction(DownloaderAction.StartNow)
        viewModel.onAction(DownloaderAction.CancelDownload(movie))

        assertEquals(listOf("pause", "resume", "start now", "cancel"), calls)
        assertEquals(0, state.status)
    }

    @Test
    fun `deletes the downloaded file`() = runBlocking {
        val sources = listOf(TestItems.source(), TestItems.source(type = FindroidSourceType.LOCAL))

        viewModel.onAction(DownloaderAction.DeleteDownload(TestItems.movie(sources = sources)))

        assertEquals(DownloaderEvent.Deleted, viewModel.events.first())
        assertEquals(listOf("delete"), calls)
    }
}
