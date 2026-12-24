package dev.jdtech.jellyfin.download

import android.app.NotificationManager
import android.net.NetworkCapabilities
import androidx.work.NetworkType
import androidx.work.WorkInfo
import dev.jdtech.jellyfin.models.DownloadDto
import dev.jdtech.jellyfin.models.DownloadState
import dev.jdtech.jellyfin.models.DownloadType
import dev.jdtech.jellyfin.testing.TestEnvironment
import java.util.UUID
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** When the downloads are started, and what the user is told when they are not. */
@RunWith(RobolectricTestRunner::class)
class DownloadSchedulerTest {
    @get:Rule val environment = TestEnvironment()

    private val preferences
        get() = environment.preferences

    private lateinit var stack: DownloadTestStack

    private val scheduler
        get() = stack.scheduler

    @Before
    fun setUp() {
        stack = DownloadTestStack(environment)
    }

    private fun addDownload(state: DownloadState = DownloadState.QUEUED) = runBlocking {
        environment.database.insertDownload(
            DownloadDto(
                sourceId = "a",
                itemId = UUID(0, 5),
                serverId = "server",
                userId = UUID(0, 6),
                type = DownloadType.VIDEO,
                state = state,
                queuedAt = 1,
            ),
        )
    }

    private fun work(name: String) =
        stack.workManager.getWorkInfosForUniqueWork(name).get().filter {
            it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED
        }

    private val stoppedNotifications
        get() =
            shadowOf(environment.application.getSystemService(NotificationManager::class.java))
                .allNotifications
                .size

    @Test
    fun `starts a job for the user, which replaces the worker`() {
        addDownload()
        scheduler.continueLater()
        assertEquals(1, work("downloads").size)

        scheduler.start()

        assertTrue(scheduler.isJobScheduled)
        assertEquals(0, work("downloads").size)
    }

    @Test
    @Config(sdk = [33])
    fun `uses a worker on versions of Android without these jobs`() {
        addDownload()

        scheduler.start()

        assertFalse(scheduler.isJobScheduled)
        val network = work("downloads").single().constraints.requiredNetworkRequest!!
        assertTrue(network.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
    }

    @Test
    fun `follows the settings for mobile data`() {
        assertEquals(NetworkType.UNMETERED, stack.conditions.requiredNetworkType)

        preferences.setValue(preferences.downloadOverMobileData, true)
        assertEquals(NetworkType.NOT_ROAMING, stack.conditions.requiredNetworkType)

        preferences.setValue(preferences.downloadWhenRoaming, true)
        assertEquals(NetworkType.CONNECTED, stack.conditions.requiredNetworkType)
    }

    @Test
    fun `waits for the charger, and checks the battery once in a while`() {
        addDownload()

        scheduler.waitForBattery(FakeBatteryMonitor.LOW)

        assertTrue(stack.conditions.isWaitingForBattery.value)
        assertTrue(work("downloads_charging").single().constraints.requiresCharging())
        assertEquals(1, work("downloads").size)

        scheduler.stopWaitingForBattery()

        assertFalse(stack.conditions.isWaitingForBattery.value)
        assertEquals(0, work("downloads_charging").size)
    }

    @Test
    fun `only waits for the charger when downloading on battery is not allowed`() {
        preferences.setValue(preferences.downloadOnBattery, false)
        addDownload()

        scheduler.waitForBattery(FakeBatteryMonitor.LOW)

        assertEquals(1, work("downloads_charging").size)
        assertEquals(0, work("downloads").size)
    }

    @Test
    fun `continues interrupted downloads after the app was killed`() {
        val id = addDownload(DownloadState.RUNNING)

        scheduler.onAppStart()

        val download = runBlocking { environment.database.getDownload(id) }
        assertEquals(DownloadState.WAITING, download!!.state)
        assertEquals(1, work("downloads").size)
    }

    @Test
    fun `does not schedule anything without downloads`() {
        scheduler.onAppStart()
        scheduler.onCharging()

        assertEquals(0, work("downloads").size)
        assertFalse(scheduler.isJobScheduled)
    }

    @Test
    fun `tells the user that the downloads have stopped`() {
        scheduler.showStopped()
        assertEquals("There is nothing to download", 0, stoppedNotifications)

        addDownload()
        scheduler.showStopped()
        assertEquals(1, stoppedNotifications)

        stack.notifications.cancelStopped()
        assertEquals(0, stoppedNotifications)
    }

    @Test
    fun `continues as soon as the app is opened`() = runBlocking {
        addDownload()
        scheduler.showStopped()

        val visible =
            launch(Dispatchers.Default, CoroutineStart.UNDISPATCHED) {
                scheduler.resumeWhileVisible()
            }
        while (!scheduler.isJobScheduled) delay(10)

        assertEquals(0, stoppedNotifications)
        visible.cancelAndJoin()
        assertEquals("Shown when the user leaves the app", 1, stoppedNotifications)
    }

    @Test
    fun `waits while the app is open and the battery is low`() = runBlocking {
        addDownload()
        stack.battery.status.value = FakeBatteryMonitor.LOW
        val visible = launch(Dispatchers.Default) { scheduler.resumeWhileVisible() }
        while (!stack.conditions.isWaitingForBattery.value) delay(10)
        assertFalse(scheduler.isJobScheduled)

        stack.battery.status.value = FakeBatteryMonitor.LOW_CHARGING

        while (!scheduler.isJobScheduled) delay(10)
        visible.cancelAndJoin()
    }
}
