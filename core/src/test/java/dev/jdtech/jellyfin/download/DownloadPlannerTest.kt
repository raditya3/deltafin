package dev.jdtech.jellyfin.download

import dev.jdtech.jellyfin.models.DownloadQuality
import dev.jdtech.jellyfin.models.FindroidMediaStream
import dev.jdtech.jellyfin.models.FindroidSource
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.testing.TestEnvironment
import dev.jdtech.jellyfin.testing.TestItems
import dev.jdtech.jellyfin.testing.createUserDto
import kotlinx.coroutines.runBlocking
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.SyncPlayUserAccessType
import org.jellyfin.sdk.model.api.UserPolicy
import org.jellyfin.sdk.model.api.VideoRangeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Which file is downloaded, and what the user can have instead of it. */
@RunWith(RobolectricTestRunner::class)
class DownloadPlannerTest {
    @get:Rule val environment = TestEnvironment()

    private lateinit var planner: DownloadPlanner

    @Before
    fun setUp() {
        planner = DownloadPlanner(environment.preferences, environment.createApi())
    }

    /** With this bitrate, in bits per second. */
    private fun version(
        bitrate: Long,
        id: String = "original",
        seconds: Long = HOUR,
        range: VideoRangeType? = VideoRangeType.SDR,
    ) =
        TestItems.source(
            id = id,
            size = bitrate / 8 * seconds,
            runtimeSeconds = seconds,
            mediaStreams = listOf(videoStream(range)),
        )

    private fun videoStream(range: VideoRangeType?) =
        FindroidMediaStream(
            title = "",
            displayTitle = null,
            language = "",
            type = MediaStreamType.VIDEO,
            codec = "hevc",
            isExternal = false,
            path = null,
            channelLayout = null,
            videoRangeType = range,
            height = 1080,
            width = 1920,
            videoDoViTitle = null,
        )

    private fun movie(vararg sources: FindroidSource) = TestItems.movie(sources = sources.toList())

    private fun planSmaller(vararg sources: FindroidSource) =
        planner.plan(movie(*sources), DownloadQuality.MEDIUM)!!

    @Test
    fun `downloads the original unless the user wants something else`() {
        val movie = movie(version(16_000_000))
        val original = DownloadPlan("original", DownloadQuality.ORIGINAL, 7_200_000_000)
        assertEquals(original, planner.plan(movie))

        val smaller = planner.findAlternative(movie, original)!!
        assertEquals(DownloadPlan("original", DownloadQuality.MEDIUM, 900_000_000), smaller)

        planner.remember(movie, smaller)
        assertEquals(smaller, planner.plan(movie))
        assertEquals(original, planner.findAlternative(movie, smaller))

        planner.remember(movie, original)
        assertEquals(original, planner.plan(movie))
    }

    @Test
    fun `offers the quality of the settings`() {
        planner.preferredQuality = DownloadQuality.SMALL

        assertEquals(DownloadQuality.SMALL, planner.plan(movie(version(16_000_000)))!!.quality)
        assertEquals("SMALL", environment.preferences.run { getValue(downloadQuality) })
    }

    @Test
    fun `doesn't convert what is small enough already`() {
        assertFalse(planSmaller(version(3_000_000)).isConverted)
        assertEquals(DownloadQuality.MEDIUM, planSmaller(version(3_100_000)).quality)
    }

    @Test
    fun `uses a smaller version that the server already has`() {
        val small = version(2_500_000, id = "small")
        assertEquals("small", planSmaller(version(16_000_000), small).sourceId)

        // Another cut of the film
        val longer = version(2_500_000, id = "longer", seconds = HOUR + 300)
        assertEquals("original", planSmaller(version(16_000_000), longer).sourceId)
    }

    @Test
    fun `never offers what can't be converted`() {
        for (range in VideoRangeType.entries - VideoRangeType.SDR - VideoRangeType.UNKNOWN) {
            val plan = planSmaller(version(16_000_000, range = range))
            assertFalse("$range would look pale", plan.isConverted)
        }
        assertEquals(DownloadQuality.MEDIUM, planSmaller(version(16_000_000, range = null)).quality)

        val withoutLength = TestItems.source(size = 7_200_000_000)
        val movie = TestItems.movie(sources = listOf(withoutLength)).copy(runtimeTicks = 0)
        assertFalse(planner.plan(movie, DownloadQuality.MEDIUM)!!.isConverted)
    }

    @Test
    fun `asks the server once if the account may convert videos`() = runBlocking {
        val server = environment.server
        environment.logIn()
        server.failWith("/users/me", 500)
        planner.loadPermission()
        assertEquals("Unknown", DownloadQuality.MEDIUM, planSmaller(version(16_000_000)).quality)

        server.overrides["/users/me"] = {
            server.json(createUserDto().copy(policy = policy(canConvert = false)))
        }
        planner.loadPermission()
        planner.loadPermission()

        assertFalse(planSmaller(version(16_000_000)).isConverted)
        val movie = movie(version(16_000_000))
        assertNull(planner.findAlternative(movie, planner.plan(movie)!!))
        assertEquals(2, server.requestsTo("/users/me").size)
    }

    private fun policy(canConvert: Boolean) =
        UserPolicy(
            isAdministrator = false,
            isHidden = false,
            isDisabled = false,
            enableUserPreferenceAccess = true,
            enableRemoteControlOfOtherUsers = false,
            enableSharedDeviceControl = false,
            enableRemoteAccess = true,
            enableLiveTvManagement = false,
            enableLiveTvAccess = false,
            enableMediaPlayback = true,
            enableAudioPlaybackTranscoding = true,
            enableVideoPlaybackTranscoding = canConvert,
            enablePlaybackRemuxing = true,
            forceRemoteSourceTranscoding = false,
            enableContentDeletion = false,
            enableContentDownloading = true,
            enableSyncTranscoding = true,
            enableMediaConversion = true,
            enableAllDevices = true,
            enableAllChannels = true,
            enableAllFolders = true,
            invalidLoginAttemptCount = 0,
            loginAttemptsBeforeLockout = -1,
            maxActiveSessions = 0,
            enablePublicSharing = false,
            remoteClientBitrateLimit = 0,
            authenticationProviderId = "",
            passwordResetProviderId = "",
            syncPlayAccess = SyncPlayUserAccessType.NONE,
        )

    @Test
    fun `offers something else as long as not much is lost`() {
        val movie = movie(version(4_000_000))
        val original = planner.plan(movie)!!
        val smaller = planner.plan(movie, DownloadQuality.MEDIUM)!!

        assertEquals(
            smaller,
            planner.findAlternative(movie, original, downloadedBytes = 400_000_000),
        )
        assertNull(planner.findAlternative(movie, original, downloadedBytes = 500_000_000))

        assertEquals(
            original,
            planner.findAlternative(movie, smaller, downloadedBytes = 90_000_000),
        )
        assertNull(planner.findAlternative(movie, smaller, downloadedBytes = 100_000_000))
        val afterError =
            planner.findAlternative(movie, smaller, downloadedBytes = 500_000_000, isFailed = true)
        assertEquals(original, afterError)
    }

    @Test
    fun `has no plan without the server`() {
        val local = TestItems.source(type = FindroidSourceType.LOCAL, path = "/video.download")
        val movie = movie(local)
        val current = DownloadPlan(local.id, DownloadQuality.MEDIUM, 1000)

        assertNull(planner.plan(movie))
        assertNull(planner.findAlternative(movie, current))
    }

    private companion object {
        const val HOUR = 3600L
    }
}
