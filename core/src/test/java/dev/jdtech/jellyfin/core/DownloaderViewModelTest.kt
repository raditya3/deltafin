package dev.jdtech.jellyfin.core

import android.app.DownloadManager
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderAction
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderEvent
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderViewModel
import dev.jdtech.jellyfin.download.DownloadConditions
import dev.jdtech.jellyfin.download.DownloadPlanner
import dev.jdtech.jellyfin.download.DownloadSpeeds
import dev.jdtech.jellyfin.download.FakeNetworkMonitor
import dev.jdtech.jellyfin.download.measureForTest
import dev.jdtech.jellyfin.models.DownloadQuality
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidSource
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.testing.MainDispatcherRule
import dev.jdtech.jellyfin.testing.TestEnvironment
import dev.jdtech.jellyfin.testing.TestItems
import dev.jdtech.jellyfin.testing.TestServer
import dev.jdtech.jellyfin.testing.unused
import dev.jdtech.jellyfin.utils.DownloadProgress
import dev.jdtech.jellyfin.utils.DownloadRequest
import dev.jdtech.jellyfin.utils.Downloader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The download buttons of a movie or episode. */
@RunWith(RobolectricTestRunner::class)
class DownloaderViewModelTest {
    @get:Rule(order = 0) val mainDispatcher = MainDispatcherRule()
    @get:Rule(order = 1) val environment = TestEnvironment()

    private val calls = mutableListOf<String>()
    private val progress = MutableStateFlow(DownloadProgress(DownloadManager.STATUS_PENDING))
    private var error: UiText? = null
    private var lastRequest: DownloadRequest? = null

    private val downloader =
        object : Downloader by unused() {
            override suspend fun downloadItems(
                requests: List<DownloadRequest>,
                storageIndex: Int,
            ): UiText? {
                calls += "download $storageIndex"
                lastRequest = requests.single()
                return error
            }

            override suspend fun replaceDownload(
                sourceId: String,
                request: DownloadRequest,
            ): UiText? {
                calls += "replace"
                lastRequest = request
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
    private lateinit var viewModel: DownloaderViewModel
    private lateinit var planner: DownloadPlanner
    private lateinit var network: FakeNetworkMonitor
    private lateinit var speeds: DownloadSpeeds

    @Before
    fun setUp() {
        planner = DownloadPlanner(environment.preferences, environment.createApi())
        network = FakeNetworkMonitor()
        val conditions = DownloadConditions(environment.preferences)
        speeds =
            DownloadSpeeds(environment.application, environment.preferences, conditions, network)
        viewModel = DownloaderViewModel(downloader, planner, speeds)
    }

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

    private val largeMovie =
        TestItems.movie(
            sources = listOf(TestItems.source(size = 7_200_000_000, runtimeSeconds = 3600)),
        )

    private fun running(quality: DownloadQuality, downloadedBytes: Long, totalBytes: Long) =
        DownloadProgress(
            status = DownloadManager.STATUS_RUNNING,
            quality = quality,
            downloadedBytes = downloadedBytes,
            totalBytes = totalBytes,
        )

    @Test
    fun `offers a smaller download with one tap, and remembers it`() {
        viewModel.update(largeMovie)
        assertEquals(DownloadQuality.ORIGINAL, state.plan!!.quality)
        assertEquals(900_000_000, state.alternative!!.bytes)

        viewModel.onAction(DownloaderAction.Download(largeMovie))
        progress.value = running(DownloadQuality.ORIGINAL, 1000, 7_200_000_000)
        assertEquals(DownloadQuality.MEDIUM, state.alternative!!.quality)
        viewModel.onAction(DownloaderAction.SwitchQuality(largeMovie))

        assertEquals(listOf("download 0", "replace"), calls)
        assertEquals(DownloadQuality.MEDIUM, lastRequest!!.quality)
        assertEquals(DownloadQuality.MEDIUM, planner.preferredQuality)

        progress.value = running(DownloadQuality.MEDIUM, 1000, 900_000_000)
        assertEquals(DownloadQuality.ORIGINAL, state.alternative!!.quality)
        progress.value = running(DownloadQuality.MEDIUM, 100_000_000, 900_000_000)
        assertNull("Too much would be lost", state.alternative)
    }

    @Test
    fun `tells how long both sizes take, as far as earlier downloads show it`() = runBlocking {
        environment.logIn()
        viewModel.update(largeMovie)
        assertNull(state.estimatedMillis)
        assertNull(state.alternativeMillis)

        // 10 MB per second, so 7.2 GB need 12 minutes
        speeds.measureForTest(TestServer.ID, DownloadQuality.ORIGINAL, 10_000_000.0)
        withTimeout(10_000) { viewModel.state.first { it.estimatedMillis != null } }
        assertEquals(720_000L, state.estimatedMillis)
        assertNull("The server hasn't converted anything yet", state.alternativeMillis)

        // Half an hour for a video of one hour
        speeds.measureForTest(TestServer.ID, DownloadQuality.MEDIUM, 2.0)
        withTimeout(10_000) { viewModel.state.first { it.alternativeMillis != null } }
        assertEquals(1_800_000L, state.alternativeMillis)

        // The other way round for somebody who has chosen the smaller one
        viewModel.onAction(DownloaderAction.SwitchQuality(largeMovie))
        assertEquals(1_800_000L, state.estimatedMillis)
        assertEquals(720_000L, state.alternativeMillis)

        // What is left of a download that has started
        viewModel.onAction(DownloaderAction.Download(largeMovie))
        progress.value =
            running(DownloadQuality.MEDIUM, 45_000_000, 900_000_000).copy(progress = 0.5f)
        assertEquals(900_000L, state.estimatedMillis)
        assertEquals(720_000L, state.alternativeMillis)
    }

    @Test
    fun `says that the server is preparing a smaller video`() {
        viewModel.update(largeMovie)
        viewModel.onAction(DownloaderAction.Download(largeMovie))

        progress.value = running(DownloadQuality.ORIGINAL, 0, 7_200_000_000)
        assertNull(state.waitText)
        progress.value = running(DownloadQuality.MEDIUM, 0, 900_000_000)
        assertNotNull(state.waitText)
        progress.value = running(DownloadQuality.MEDIUM, 1000, 300_000_000)
        assertNull(state.waitText)
        assertEquals("The limit, not an estimate", 900_000_000, state.plan!!.bytes)
    }

    @Test
    fun `can be changed before the download is started`() {
        viewModel.update(largeMovie)

        viewModel.onAction(DownloaderAction.SwitchQuality(largeMovie))

        assertTrue("Nothing is downloaded yet", calls.isEmpty())
        assertEquals(DownloadQuality.MEDIUM, state.plan!!.quality)
        viewModel.onAction(DownloaderAction.Download(largeMovie))
        assertEquals(DownloadQuality.MEDIUM, lastRequest!!.quality)
    }

    @Test
    fun `offers the original when a video can't be made smaller`() {
        planner.preferredQuality = DownloadQuality.SMALL
        viewModel.update(largeMovie)
        viewModel.onAction(DownloaderAction.Download(largeMovie))
        progress.value =
            running(DownloadQuality.SMALL, 300_000_000, 450_000_000)
                .copy(status = DownloadManager.STATUS_FAILED)

        // Another tap on the same button tries it again in the same quality
        viewModel.onAction(DownloaderAction.Download(largeMovie))
        assertEquals(DownloadQuality.SMALL, lastRequest!!.quality)
        progress.value = progress.value.copy(downloadedBytes = 300_000_001)

        viewModel.onAction(DownloaderAction.SwitchQuality(largeMovie))
        assertEquals(DownloadQuality.ORIGINAL, lastRequest!!.quality)
        assertEquals("Only for this one", DownloadQuality.SMALL, planner.preferredQuality)
    }

    @Test
    fun `keeps the download when it can't be changed`() {
        viewModel.update(largeMovie)
        viewModel.onAction(DownloaderAction.Download(largeMovie))
        progress.value = running(DownloadQuality.ORIGINAL, 1000, 7_200_000_000)
        error = UiText.DynamicString("full")

        viewModel.onAction(DownloaderAction.SwitchQuality(largeMovie))

        assertEquals(error, state.errorText)
        assertEquals(DownloadManager.STATUS_RUNNING, state.status)
        progress.value = running(DownloadQuality.ORIGINAL, 2000, 7_200_000_000)
        assertNull(state.errorText)
    }

    @Test
    fun `deletes the downloaded file`() = runBlocking {
        val sources = listOf(TestItems.source(), TestItems.source(type = FindroidSourceType.LOCAL))

        viewModel.onAction(DownloaderAction.DeleteDownload(TestItems.movie(sources = sources)))

        assertEquals(DownloaderEvent.Deleted, viewModel.events.first())
        assertEquals(listOf("delete"), calls)
    }
}
