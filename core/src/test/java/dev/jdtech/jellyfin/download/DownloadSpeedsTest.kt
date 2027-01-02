package dev.jdtech.jellyfin.download

import dev.jdtech.jellyfin.models.DownloadQuality
import dev.jdtech.jellyfin.models.FindroidMediaStream
import dev.jdtech.jellyfin.testing.TestEnvironment
import dev.jdtech.jellyfin.testing.TestItems
import dev.jdtech.jellyfin.testing.TestServer
import java.io.File
import java.time.Duration
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.jellyfin.sdk.model.api.MediaStreamType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowSystemClock

/** Downloads for a while with [amountPerSecond], without really waiting. */
internal suspend fun DownloadSpeeds.measureForTest(
    serverId: String,
    quality: DownloadQuality,
    amountPerSecond: Double,
    isLarge: Boolean = false,
) {
    val measurement = measure(serverId, quality, isLarge)
    for (second in 0..21) {
        measurement.update(second * amountPerSecond)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
    }
}

/** How long the next download will take. */
@RunWith(RobolectricTestRunner::class)
class DownloadSpeedsTest {
    @get:Rule val environment = TestEnvironment()

    private val network = FakeNetworkMonitor()
    private lateinit var speeds: DownloadSpeeds

    private val movie =
        TestItems.movie(
            sources = listOf(TestItems.source(size = 7_200_000_000, runtimeSeconds = 3600)),
        )
    private val original =
        DownloadPlan(TestItems.SOURCE_ID, DownloadQuality.ORIGINAL, 7_200_000_000)
    private val smaller = DownloadPlan(TestItems.SOURCE_ID, DownloadQuality.MEDIUM, 900_000_000)

    @Before
    fun setUp() {
        environment.logIn()
        speeds = createSpeeds()
    }

    private fun createSpeeds() =
        DownloadSpeeds(
            environment.application,
            environment.preferences,
            DownloadConditions(environment.preferences),
            network,
        )

    private suspend fun millis(plan: DownloadPlan) = speeds.observe().first().millis(movie, plan)

    @Test
    fun `is unknown until something similar was downloaded`() = runBlocking {
        assertNull(millis(original))

        speeds.measureForTest(TestServer.ID, DownloadQuality.ORIGINAL, 10_000_000.0)

        assertEquals(720_000L, millis(original))
        assertNull(millis(smaller))
        speeds.measureForTest(TestServer.ID, DownloadQuality.SMALL, 3.0)
        assertNull("Another size", millis(smaller))
        speeds.measureForTest("other", DownloadQuality.MEDIUM, 3.0)
        assertNull("Another server", millis(smaller))
        assertNull("The size isn't known", millis(original.copy(bytes = 0)))
    }

    @Test
    fun `is still known after the app was closed`() = runBlocking {
        speeds.measureForTest(TestServer.ID, DownloadQuality.ORIGINAL, 10_000_000.0)

        speeds = createSpeeds()
        assertEquals(720_000L, millis(original))

        File(environment.application.noBackupFilesDir, "download_speeds").writeText("broken 1\n\n")
        speeds = createSpeeds()
        assertNull(millis(original))
    }

    @Test
    fun `doesn't mix Wi-Fi with mobile data`() = runBlocking {
        speeds.measureForTest(TestServer.ID, DownloadQuality.ORIGINAL, 10_000_000.0)
        val preferences = environment.preferences
        network.status.value = NetworkStatus(isConnected = true, isMetered = true)

        preferences.setValue(preferences.downloadOverMobileData, false)
        assertEquals("It waits for Wi-Fi", 720_000L, millis(original))
        preferences.setValue(preferences.downloadOverMobileData, true)
        assertNull(millis(original))
    }

    @Test
    fun `doesn't expect a 4K video to be as fast as others`() = runBlocking {
        val stream =
            FindroidMediaStream(
                title = "",
                displayTitle = null,
                language = "",
                type = MediaStreamType.VIDEO,
                codec = "hevc",
                isExternal = false,
                path = null,
                channelLayout = null,
                videoRangeType = null,
                height = 2160,
                width = 3840,
                videoDoViTitle = null,
            )
        val large =
            movie.copy(sources = movie.sources.map { it.copy(mediaStreams = listOf(stream)) })
        speeds.measureForTest(TestServer.ID, DownloadQuality.MEDIUM, 2.0)
        assertEquals(1_800_000L, millis(smaller))
        assertNull(speeds.observe().first().millis(large, smaller))

        speeds.measureForTest(TestServer.ID, DownloadQuality.MEDIUM, 0.5, isLarge = true)
        assertEquals(7_200_000L, speeds.observe().first().millis(large, smaller))
        assertEquals(1_800_000L, millis(smaller))
    }

    private var now = 0L
    private val measured = mutableListOf<MeasuredSpeed>()

    private fun measurement(previous: MeasuredSpeed? = null) =
        SpeedMeasurement(previous, { now }, { measured += it })

    private fun SpeedMeasurement.update(seconds: Int, amount: Int) {
        now = seconds * 1000L
        update(amount.toDouble())
    }

    @Test
    fun `doesn't count the time before the first bytes`() {
        measurement().apply {
            update(0, 0)
            update(100, 50)
            update(105, 100)
            assertTrue("Too early", measured.isEmpty())
            update(110, 150)
        }

        assertEquals(listOf(MeasuredSpeed(100.0, 10.0)), measured)
    }

    @Test
    fun `doesn't count what is already on the device, or a frozen app`() {
        measurement().apply {
            update(0, 5000)
            update(1, 5010)
            update(2000, 5020)
            update(2010, 5120)
        }

        assertEquals(listOf(MeasuredSpeed(100.0, 10.0)), measured)
    }

    @Test
    fun `starts again with a file that has changed`() {
        measurement().apply {
            update(0, 5000)
            update(1, 5010)
            update(2, 0)
            update(3, 10)
            update(13, 110)
        }

        assertEquals(listOf(MeasuredSpeed(100.0, 10.0)), measured)
    }

    @Test
    fun `counts the last minutes more than older downloads`() {
        measurement(previous = MeasuredSpeed(60_000.0, 6000.0)).apply {
            update(0, 0)
            update(1, 100)
            update(61, 6100)
        }

        // 10 minutes of the old speed stay
        assertEquals(listOf(MeasuredSpeed(12_000.0, 660.0)), measured)
    }
}
